package net.kaleidoscope.lib.plugin;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.kaleidoscope.lib.compat.DatapackVersioner;
import net.kaleidoscope.lib.util.CeYaml;
import org.bukkit.plugin.Plugin;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;

/** Rewrites only embedded appearances, before managed file hashing. No work on game ticks or CE reload. */
public final class CropRendering {
    private record Entry(String file, String block, String group, String pool, Map<String, String> models) {
        String key(String label, String model) {
            return group.equals("full-cube") ? block + "[appearance=" + label + "]" : pool + "[id=" + id(model) + "]";
        }
        String id(String model) { return "kaleidoscope/crop/" + model; }
    }
    private static final Map<String, Map<String, List<Entry>>> PLANS = new HashMap<>();
    private static boolean useCarrier;
    private static Set<String> directTerrain = Set.of();
    private static boolean highTerrain;
    private static volatile Set<String> constrainedPools = Set.of();
    private CropRendering() { }

    public static boolean usesCarrier() { return useCarrier; }

    public static Set<String> constrainedPools() { return constrainedPools; }

    public static void prepare(Plugin kitchen) {
        PLANS.clear();
        constrainedPools = Set.of();
        var constrained = new HashSet<String>();
        var config = kitchen.getConfig();
        String profile = config.getString("rendering.profile", "balanced").toLowerCase(Locale.ROOT);
        directTerrain = Set.of();
        highTerrain = false;
        boolean balanced = profile.equals("balanced");
        boolean performance = profile.equals("performance") || profile.equals("terrain");
        useCarrier = balanced || performance || profile.equals("shared");
        if (profile.equals("shared")) {
            kitchen.getLogger().info("Crop rendering: shared. Using the existing dry carrier and static displays instead of tripwire and sugar cane.");
            return;
        }
        if (profile.equals("compact")) return;
        if (!useCarrier) {
            kitchen.getLogger().warning("Unknown rendering.profile; keeping compact crop appearances");
            return;
        }
        try {
            int version = DatapackVersioner.detectCurrentMcVersion();
            var ce = kitchen.getDataFolder().toPath().resolveSibling("CraftEngine");
            // Tripwire rewrites its four connection bits during local break prediction. These
            // bits encode other crops, before a server correction can reach a vanilla client.
            boolean wireCrops = config.getBoolean("rendering.crops.tripwire", false);
            var ledger = new CropCarrierBudget(ce, config, version, balanced);
            boolean samples = CropCarrierBudget.samplesEnabled(ce);
            var direct = new TreeMap<String, List<List<String>>>();
            var wires = new HashSet<String>();
            var providers = new TreeMap<String, List<Entry>>();
            var plugins = kitchen.getServer().getPluginManager().getPlugins();
            for (Plugin provider : plugins) {
                if (provider != kitchen && !(provider instanceof AddonPlugin)) continue;
                String name = provider.getName();
                try (var in = provider.getResource("META-INF/kaleidoscope/" + name + ".crops.yml")) {
                    if (in == null) {
                        kitchen.getLogger().warning("No carrier inventory for " + name + "; using shared appearances");
                        return;
                    }
                    var data = CeYaml.load(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    var reserve = data.getConfigurationSection("reserve");
                    if (reserve != null) for (String pool : reserve.getKeys(false)) {
                        for (String key : reserve.getStringList(pool)) {
                            if (key.startsWith("default:") || key.contains("[id=default:")) {
                                if (samples) ledger.reserve(pool, key);
                            } else if (!SharedCarrier.hiddenKey(key)) {
                                if (pool.equals("tripwire")) wires.add(key);
                                else ledger.reserve(pool, key);
                            }
                        }
                    }
                    var groups = new ArrayList<List<String>>();
                    for (Object row : data.getList("direct-crops", List.of())) {
                        groups.add(((List<?>) row).stream().map(String.class::cast).toList());
                    }
                    direct.put(name, groups);
                    var entries = new ArrayList<Entry>();
                    for (var row : data.getMapList("entries")) {
                        var models = new LinkedHashMap<String, String>();
                        ((Map<?, ?>) row.get("models")).forEach((label, path) -> models.put(label.toString(), path.toString()));
                        entries.add(new Entry((String) row.get("file"), (String) row.get("block"),
                                (String) row.get("group"), (String) row.get("pool"), models));
                    }
                    providers.put(name, entries);
                }
            }
            if (config.getBoolean("rendering.steamer-terrain")) {
                for (String suffix : List.of("", "base_", "lid_", "lid_base_")) {
                    for (String dir : List.of("north", "south", "east", "west")) {
                        ledger.reserve("non_tintable_leaves", "kaleidoscopecookery:steamer[appearance=full_" + suffix + dir + "]");
                    }
                }
            }
            // Native terrain crops have no display configuration of their own. Their fallback is
            // synthesized by SharedCarrier; never allocate only some stages of a single plant.
            var keep = new HashSet<String>();
            for (var groups : direct.values()) for (var blocks : groups) {
                var keys = new HashSet<String>();
                for (String block : blocks) {
                    for (String key : wires) {
                        if (key.equals(block) || key.startsWith(block + "[appearance=")
                                || key.startsWith("tripwire[id=" + block + "/")) keys.add(key);
                    }
                }
                wires.removeAll(keys);
                if (!wireCrops) continue; // SharedCarrier emits a static display instead.
                if (!keys.isEmpty() && ledger.claim(Map.of("tripwire", keys)).isEmpty()) keep.addAll(blocks);
                else {
                    constrained.add("tripwire");
                    kitchen.getLogger().warning("Crop carrier budget: keeping displays for " + blocks);
                }
            }
            var order = new ArrayList<>(providers.keySet());
            if (order.remove(kitchen.getName())) order.addFirst(kitchen.getName());
            var fields = new LinkedHashMap<String, List<Entry>>();
            for (String name : order) {
                var batches = new LinkedHashMap<String, List<Entry>>();
                for (Entry entry : providers.get(name)) {
                    String group = entry.group;
                    if (group.equals("full-cube")) {
                        if (!performance) continue;
                    } else {
                        boolean enabled = !group.equals("trellis") || version >= 260100;
                        if (!config.getBoolean("rendering.crops." + group, enabled)) continue;
                    }
                    if (!wireCrops && entry.pool.equals("tripwire")) {
                        if (group.equals("farmland")) fields.computeIfAbsent(name, ignored -> new ArrayList<>()).add(entry);
                        continue; // Keep dry rice displays; the submerged base has its own wet pool.
                    }
                    String batch = group.equals("farmland") || group.equals("full-cube") ? entry.block : group;
                    batches.computeIfAbsent(batch, ignored -> new ArrayList<>()).add(entry);
                }
                for (var batch : batches.entrySet()) {
                    var keys = new HashMap<String, Set<String>>();
                    for (Entry entry : batch.getValue()) for (var model : entry.models.entrySet()) {
                        keys.computeIfAbsent(entry.pool, ignored -> new HashSet<>()).add(entry.key(model.getKey(), model.getValue()));
                    }
                    var shortages = ledger.claim(keys);
                    if (!shortages.isEmpty()) {
                        constrained.addAll(shortages.keySet());
                        var details = new ArrayList<String>();
                        shortages.forEach((pool, shortage) -> details.add(pool + " needs " + shortage.needed()
                                + " new, " + shortage.available() + " available after reservations"));
                        kitchen.getLogger().warning("Crop carrier budget: keeping displays for " + name + "/" + batch.getKey()
                                + " (" + String.join("; ", details) + ")");
                        continue;
                    }
                    var files = PLANS.computeIfAbsent(name, ignored -> new HashMap<>());
                    for (Entry entry : batch.getValue()) files.computeIfAbsent(entry.file, ignored -> new ArrayList<>()).add(entry);
                }
            }
            // Use only leftover cane after tea and vines. Never split a plant between models
            // and displays, or borrow climbable vines (including unlit cave vines) for farmland.
            fields.forEach((name, candidates) -> {
                for (Entry field : candidates) {
                    var stable = new Entry(field.file, field.block, field.group, "sugar_cane", field.models);
                    var keys = new HashSet<String>();
                    stable.models.forEach((label, model) -> keys.add(stable.key(label, model)));
                    if (ledger.claim(Map.of(stable.pool, keys)).isEmpty()) {
                        PLANS.computeIfAbsent(name, ignored -> new HashMap<>())
                                .computeIfAbsent(stable.file, ignored -> new ArrayList<>()).add(stable);
                    }
                }
            });
            // Remaining direct wires are high decorations with shared upper parts. Claim once,
            // last, against BOTH capacities. Ordinary plants must never borrow climbable vines.
            highTerrain = performance && !wires.isEmpty() && ledger.claim(Map.of(
                    "tripwire", wires, "higher_tripwire", wires)).isEmpty();
            directTerrain = Set.copyOf(keep);
            constrainedPools = Set.copyOf(constrained);
            kitchen.getLogger().info("Crop rendering: " + profile + ", providers=" + providers.size() + ", samples=" + samples
                    + ", direct crops=" + keep.size() + ", high decorations=" + highTerrain + ", terrain blocks=" +
                    PLANS.values().stream().flatMap(m -> m.values().stream()).flatMap(List::stream).map(Entry::block).distinct().count());
        } catch (IOException | RuntimeException ex) {
            PLANS.clear();
            kitchen.getLogger().log(java.util.logging.Level.WARNING, "Cannot forecast crop slots; using shared appearances", ex);
        }
    }

    public static ContentInstaller.EntryFilter wrap(Plugin owner, ContentInstaller.EntryFilter base) {
        if (!useCarrier) return base;
        var files = PLANS.getOrDefault(owner.getName(), Map.of());
        return (name, bytes) -> {
            byte[] original = base.apply(name, bytes);
            // Project only original carrier requests, never the terrain models added below.
            original = SharedCarrier.apply(name, original, directTerrain, highTerrain);
            List<Entry> entries = files.get(name);
            if (original == null || entries == null) return original;
            // CE accepts empty selector keys, dotted version guards and string keys like "on".
            // Bukkit configuration sections cannot round-trip all of those. Keep YAML node types intact.
            try {
                return project(original, entries);
            } catch (IOException | RuntimeException ex) {
                owner.getLogger().log(java.util.logging.Level.WARNING, "Keeping stock appearances for " + name, ex);
                return original;
            }
        };
    }

    static Yaml composer() {
        var options = new DumperOptions();
        options.setSplitLines(false);
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setProcessComments(true);
        var loader = new org.yaml.snakeyaml.LoaderOptions();
        loader.setProcessComments(true);
        return new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(loader),
                new org.yaml.snakeyaml.representer.Representer(options), options, loader);
    }

