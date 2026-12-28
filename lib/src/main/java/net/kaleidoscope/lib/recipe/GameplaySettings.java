package net.kaleidoscope.lib.recipe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import net.kaleidoscope.lib.lang.LibLang;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** Loaded before CE compiles its recipe and consumption indexes. No disk reads in gameplay paths. */
public final class GameplaySettings {
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Snapshot DEFAULT = new Snapshot(true, Set.of(), Set.of(), true, Set.of(), Set.of(), 1, 1, 0, Map.of(), Map.of());
    private static volatile Snapshot current = DEFAULT;
    private static Snapshot global = DEFAULT;
    private static final Map<String, ModuleGameplayFiles> MODULES = new LinkedHashMap<>();
    private static Path source;
    private static Logger logger;
    private static byte[] accepted;
    private GameplaySettings() { }

    record Target(String item, String effect, int quality) { }
    record Adjustment(Integer duration, Integer amplifier, Double probability) { }
    record Snapshot(boolean crafting, Set<String> recipes, Set<String> results,
                    boolean effects, Set<String> noEffects, Set<String> blockedEffects,
                    double durationScale, double chanceScale, int levelOffset,
                    Map<Target, Adjustment> adjustments, Map<ItemPolicy.Action, Set<String>> disabled) { }
    static Snapshot current() { return current; }

    public static boolean foodEnabled(String itemId) {
        var view = current;
        return view.effects && !view.noEffects.contains(itemId);
    }

    public static boolean effectAllowed(String effectId) {
        return !current.blockedEffects.contains(effectId);
    }

    /** Canonicalize to ticks once during CE parsing, before the source game's quality adjustment. */
    public record Values(int ticks, int amplifier, double probability) { }
    public static Values tune(String itemId, String effectId, int ticks, int amplifier, double probability) {
        return tune(itemId, effectId, 0, ticks, amplifier, probability);
    }
    public static Values tune(String itemId, String effectId, int quality, int ticks, int amplifier, double probability) {
        GameplayCatalog.noteEffect(itemId, effectId);
        var view = current;
        Adjustment override = view.adjustments.get(new Target(itemId, effectId, quality));
        if (override == null && quality != 0) override = view.adjustments.get(new Target(itemId, effectId, 0));
        boolean fixedDuration = override != null && override.duration != null;
        int duration = fixedDuration ? override.duration : ticks < 0 ? ticks
                : (int) Math.clamp(Math.round(ticks * view.durationScale), 1L, Integer.MAX_VALUE);
        int level = override != null && override.amplifier != null ? override.amplifier
                : Math.clamp(amplifier + view.levelOffset, 0, 255);
        double chance = override != null && override.probability != null ? override.probability
                : Math.min(1, probability * view.chanceScale);
        if (!fixedDuration && view.durationScale == 0) chance = 0;
        return new Values(duration, level, chance);
    }

    public static synchronized void start(JavaPlugin owner) {
        Path file = owner.getDataFolder().toPath().resolve("gameplay.yml");
        if (Files.notExists(file)) owner.saveResource("gameplay.yml", false);
        CropSettings.start(owner);
        source = file;
        logger = owner.getLogger();
        reload();
    }

    static synchronized AutoCloseable registerModule(JavaPlugin owner, String namespace) {
        var module = new ModuleGameplayFiles(owner.getDataFolder().toPath(), owner.getLogger(),
                owner instanceof GameplayCatalog.DisplayItems displays ? displays.catalogDisplayItems() : java.util.Set.of());
        if (MODULES.containsKey(namespace)) throw new IllegalStateException("Duplicate module: " + namespace);
        CropSettings.register(owner, namespace);
        MODULES.put(namespace, module);
        module.read();
        publish();
        return () -> unregisterModule(namespace, module);
    }

    private static synchronized void unregisterModule(String namespace, ModuleGameplayFiles module) {
        if (MODULES.remove(namespace, module)) {
            CropSettings.unregister(namespace);
            publish();
        }
    }

