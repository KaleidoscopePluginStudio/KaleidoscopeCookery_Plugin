package net.kaleidoscope.cookery.item.listener;

import net.kaleidoscope.cookery.block.behavior.FruitBasketBehavior;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import net.kaleidoscope.cookery.item.LunchBagContents;
import net.kaleidoscope.cookery.item.LunchBagEating;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.ItemUtils;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;


public class LunchBagListener implements Listener {

    // 禁止原版收纳袋倾倒，但不能提前阻止 CE 分派果篮的双向转移。
    // 不能只靠行为返回 SUCCESS_AND_CANCEL 准星指实体时 CE 的 onInteractAir 会被挡掉不派发
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (!isLunchBag(event.getItem())) return;
        var block = event.getClickedBlock();
        if (block != null && !event.getPlayer().isSneaking() && Bukkit.isOwnedByCurrentRegion(block)) {
            var state = CraftEngineBlocks.getCustomBlockState(block);
            if (state != null && state.behavior().getFirst(FruitBasketBehavior.class) != null) return;
        }
        event.setUseItemInHand(Event.Result.DENY);
    }

    // 进食态被原版吃完 扣内容物并换回收纳态 不走原版扣物品
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Item eating = wrap(event.getItem());
        if (!LunchBagContents.isEatingForm(eating)) {
            return;
        }
        if (net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin.instance().effectRuntime() != null) {
            // Paper applies an explicit event replacement AFTER finishUsingItem. A copy of
            // the pre-meal bag would undo every debit but leave nutrition and effects intact.
            ItemStack replacement = event.getReplacement();
            if (replacement != null && (replacement.equals(event.getItem()) || isLunchBag(replacement)
                    && replacement.equals(ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(eating))))) {
                event.setReplacement(null);
            }
            return;
        }
        event.setCancelled(true);
        LunchBagEating.finish(event.getPlayer(), event.getHand(), eating);
    }

    // 没吃完就松手
    @EventHandler(ignoreCancelled = true)
    public void onStopUsing(PlayerStopUsingItemEvent event) {
        if (isEatingForm(event.getItem())) {
            LunchBagEating.restore(event.getPlayer());
        }
    }

    // 吃到一半切物品栏 滚轮是高频事件 只看原来那一格别全背包扫
    @EventHandler(ignoreCancelled = true)
    public void onHeldChange(PlayerItemHeldEvent event) {
        ItemStack previous = event.getPlayer().getInventory().getItem(event.getPreviousSlot());
        if (isEatingForm(previous)) {
            LunchBagEating.restore(event.getPlayer());
        }
    }

    // 吃到一半切主副手 取消并换回收纳态
    @EventHandler(ignoreCancelled = true)
    public void onSwapHandItems(PlayerSwapHandItemsEvent event) {
        if (isEatingForm(event.getMainHandItem()) || isEatingForm(event.getOffHandItem())) {
            event.setCancelled(true);
            LunchBagEating.restore(event.getPlayer());
        }
    }

    // 进食态一律不许离手 取消掉落让它退回背包再换回收纳态
    // 若改成把掉落物换成收纳态 会和 restore 各自生成一个 直接刷物品
    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!isEatingForm(event.getItemDrop().getItemStack())) {
            return;
        }
        event.setCancelled(true);
        LunchBagEating.restore(event.getPlayer());
    }

    // 死亡时将掉落物或保留背包中的进食态换回收纳态
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        List<ItemStack> drops = event.getDrops();
        int extraEmptyBags = 0;
        for (int i = 0; i < drops.size(); i++) {
            Item wrapped = wrap(drops.get(i));
            if (!LunchBagContents.isEatingForm(wrapped)) {
                continue;
            }
            int extras = Math.max(0, wrapped.count() - 1);
            Item restored = LunchBagContents.toBagForm(wrapped);
            if (!ItemUtils.isEmpty(restored)) {
                drops.set(i, ItemStackUtils.getBukkitStack(restored));
                extraEmptyBags += extras;
            }
        }
        for (int i = 0; i < extraEmptyBags; i++) {
            Item emptyBag = net.kaleidoscope.cookery.util.InventoryUtils.createOrEmpty(ItemKeys.TRANSMUTATION_LUNCH_BAG);
            if (!ItemUtils.isEmpty(emptyBag)) {
                drops.add(ItemStackUtils.getBukkitStack(emptyBag));
            }
        }
        if (event.getKeepInventory()) {
            LunchBagEating.restore(event.getEntity());
        }
    }

    // 阻止将进食态放进展示框、悦灵或盔甲架
    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        var player = event.getPlayer();
        var inventory = player.getInventory();
        if (isEatingForm(inventory.getItemInMainHand()) || isEatingForm(inventory.getItemInOffHand())) {
            event.setCancelled(true);
            LunchBagEating.restore(player);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        onInteractEntity(event);
    }

    // 任何实体拾取进食态掉落物时先还原为单件收纳态，杜绝进食态流入或堆叠复制
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPickup(EntityPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack();
        if (!isEatingForm(stack)) {
            return;
        }
        Item wrapped = wrap(stack);
        int extras = Math.max(0, wrapped.count() - 1);
        Item restored = LunchBagContents.toBagForm(wrapped);
        if (ItemUtils.isEmpty(restored)) {
            return;
        }
        event.setCancelled(true);
        event.getItem().setItemStack(ItemStackUtils.getBukkitStack(restored));
        if (extras > 0) {
            var world = event.getItem().getWorld();
            var loc = event.getItem().getLocation();
            for (int i = 0; i < extras; i++) {
                Item emptyBag = net.kaleidoscope.cookery.util.InventoryUtils.createOrEmpty(ItemKeys.TRANSMUTATION_LUNCH_BAG);
                if (!ItemUtils.isEmpty(emptyBag)) {
                    world.dropItemNaturally(loc, ItemStackUtils.getBukkitStack(emptyBag));
                }
            }
        }
    }

    // 硬崩溃时进食态会跟着背包落盘 重进服换回收纳态 内容物在组件里不会丢
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        LunchBagEating.restore(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        LunchBagEating.restore(event.getPlayer());
    }

    // 底材是原版 minecraft:bundle 原版右键既能往里塞也能往外取
    // 置为 HIGH 配合 ignoreCancelled=true 让第三方菜单插件优先取消事件 并严格限定可改写的真实存储容器槽位
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        if (event.getWhoClicked() instanceof org.bukkit.entity.Player owner
                && Bukkit.isOwnedByCurrentRegion(owner)) {
            ItemStack hotbar = event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0
                    ? owner.getInventory().getItem(event.getHotbarButton())
                    : null;
            ItemStack offhand = event.getClick() == ClickType.SWAP_OFFHAND
                    ? owner.getInventory().getItemInOffHand()
                    : null;
            if (isEatingForm(current) || isEatingForm(cursor) || isEatingForm(hotbar) || isEatingForm(offhand)) {
                event.setCancelled(true);
                LunchBagEating.restore(owner);
                return;
            }
        }
        boolean bagInSlot = isLunchBag(current);
        boolean bagOnCursor = isLunchBag(cursor);
        if (!bagInSlot && !bagOnCursor) {
            return;
        }
        boolean isRight = event.getClick() == ClickType.RIGHT;
        boolean isLeft = event.getClick() == ClickType.LEFT;
        if (isRight || isLeft) {
            ItemStack other = bagInSlot ? cursor : current;
            boolean otherNonEmpty = other != null && !other.getType().isAir();
            if (isLeft && !otherNonEmpty) {
                scheduleSanitize(event.getWhoClicked());
                return;
            }
            event.setCancelled(true);
            if (!(event.getWhoClicked() instanceof org.bukkit.entity.Player owner)
                    || !Bukkit.isOwnedByCurrentRegion(owner)
                    || !isModifiableStorageSlot(event.getClickedInventory(), event.getSlotType())) {
                return;
            }
            Item bag = wrap(bagInSlot ? current : cursor);
            if (bag.count() != 1) {
                return;
            }
            Item incoming = wrap(other);
            if (!incoming.isEmpty()) {
                int moved = LunchBagContents.add(bag, incoming);
                if (moved == 0) {
                    return;
                }
                incoming.shrink(moved);
                ItemStack bagStack = ItemStackUtils.getBukkitStack(bag);
                ItemStack remainderStack = ItemUtils.isEmpty(incoming) ? null : ItemStackUtils.getBukkitStack(incoming);
                if (bagInSlot) {
                    event.setCurrentItem(bagStack);
                    event.getView().setCursor(remainderStack);
                } else {
                    event.getView().setCursor(bagStack);
                    event.setCurrentItem(remainderStack);
                }
            } else if (isRight) {
                var contents = LunchBagContents.read(bag);
                if (contents.isEmpty()) {
                    return;
                }
                Item extracted = contents.remove(0);
                LunchBagContents.write(bag, contents);
                ItemStack bagStack = ItemStackUtils.getBukkitStack(bag);
                ItemStack extractedStack = ItemStackUtils.getBukkitStack(extracted);
                if (bagInSlot) {
                    event.setCurrentItem(bagStack);
                    event.getView().setCursor(extractedStack);
                } else {
                    event.getView().setCursor(bagStack);
                    event.setCurrentItem(extractedStack);
                }
            }
            return;
        }
        scheduleSanitize(event.getWhoClicked());
    }

    private static boolean isModifiableStorageSlot(Inventory clicked, InventoryType.SlotType slotType) {
        if (clicked == null || (slotType != InventoryType.SlotType.CONTAINER && slotType != InventoryType.SlotType.QUICKBAR)) {
            return false;
        }
        if (InventoryUtils.isCustomContainer(clicked)) {
            return false;
        }
        return switch (clicked.getType()) {
            case PLAYER, ENDER_CHEST -> true;
            case CHEST, BARREL, SHULKER_BOX, DISPENSER, DROPPER, HOPPER -> clicked.getLocation() != null;
            default -> false;
        };
    }

    // 右键拖拽也能往收纳袋里塞
    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (isEatingForm(event.getOldCursor()) || isEatingForm(event.getCursor())) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof org.bukkit.entity.Player owner) {
                LunchBagEating.restore(owner);
            }
            return;
        }
        if (isLunchBag(event.getOldCursor()) || isLunchBag(event.getCursor())) {
            event.setCancelled(true);
            return;
        }
        for (ItemStack slot : event.getNewItems().values()) {
            if (isLunchBag(slot)) {
                event.setCancelled(true);
                return;
            }
        }
        // Only schedule post-drag sanitization if any touched slot already holds a lunch bag
        // (avoids scanning every player's entire inventory on every ordinary item drag).
        Inventory top = event.getView().getTopInventory();
        Inventory bottom = event.getView().getBottomInventory();
        for (int rawSlot : event.getRawSlots()) {
            ItemStack existing = rawSlot < top.getSize()
                    ? (rawSlot >= 0 ? top.getItem(rawSlot) : null)
                    : bottom.getItem(event.getView().convertSlot(rawSlot));
            if (isLunchBag(existing) || isEatingForm(existing)) {
                scheduleSanitize(event.getWhoClicked());
                return;
            }
        }
    }

    // 原版塞入路径不止一条 逐个事件拦容易漏 这里事后扫一遍把不该在袋里的挑出来还给玩家
    // 延后一 tick 等原版把本次改动落到物品上
    private void scheduleSanitize(HumanEntity human) {
        if (!(human instanceof org.bukkit.entity.Player bukkitPlayer)) {
            return;
        }
        SafeScheduler.runEntityDelayed(KaleidoscopeCookeryPlugin.instance(), bukkitPlayer,
                () -> LunchBagContents.sanitizeInventory(bukkitPlayer), 1L);
    }

    // 潜行左键倒出全部 (LEFT_CLICK_AIR 在 Bukkit 中默认以 cancelled 到达，仅检查 useItemInHand)
    @EventHandler
    public void onSneakLeftClick(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.LEFT_CLICK_AIR && action != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        if (event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        org.bukkit.entity.Player bukkitPlayer = event.getPlayer();
        if (!bukkitPlayer.isSneaking() || !Bukkit.isOwnedByCurrentRegion(bukkitPlayer)) {
            return;
        }
        ItemStack held = event.getItem();
        if (!isLunchBag(held) || held.getAmount() != 1) {
            return;
        }
        Item bag = wrap(held);
        if (!LunchBagContents.isLunchBag(bag) || bag.count() != 1) {
            return;
        }
        if (!ItemPolicy.usable(bag.id().asString())) {
            return;
        }
        InteractionHand hand = event.getHand() == EquipmentSlot.OFF_HAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        LunchBagEating.dropContents(BukkitAdaptor.adapt(bukkitPlayer), hand, bag);
    }

    private boolean isLunchBag(ItemStack stack) {
        return stack != null && !stack.isEmpty() && ItemKeys.TRANSMUTATION_LUNCH_BAG.equals(Items.key(stack));
    }

    private boolean isEatingForm(ItemStack stack) {
        return stack != null && !stack.isEmpty() && ItemKeys.TRANSMUTATION_LUNCH_BAG_EATING.equals(Items.key(stack));
    }

    private Item wrap(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return Item.empty();
        }
        Item item = BukkitItemManager.instance().wrap(stack);
        return ItemUtils.isEmpty(item) ? Item.empty() : item;
    }
}
