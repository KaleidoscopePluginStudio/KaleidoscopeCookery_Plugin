package net.kaleidoscope.cookery.block.entity;

import net.momirealms.craftengine.core.util.Key;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class KitchenShelfDispenseContract {
    public static void main(String[] args) {
        Key tomato = Key.of("kaleidoscopecookery:tomato");
        Key egg = Key.of("minecraft:egg");
        Key onion = Key.of("kaleidoscopecookery:onion");
        Key wheat = Key.of("minecraft:wheat");

        // 1. Repeated identical items in a recipe must dispense the full count, not 1.
        Map<Key, Integer> tripleTomatoCounts = KitchenShelfDispense.countNeeded(List.of(tomato, tomato, tomato));
        require(tripleTomatoCounts.equals(Map.of(tomato, 3)),
                "expected tomato x3, got " + tripleTomatoCounts);
        int[] singleShelfTriple = KitchenShelfDispense.plan(
                List.of(tomato, tomato, tomato),
                List.of(new KitchenShelfDispense.ShelfStock(tomato, 10))
        );
        require(Arrays.equals(singleShelfTriple, new int[]{3}),
                "single shelf must dispense 3 tomatoes, got " + Arrays.toString(singleShelfTriple));

        // 2. Mixed distinct + repeated items across connected shelves must dispense exact counts for each.
        int[] mixedPlan = KitchenShelfDispense.plan(
                List.of(tomato, egg, tomato, onion, tomato, egg),
                List.of(
                        new KitchenShelfDispense.ShelfStock(onion, 10),
                        new KitchenShelfDispense.ShelfStock(egg, 10),
                        new KitchenShelfDispense.ShelfStock(tomato, 10),
                        new KitchenShelfDispense.ShelfStock(wheat, 10)
                )
        );
        require(Arrays.equals(mixedPlan, new int[]{1, 2, 3, 0}),
                "mixed recipe must dispense [1 onion, 2 egg, 3 tomato, 0 wheat], got " + Arrays.toString(mixedPlan));

        // 3. Repeated identical items must spill across multiple connected shelves storing the same item.
        int[] spilloverPlan = KitchenShelfDispense.plan(
                List.of(tomato, tomato, tomato, tomato, tomato),
                List.of(
                        new KitchenShelfDispense.ShelfStock(tomato, 2),
                        new KitchenShelfDispense.ShelfStock(egg, 8),
                        new KitchenShelfDispense.ShelfStock(tomato, 5)
                )
        );
        require(Arrays.equals(spilloverPlan, new int[]{2, 0, 3}),
                "spillover across two tomato shelves must dispense [2, 0, 3], got " + Arrays.toString(spilloverPlan));

        // 4. Partial stock across connected shelves must dispense whatever is available without overdrawing.
        int[] partialPlan = KitchenShelfDispense.plan(
                List.of(tomato, tomato, tomato, tomato, egg),
                List.of(
                        new KitchenShelfDispense.ShelfStock(tomato, 2),
                        new KitchenShelfDispense.ShelfStock(egg, 1)
                )
        );
        require(Arrays.equals(partialPlan, new int[]{2, 1}),
                "partial stock must dispense [2, 1], got " + Arrays.toString(partialPlan));

        // 5. Null shelves, empty shelves, and null ingredient keys must be tolerated cleanly.
        List<Key> withNull = Arrays.asList(null, tomato, null, tomato);
        List<KitchenShelfDispense.ShelfStock> sparseShelves = Arrays.asList(
                null,
                new KitchenShelfDispense.ShelfStock(tomato, 0),
                new KitchenShelfDispense.ShelfStock(tomato, 4)
        );
        int[] sparsePlan = KitchenShelfDispense.plan(withNull, sparseShelves);
        require(Arrays.equals(sparsePlan, new int[]{0, 0, 2}),
                "sparse shelves with nulls must dispense [0, 0, 2], got " + Arrays.toString(sparsePlan));

        // 6. Stack splitting must respect maxStackSize for stackable, 16-stack, unstackable, and >64 totals.
        require(KitchenShelfDispense.splitStackCounts(3, 64).equals(List.of(3)),
                "3 stackable items should form one stack of 3");
        require(KitchenShelfDispense.splitStackCounts(3, 1).equals(List.of(1, 1, 1)),
                "3 unstackable items should split into three stacks of 1");
        require(KitchenShelfDispense.splitStackCounts(20, 16).equals(List.of(16, 4)),
                "20 items with maxStackSize 16 should split into [16, 4]");
        require(KitchenShelfDispense.splitStackCounts(70, 64).equals(List.of(64, 6)),
                "70 items with maxStackSize 64 should split into [64, 6]");
        require(KitchenShelfDispense.splitStackCounts(0, 64).isEmpty(),
                "0 items should produce no stacks");

        System.out.println("Kitchen shelf dispense: repeated ingredients, spillover, partial stock and stack splitting passed");
    }

    private static void require(boolean expected, String message) {
        if (!expected) {
            throw new AssertionError(message);
        }
    }
}