    /** Adds neutral defaults only. The current CE generation already used the saved settings. */
    public static synchronized void completeCatalog() {
        try {
            CropSettings.complete();
            if (!MODULES.isEmpty()) GameplayCatalog.complete(MODULES);
        } finally {
            GameplayCatalog.finish();
        }
    }

    public static synchronized void reload() {
        if (source == null) return;
        CropSettings.reload();
        GameplayCatalog.begin();
        readGlobal();
        for (var module : MODULES.values()) module.read();
        publish();
    }

    private static void publish() {
        var deniedRecipes = new HashSet<>(global.recipes);
        var deniedResults = new HashSet<>(global.results);
        var deniedFoods = new HashSet<>(global.noEffects);
        var disabled = new java.util.EnumMap<ItemPolicy.Action, Set<String>>(ItemPolicy.Action.class);
        global.disabled.forEach((action, ids) -> disabled.put(action, new HashSet<>(ids)));
        var rules = new HashMap<Target, Adjustment>();
        for (var module : MODULES.values()) {
            for (var local : module.snapshots()) {
                deniedRecipes.addAll(local.recipes);
                deniedResults.addAll(local.results);
                deniedFoods.addAll(local.noEffects);
                local.disabled.forEach((action, ids) -> disabled.computeIfAbsent(action, ignored -> new HashSet<>()).addAll(ids));
                rules.putAll(local.adjustments);
            }
        }
        // Equally specific server overrides win. Local true never re-enables a veto.
        rules.putAll(global.adjustments);
        var merged = new Snapshot(global.crafting, Set.copyOf(deniedRecipes), Set.copyOf(deniedResults),
                global.effects, Set.copyOf(deniedFoods), global.blockedEffects, global.durationScale,
                global.chanceScale, global.levelOffset, Map.copyOf(rules), ItemPolicy.freeze(disabled));
        if (!merged.equals(current)) {
            current = merged;
            RecipeIndex.invalidate();
        }
    }

    private static void readGlobal() {
        if (source == null) return;
        try {
            byte[] bytes = Files.readAllBytes(source);
            if (Arrays.equals(accepted, bytes)) return;
            YamlConfiguration config = new YamlConfiguration();
            config.loadFromString(new String(bytes, StandardCharsets.UTF_8));
            global = parse(config);
            accepted = bytes;
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException invalid) {
            logger.warning(LibLang.text("log.gameplay_invalid", invalid.getMessage()));
        }
    }

    public static synchronized void stop() {
        current = global = DEFAULT;
        CropSettings.stop();
        MODULES.clear();
        GameplayCatalog.finish();
        accepted = null;
        source = null;
        logger = null;
    }

