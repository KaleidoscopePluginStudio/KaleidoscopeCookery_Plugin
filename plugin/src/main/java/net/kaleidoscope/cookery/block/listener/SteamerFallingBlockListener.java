package net.kaleidoscope.cookery.block.listener;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.scheduler.SafeScheduler;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import net.kaleidoscope.cookery.block.behavior.SteamerBehavior;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.bukkit.world.BukkitWorld;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.world.EntitiesLoadEvent;


public class SteamerFallingBlockListener implements Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof FallingBlock fb && SteamerBehavior.hasPendingPdc(fb)) {
                Object handle = getNmsHandle(fb);
                if (handle != null) {
                    SteamerBehavior.restorePendingIfPresent(fb, handle);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent event) {
        if (!(event.getEntity() instanceof FallingBlock block)) return;
        Object handle = getNmsHandle(block);
        if (handle == null) return;
        var data = SteamerBehavior.pendingData.get(handle);
        if (data == null && SteamerBehavior.hasPendingPdc(block)) {
            data = SteamerBehavior.restorePendingIfPresent(block, handle);
        }
        if (data != null && data.flight != null) data.flight.track(block, event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUntrack(PlayerUntrackEntityEvent event) {
        if (!(event.getEntity() instanceof FallingBlock block) || SteamerBehavior.pendingData.isEmpty()) return;
        var data = SteamerBehavior.pendingData.get(getNmsHandle(block));
        if (data != null && data.flight != null) data.flight.untrack(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        if (!(event.getEntity() instanceof FallingBlock fb)) return;
        Object handle = getNmsHandle(fb);
        if ((handle != null && SteamerBehavior.pendingData.containsKey(handle)) || SteamerBehavior.hasPendingPdc(fb)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void preventVanillaCarrierDrop(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof FallingBlock fb)) return;
        Object handle = getNmsHandle(fb);
        if (handle != null && (SteamerBehavior.pendingData.containsKey(handle)
                || SteamerBehavior.restorePendingIfPresent(fb, handle) != null)) {
            fb.setDropItem(false);
        }
        // Native support/collision and all protection listeners retain ownership of landing.
        // A terminal removal without onLand/onBrokenAfterFall is compensated once below.
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityRemove(EntityRemoveEvent event) {
        if (!(event.getEntity() instanceof FallingBlock fb)) return;
        Object nmsEntity = getNmsHandle(fb);
        if (nmsEntity == null) return;
        // 区块卸载、跨维变换等非销毁移除绝不能触发补偿掉落，同时保留 PDC 以便区块重载后恢复蒸笼与食物
        if (isNonDestructiveCause(event.getCause())) {
            SteamerBehavior.detachMemoryPending(nmsEntity);
            return;
        }
        // pendingData 仍在 表示既没成功落地 也没被落地事件处理
        // 此时 CE 的 onLand 与 onBrokenAfterFall 都不会触发 且 dropItem 已关闭 必须手动掉落以免凭空消失
        var data = SteamerBehavior.pendingData.get(nmsEntity);
        if (data == null && SteamerBehavior.hasPendingPdc(fb)) {
            data = SteamerBehavior.restorePendingIfPresent(fb, nmsEntity);
        }
        if (data == null) return;
        if (data.flight != null) data.flight.close();
        Location loc = fb.getLocation();
        World bukkitWorld = loc.getWorld();
        BukkitWorld world = bukkitWorld == null ? null : BukkitWorldManager.instance().getWorld(bukkitWorld.getUID());
        CEWorld ceWorld = world == null ? null : world.storageWorld();
        if (ceWorld == null) {
            SteamerBehavior.takePending(nmsEntity);
            return;
        }
        Object level = ceWorld.world().minecraftWorld();
        Object blockPos = LocationUtils.toBlockPos(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        // 延迟一 tick 再掉落 成功落地时 onLand 会在本 tick 内清掉 pendingData
        // 下一 tick 若仍在 pendingData 才说明确实丢失 避免与正常落地重复掉落
        SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), bukkitWorld,
                loc.getBlockX() >> 4, loc.getBlockZ() >> 4, () -> {
                    if (SteamerBehavior.pendingData.containsKey(nmsEntity)) {
                        SteamerBehavior.dropPendingSteamer(level, blockPos, nmsEntity);
                    }
                }, 1L);
    }

    private static boolean isNonDestructiveCause(EntityRemoveEvent.Cause cause) {
        if (cause == null) {
            return true;
        }
        return switch (cause) {
            case UNLOAD, PLAYER_QUIT, TRANSFORMATION, OUT_OF_WORLD -> true;
            default -> {
                String name = cause.name();
                yield name.startsWith("UNLOAD") || name.equals("CHANGED_DIMENSION");
            }
        };
    }

    private static Object getNmsHandle(Entity entity) {
        return CraftEntityProxy.INSTANCE.getEntity(entity);
    }
}
