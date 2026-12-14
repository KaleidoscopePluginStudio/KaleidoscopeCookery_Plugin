package net.kaleidoscope.cookery.block.entity;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;
import net.kaleidoscope.cookery.block.entity.render.PacketBundles;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.block.entity.renderer.constant.ItemDisplayBlockEntityElementConfig;
import net.momirealms.craftengine.bukkit.util.PacketUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;

/** A transparent falling block has no world renderer. Attach a client-only basket, never a real passenger. */
public final class SteamerFlight {
    private final ItemDisplayBlockEntityElementConfig model;
    private final ItemDisplaySet display = new ItemDisplaySet(1);
    private final Set<Player> viewers = new HashSet<>();
    private boolean closed;

    private SteamerFlight(ItemDisplayBlockEntityElementConfig model) {
        this.model = model;
    }

    public static SteamerFlight create(ImmutableBlockState airborne) {
        var configs = airborne.constantRenderers();
        // An old external pack still renders the falling block itself.
        return configs != null && configs.length == 1 && configs[0] instanceof ItemDisplayBlockEntityElementConfig model
                ? new SteamerFlight(model) : null;
    }

    public void track(FallingBlock block, Player viewer) {
        // Paper's track event precedes the vehicle spawn packet. Recheck on its owning region.
        SafeScheduler.runEntity(KaleidoscopeCookeryPlugin.instance(), block, () -> show(block, viewer));
    }

    private synchronized void show(FallingBlock block, Player viewer) {
        if (closed || !block.isValid() || !block.getPassengers().isEmpty()
                || !block.getTrackedBy().contains(viewer) || viewers.contains(viewer)) return;
        var player = BukkitAdaptor.adapt(viewer);
        if (player == null || player.platformPlayer() != viewer) return;
        var item = InventoryUtils.createOrEmpty(model.itemId(), player);
        if (item.isEmpty()) return;
        var loc = block.getLocation();
        double height = block.getHeight();
        var packets = ItemDisplayPackets.at(new WorldPosition(null, loc.getX(), loc.getY() + height, loc.getZ()))
                .item(item).translation(0, (float) (0.5 - height), 0)
                .leftRotation(new Quaternionf().rotateY((float) Math.toRadians(-model.yRot())));
        int id = display.id(0);
        viewers.add(viewer);
        PacketBundles.send(player, List.of(packets.spawn(id, display.uuid(0)), packets.meta(id),
                PacketUtils.createClientboundSetPassengersPacket(block.getEntityId(), id)));
    }

    public synchronized void untrack(Player viewer) {
        if (!viewers.remove(viewer)) return;
        try {
            var player = BukkitAdaptor.adapt(viewer);
            if (player != null && player.platformPlayer() == viewer) display.removeAll(player);
        } catch (RuntimeException ex) {
            // Packet cleanup must never veto landing or consume the pending loot snapshot.
            KaleidoscopeCookeryPlugin.instance().getLogger().log(Level.WARNING, "Cannot hide falling steamer", ex);
        }
    }

    public synchronized void close() {
        closed = true;
        List.copyOf(viewers).forEach(this::untrack);
    }
}
