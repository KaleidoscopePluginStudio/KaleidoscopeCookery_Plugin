package net.kaleidoscope.lib.recipe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.representer.Representer;

/** One provider's files. All access is serialized by GameplaySettings, never by region ticks. */
final class ModuleGameplayFiles {
    enum Kind {
        ITEMS("items.yml", """
                # enabled：总开关。false 禁用下列功能，但不注销 CE 物品或回收库存。
                # craftable：允许新制作；usable：允许右键使用（关闭也禁止食用、摆放及主动特殊能力）。
                # consumable：允许食用或饮用；placeable：允许放置方块、家具及已接入的摆盘。
                # food-effects：插件食用效果；special-effects：已接入的额外能力，如投掷或放飞。
                # 只关闭其中一项时请保留 enabled 和 usable 为 true。不是每件物品都有全部能力。
                # false 禁用；true 保持原规则，不会添加新配方，也不会覆盖全局禁令。
                # 不回收已有物品，不影响管理员发放；原版食用组件仍需在 CE 修改。
                """),
        EFFECTS("effects.yml", """
                # 食用效果覆盖。[] 表示沿用原表。只改已有状态，不创建新效果。
                # 将对应 ID 后的 [] 替换为缩进列表。例如（物品与状态按实际条目填写）：
                # example:drink:
                #   - effect: minecraft:regeneration
                #     duration-ticks: 1200  # 20 tick 约 1 秒，1~20000000
                #     amplifier: 1          # 0 为 I 级，范围 0~255
                #     probability: 0.5      # 0~1；0 表示不触发
                #     quality: 6            # 可省略；仅分档表可用，范围 1~6
                # 每条至少填时长、等级、概率之一。精确档优先，同档全局覆盖优先。
                """),
        RECIPES("recipes.yml", """
                # 按配方 ID 开关：false 仅禁止这一条路线。禁用产物的所有路线请改 items.yml。
                # true 不会绕过原料、条件、设备或全局限制。配方内容、产量和耗时仍在 CE 修改。
                """);

        final String file;
        final String header;
        Kind(String file, String header) {
            this.file = file;
            this.header = header + "# 修改后执行 /ce reload all。补齐新 ID 和缺少的物品开关，保留已有设置和注释。\n";
        }
    }

    private record Loaded(byte[] bytes, Set<String> ids, boolean incomplete, GameplaySettings.Snapshot rules) { }
    private final EnumMap<Kind, Loaded> loaded = new EnumMap<>(Kind.class);
    private final Path folder;
    private final Logger log;
    private final Path recipes;

    ModuleGameplayFiles(Path folder, Logger log) {
        this.folder = folder;
        this.log = log;
        Path standard = folder.resolve(Kind.RECIPES.file);
        Path alternate = folder.resolve("recipe-switches.yml");
        boolean legacy = Files.isRegularFile(alternate);
        if (!legacy && Files.isRegularFile(standard, LinkOption.NOFOLLOW_LINKS)) {
            try (var lines = Files.lines(standard)) {
                legacy = lines.anyMatch(line -> line.matches("^['\"]?recipes['\"]?\\s*:([ \t].*)?$"));
            } catch (IOException | java.io.UncheckedIOException error) {
                log.warning("无法检测旧 recipes.yml：" + error.getMessage());
            }
        }
        recipes = legacy ? alternate : standard;
        if (legacy) log.info("保留旧 recipes.yml；配方开关使用 recipe-switches.yml。");
    }

    List<GameplaySettings.Snapshot> snapshots() {
        return loaded.values().stream().map(Loaded::rules).toList();
    }

