package net.kaleidoscope.lib.item;

import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.KeyUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemKeys;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Shared CraftEngine item ID/creation/inventory/serialization helpers.
 */
public final class Items {
    public static final int DEFAULT_MAX_ENCODED_CHARS = 3_000_000;

    // Only vanilla material keys are stable across CE reloads. Never cache a stack or its custom ID.
    private static final ConcurrentMap<Material, Key> VANILLA = new ConcurrentHashMap<>();

    private Items() { }

    public static Key key(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ItemKeys.AIR;
        Key custom = BukkitItemManager.instance().customId(stack);
        return custom != null ? custom : vanillaKey(stack.getType());
    }

    public static Key vanillaKey(Material material) {
        return VANILLA.computeIfAbsent(material, type -> KeyUtils.namespacedKeyToKey(type.getKey()));
    }

    public static String id(ItemStack stack) {
        return key(stack).asString();
    }

    public static ItemStack create(String id, int count) {
        Item item = Item.byId(Key.ofCached(id));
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
