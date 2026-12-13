package net.kaleidoscope.cookery.item;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import java.util.HashMap;
import ict.minesunshineone.cookery.util.CookeryPackRoot;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

// 聊天与 lore 里的物品图标 走 CE 的字体图像 尺寸由 height/ascent 定 sprite 组件行高固定改不了
// 字体图像要逐条登记 所以启动时扫资源包自动生成整份配置
public final class ItemIcons {
    private ItemIcons() {}

    // 生成到 CE 的配置目录 由 CE 在解析阶段照常读取
    // CE 的配置解析发生在所有插件启用之后
    private static final String GENERATED_FILE = "configuration/font/generated_item_icons.yml";
    private static final String ASSETS = "resourcepack/assets";
    private static final String ITEM_DIR = "item";

    private static final String FONT = "kaleidoscopecookery:food";
    private static final String ID_PREFIX = "kaleidoscopecookery:icon_";
    // 想调图标大小改这两个 ascent 一般取 height - 3
    private static final int HEIGHT = 16;
    private static final int ASCENT = 13;

    // 原版物品的贴图不在资源包里 没法扫 只能从配置里把用到的 id 找出来
    private static final Pattern VANILLA_ID = Pattern.compile("minecraft:([a-z_]{3,40})");
    // 这些是方块/流体/杂项 不是物品图标 生成了也是缺失贴图
    private static final Set<String> VANILLA_SKIP = Set.of(
            "water", "lava", "air", "blocks", "items", "misc", "entity", "block", "item",
            "campfire", "soul_campfire", "cobblestone", "smooth_stone", "oak_planks",
            "oak_pressure_plate", "short_grass", "lily_pad", "brick", "chest", "pumpkin");

    // 物品 id -> 生成出来的图标 id 查不到就回退成物品名
    private static volatile Map<Key, String> icons = Map.of();

    public static String iconId(Key key) {
        return key == null ? null : icons.get(key);
    }

    // 启动时跑一次 写配置 + 建索引 失败只是没图标 不该拦住插件启动
    public static void generate() {
        refresh(true);
    }

    public static void reload() {
        refresh(false);
    }

    private static void refresh(boolean generate) {
        Plugin ce = Bukkit.getPluginManager().getPlugin("CraftEngine");
        if (ce == null) {
            icons = Map.of();
            return;
        }
        try {
            Path resourcesRoot = ce.getDataFolder().toPath().resolve("resources");
            Path packRoot = resolvePackRoot(resourcesRoot);
            Path generatedFile = packRoot.resolve(GENERATED_FILE);
            if (!generate || !Files.isDirectory(packRoot.resolve(ASSETS))) {
                int loaded = loadExistingConfig(generatedFile);
                KaleidoscopeCookeryPlugin.instance().getLogger().info(
                        "[icon] 已从 " + packRoot.getFileName() + "/" + GENERATED_FILE
                                + " 加载 " + loaded + " 条物品图标索引");
                return;
            }
            Map<String, String> entries = new TreeMap<>();
            collectPackTextures(packRoot, entries);
            Path effectsPack = CookeryPackRoot.installationRoot(resourcesRoot, true);
            if (Files.isDirectory(effectsPack) && !effectsPack.equals(packRoot)) {
                collectPackTextures(effectsPack, entries);
            }
            collectVanillaIds(packRoot, entries);
            writeConfig(packRoot, entries);
            int loaded = loadExistingConfig(generatedFile);
            KaleidoscopeCookeryPlugin.instance().getLogger().info(
                    "[icon] 已在资源包 " + packRoot.getFileName() + " 加载 " + loaded + " 条物品图标字体");
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException | IllegalArgumentException e) {
            icons = Map.of(); // Never retain glyph IDs from a previous resource generation.
            KaleidoscopeCookeryPlugin.instance().getLogger().warning(
                    "[icon] 生成物品图标失败 lore 将回退为文字: " + e.getMessage());
        }
    }

    static int loadExistingConfig(Path generatedFile) throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        Map<Key, String> index = new HashMap<>();
        if (!Files.isRegularFile(generatedFile)) {
            icons = Map.of();
            return 0;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(generatedFile.toFile());
        ConfigurationSection images = yaml.getConfigurationSection("images");
        if (images == null) {
            icons = Map.of();
            return 0;
        }
        int count = 0;
        for (String iconId : images.getKeys(false)) {
            if (!iconId.startsWith(ID_PREFIX) || iconId.length() <= ID_PREFIX.length()) {
                continue;
            }
            String name = iconId.substring(ID_PREFIX.length());
            ConfigurationSection entry = images.getConfigurationSection(iconId);
            String file = entry == null ? "" : entry.getString("file", "");
            if (file.isBlank()) continue;
            // Custom textures may also live under minecraft:item/custom/... .
            String itemNamespace = file.equals("minecraft:item/" + name + ".png") ? "minecraft" : ItemKeys.NAMESPACE;
            if (index.putIfAbsent(Key.of(itemNamespace + ":" + name), iconId) == null) {
                count++;
            }
        }
        icons = Map.copyOf(index);
        return count;
    }