    void read() {
        for (var kind : Kind.values()) {
            Path file = kind == Kind.RECIPES ? recipes : folder.resolve(kind.file);
            try {
                if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                    loaded.remove(kind);
                    continue;
                }
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("不是普通文件");
                byte[] bytes = Files.readAllBytes(file);
                var prior = loaded.get(kind);
                if (prior != null && Arrays.equals(bytes, prior.bytes)) continue;
                loaded.put(kind, parse(kind, bytes));
            } catch (IOException | IllegalArgumentException | YAMLException error) {
                log.warning(file.getFileName() + " 无效，保留该文件上次有效规则，不改写原文件：" + error.getMessage());
            }
        }
    }

    // Use literal mapping keys (including dots), reject duplicate IDs and never instantiate YAML objects.
    private static Loaded parse(Kind kind, byte[] bytes) throws IOException {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        var dump = new DumperOptions();
        var yaml = new Yaml(new SafeConstructor(options), new Representer(dump), dump, options);
        String text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        Object root = yaml.load(text);
        if (root == null && text.lines().allMatch(line -> line.isBlank() || line.stripLeading().startsWith("#"))) root = Map.of();
        if (!(root instanceof Map<?, ?> entries)) throw new IllegalArgumentException("顶层应为 ID 映射");
        boolean incomplete = false;
        List<Object> rows = new ArrayList<>();
        for (var entry : entries.entrySet()) {
            String id = GameplaySettings.id(entry.getKey());
            Object value = entry.getValue();
            switch (kind) {
                case ITEMS -> {
                    if (!(value instanceof Map<?, ?> flags) || flags.isEmpty() || flags.containsKey(null)
                            || !ItemPolicy.KEYS.containsAll(flags.keySet()))
                        throw new IllegalArgumentException(id + "：未知物品开关，可用字段：" + ItemPolicy.FIELDS);
                    if (!flags.values().stream().allMatch(Boolean.class::isInstance))
                        throw new IllegalArgumentException(id + "：开关应为 true 或 false");
                    if (flags.size() < ItemPolicy.FIELDS.size()) incomplete = true;
                    if (flags.containsValue(false)) rows.add(withId(flags, "id", id));
                }
                case RECIPES -> {
                    if (!(value instanceof Boolean enabled)) throw new IllegalArgumentException(id + "：应为 true 或 false");
                    if (!enabled) rows.add(id);
                }
                case EFFECTS -> {
                    if (!(value instanceof List<?> overrides)) throw new IllegalArgumentException(id + "：应为效果列表");
                    for (var override : overrides) {
                        if (!(override instanceof Map<?, ?> rule) || rule.containsKey(null) || rule.containsKey("item"))
                            throw new IllegalArgumentException(id + "：请在物品 ID 下填写效果字段");
                        rows.add(withId(rule, "item", id));
                    }
                }
            }
        }
        var config = new YamlConfiguration();
        config.set(switch (kind) {
            case ITEMS -> "items";
            case RECIPES -> "crafting.disabled-recipes";
            case EFFECTS -> "effects.overrides";
        }, rows);
        var keys = new java.util.HashSet<String>();
        entries.keySet().forEach(key -> keys.add((String) key));
        return new Loaded(bytes, Set.copyOf(keys), incomplete, GameplaySettings.parse(config));
    }

    private static Map<Object, Object> withId(Map<?, ?> values, String key, String id) {
        var row = new HashMap<Object, Object>(values);
        row.put(key, id);
        return row;
    }

    void append(Kind kind, Map<String, String> entries, java.util.function.Function<String, String> label) {
        var previous = loaded.get(kind);
        if (previous != null && !previous.incomplete && previous.ids.containsAll(entries.keySet())) return;
        Path file = kind == Kind.RECIPES ? recipes : folder.resolve(kind.file);
        try {
            if (previous == null && !Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return;
            String original = previous == null ? kind.header : new String(previous.bytes, StandardCharsets.UTF_8);
            String newline = original.contains("\r\n") ? "\r\n" : "\n";
            if (previous != null && previous.incomplete) {
                original = ItemFlagUpgrade.fill(original, newline);
                if (!original.contains("# enabled：总开关")) {
                    // Keep any original BOM at the beginning of the file.
                    String bom = original.startsWith("\uFEFF") ? "\uFEFF" : "";
                    original = bom + kind.header.replace("\n", newline) + original.substring(bom.length());
                }
            }
            StringBuilder text = new StringBuilder(original);
            if (!original.endsWith("\n")) text.append(newline);
            for (var entry : entries.entrySet()) {
                String id = entry.getKey();
                GameplaySettings.id(id);
                if (previous != null && previous.ids.contains(id)) continue;
                String comment = label.apply(id) + entry.getValue();
                text.append(newline).append("# ").append(comment.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", " ")).append(newline);
                text.append(id).append(':');
                switch (kind) {
                    case ITEMS -> ItemPolicy.FIELDS.forEach(field -> text.append(newline).append("  ").append(field).append(": true"));
                    case RECIPES -> text.append(" true");
                    case EFFECTS -> text.append(" []");
                }
                text.append(newline);
            }
            if (previous != null && text.toString().equals(new String(previous.bytes, StandardCharsets.UTF_8))) return;
            // Reparse before replacing: flow mappings, explicit document endings and unusual
            // indentation must never result in a malformed file or a silently changed rule.
            Loaded next = parse(kind, text.toString().getBytes(StandardCharsets.UTF_8));
            if (!next.ids.containsAll(entries.keySet()) || (previous != null && !next.rules.equals(previous.rules))) {
                throw new IOException("追加后规则不一致");
            }
            Files.createDirectories(folder);
            Path temp = Files.createTempFile(folder, ".gameplay-", ".tmp");
            try {
                Files.write(temp, next.bytes);
                if (previous == null) {
                    Files.move(temp, file);
                } else {
                    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Arrays.equals(previous.bytes, Files.readAllBytes(file))) {
                        throw new IOException("加载期间文件发生变化，请重新加载");
                    }
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                }
                loaded.put(kind, next);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | IllegalArgumentException | YAMLException error) {
            log.warning(file.getFileName() + " 未补写，保留原文件：" + error.getMessage());
        }
    }
}
