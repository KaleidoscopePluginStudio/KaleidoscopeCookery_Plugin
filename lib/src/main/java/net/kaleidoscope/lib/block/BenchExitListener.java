package net.kaleidoscope.lib.block;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.entity.seat.BukkitSeatManager;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Only take over exits from explicitly opted-in CE seats. */
public final class BenchExitListener implements Listener {
    private static final NamespacedKey ORIGIN = new NamespacedKey("kaleidoscope", "bench_origin");
    private record Exit(BlockPos origin, byte marker) { }
    private final Map<EntityDismountEvent, Exit> pending = new ConcurrentHashMap<>();
    private final Plugin plugin;

    public BenchExitListener(Plugin plugin) { this.plugin = plugin; }

    public static void track(org.bukkit.entity.Entity seat, int x, int y, int z) {
        seat.getPersistentDataContainer().set(ORIGIN, PersistentDataType.INTEGER_ARRAY, new int[]{x, y, z});
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void before(EntityDismountEvent event) {
        var seat = event.getDismounted();
        if (!(event.getEntity() instanceof Player) || !Bukkit.isOwnedByCurrentRegion(seat) || !seat.isValid()) return;
        var data = seat.getPersistentDataContainer();
        int[] xyz = data.get(ORIGIN, PersistentDataType.INTEGER_ARRAY);
        if (xyz == null || xyz.length != 3) return;
        Byte marker = data.get(BukkitSeatManager.SEAT_KEY, PersistentDataType.BYTE);
        if (marker == null) return;
        // CE otherwise removes the mount at NORMAL, before vanilla sends the passenger update.
        pending.put(event, new Exit(new BlockPos(xyz[0], xyz[1], xyz[2]), marker));
        data.remove(BukkitSeatManager.SEAT_KEY);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void after(EntityDismountEvent event) {
        var exit = pending.remove(event);
        if (exit == null) return;
        var seat = event.getDismounted();
        if (!seat.isValid()) return;
        seat.getPersistentDataContainer().set(BukkitSeatManager.SEAT_KEY, PersistentDataType.BYTE, exit.marker);
        if (event.isCancelled()) return;
        var player = (Player) event.getEntity();
        var anchor = seat.getLocation();
        SafeScheduler.runEntity(plugin, seat, () -> {
            if (!seat.isValid() || !seat.getPassengers().isEmpty()) return;
            seat.remove();
            if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline() || player.isDead()
                    || player.isInsideVehicle() || player.getWorld() != anchor.getWorld()) return;
            var current = player.getLocation();
            if (current.getBlockX() != exit.origin.x() || current.getBlockZ() != exit.origin.z()
                    || Math.abs(current.getY() - anchor.getY()) > 2) return;
            SeatExit.dismount(player, exit.origin, current, anchor, seat instanceof ArmorStand);
        });
    }
}
