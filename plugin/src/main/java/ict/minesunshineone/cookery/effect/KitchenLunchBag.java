package ict.minesunshineone.cookery.effect;

import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.kaleidoscope.lib.consumption.ConsumptionService;

import net.kaleidoscope.lib.item.Items;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;
import net.kaleidoscope.cookery.item.LunchBagContents;
import net.kaleidoscope.cookery.recipe.DishCarriers;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Multi-version native consumption retains every item's own effects and remainder handling. */
public final class KitchenLunchBag {
    private final KitchenCompatBridge compat;
    private final ThreadLocal<HashSet<UUID>> active = ThreadLocal.withInitial(HashSet::new);

    KitchenLunchBag(KitchenCompatBridge compat) {
        this.compat = compat;
    }

    public boolean active(Player player) {
        HashSet<UUID> actors = this.active.get();
        boolean result = actors.contains(player.getUniqueId());
        if (actors.isEmpty()) {
            this.active.remove();
        }
        return result;
    }

    ItemStack consume(LivingEntity entity, ItemStack stack) {
        Item bag = ItemStackUtils.wrap(stack);
        if (!LunchBagContents.isEatingForm(bag)) {
            return null;
        }
        if (!(entity instanceof Player player) || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid()) {
            return stack;
        }
        if (player.isDead()) {
            return ItemStack.empty();
        }
        if (bag.count() != 1) {
            return stack;
        }
        HashSet<UUID> executing = this.active.get();
        if (!executing.add(player.getUniqueId())) {
            return stack;
        }
        EquipmentSlot hand = player.getActiveItemHand();
        boolean consumed = false;
        AutoCloseable containerScope = ConsumptionService.instance().beginContainerManaged(player);
        try {
            // Never debit a detached snapshot after another listener swapped the hand.
            ItemStack held = player.getInventory().getItem(hand);
            if (!stack.equals(held)) return held;
            if (!ItemPolicy.consumable(net.kaleidoscope.cookery.item.ItemKeys.TRANSMUTATION_LUNCH_BAG.asString())) {
                return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
            }
            List<Item> contents = LunchBagContents.read(bag);
            if (contents.size() > LunchBagContents.MAX_SLOTS
                    || contents.stream().anyMatch(item -> item.count() > item.maxStackSize())) {
                return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
            }
            boolean potionOnly = player.getFoodLevel() >= 20;
            consumeSlots: for (Item stored : contents) {
                if (!potionOnly && player.getFoodLevel() >= 20) break;
                if (potionOnly && !Key.of("minecraft:potion").equals(stored.vanillaId())) continue;
                if (!LunchBagContents.canAdd(stored) || !LunchBagContents.canConsume(stored)) {
                    continue;
                }
                boolean needsHunger = LunchBagContents.needsHunger(stored);
                while (!stored.isEmpty() && (!needsHunger || player.getFoodLevel() < 20)) {
                    if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
                        return deadOrDetachedReturn(player, hand, bag);
                    }
                    Item one = stored.copyWithCount(1);
                    ItemStack before = player.getInventory().getItem(hand).clone();
                    PlayerItemConsumeEvent event = new PlayerItemConsumeEvent(player, ItemStackUtils.getBukkitStack(one), hand);
                    Bukkit.getPluginManager().callEvent(event);
                    if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
                        return deadOrDetachedReturn(player, hand, bag);
                    }
                    if (!before.equals(player.getInventory().getItem(hand))) {
                        return player.getInventory().getItem(hand);
                    }
                    if (event.isCancelled() || !ItemPolicy.consumable(event.getItem())) {
                        break;
                    }
                    stored.shrink(1);
                    LunchBagContents.write(bag, contents);
                    ItemStack writtenBag = ItemStackUtils.getBukkitStack(bag).clone();
                    player.getInventory().setItem(hand, writtenBag.clone());
                    ItemStack result = this.compat.finishUsingItem(player, event.getItem().asOne());
                    if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
                        return deadOrDetachedReturn(player, hand, bag);
                    }
                    ItemStack afterFinish = player.getInventory().getItem(hand);
                    if (!writtenBag.equals(afterFinish)) {
                        return afterFinish;
                    }
                    ItemStack remainder = event.getReplacement() != null ? event.getReplacement() : result;
                    if ((remainder == null || remainder.isEmpty()) && event.getReplacement() == null) {
                        Key carrier = DishCarriers.of(Items.key(event.getItem()));
                        if (carrier != null) {
                            Item built = Item.byId(carrier);
                            if (built != null) {
                                remainder = ItemStackUtils.getBukkitStack(built.copyWithCount(1));
                            }
                        }
                    }
                    // Infinite-material actors can receive the original input from vanilla.
                    // It isn't a container remainder. Respect explicit event replacements.
                    if (remainder != null && !remainder.isEmpty() && player.getGameMode() != GameMode.CREATIVE
                            && (event.getReplacement() != null || !remainder.isSimilar(event.getItem()))) {
                        give(player, remainder, hand);
                    }
                    consumed = true;
                    if (potionOnly || player.getFoodLevel() >= 20) break consumeSlots;
                }
            }
            if (consumed) {
                KaleidoscopeAdvancements.recordEvent(player, "use_transmutation_lunch_bag");
            }
            if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
                return deadOrDetachedReturn(player, hand, bag);
            }
            return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
        } finally {
            try {
                containerScope.close();
            } catch (Exception ignored) {
                // ThreadLocal cleanup is best-effort and does not throw in normal operation.
            }
            executing.remove(player.getUniqueId());
            if (executing.isEmpty()) {
                this.active.remove();
            }
        }
    }

    private static ItemStack deadOrDetachedReturn(Player player, EquipmentSlot hand, Item bag) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            return ItemStack.empty();
        }
        if (player.isDead()) {
            ItemStack currentHand = player.getInventory().getItem(hand);
            if (currentHand == null || currentHand.isEmpty()) {
                return ItemStack.empty();
            }
            Item wrapped = ItemStackUtils.wrap(currentHand);
            return LunchBagContents.isEatingForm(wrapped)
                    ? ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(wrapped))
                    : currentHand;
        }
        return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
    }

    private static void give(Player player, ItemStack value, EquipmentSlot hand) {
        ItemStack remaining = value.clone();
        int reserved = hand == EquipmentSlot.HAND ? player.getInventory().getHeldItemSlot() : -1;
        for (int slot = 0; slot < 36 && remaining.getAmount() > 0; slot++) {
            if (slot == reserved) {
                continue;
            }
            ItemStack current = player.getInventory().getItem(slot);
            if (current != null && current.isSimilar(remaining)) {
                int moved = Math.min(remaining.getAmount(),
                        Math.max(0, Math.min(current.getMaxStackSize(), player.getInventory().getMaxStackSize()) - current.getAmount()));
                if (moved > 0) {
                    current.setAmount(current.getAmount() + moved);
                    player.getInventory().setItem(slot, current);
                    remaining.setAmount(remaining.getAmount() - moved);
                }
            }
        }
        for (int slot = 0; slot < 36 && remaining.getAmount() > 0; slot++) {
            if (slot == reserved) {
                continue;
            }
            ItemStack current = player.getInventory().getItem(slot);
            if (current == null || current.isEmpty()) {
                player.getInventory().setItem(slot, remaining);
                return;
            }
        }
        if (remaining.getAmount() > 0) {
            player.getWorld().dropItemNaturally(player.getLocation(), remaining);
        }
    }
}
