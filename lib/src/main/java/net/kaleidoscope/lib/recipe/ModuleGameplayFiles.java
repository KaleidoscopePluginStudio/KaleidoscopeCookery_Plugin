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
import net.kaleidoscope.lib.lang.LibLang;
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
        ITEMS("items.yml", "gameplay.header.items"),
        EFFECTS("effects.yml", "gameplay.header.effects"),
        RECIPES("recipes.yml", "gameplay.header.recipes");

        final String file;
        final String headerKey;
        Kind(String file, String headerKey) {
            this.file = file;
            this.headerKey = headerKey;
        }

        String header() {
            return LibLang.text(this.headerKey) + "\n" + LibLang.text("gameplay.header.footer") + "\n";
        }
    }

    private record Loaded(byte[] bytes, Set<String> ids, boolean incomplete, GameplaySettings.Snapshot rules) { }
    private final EnumMap<Kind, Loaded> loaded = new EnumMap<>(Kind.class);
    private final Path folder;
    private final Logger log;
    private final Path recipes;

    final Set<String> displayItems;

    ModuleGameplayFiles(Path folder, Logger log) {
        this(folder, log, Set.of());
    }

    ModuleGameplayFiles(Path folder, Logger log, Set<String> displays) {
        this.displayItems = Set.copyOf(displays);
        this.folder = folder;
        this.log = log;
        Path standard = folder.resolve(Kind.RECIPES.file);
        Path alternate = folder.resolve("recipe-switches.yml");
        boolean legacy = Files.isRegularFile(alternate);
        if (!legacy && Files.isRegularFile(standard, LinkOption.NOFOLLOW_LINKS)) {
            try (var lines = Files.lines(standard)) {
                legacy = lines.anyMatch(line -> line.matches("^['\"]?recipes['\"]?\\s*:([ \t].*)?$"));
            } catch (IOException | java.io.UncheckedIOException error) {
                log.warning(LibLang.text("gameplay.legacy_check_failed", error.getMessage()));
            }
        }
        recipes = legacy ? alternate : standard;
        if (legacy) log.info(LibLang.text("gameplay.legacy_recipes_kept"));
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
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException(LibLang.text("gameplay.not_regular_file"));
                byte[] bytes = Files.readAllBytes(file);
                var prior = loaded.get(kind);
                if (prior != null && Arrays.equals(bytes, prior.bytes)) continue;
                loaded.put(kind, parse(kind, bytes));
            } catch (IOException | IllegalArgumentException | YAMLException error) {
                log.warning(LibLang.text("gameplay.invalid_file", file.getFileName(), error.getMessage()));
            }
        }
    }

    // Use literal mapping keys (including dots), reject duplicate IDs and never instantiate YAML objects.
    static Map<?, ?> readMapping(byte[] bytes) throws IOException {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        var dump = new DumperOptions();
        var yaml = new Yaml(new SafeConstructor(options), new Representer(dump), dump, options);
        String text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        Object root = yaml.load(text);
        if (root == null && text.lines().allMatch(line -> line.isBlank() || line.stripLeading().startsWith("#"))) root = Map.of();
        if (!(root instanceof Map<?, ?> entries)) throw new IllegalArgumentException(LibLang.text("gameplay.top_level_map"));
        return entries;
    }

    private static Loaded parse(Kind kind, byte[] bytes) throws IOException {
        var entries = readMapping(bytes);
        boolean incomplete = false;
        List<Object> rows = new ArrayList<>();
        for (var entry : entries.entrySet()) {
            String id = GameplaySettings.id(entry.getKey());
            Object value = entry.getValue();
            switch (kind) {
                case ITEMS -> {
                    if (!(value instanceof Map<?, ?> flags) || flags.isEmpty() || flags.containsKey(null)
                            || !ItemPolicy.KEYS.containsAll(flags.keySet()))
                        throw new IllegalArgumentException(LibLang.text("gameplay.unknown_item_flags", id, ItemPolicy.FIELDS));
                    if (!flags.values().stream().allMatch(Boolean.class::isInstance))
                        throw new IllegalArgumentException(LibLang.text("gameplay.flag_boolean", id));
                    if (flags.size() < ItemPolicy.FIELDS.size()) incomplete = true;
                    if (flags.containsValue(false)) rows.add(withId(flags, "id", id));
                }
                case RECIPES -> {
                    if (!(value instanceof Boolean enabled)) throw new IllegalArgumentException(LibLang.text("gameplay.entry_boolean", id));
                    if (!enabled) rows.add(id);
                }
                case EFFECTS -> {
                    if (!(value instanceof List<?> overrides)) throw new IllegalArgumentException(LibLang.text("gameplay.effect_list", id));
                    for (var override : overrides) {
                        if (!(override instanceof Map<?, ?> rule) || rule.containsKey(null) || rule.containsKey("item"))
                            throw new IllegalArgumentException(LibLang.text("gameplay.effect_fields", id));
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
            String header = kind.header();
            String original = previous == null ? header : new String(previous.bytes, StandardCharsets.UTF_8);
            String newline = original.contains("\r\n") ? "\r\n" : "\n";
            if (previous != null && previous.incomplete) {
                original = ItemFlagUpgrade.fill(original, newline);
                if (!original.contains("# enabled：") && !original.contains("# enabled:")) {
                    // Keep any original BOM at the beginning of the file.
                    String bom = original.startsWith("\uFEFF") ? "\uFEFF" : "";
                    original = bom + header.replace("\n", newline) + original.substring(bom.length());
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
                throw new IOException(LibLang.text("gameplay.append_mismatch"));
            }
            Files.createDirectories(folder);
            Path temp = Files.createTempFile(folder, ".gameplay-", ".tmp");
            try {
                Files.write(temp, next.bytes);
                if (previous == null) {
                    Files.move(temp, file);
                } else {
                    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Arrays.equals(previous.bytes, Files.readAllBytes(file))) {
                        throw new IOException(LibLang.text("gameplay.file_changed"));
                    }
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                }
                loaded.put(kind, next);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | IllegalArgumentException | YAMLException error) {
            log.warning(LibLang.text("gameplay.append_skipped", file.getFileName(), error.getMessage()));
        }
    }
}
