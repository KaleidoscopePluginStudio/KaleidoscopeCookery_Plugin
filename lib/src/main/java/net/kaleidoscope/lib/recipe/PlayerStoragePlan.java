package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.inventory.ItemStack;

/**
 * Computes native player inventory insertion order (selected/offhand/existing merges, then empty main storage).
 */
public record PlayerStoragePlan(List<ItemStack> inventory, ItemStack excess) {
    public static PlayerStoragePlan add(List<ItemStack> before, int selected, ItemStack incoming) {
        if (before.size() != 37 || selected < 0 || selected > 8 || incoming == null || incoming.isEmpty()) {
            throw new IllegalArgumentException("Expected player storage, offhand and incoming item");
        }
        List<ItemStack> next = new ArrayList<>(before.size());
        for (ItemStack stack : before) {
            next.add(stack.clone());
        }
        ItemStack rest = incoming.clone();
        Set<Integer> order = new LinkedHashSet<>();
        order.add(selected);
        order.add(36);
        for (int slot = 0; slot < 36; slot++) {
            order.add(slot);
        }
        for (int slot : order) {
            if (rest.isEmpty()) {
                break;
            }
            if (!next.get(slot).isEmpty()) {
                rest = merge(next, slot, rest);
            }
        }
        for (int slot = 0; slot < 36 && !rest.isEmpty(); slot++) {
            if (next.get(slot).isEmpty()) {
                rest = merge(next, slot, rest);
            }
        }
        return new PlayerStoragePlan(List.copyOf(next), rest);
    }

    private static ItemStack merge(List<ItemStack> next, int slot, ItemStack rest) {
        ItemStack stored = next.get(slot);
        int room = (!stored.isEmpty() && !stored.isSimilar(rest))
                ? 0
                : Math.max(0, rest.getMaxStackSize() - (stored.isEmpty() ? 0 : stored.getAmount()));
        int moved = Math.min(Math.max(0, rest.getAmount()), room);
        if (moved > 0) {
            next.set(slot, rest.asQuantity((stored.isEmpty() ? 0 : stored.getAmount()) + moved));
        }
        return rest.asQuantity(rest.getAmount() - moved);
    }
}
