package net.kaleidoscope.cookery.plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import net.kaleidoscope.lib.util.CeYaml;

/** Optional terrain-mesh path for dense kitchens. Operates only on the embedded stock definition. */
public final class SteamerRenderProfile {
    private SteamerRenderProfile() { }

    public static byte[] terrain(String name, byte[] bytes) throws IOException {
        if (!name.equals("configuration/appliance/steamer.yml")) return bytes;
        var doc = CeYaml.load(new String(bytes, StandardCharsets.UTF_8));
        var apps = doc.getConfigurationSection("items.kaleidoscopecookery:steamer.behavior.block.states.appearances");
        if (apps == null || apps.getKeys(false).size() != 32) throw new IOException("Unexpected basket appearance schema");
        // Maintain the old half-block power assignments independent of YAML key ordering.
        var taken = new HashSet<Integer>();
        for (String key : Set.copyOf(apps.getKeys(false))) {
            String model = apps.getString(key + ".arguments.model");
            int yaw = apps.getInt(key + ".arguments.yaw");
            int dir = switch (key.substring(key.lastIndexOf('_') + 1)) {
                case "north" -> 0;
                case "south" -> 1;
                case "east" -> 2;
                case "west" -> 3;
                default -> throw new IOException("Invalid steamer facing: " + key);
            };
            if (model == null || !model.startsWith("steamer_")) throw new IOException("Missing steamer model: " + key);
            var app = apps.createSection(key);
            if (key.startsWith("half_")) {
                int power = 1 + dir + (key.contains("_lid") ? 8 : 0) + (key.contains("_base") ? 4 : 0);
                if (!taken.add(power)) throw new IOException("Duplicate basket carrier: " + key);
                app.set("state", power == 16
                        ? "minecraft:calibrated_sculk_sensor[facing=north,power=1,sculk_sensor_phase=inactive,waterlogged=false]"
                        : "minecraft:sculk_sensor[power=" + power + ",sculk_sensor_phase=inactive,waterlogged=false]");
            } else {
                app.set("auto_state", "non_tintable_leaves");
            }
            app.set("model.path", "minecraft:block/custom/cook/block/" + model);
            app.set("model.y", Math.floorMod(yaw + 180, 360));
        }
        if (taken.size() != 16) throw new IOException("Incomplete half-basket carrier map");
        doc.set("templates", null);
        doc.set("config_factory#steamer_displays", null);
        return doc.saveToString().getBytes(StandardCharsets.UTF_8);
    }
}