    private static byte[] project(byte[] bytes, List<Entry> entries) throws IOException {
        var yaml = composer();
        var doc = (MappingNode) yaml.compose(new StringReader(new String(bytes, StandardCharsets.UTF_8)));
        for (var entry : entries) {
            var block = mapping(mapping(doc, "blocks"), entry.block);
            MappingNode states;
            if (child(block, "template") instanceof ScalarNode id) {
                // Override the entire state map: deep merge would leave the previous renderer attached.
                var source = mapping(mapping(mapping(doc, "templates"), id.getValue()), "states");
                var copy = new StringWriter();
                yaml.serialize(source, copy);
                states = (MappingNode) yaml.compose(new StringReader(copy.toString()));
                if (child(block, "overrides") == null) put(block, "overrides", emptySection());
                put(mapping(block, "overrides"), "states", states);
            } else states = mapping(block, "states");
            var apps = mapping(states, "appearances");
            for (var model : entry.models.entrySet()) {
                var target = mapping(apps, model.getKey());
                if (child(target, "entity_renderer") == null && child(target, "template") == null)
                    throw new IOException("Unexpected crop appearance: " + entry.block + "/" + model.getKey());
                if (entry.group.equals("full-cube")) {
                    // Identity display transforms face south; a vanilla orientable block faces north.
                    var renderer = mapping(target, "entity_renderer");
                    if (!(child(target, "state") instanceof ScalarNode state) || !state.getValue().equals("minecraft:barrier")
                            || target.getValue().size() != 2 || renderer.getValue().size() != 2
                            || child(renderer, "item") == null || !(child(renderer, "yaw") instanceof ScalarNode yaw))
                        throw new IOException("Unsupported cube renderer: " + entry.block);
                    int rotation = switch (yaw.getValue()) {
                        case "180" -> 0;
                        case "270" -> 90;
                        case "0" -> 180;
                        case "90" -> 270;
                        default -> throw new IOException("Unsupported cube rotation: " + entry.block);
                    };
                    var rotated = new LinkedHashMap<String, Object>();
                    rotated.put("path", model.getValue());
                    rotated.put("y", rotation);
                    target.getValue().clear();
                    put(target, "auto_state", yaml.represent(entry.pool));
                    put(target, "model", yaml.represent(rotated));
                    continue;
                }
                var auto = new LinkedHashMap<String, String>();
                auto.put("type", entry.pool);
                auto.put("id", entry.id(model.getValue()));
                target.getValue().clear();
                put(target, "auto_state", yaml.represent(auto));
                put(target, "model", yaml.represent(model.getValue()));
            }
            if (entry.group.equals("trellis")) {
                for (var tuple : mapping(states, "variants").getValue()) {
                    var variant = (MappingNode) tuple.getValueNode();
                    var label = (ScalarNode) child(variant, "appearance");
                    if (!entry.models.containsKey(label.getValue())) continue;
                    if (child(variant, "settings") == null) put(variant, "settings", emptySection());
                    var settings = mapping(variant, "settings");
                    put(settings, "light_dampening", yaml.represent(0));
                    put(settings, "propagate_skylight", yaml.represent(true));
                    put(settings, "can_occlude", yaml.represent(false));
                }
            }
        }
        var result = new StringWriter();
        yaml.serialize(doc, result);
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static MappingNode emptySection() {
        return new MappingNode(Tag.MAP, new ArrayList<>(), DumperOptions.FlowStyle.BLOCK);
    }

    static Node child(MappingNode parent, String key) {
        for (var pair : parent.getValue())
            if (pair.getKeyNode() instanceof ScalarNode scalar && scalar.getValue().equals(key)) return pair.getValueNode();
        return null;
    }

    private static MappingNode mapping(MappingNode parent, String key) throws IOException {
        if (child(parent, key) instanceof MappingNode map) return map;
        throw new IOException("Missing crop section: " + key);
    }

    static void put(MappingNode parent, String key, Node value) throws IOException {
        if (child(parent, key) != null) throw new IOException("Duplicate crop field: " + key);
        parent.getValue().add(new NodeTuple(new ScalarNode(Tag.STR, key, null, null, DumperOptions.ScalarStyle.PLAIN), value));
    }
}
