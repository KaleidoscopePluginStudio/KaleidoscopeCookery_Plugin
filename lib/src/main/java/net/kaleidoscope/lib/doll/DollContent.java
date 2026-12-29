package net.kaleidoscope.lib.doll;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.kaleidoscope.lib.block.GuardedBlockItemBehavior;
import net.kaleidoscope.lib.block.StateBlockShape;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviors;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Registers static doll block behavior, entity dolls, and doll collision shapes from a plugin's dolls.yml.
 */
public final class DollContent implements AutoCloseable {
    private final List<StateBlockShape> shapes = new ArrayList<>();
    private final DollEntities entities;

    public DollContent(JavaPlugin plugin, String namespace) {
        List<String> ids, cubes;
        try (InputStreamReader reader = new InputStreamReader(
                Objects.requireNonNull(plugin.getResource("dolls.yml"), "dolls.yml"), StandardCharsets.UTF_8)) {
            var config = YamlConfiguration.loadConfiguration(reader);
            ids = config.getStringList("blocks");
            cubes = config.getStringList("cube-models");
        } catch (IOException error) {
            throw new IllegalStateException("Cannot load source doll IDs", error);
        }
        Key type = Key.of(namespace + ":doll");
        BlockBehaviors.register(type, (block, section) -> new DollBehavior(block, plugin));
        ItemBehaviors.register(type, (pack, path, item, section) -> new GuardedBlockItemBehavior(item, Key.of(section.getString("block"))) {
            @Override
            protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item stack) {
                return state;
            }
        });
        this.entities = new DollEntities(plugin, namespace, ids);
        ItemBehaviors.register(Key.of(namespace + ":entity_doll"), (pack, path, item, section) -> new DollEntityItemBehavior(this.entities));
        for (String id : ids) {
            StateBlockShape shape = new StateBlockShape(id, cubes.contains(id)
                    ? state -> new double[][] {{1, 0, 1, 15, 14, 15}} : DollContent::seated, true);
            this.shapes.add(shape);
            plugin.getServer().getPluginManager().registerEvents(shape, plugin);
            shape.bind();
        }
    }

    private static double[][] seated(ImmutableBlockState state) {
        var facing = state.get(state.<net.momirealms.craftengine.core.util.Direction>getProperty("facing"));
        // Feet, torso and head in north-facing model coordinates.
        double[][] boxes = {{4, 0, 2.5, 11.5, 3, 7.5}, {2.5, 0, 7.5, 13, 6, 12}, {3.25, 6, 5.75, 11.75, 14.25, 14.25}};
        int turns = switch (facing) { case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0; };
        for (int n = 0; n < turns; n++) {
            for (int i = 0; i < boxes.length; i++) {
                var b = boxes[i];
                boxes[i] = new double[] {16 - b[5], b[1], b[0], 16 - b[2], b[4], b[3]};
            }
        }
        return boxes;
    }

    public void restoreShapes() {
        for (StateBlockShape shape : this.shapes) {
            shape.close();
        }
    }

    @Override
    public void close() {
        try {
            this.entities.close();
        } finally {
            for (StateBlockShape shape : this.shapes) {
                HandlerList.unregisterAll(shape);
                shape.close();
            }
            this.shapes.clear();
        }
    }
}
