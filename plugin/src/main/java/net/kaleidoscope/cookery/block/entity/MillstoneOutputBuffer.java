package net.kaleidoscope.cookery.block.entity;

import net.momirealms.craftengine.core.item.Item;

import java.util.Arrays;
import java.util.function.Consumer;

/** Region-owned equivalent of the Mod's four-slot ItemStackHandler. */
final class MillstoneOutputBuffer {
    static final int SLOTS = 4;
    private final Item[] items = new Item[SLOTS];

    static boolean isReleasePhase(long gameTime) {
        return gameTime % 20 == 9;
    }

    boolean isEmpty() {
        for (Item item : items) if (item != null) return false;
        return true;
    }

    Item slot(int index) {
        return items[index];
    }

    Item[] snapshot() {
        return items.clone();
    }

    void restore(Item[] saved) {
        if (saved.length != SLOTS) throw new IllegalArgumentException("Expected four millstone output slots");
        for (int i = 0; i < SLOTS; i++) {
            Item item = saved[i];
            items[i] = item == null || item.isEmpty() ? null : item;
        }
    }

    void clear() {
        Arrays.fill(items, null);
    }

    void insert(Item item) {
        if (item == null || item.isEmpty()) return;
        int limit = item.maxStackSize();
        int remaining = item.count();
        if (limit < 1 || remaining < 1) return;
        // The Mod fills existing matching stacks before taking an empty slot.
        for (int i = 0; i < SLOTS && remaining > 0; i++) {
            Item prior = items[i];
            if (prior == null || !prior.isSimilar(item)) continue;
            int moved = Math.min(remaining, Math.max(0, Math.min(prior.maxStackSize(), limit) - prior.count()));
            if (moved == 0) continue;
            items[i] = prior.copyWithCount(prior.count() + moved);
            remaining -= moved;
        }
        for (int i = 0; i < SLOTS && remaining > 0; i++) {
            if (items[i] != null) continue;
            int moved = Math.min(remaining, limit);
            items[i] = item.copyWithCount(moved);
            remaining -= moved;
        }
        // The Mod ignores the handler's remainder when all four slots are full.
    }

    void drain(Consumer<Item> release) {
        for (int i = 0; i < SLOTS; i++) {
            Item stack = items[i];
            if (stack == null) continue;
            items[i] = null;
            try {
                release.accept(stack);
            } catch (RuntimeException | Error failure) {
                if (items[i] == null) {
                    items[i] = stack;
                }
                throw failure;
            }
        }
    }
}
