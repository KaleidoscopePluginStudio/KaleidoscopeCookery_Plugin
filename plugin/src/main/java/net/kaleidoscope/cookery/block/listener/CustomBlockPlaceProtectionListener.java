package net.kaleidoscope.cookery.block.listener;

import ict.minesunshineone.cookery.oaktable.OakTableStructure;
import ict.minesunshineone.cookery.bambootray.BambooTrayDispenser;
import io.papermc.paper.event.block.BlockPreDispenseEvent;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.PlacementGuard;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockBreakEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

// 被领地插件取消时客户端持续右键会反复预测再回滚 所以提前到写入前校验
public final class CustomBlockPlaceProtectionListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTableBreak(CustomBlockBreakEvent event) {
        if (OakTableStructure.table(event.blockState())
                && !OakTableStructure.canBreak(event.getPlayer(), event.location(), event.blockState())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTableBreakMonitor(CustomBlockBreakEvent event) {
        if (OakTableStructure.table(event.blockState())) {
            OakTableStructure.delegate().recordPlayerBreak(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrayDispense(BlockPreDispenseEvent event) {
        BambooTrayDispenser.onDispense(KaleidoscopeCookeryPlugin.instance(),event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttemptPlace(CustomBlockAttemptPlaceEvent event) {
        // 只管本插件的方块 别影响其它 CE 内容
        if (!ItemKeys.NAMESPACE.equals(event.customBlock().id().namespace())) {
            return;
        }
        if (!InteractGuard.canPlace(event.player(), event.location())) {
            event.setCancelled(true);
            return;
        }
        // 桥接不到的领地插件仍会在随后的 BlockPlaceEvent 取消 那条路径会回滚并触发 onRemove
        // 打上标记让那次移除不掉落
        PlacementGuard.beginPlace(event.location());
    }
}
