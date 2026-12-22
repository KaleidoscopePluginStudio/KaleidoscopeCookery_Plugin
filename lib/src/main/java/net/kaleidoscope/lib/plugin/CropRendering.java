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
    private record Entry(String file, String block, String group, String pool, String fallbackPool, Map<String, String> models) {
        String key(String model) { return pool + "[id=" + id(model) + "]"; }
        String id(String model) { return "kaleidoscope/crop/" + model; }
    }
    private static final Map<String, Map<String, List<Entry>>> PLANS = new HashMap<>();
    private static volatile Set<String> constrainedPools = Set.of();
    private CropRendering() { }

    public static Set<String> constrainedPools() { return constrainedPools; }

    public static void prepare(Plugin kitchen) {
        PLANS.clear();
        constrainedPools = Set.of();
        var constrained = new HashSet<String>();
        var config = kitchen.getConfig();
        String profile = config.getString("rendering.profile", "balanced").toLowerCase(Locale.ROOT);
        if (profile.equals("compact")) return;
        if (!profile.equals("balanced") && !profile.equals("terrain")) {
            kitchen.getLogger().warning("Unknown rendering.profile; keeping compact crop appearances");
            return;
        }
        try {
            int version = DatapackVersioner.detectCurrentMcVersion();
            var ledger = new CropCarrierBudget(kitchen.getDataFolder().toPath().resolveSibling("CraftEngine"),
                    config, version, profile.equals("balanced"));
            var providers = new TreeMap<String, List<Entry>>();
            var plugins = kitchen.getServer().getPluginManager().getPlugins();
            for (Plugin provider : plugins) {
                if (provider != kitchen && !(provider instanceof AddonPlugin)) continue;
                String name = provider.getName();
                try (var in = provider.getResource("META-INF/kaleidoscope/" + name + ".crops.yml")) {
                    if (in == null) {
                        kitchen.getLogger().warning("No carrier inventory for " + name + "; keeping compact crop appearances");
                        return;
                    }
                    var data = CeYaml.load(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    var reserve = data.getConfigurationSection("reserve");
                    if (reserve != null) for (String pool : reserve.getKeys(false)) {
                        for (String key : reserve.getStringList(pool)) ledger.reserve(pool, key);
                    }
                    var entries = new ArrayList<Entry>();
                    for (var row : data.getMapList("entries")) {
                        var models = new LinkedHashMap<String, String>();
                        ((Map<?, ?>) row.get("models")).forEach((label, path) -> models.put(label.toString(), path.toString()));
                        entries.add(new Entry((String) row.get("file"), (String) row.get("block"),
                                (String) row.get("group"), (String) row.get("pool"), (String) row.get("fallback-pool"), models));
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
            var order = new ArrayList<>(providers.keySet());
            if (order.remove(kitchen.getName())) order.addFirst(kitchen.getName());
            for (String name : order) {
                var batches = new LinkedHashMap<String, List<Entry>>();
                for (Entry entry : providers.get(name)) {
                    String group = entry.group;
                    boolean enabled = !group.equals("trellis") || version >= 260100;
                    if (!config.getBoolean("rendering.crops." + group, enabled)) continue;
                    // Keep all segments of a plant, including wet and dry variants, on a consistent path.
                    String batch = group.equals("farmland") ? entry.block : group;
                    batches.computeIfAbsent(batch, ignored -> new ArrayList<>()).add(entry);
                }
                for (var batch : batches.entrySet()) {
                    var keys = new HashMap<String, Set<String>>();
                    for (Entry entry : batch.getValue()) for (String model : entry.models.values()) {
                        keys.computeIfAbsent(entry.pool, ignored -> new HashSet<>()).add(entry.key(model));
                    }
                    var shortages = ledger.claim(keys);
                    List<Entry> selected = batch.getValue();
                    // Only opt-in, independent crops can change pools. Never split a multi-block group.
                    if (!shortages.isEmpty() && selected.size() == 1) {
                        Entry crop = selected.getFirst();
                        if (crop.fallbackPool != null && !crop.fallbackPool.equals(crop.pool)) {
                            Entry fallback = new Entry(crop.file, crop.block, crop.group, crop.fallbackPool, null, crop.models);
                            var ids = new HashSet<String>();
                            for (String model : fallback.models.values()) ids.add(fallback.key(model));
                            if (ledger.claim(Map.of(fallback.pool, ids)).isEmpty()) {
                                selected = List.of(fallback);
                                shortages = Map.of();
                            }
                        }
                    }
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
                    for (Entry entry : selected) files.computeIfAbsent(entry.file, ignored -> new ArrayList<>()).add(entry);
                }
            }
            constrainedPools = Set.copyOf(constrained);
            kitchen.getLogger().info("Crop rendering: " + profile + ", providers=" + providers.size() + ", terrain blocks=" +
                    PLANS.values().stream().flatMap(m -> m.values().stream()).flatMap(List::stream).map(Entry::block).distinct().count());
        } catch (IOException | RuntimeException ex) {
            PLANS.clear();
            kitchen.getLogger().log(java.util.logging.Level.WARNING, "Cannot forecast crop slots; keeping compact appearances", ex);
        }
    }

    public static ContentInstaller.EntryFilter wrap(Plugin owner, ContentInstaller.EntryFilter base) {
        var files = PLANS.get(owner.getName());
        if (files == null) return base;
        return (name, bytes) -> {
            byte[] original = base.apply(name, bytes);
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

    private static byte[] project(byte[] bytes, List<Entry> entries) throws IOException {
        var options = new DumperOptions();
        options.setSplitLines(false);
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setProcessComments(true);
        var loader = new org.yaml.snakeyaml.LoaderOptions();
        loader.setProcessComments(true);
        var yaml = new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(loader),
                new org.yaml.snakeyaml.representer.Representer(options), options, loader);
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

    private static Node child(MappingNode parent, String key) {
        for (var pair : parent.getValue())
            if (pair.getKeyNode() instanceof ScalarNode scalar && scalar.getValue().equals(key)) return pair.getValueNode();
        return null;
    }

    private static MappingNode mapping(MappingNode parent, String key) throws IOException {
        if (child(parent, key) instanceof MappingNode map) return map;
        throw new IOException("Missing crop section: " + key);
    }

    private static void put(MappingNode parent, String key, Node value) throws IOException {
        if (child(parent, key) != null) throw new IOException("Duplicate crop field: " + key);
        parent.getValue().add(new NodeTuple(new ScalarNode(Tag.STR, key, null, null, DumperOptions.ScalarStyle.PLAIN), value));
    }
}
