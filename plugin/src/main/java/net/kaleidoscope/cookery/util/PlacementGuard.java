package net.kaleidoscope.cookery.util;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockPlaceEvent;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.world.CEWorld;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// CE 在 BlockPlaceEvent 前写入方块；事件取消后的状态回滚会触发 onRemove
// 放置期间使用短期标记，避免回滚重复生成掉落物；放置落定后立即解除，防止同 tick 放入并破坏时丢物品
public final class PlacementGuard {
    private PlacementGuard() {}

    private static final Map<PosKey, Object> PENDING = new ConcurrentHashMap<>();

    public static void register(Plugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.MONITOR)
            public void onAttemptPlaceMonitor(CustomBlockAttemptPlaceEvent event) {
                if (event.isCancelled()) {
                    endPlace(event.location());
                }
            }

            @EventHandler(priority = EventPriority.MONITOR)
            public void onPlaceMonitor(CustomBlockPlaceEvent event) {
                if (!event.isCancelled()) {
                    endPlace(event.location());
                }
            }
        }, plugin);
    }

    public static void beginPlace(Location location) {
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        PosKey key = new PosKey(world.getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        Object token = new Object();
        PENDING.put(key, token);
        // 放置成功时由 CustomBlockPlaceEvent MONITOR 立即清掉；此处仅作为事件取消回滚的 1 tick 兜底清理
        SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(),
                world, location.getBlockX() >> 4, location.getBlockZ() >> 4,
                () -> PENDING.remove(key, token), 1L);
    }

    public static void endPlace(Location location) {
        if (location == null || PENDING.isEmpty()) {
            return;
        }
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        PENDING.remove(new PosKey(world.getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ()));
    }

    // 该方块实体是不是正处在一次尚未落定的放置里
    public static boolean isPlacing(BlockEntity blockEntity) {
        // 绝大多数移除都不在放置窗口内 先用一次空表判断走掉
        if (PENDING.isEmpty() || blockEntity == null) {
            return false;
        }
        CEWorld world = blockEntity.world;
        if (world == null) {
            return false;
        }
        return PENDING.containsKey(new PosKey(world.world().uuid(),
                blockEntity.pos.x(), blockEntity.pos.y(), blockEntity.pos.z()));
    }

    public static void clear() {
        PENDING.clear();
    }

    private record PosKey(UUID world, int x, int y, int z) {
    }
}
