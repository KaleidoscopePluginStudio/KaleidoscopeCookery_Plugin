package net.kaleidoscope.lib.item;

import java.util.Set;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import io.papermc.paper.event.block.CompostItemEvent;

/**
 * Event-only adapters for composter first-layer raising and smoker/blast-furnace half-burn fuels.
 */
public final class NativeItemUses implements Listener {
    private final String namespace;
    private final Set<String> halfTimeSmokerBlastFuels;

    public NativeItemUses(String namespace) {
        this(namespace, Set.of());
    }

    public NativeItemUses(String namespace, Set<String> halfTimeSmokerBlastFuels) {
        this.namespace = namespace;
        this.halfTimeSmokerBlastFuels = Set.copyOf(halfTimeSmokerBlastFuels);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void compost(CompostItemEvent event) {
        Block block = event.getBlock();
        if (!Bukkit.isOwnedByCurrentRegion(block)
                || !(block.getBlockData() instanceof Levelled level)
                || level.getLevel() != 0) {
            return;
        }
        Item item = ItemStackUtils.wrap(event.getItem());
        if (!item.id().namespace().equals(this.namespace) || !item.hasComponent(Key.of("minecraft:compostable"))) {
            return;
        }
        ItemDefinition definition = item.getDefinitionOrNull();
        if (definition != null && definition.settings().compostProbability() > 0.0f) {
            event.setWillRaiseLevel(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void fuel(FurnaceBurnEvent event) {
        if (this.halfTimeSmokerBlastFuels.isEmpty()) {
            return;
        }
        Block block = event.getBlock();
        if (!Bukkit.isOwnedByCurrentRegion(block)
                || (block.getType() != Material.SMOKER && block.getType() != Material.BLAST_FURNACE)) {
            return;
        }
        if (this.halfTimeSmokerBlastFuels.contains(Items.id(event.getFuel()))) {
            event.setBurnTime(event.getBurnTime() / 2);
        }
    }
}
