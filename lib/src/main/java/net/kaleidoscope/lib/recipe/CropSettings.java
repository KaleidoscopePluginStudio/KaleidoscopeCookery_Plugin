package net.kaleidoscope.lib.recipe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import net.kaleidoscope.lib.util.AtomicFiles;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.plugin.java.JavaPlugin;
import org.yaml.snakeyaml.error.YAMLException;

/** One immutable publication for all providers. Only the gameplay reload path accesses files. */
public final class CropSettings {
    private CropSettings() { }
    public enum Method { HAND, BREAK, SICKLE }
    record Plant(String label, Set<String> produce, String seed, int stages, String alias) { }
    private static final Map<String, Plant> PLANTS = new TreeMap<>();
    private static final Plant UNKNOWN = new Plant("", Set.of(), "", 0, "");
    private static Path file;
    private static Logger logger;
    private static Map<?, ?> accepted = Map.of();
    private static byte[] bytes;
    private static final Pattern CROPS = Pattern.compile("(?m)^crops:[ \\t]*(?:\\{\\})?[ \\t]*(#[^\\r\\n]*)?\\r?$");
    private static final Set<String> FIELDS = Set.of("planting-enabled", "growth-multiplier", "yield-multiplier",
            "seed-multiplier", "fortune-enabled", "right-click-harvest", "sickle-harvest", "break-drops",
            "min-light", "bone-meal-enabled", "bone-meal-min", "bone-meal-max", "right-click", "break", "sickle",
            "bonus-rolls", "bonus-probability", "fruit-chance", "booster-multiplier", "bone-meal-success");
    private static final Set<String> TOOLS = Set.of("bonus-drop-multiplier", "fortune-enabled", "max-chain-blocks",
            "radius", "height", "cooldown-ticks", "durability-per-use");

    public record Tools(double bonus, boolean fortune, int chainLimit, int radius, int height, int cooldown, int wear) { }
    public record Route(double yieldScale, double seedScale, boolean fortune, int reset, int min, int max, Boolean seeds) {
        public int resetAge(int fallback, int maximum) {
            return Math.clamp(reset < 0 ? fallback : reset, 0, Math.max(0, maximum - 1));
        }
        public int primaryCount(int original) {
            return min < 0 ? original : min == max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
        }
    }
    public record Special(int bonusRolls, double bonusProbability, double fruitChance, double booster, double boneSuccess) {
        public float fruitChance(float original) { return fruitChance < 0 ? original : (float) fruitChance; }
        public float boneSuccess(float original) { return boneSuccess < 0 ? original : (float) boneSuccess; }
    }
    public record Rule(Set<String> produce, String seed, boolean planting, double growth, int light, Special special,
                       boolean boneMeal, int boneMin, int boneMax, boolean hand, boolean enableHand,
                       boolean sickle, boolean breakDrops, Route picking, Route breaking, Route cutting) {
        public Route route(Method method) {
            return switch (method) { case HAND -> picking; case BREAK -> breaking; case SICKLE -> cutting; };
        }
        public boolean allow(boolean withSickle) { return withSickle ? sickle : hand; }
        public int light(int fallback) { return light < 0 ? fallback : light; }
        public double chance(double base) { return Math.min(1.0, base * growth); }
        public boolean grows(int bound) {
            return growth == 1 ? ThreadLocalRandom.current().nextInt(bound) == 0
                    : growth > 0 && ThreadLocalRandom.current().nextDouble() < growth / bound;
        }
        public int reset(boolean withSickle, int fallback, int maximum) {
            return (withSickle ? cutting : picking).resetAge(fallback, maximum);
        }
        public ConfigSection growthSection(ConfigSection source) {
            if (boneMeal && boneMin < 0) return source;
            var section = source.copy();
            if (!boneMeal) section.put("is_bone_meal_target", false);
            if (boneMin >= 0) section.put("bone_meal_age_bonus", Map.of("type", "uniform", "min", boneMin, "max", boneMax));
            return section;
        }
    }
    private record Snapshot(Map<Key, Rule> rules, Tools tools) { }
    private static final Rule NEUTRAL = parseRule(Map.of(), Map.of(), UNKNOWN);
    private static volatile Snapshot current = parse(Map.of());
    public static Tools tools() { return current.tools; }
    public static Rule of(Key id) { return current.rules.getOrDefault(id, NEUTRAL); }
    public static Rule of(BlockDefinition block) { return of(block.id()); }
    public static Rule of(ImmutableBlockState state) { return of(state.owner().value()); }
    public static int scale(int n, double factor) {
        if (n <= 0 || factor <= 0) return 0;
        if (factor == 1) return n;
        double value = Math.min(n * factor, Integer.MAX_VALUE);
        int whole = (int) value;
        return whole + (value > whole && ThreadLocalRandom.current().nextDouble() < value - whole ? 1 : 0);
    }

