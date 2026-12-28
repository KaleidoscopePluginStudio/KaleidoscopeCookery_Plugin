package net.kaleidoscope.lib.plugin;

import static net.kaleidoscope.lib.plugin.CropRendering.child;
import static net.kaleidoscope.lib.plugin.CropRendering.put;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;

/** Startup compatibility projection for bundled packs only. No cache, world or administrator YAML edits. */
final class SharedCarrier {
    // The core pack already maps this age to the visually identical age 4 for vanilla plants.
    private static final String DRY = "minecraft:potatoes[age=6]";
    private static final Map<String, String> HIDDEN = Map.of(
            "kaleidoscope/hidden_plant_dry", "sugar_cane", "kaleidoscopecookery/teacup_coaster", "tripwire");

    private SharedCarrier() { }

    static boolean hiddenKey(String key) {
        return HIDDEN.entrySet().stream().anyMatch(e -> key.equals(e.getValue() + "[id=" + e.getKey() + "]"));
    }

    static byte[] apply(String name, byte[] bytes, Set<String> directTerrain, boolean highTerrain) throws IOException {
        if (bytes == null || !name.endsWith(".yml") || !(name.startsWith("configuration/") || name.startsWith("compat/"))) return bytes;
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!text.contains("auto_state:") || !(text.contains("tripwire") || text.contains("hidden_plant_dry"))) return bytes;
        Yaml yaml = CropRendering.composer();
        if (!(yaml.compose(new StringReader(text)) instanceof MappingNode doc)) return bytes;
        boolean changed = false;
        // Existing transparent display blocks and templates need only a new backing state.
        for (String section : Set.of("blocks", "templates")) {
            if (!(child(doc, section) instanceof MappingNode definitions)) continue;
            for (var pair : definitions.getValue()) {
                if (!(pair.getValueNode() instanceof MappingNode block)) continue;
                changed |= hidden(yaml, block);
                Node states = child(block, "states");
                if (states == null) states = child(block, "state");
                if (!(states instanceof MappingNode state)) continue;
                String id = ((ScalarNode) pair.getKeyNode()).getValue();
                if (directTerrain.contains(id)) continue;
                if (child(state, "appearances") instanceof MappingNode apps) {
                    for (var row : apps.getValue()) {
                        if (row.getValueNode() instanceof MappingNode app) changed |= project(yaml, doc, id, app, highTerrain);
                    }
                } else changed |= project(yaml, doc, id, state, highTerrain);
            }
        }
        if (!changed) return bytes;
        var output = new StringWriter();
        yaml.serialize(doc, output);
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String scalar(Node node) {
        return node instanceof ScalarNode value ? value.getValue() : "";
    }

    private static boolean hidden(Yaml yaml, MappingNode app) throws IOException {
        if (!(child(app, "auto_state") instanceof MappingNode auto) || !scalar(child(auto, "type")).equals(HIDDEN.get(scalar(child(auto, "id"))))
                || !"true".equals(scalar(child(app, "transparent")))) return false;
        app.getValue().removeIf(row -> row.getValueNode() == auto);
        put(app, "state", yaml.represent(DRY));
        return true;
    }

    private static boolean project(Yaml yaml, MappingNode doc, String id, MappingNode app, boolean highTerrain) throws IOException {
        if (hidden(yaml, app)) return true;
        Node auto = child(app, "auto_state");
        String group = scalar(auto instanceof MappingNode map ? child(map, "type") : auto);
        if (!group.equals("tripwire") && (highTerrain || !group.equals("higher_tripwire"))) return false;
        // Only simple block models and integral horizontal rotations are equivalent on a NONE display.
        Node model = child(app, "model");
        String path = scalar(model);
        int yaw = 180;
        if (model instanceof MappingNode mapping) {
            path = scalar(child(mapping, "path"));
            String rotation = scalar(child(mapping, "y"));
            if (!rotation.isEmpty()) yaw = switch (rotation) {
                case "0" -> 180;
                case "90" -> 270;
                case "180" -> 0;
                case "270" -> 90;
                default -> throw new IOException("Unsupported carrier rotation: " + id);
            };
            if (mapping.getValue().size() != (rotation.isEmpty() ? 1 : 2)) throw new IOException("Unsupported carrier transform: " + id);
        }
        if (app.getValue().size() != 2 || !path.matches("[a-z0-9_.-]+:block/[a-z0-9_./-]+") || !id.contains(":"))
            throw new IOException("Unsupported shared carrier: " + id);
        if (!(child(doc, "items") instanceof MappingNode items)) throw new IOException("Missing display items section: " + id);
        // Two blocks can share the same mesh (e.g. lamp chains) but have different names.
        String item = "show:" + id.replace(':', '/') + "/shared/" + path.replace(':', '/');
        if (child(items, item) == null) {
            var definition = new LinkedHashMap<String, Object>();
            definition.put("material", "minecraft:paper");
            definition.put("model", path);
            String label = "";
            if (child(items, id) instanceof MappingNode original && child(original, "data") instanceof MappingNode data) {
                label = scalar(child(data, "item_name"));
            }
            if (label.isBlank()) label = "<!i><white><lang:block." + id.replace(':', '.') + ">";
            definition.put("data", Map.of("item_name", label));
            put(items, item, yaml.represent(definition));
        }
        app.getValue().clear();
        put(app, "state", yaml.represent(DRY));
        put(app, "transparent", yaml.represent(true));
        var renderer = new LinkedHashMap<String, Object>();
        renderer.put("item", item);
        renderer.put("yaw", yaw);
        put(app, "entity_renderer", yaml.represent(renderer));
        return true;
    }
}
