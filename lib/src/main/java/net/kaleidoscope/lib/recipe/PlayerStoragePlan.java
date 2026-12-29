package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.List;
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
        ItemStack excess = insert(next, selected, incoming);
        return new PlayerStoragePlan(List.copyOf(next), excess);
    }

    /** Insert into an owned planning copy, never the live inventory. Offhand is merge-only. */
    public static ItemStack insert(List<ItemStack> next, int selected, ItemStack incoming) {
        ItemStack rest = incoming.clone();
        if (!next.get(selected).isEmpty()) rest = merge(next, selected, rest);
        if (!rest.isEmpty() && !next.get(36).isEmpty()) rest = merge(next, 36, rest);
        for (int slot = 0; slot < 36 && !rest.isEmpty(); slot++) {
            if (slot != selected && !next.get(slot).isEmpty()) rest = merge(next, slot, rest);
        }
        for (int slot = 0; slot < 36 && !rest.isEmpty(); slot++) {
            if (next.get(slot).isEmpty()) {
                rest = merge(next, slot, rest);
            }
        }
        return rest;
    }

    private static ItemStack merge(List<ItemStack> next, int slot, ItemStack rest) {
        ItemStack stored = next.get(slot);
        int room = (!stored.isEmpty() && !stored.isSimilar(rest))
                ? 0
                : Math.max(0, rest.getMaxStackSize() - (stored.isEmpty() ? 0 : stored.getAmount()));
        int moved = Math.min(Math.max(0, rest.getAmount()), room);
        if (moved == 0) return rest;
        next.set(slot, rest.asQuantity((stored.isEmpty() ? 0 : stored.getAmount()) + moved));
        return rest.asQuantity(rest.getAmount() - moved);
    }
}
