package net.kaleidoscope.cookery.block.entity;

import net.momirealms.craftengine.core.util.Key;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure dispense planning and stack-splitting helpers for connected kitchen shelves.
 */
final class KitchenShelfDispense {
    private KitchenShelfDispense() {
    }

    record ShelfStock(Key itemId, int storedCount) {
    }

    /** Aggregates repeated ingredient keys into exact required counts while preserving first-seen order. */
    static Map<Key, Integer> countNeeded(List<Key> ingredients) {
        if (ingredients == null || ingredients.isEmpty()) {
            return Map.of();
        }
        Map<Key, Integer> needed = new LinkedHashMap<>();
        for (Key key : ingredients) {
            if (key != null) {
                needed.merge(key, 1, Integer::sum);
            }
        }
        return needed;
    }

    /**
     * Computes how many items to dispense from each connected shelf index to satisfy the
     * recipe's full ingredient counts (including repeated identical items and spilling
     * across multiple connected shelves storing the same item).
     */
    static int[] plan(List<Key> ingredients, List<ShelfStock> shelves) {
        if (shelves == null || shelves.isEmpty()) {
            return new int[0];
        }
        int[] dispenseCounts = new int[shelves.size()];
        Map<Key, Integer> needed = countNeeded(ingredients);
        if (needed.isEmpty()) {
            return dispenseCounts;
        }
        int[] remainingStock = new int[shelves.size()];
        for (int i = 0; i < shelves.size(); i++) {
            ShelfStock slot = shelves.get(i);
            remainingStock[i] = (slot != null && slot.itemId() != null) ? Math.max(0, slot.storedCount()) : 0;
        }
        for (Map.Entry<Key, Integer> entry : needed.entrySet()) {
            Key key = entry.getKey();
            int remainingNeed = entry.getValue();
            for (int i = 0; i < shelves.size() && remainingNeed > 0; i++) {
                ShelfStock slot = shelves.get(i);
                if (slot == null || remainingStock[i] <= 0 || !key.equals(slot.itemId())) {
                    continue;
                }
                int take = Math.min(remainingNeed, remainingStock[i]);
                dispenseCounts[i] += take;
                remainingStock[i] -= take;
                remainingNeed -= take;
            }
        }
        return dispenseCounts;
    }

    /** A recorded recipe triggers every matching shelf once, regardless of duplicate input slots. */
    static int[] onePerShelf(List<Key> ingredients, List<ShelfStock> shelves) {
        if (shelves == null || shelves.isEmpty()) return new int[0];
        int[] counts = new int[shelves.size()];
        if (ingredients == null || ingredients.isEmpty()) return counts;
        var needed = new java.util.HashSet<>(ingredients);
        for (int index = 0; index < shelves.size(); index++) {
            ShelfStock shelf = shelves.get(index);
            if (shelf != null && shelf.itemId() != null && shelf.storedCount() > 0 && needed.contains(shelf.itemId())) {
                counts[index] = 1;
            }
        }
        return counts;
    }

    /** Splits a total drop count into legal stack sizes bounded by maxStackSize. */
    static List<Integer> splitStackCounts(int totalCount, int maxStackSize) {
        if (totalCount <= 0) {
            return List.of();
        }
        int cap = Math.max(1, maxStackSize);
        List<Integer> chunks = new ArrayList<>((totalCount + cap - 1) / cap);
        int remaining = totalCount;
        while (remaining > 0) {
            int chunk = Math.min(remaining, cap);
            chunks.add(chunk);
            remaining -= chunk;
        }
        return chunks;
    }
}
