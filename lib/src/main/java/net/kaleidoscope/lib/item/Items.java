package net.kaleidoscope.lib.item;

import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Shared CraftEngine item ID/creation/inventory helpers.
 */
public final class Items {
    private Items() { }

    public static String id(ItemStack stack) {
        return stack == null || stack.isEmpty() ? "minecraft:air" : ItemStackUtils.wrap(stack).id().asString();
    }

    public static ItemStack create(String id, int count) {
        Item item = Item.byId(Key.of(id));
        return item == null || item.isEmpty() ? null : (ItemStack) item.count(count).platformItem();
    }

    public static void consume(Player player, ItemStack held) {
        if (player.getGameMode() != GameMode.CREATIVE) {
            held.subtract(1);
        }
    }

    public static void give(Player player, ItemStack item) {
        if (item != null && !item.isEmpty()) {
            player.getInventory().addItem(item).values()
                    .forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
        }
    }
}
