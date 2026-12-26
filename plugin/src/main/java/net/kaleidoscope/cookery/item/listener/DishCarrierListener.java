package net.kaleidoscope.cookery.item.listener;

import net.kaleidoscope.cookery.recipe.DishCarriers;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.item.DataComponentTypes;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.GameMode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;

import ict.minesunshineone.cookery.effect.KitchenEffectRuntime;
import java.util.Set;

// 普通物品菜吃完退还容器 家具菜走 ReturnCarrierFunction 两条路查同一张表
public final class DishCarrierListener implements Listener {
    private static final Key BOWL = Key.of("minecraft:bowl");
    private static final Set<Key> NATIVE_RICE_REMAINDERS = Set.of(
            Key.of("kaleidoscopecookery:scramble_egg_with_tomatoes_rice_bowl"),
            Key.of("kaleidoscopecookery:braised_beef_rice_bowl"),
            Key.of("kaleidoscopecookery:stir_fried_pork_with_peppers_rice_bowl"),
            Key.of("kaleidoscopecookery:sweet_and_sour_pork_rice_bowl"),
            Key.of("kaleidoscopecookery:fish_flavored_shredded_pork_rice_bowl"));

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void prepareLegacyRiceRemainder(PlayerItemConsumeEvent event) {
        if (!VersionHelper.isOrAbove1_21_2 || event.getReplacement() != null || lunchBagActive(event)) {
            return;
        }
        var item = event.getItem();
        Item consumed = BukkitItemManager.instance().wrap(item);
        if (ItemUtils.isEmpty(consumed) || !NATIVE_RICE_REMAINDERS.contains(consumed.id())
                || consumed.hasComponent(DataComponentTypes.USE_REMAINDER)
                || !BOWL.equals(DishCarriers.of(consumed.id()))
                || !item.equals(event.getPlayer().getInventory().getItem(event.getHand()))) {
            return;
        }
        Item definition = Item.byId(consumed.id());
        if (ItemUtils.isEmpty(definition)) {
            return;
        }
        Object remainder = definition.getExactComponent(DataComponentTypes.USE_REMAINDER);
        if (remainder == null) {
            return;
        }
        // Paper finishes the event item, then writes the result back to the consuming hand.
        // Modify only that copy: cancellation must leave the stored stack, quality and count alone.
        Item normalized = consumed.copy();
        normalized.setExactComponent(DataComponentTypes.USE_REMAINDER, remainder);
        event.setItem(ItemStackUtils.getBukkitStack(normalized));
    }

    private static boolean lunchBagActive(PlayerItemConsumeEvent event) {
        if (ConsumptionService.instance().isContainerManaged(event.getPlayer())) {
            return true;
        }
        KaleidoscopeCookeryPlugin plugin = KaleidoscopeCookeryPlugin.instance();
        KitchenEffectRuntime runtime = plugin == null ? null : plugin.effectRuntime();
        return runtime != null && runtime.isLunchBagActive(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (event.getPlayer().getGameMode() == GameMode.CREATIVE
                || lunchBagActive(event) || DishCarriers.isEmpty()) {
            return;
        }
        Item consumed = BukkitItemManager.instance().wrap(event.getItem());
        if (ItemUtils.isEmpty(consumed)) {
            return;
        }
        // An explicit native or plugin-supplied remainder already owns this rice transaction.
        if ((VersionHelper.isOrAbove1_21_2 && consumed.hasComponent(DataComponentTypes.USE_REMAINDER))
                || (NATIVE_RICE_REMAINDERS.contains(consumed.id()) && event.getReplacement() != null)) {
            return;
        }
        Key carrier = DishCarriers.of(consumed.id());
        if (carrier == null) {
            return;
        }
        Item container = InventoryUtils.createOrEmpty(carrier);
        if (ItemUtils.isEmpty(container)) {
            return;
        }
        // MONITOR 阶段物品还没被扣 这时动背包会和原版的扣除撞车 延到下一 tick
        // 玩家所属 region 线程 folia 上也安全
        Player player = BukkitAdaptor.adapt(event.getPlayer());
        event.getPlayer().getScheduler().run(
                KaleidoscopeCookeryPlugin.instance(),
                task -> DropUtils.dropAtPlayer(player, container.copyWithCount(1)),
                null);
    }
}