    // 单个厨房包仍可改名；同命名空间的附属包共存时只认明确的标准主包目录。
    static Path resolvePackRoot(Path resourcesRoot) throws IOException {
        if (!Files.isDirectory(resourcesRoot)) {
            throw new IOException("CraftEngine 资源包目录不存在: " + resourcesRoot);
        }
        List<Path> matched = new ArrayList<>();
        try (Stream<Path> children = Files.list(resourcesRoot)) {
            for (Path candidate : children.filter(Files::isDirectory).toList()) {
                Path metaFile = candidate.resolve("pack.yml");
                if (!Files.isRegularFile(metaFile)) {
                    continue;
                }
                YamlConfiguration meta = YamlConfiguration.loadConfiguration(metaFile.toFile());
                if (!meta.getBoolean("enable", true)
                        || !ItemKeys.NAMESPACE.equals(meta.getString("namespace"))) {
                    continue;
                }
                matched.add(candidate);
            }
        }
        try { return CookeryPackRoot.select(matched); }
        catch (IllegalStateException ambiguous) { throw new IOException(ambiguous.getMessage(), ambiguous); }
    }

    // 物品贴图可能位于标准 textures/item 下 也可能由迁移资源放在其它目录的 item 子目录
    static void collectPackTextures(Path packRoot, Map<String, String> entries) throws IOException {
        Path assets = packRoot.resolve(ASSETS);
        if (!Files.isDirectory(assets)) {
            return;
        }
        try (Stream<Path> files = Files.walk(assets)) {
            for (Path path : files.filter(p -> p.getFileName().toString().endsWith(".png"))
                    .sorted((a, b) -> compareTexturePath(assets, a, b)).toList()) {
                Path relative = assets.relativize(path);
                if (!isItemTexture(relative)) {
                    continue;
                }
                String fileName = path.getFileName().toString();
                String name = fileName.substring(0, fileName.length() - 4);
                String namespace = relative.getName(0).toString();
                String texture = relative.subpath(2, relative.getNameCount()).toString().replace('\\', '/');
                entries.putIfAbsent(name, namespace + ":" + texture);
            }
        }
    }

    private static boolean isItemTexture(Path relative) {
        if (relative.getNameCount() < 4 || !"textures".equals(relative.getName(1).toString())) {
            return false;
        }
        for (int i = 2; i < relative.getNameCount() - 1; i++) {
            if (ITEM_DIR.equals(relative.getName(i).toString())) {
                return true;
            }
        }
        return false;
    }

    private static int compareTexturePath(Path assets, Path left, Path right) {
        Path a = assets.relativize(left);
        Path b = assets.relativize(right);
        int priority = Integer.compare(texturePriority(a), texturePriority(b));
        return priority != 0 ? priority : a.toString().compareTo(b.toString());
    }

    private static int texturePriority(Path relative) {
        return relative.getNameCount() > 2 && ITEM_DIR.equals(relative.getName(2).toString()) ? 0 : 1;
    }

    // 原版食材的贴图在客户端自带资源里 扫不到 只能把配置里出现过的 minecraft: id 收集出来
    // 生成多了顶多是一条用不上的字体 生成少了才是图标缺失
    private static void collectVanillaIds(Path packRoot, Map<String, String> entries) throws IOException {
        Path config = packRoot.resolve("configuration");
        if (!Files.isDirectory(config)) {
            return;
        }
        Set<String> ids = new TreeSet<>();
        try (Stream<Path> files = Files.walk(config)) {
            for (Path p : files.filter(p -> p.toString().endsWith(".yml")).toList()) {
                // lang 目录全是译文 里面的 minecraft: 都不是物品
                if (p.toString().replace('\\', '/').contains("/lang/")) {
                    continue;
                }
                Matcher m = VANILLA_ID.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (m.find()) {
                    String id = m.group(1);
                    if (!VANILLA_SKIP.contains(id)) {
                        ids.add(id);
                    }
                }
            }
        }
        for (String id : ids) {
            // 方块的贴图在 block/ 下 item/<id>.png 不存在 生成了就是缺失贴图
            // 认不出的 id 多半是配置里的其它字段 一并跳过
            Material material = Material.matchMaterial("minecraft:" + id);
            if (material == null || material.isBlock()) {
                continue;
            }
            entries.putIfAbsent(id, "minecraft:" + ITEM_DIR + "/" + id + ".png");
        }
    }

    private static void writeConfig(Path target, Map<String, String> entries) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# 本文件由插件在启动时自动生成 请勿手改 改了下次启动会被覆盖\n");
        sb.append("# 来源 资源包 textures/item/** 与各配置里引用到的原版物品 id\n");
        sb.append("# 图标尺寸改 ItemIcons 里的 HEIGHT / ASCENT\n\n");
        sb.append("images:\n");
        for (Map.Entry<String, String> e : entries.entrySet()) {
            sb.append("  ").append(ID_PREFIX).append(e.getKey()).append(":\n");
            sb.append("    font: ").append(FONT).append('\n');
            sb.append("    file: \"").append(e.getValue()).append("\"\n");
            sb.append("    height: ").append(HEIGHT).append('\n');
            sb.append("    ascent: ").append(ASCENT).append('\n');
        }
        ContentInstaller.installGenerated(target, GENERATED_FILE, sb.toString().getBytes(StandardCharsets.UTF_8));
    }
}
