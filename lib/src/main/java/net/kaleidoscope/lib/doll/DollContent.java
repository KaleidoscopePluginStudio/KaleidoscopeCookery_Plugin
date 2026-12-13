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
        List<String> ids;
        try (InputStreamReader reader = new InputStreamReader(
                Objects.requireNonNull(plugin.getResource("dolls.yml"), "dolls.yml"), StandardCharsets.UTF_8)) {
            ids = YamlConfiguration.loadConfiguration(reader).getStringList("blocks");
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
            StateBlockShape shape = new StateBlockShape(id, state -> new double[][] {{2, 0, 2, 14, 12, 14}}, true);
            this.shapes.add(shape);
            plugin.getServer().getPluginManager().registerEvents(shape, plugin);
            shape.bind();
        }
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
