package ict.minesunshineone.cookery.effect;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;
import net.kaleidoscope.cookery.item.LunchBagContents;
import net.kaleidoscope.cookery.recipe.DishCarriers;
import net.minecraft.server.level.ServerPlayer;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Version-specific native consumption retains every item's own effects and remainder handling. */
final class KitchenLunchBag {
    private final ThreadLocal<HashSet<UUID>> active = ThreadLocal.withInitial(HashSet::new);

    boolean active(Player player) {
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
        if (!(entity instanceof Player player) || !Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
            return stack;
        }
        HashSet<UUID> executing = this.active.get();
        if (!executing.add(player.getUniqueId())) {
            return stack;
        }
        EquipmentSlot hand = player.getActiveItemHand();
        boolean consumed = false;
        try {
            List<Item> contents = LunchBagContents.read(bag);
            if (contents.size() > LunchBagContents.MAX_SLOTS || contents.stream().anyMatch(item -> item.count() > item.maxStackSize())) {
                return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
            }
            for (Item stored : contents) {
                if (!LunchBagContents.canAdd(stored) || !LunchBagContents.canConsume(stored)) {
                    continue;
                }
                // Source consumes foods until full, then still consumes all drinkable potions.
                while (!stored.isEmpty() && (!ItemStackUtils.getBukkitStack(stored).hasData(DataComponentTypes.FOOD) || player.getFoodLevel() < 20)) {
                    if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
                        return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
                    }
                    Item one = stored.copyWithCount(1);
                    ItemStack before = player.getInventory().getItem(hand).clone();
                    PlayerItemConsumeEvent event = new PlayerItemConsumeEvent(player, ItemStackUtils.getBukkitStack(one), hand);
                    Bukkit.getPluginManager().callEvent(event);
                    if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
                        return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
                    }
                    if (!before.equals(player.getInventory().getItem(hand))) {
                        return player.getInventory().getItem(hand);
                    }
                    if (event.isCancelled()) {
                        break;
                    }
                    stored.shrink(1);
                    LunchBagContents.write(bag, contents);
                    player.getInventory().setItem(hand, ItemStackUtils.getBukkitStack(bag));
                    net.minecraft.world.item.ItemStack raw = (net.minecraft.world.item.ItemStack) ItemStackUtils.unwrap(event.getItem().asOne());
                    ServerPlayer nativePlayer = ((CraftPlayer) player).getHandle();
                    net.minecraft.world.item.ItemStack result = raw.finishUsingItem(nativePlayer.level(), nativePlayer);
                    if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid()) {
                        return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
                    }
                    ItemStack remainder = event.getReplacement() != null ? event.getReplacement() : ItemStackUtils.getBukkitStack(result);
                    if ((remainder == null || remainder.isEmpty()) && event.getReplacement() == null) {
                        Key carrier = DishCarriers.of(ItemStackUtils.wrap(event.getItem()).id());
                        if (carrier != null) {
                            Item built = Item.byId(carrier);
                            if (built != null) {
                                remainder = ItemStackUtils.getBukkitStack(built.copyWithCount(1));
                            }
                        }
                    }
                    if (remainder != null && !remainder.isEmpty() && player.getGameMode() != GameMode.CREATIVE) {
                        give(player, remainder, hand);
                    }
                    consumed = true;
                }
            }
            if (consumed) {
                KaleidoscopeAdvancements.recordEvent(player, "use_transmutation_lunch_bag");
            }
            return ItemStackUtils.getBukkitStack(LunchBagContents.toBagForm(bag));
        } finally {
            executing.remove(player.getUniqueId());
            if (executing.isEmpty()) {
                this.active.remove();
            }
        }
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
                int moved = Math.min(remaining.getAmount(), Math.max(0, Math.min(current.getMaxStackSize(), player.getInventory().getMaxStackSize()) - current.getAmount()));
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
