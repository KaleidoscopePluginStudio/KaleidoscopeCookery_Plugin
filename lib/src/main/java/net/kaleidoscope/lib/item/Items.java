package net.kaleidoscope.lib.item;

import java.util.Base64;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Shared CraftEngine item ID/creation/inventory/serialization helpers.
 */
public final class Items {
    public static final int DEFAULT_MAX_ENCODED_CHARS = 3_000_000;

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

    public static String encodeBytes(ItemStack item) {
        if (item == null || item.isEmpty()) {
            throw new IllegalArgumentException("Cannot encode empty ItemStack");
        }
        return Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }

    public static ItemStack decodeBytes(String encoded) {
        return decodeBytes(encoded, DEFAULT_MAX_ENCODED_CHARS);
    }

    public static ItemStack decodeBytes(String encoded, int maxChars) {
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalArgumentException("Encoded ItemStack payload is blank");
        }
        if (maxChars > 0 && encoded.length() > maxChars) {
            throw new IllegalArgumentException("Encoded ItemStack payload exceeds limit (" + encoded.length() + " > " + maxChars + ")");
        }
        ItemStack stack = ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));
        if (stack.isEmpty()) {
            throw new IllegalArgumentException("Decoded ItemStack is empty");
        }
        return stack;
    }
}