    static void start(JavaPlugin owner) {
        file = owner.getDataFolder().toPath().resolve("crops.yml");
        logger = owner.getLogger();
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) owner.saveResource("crops.yml", false);
    }
    static void register(JavaPlugin owner, String namespace) {
        String resource = "META-INF/kaleidoscope/" + owner.getName() + ".planting.tsv";
        try (var input = owner.getResource(resource)) {
            if (input == null) return;
            var additions = new HashMap<String, Plant>();
            for (String row : new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                if (row.isBlank() || row.startsWith("#")) continue;
                String[] v = row.split("\\t");
                if (v.length < 5 || v.length > 6) throw new IllegalArgumentException(row);
                String id = GameplaySettings.id(namespace + ":" + v[0]);
                var products = new HashSet<String>();
                if (!v[2].equals("-")) for (String item : v[2].split(",")) products.add(qualified(namespace, item));
                String seed = v[3].equals("-") ? "" : qualified(namespace, v[3]);
                var plant = new Plant(v[1], Set.copyOf(products), seed, Integer.parseInt(v[4]),
                        v.length == 6 ? GameplaySettings.id(namespace + ":" + v[5]) : "");
                if (additions.putIfAbsent(id, plant) != null || products.contains(seed)) throw new IllegalArgumentException(id);
            }
            PLANTS.putAll(additions);
            // The file was read once at startup. A newly loaded provider may impose a tighter age bound.
            try { current = parse(accepted); }
            catch (IllegalArgumentException invalid) {
                logger.warning("crops.yml 与作物定义不兼容，暂用原始参数：" + invalid.getMessage());
                accepted = Map.of();
                bytes = null;
                current = parse(accepted);
            }
        } catch (IOException ex) { throw new IllegalStateException(resource, ex); }
    }
    private static String qualified(String namespace, String id) {
        return GameplaySettings.id(id.contains(":") ? id : namespace + ":" + id);
    }
    static void unregister(String namespace) {
        PLANTS.keySet().removeIf(id -> id.startsWith(namespace + ":"));
        current = parse(accepted);
    }
    static void stop() {
        PLANTS.clear(); accepted = Map.of(); bytes = null; file = null; logger = null; current = parse(accepted);
    }
    static void reload() {
        if (file == null) return;
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("not a regular file");
            byte[] next = Files.readAllBytes(file);
            var mapping = ModuleGameplayFiles.readMapping(next);
            var snapshot = parse(mapping);
            accepted = mapping;
            bytes = next;
            current = snapshot;
        } catch (IOException | IllegalArgumentException | YAMLException ex) {
            bytes = null;
            logger.warning("crops.yml 无效，保留上次有效配置，不改写文件：" + ex.getMessage());
        }
    }
    static void complete() {
        if (bytes == null || PLANTS.isEmpty()) return;
        try {
            String text = new String(bytes, StandardCharsets.UTF_8);
            String nl = text.contains("\r\n") ? "\r\n" : "\n";
            var rows = section(accepted, "crops");
            StringBuilder insert = new StringBuilder();
            PLANTS.forEach((id, plant) -> {
                if (rows.containsKey(id)) return;
                insert.append("  # ").append(plant.label);
                if (plant.stages > 0) insert.append(" ｜ 重置阶段 0~").append(plant.stages - 1);
                if (!plant.seed.isEmpty()) insert.append(" ｜ 种子：").append(plant.seed);
                insert.append(nl).append("  ").append(id).append(": {}").append(nl);
            });
            if (insert.isEmpty()) return;
            var match = CROPS.matcher(text);
            if (match.find()) {
                String comment = match.group(1) == null ? "" : " " + match.group(1);
                text = text.substring(0, match.start()) + "crops:" + comment + nl + insert + text.substring(match.end());
            } else if (!accepted.containsKey("crops")) text += nl + "crops:" + nl + insert;
            else throw new IOException("请将 crops 写成独立的块映射");
            byte[] next = text.getBytes(StandardCharsets.UTF_8);
            var updated = ModuleGameplayFiles.readMapping(next);
            if (!parse(updated).equals(current) || !section(updated, "crops").keySet().containsAll(PLANTS.keySet())
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Arrays.equals(bytes, Files.readAllBytes(file)))
                throw new IOException("配置已变化");
            AtomicFiles.writeAtomic(file, next);
            bytes = next; accepted = updated;
        } catch (IOException | IllegalArgumentException | YAMLException ex) {
            logger.warning("crops.yml 未补写，保留原文件：" + ex.getMessage());
        }
    }

    private static Snapshot parse(Map<?, ?> root) {
        keys(root, Set.of("defaults", "crops", "sickle"));
        var defaults = section(root, "defaults");
        var rows = section(root, "crops");
        var tool = section(root, "sickle");
        keys(tool, TOOLS);
        var tools = new Tools(number(tool, "bonus-drop-multiplier", 1), flag(tool, "fortune-enabled", false),
                integer(tool, "max-chain-blocks", 256, 0, 256), integer(tool, "radius", -1, 0, 8),
                integer(tool, "height", -1, 1, 8), integer(tool, "cooldown-ticks", -1, 0, 1200),
                integer(tool, "durability-per-use", -1, 0, 100));
        parseRule(defaults, Map.of(), UNKNOWN);
        var rules = new HashMap<Key, Rule>();
        for (var key : rows.keySet()) {
            String id = GameplaySettings.id(key);
            if (!PLANTS.containsKey(id)) parseRule(defaults, section(rows, id), UNKNOWN);
        }
        for (var entry : PLANTS.entrySet()) {
            String id = entry.getKey(); Plant plant = entry.getValue();
            try {
                Rule rule = parseRule(defaults, section(rows, id), plant);
                rules.put(Key.of(id), rule);
                if (!plant.alias.isEmpty()) rules.put(Key.of(plant.alias), rule);
            } catch (IllegalArgumentException e) { throw new IllegalArgumentException(id + ": " + e.getMessage(), e); }
        }
        return new Snapshot(Map.copyOf(rules), tools);
    }
    static Rule parseRule(Map<?, ?> defaults, Map<?, ?> row, Plant plant) {
        keys(defaults, FIELDS); keys(row, FIELDS);
        var values = merge(defaults, row);
        double fruit = number(values, "yield-multiplier", 1), seed = number(values, "seed-multiplier", 1);
        boolean fortune = flag(values, "fortune-enabled", true);
        int lo = integer(values, "bone-meal-min", -1, 1, 7), hi = integer(values, "bone-meal-max", -1, 1, 7);
        checkRange(lo, hi, "bone-meal");
        var special = new Special(integer(values, "bonus-rolls", -1, 0, 32), probability(values, "bonus-probability"),
                probability(values, "fruit-chance"), number(values, "booster-multiplier", 1), probability(values, "bone-meal-success"));
        return new Rule(plant.produce, plant.seed, flag(values, "planting-enabled", true), number(values, "growth-multiplier", 1),
                integer(values, "min-light", -1, 0, 15), special, flag(values, "bone-meal-enabled", true), lo, hi,
                flag(values, "right-click-harvest", true), Boolean.TRUE.equals(row.get("right-click-harvest")),
                flag(values, "sickle-harvest", true), flag(values, "break-drops", true),
                route(defaults, row, "right-click", plant, fruit, seed, fortune),
                route(defaults, row, "break", plant, fruit, seed, fortune),
                route(defaults, row, "sickle", plant, fruit, seed, fortune));
    }
    private static Route route(Map<?, ?> defaults, Map<?, ?> row, String key, Plant plant, double fruit, double seed, boolean fortune) {
        var map = merge(section(defaults, key), section(row, key));
        boolean hand = key.equals("right-click");
        var allowed = new HashSet<>(Set.of("yield-multiplier", "seed-multiplier", "fortune-enabled", "drop-seeds"));
        if (!key.equals("break")) allowed.add("reset-age");
        if (hand) { allowed.add("min-drops"); allowed.add("max-drops"); }
        keys(map, allowed);
        int lo = integer(map, "min-drops", -1, 0, 64), hi = integer(map, "max-drops", -1, 0, 64);
        checkRange(lo, hi, "min-drops/max-drops");
        int reset = integer(map, "reset-age", -1, 0, 6);
        if (plant != UNKNOWN && reset >= plant.stages && section(row, key).containsKey("reset-age")) {
            throw new IllegalArgumentException(key + ".reset-age 超出该作物可用阶段");
        }
        return new Route(fruit * number(map, "yield-multiplier", 1), seed * number(map, "seed-multiplier", 1),
                fortune && flag(map, "fortune-enabled", !hand), reset, lo, hi,
                map.containsKey("drop-seeds") ? flag(map, "drop-seeds", false) : null);
    }
    private static void checkRange(int min, int max, String key) {
        if ((min < 0) != (max < 0) || min > max) throw new IllegalArgumentException(key + " 范围无效");
    }
    private static Map<?, ?> merge(Map<?, ?> parent, Map<?, ?> child) {
        var result = new HashMap<Object, Object>(parent); result.putAll(child); return result;
    }
    private static Map<?, ?> section(Map<?, ?> source, String key) {
        Object value = source.get(key);
        if (value == null && (!source.containsKey(key) || key.equals("crops"))) return Map.of();
        if (value instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException(key + " 应为映射");
    }
    private static void keys(Map<?, ?> source, Set<String> known) {
        for (Object key : source.keySet()) {
            if (!(key instanceof String name) || !known.contains(name) || source.get(key) == null && !name.equals("crops")) {
                throw new IllegalArgumentException("未知或空参数：" + key);
            }
        }
    }
    private static boolean flag(Map<?, ?> map, String key, boolean fallback) {
        if (!map.containsKey(key)) return fallback;
        if (map.get(key) instanceof Boolean value) return value;
        throw new IllegalArgumentException(key + " 必须是 true/false");
    }
    private static int integer(Map<?, ?> map, String key, int fallback, int min, int max) {
        if (!map.containsKey(key)) return fallback;
        try { return GameplaySettings.integer(map.get(key), min, max); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException(key + ": " + e.getMessage()); }
    }
    private static double probability(Map<?, ?> map, String key) {
        double value = number(map, key, -1);
        if (value > 1) throw new IllegalArgumentException(key + " 必须在 0~1 之间");
        return value;
    }
    private static double number(Map<?, ?> map, String key, double fallback) {
        if (!map.containsKey(key)) return fallback;
        try { return GameplaySettings.decimal(map.get(key), 0, 16); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException(key + ": " + e.getMessage()); }
    }
}