    static Snapshot parse(ConfigurationSection config) {
        keys(config, Set.of("crafting", "effects", "items"));
        ConfigurationSection craft = section(config, "crafting"), effects = section(config, "effects");
        keys(craft, Set.of("enabled", "disabled-recipes", "disabled-results"));
        keys(effects, Set.of("enabled", "disabled-items", "disabled-effects", "duration-multiplier",
                "probability-multiplier", "amplifier-offset", "overrides"));
        Set<String> results = new HashSet<>(ids(craft, "disabled-results"));
        Set<String> noEffects = new HashSet<>(ids(effects, "disabled-items"));
        var disabled = new java.util.EnumMap<ItemPolicy.Action, Set<String>>(ItemPolicy.Action.class);
        Set<String> seen = new HashSet<>();
        for (Object row : list(config, "items")) {
            if (!(row instanceof Map<?, ?> map) || map.size() < 2
                    || map.keySet().stream().anyMatch(k -> !(k instanceof String name) || (!name.equals("id") && !ItemPolicy.KEYS.contains(name)))) {
                throw new IllegalArgumentException("Invalid items entry: " + row);
            }
            String key = id(map.get("id"));
            if (!seen.add(key)) throw new IllegalArgumentException("Duplicate item: " + key);
            // Validate every field even if the master switch already vetoed this item.
            boolean enabled = flag(map, "enabled");
            boolean use = flag(map, "usable") && enabled;
            if (!flag(map, "craftable") || !enabled) results.add(key);
            if (!flag(map, "food-effects") || !enabled) noEffects.add(key);
            if (!use) ItemPolicy.add(disabled, ItemPolicy.Action.USE, key);
            if (!flag(map, "consumable") || !use) ItemPolicy.add(disabled, ItemPolicy.Action.CONSUME, key);
            if (!flag(map, "placeable") || !use) ItemPolicy.add(disabled, ItemPolicy.Action.PLACE, key);
            if (!flag(map, "special-effects") || !use) ItemPolicy.add(disabled, ItemPolicy.Action.SPECIAL, key);
        }
        Map<Target, Adjustment> rules = new HashMap<>();
        for (Object row : list(effects, "overrides")) {
            if (!(row instanceof Map<?, ?> map) || !Set.of("item", "effect", "quality", "duration-ticks", "amplifier", "probability").containsAll(map.keySet())) {
                throw new IllegalArgumentException("Invalid effects.overrides: " + row);
            }
            if (map.values().stream().anyMatch(java.util.Objects::isNull)) throw new IllegalArgumentException("Null override field: " + row);
            String item = id(map.get("item")), effect = id(map.get("effect"));
            var rule = new Adjustment(integer(map.get("duration-ticks"), 1, 20_000_000),
                    integer(map.get("amplifier"), 0, 255), decimal(map.get("probability"), 0, 1));
            int quality = map.containsKey("quality") ? integer(map.get("quality"), 1, 6) : 0;
            var target = new Target(item, effect, quality);
            if ((rule.duration == null && rule.amplifier == null && rule.probability == null)
                    || rules.putIfAbsent(target, rule) != null) {
                throw new IllegalArgumentException("Empty or duplicate override: " + target);
            }
        }
        return new Snapshot(flag(craft), ids(craft, "disabled-recipes"), Set.copyOf(results),
                flag(effects), Set.copyOf(noEffects), ids(effects, "disabled-effects"),
                decimal(effects.get("duration-multiplier", 1), 0, 100), decimal(effects.get("probability-multiplier", 1), 0, 100),
                integer(effects.get("amplifier-offset", 0), -255, 255), Map.copyOf(rules), ItemPolicy.freeze(disabled));
    }

    private static ConfigurationSection section(ConfigurationSection config, String key) {
        if (config.get(key) == null) return config.createSection(key);
        if (config.get(key) instanceof ConfigurationSection child) return child;
        throw new IllegalArgumentException(key + " must be a section");
    }
    private static void keys(ConfigurationSection section, Set<String> known) {
        for (String key : section.getKeys(false)) if (!known.contains(key)) throw new IllegalArgumentException("Unknown setting: " + key);
    }
    private static boolean flag(Map<?, ?> map, String key) {
        if (!map.containsKey(key)) return true;
        if (map.get(key) instanceof Boolean value) return value;
        throw new IllegalArgumentException(key + " must be true or false");
    }
    private static boolean flag(ConfigurationSection config) {
        if (config.get("enabled", true) instanceof Boolean value) return value;
        throw new IllegalArgumentException(config.getName() + ".enabled must be true or false");
    }
    private static List<?> list(ConfigurationSection section, String key) {
        if (section.get(key, List.of()) instanceof List<?> values) return values;
        throw new IllegalArgumentException(key + " must be a list");
    }
    private static Set<String> ids(ConfigurationSection section, String key) {
        var result = new HashSet<String>();
        for (Object value : list(section, key)) result.add(id(value));
        return Set.copyOf(result);
    }
    static String id(Object value) {
        if (value instanceof String text && ID.matcher(text).matches()) return text;
        throw new IllegalArgumentException("Expected namespace:id, got " + value);
    }
    static Integer integer(Object raw, int min, int max) {
        if (raw == null) return null;
        if (raw instanceof Integer n && n >= min && n <= max) return n;
        throw new IllegalArgumentException("Expected integer " + min + ".." + max + ", got " + raw);
    }
    static Double decimal(Object raw, double min, double max) {
        if (raw == null) return null;
        if (raw instanceof Number n && n.doubleValue() >= min && n.doubleValue() <= max) return n.doubleValue();
        throw new IllegalArgumentException("Expected number " + min + ".." + max + ", got " + raw);
    }
}
