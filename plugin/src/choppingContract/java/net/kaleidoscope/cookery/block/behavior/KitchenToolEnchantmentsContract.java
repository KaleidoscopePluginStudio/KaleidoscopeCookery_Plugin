package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.cookery.item.behavior.KitchenToolEnchantments;

public final class KitchenToolEnchantmentsContract {
    private static void expect(int actual, int expected) {
        if (actual != expected) throw new AssertionError("expected " + expected + ", got " + actual);
    }

    public static void main(String[] args) {
        for (int level = 0; level <= 2; level++) {
            int step = KitchenToolEnchantments.chopStep(level);
            expect(step, 1 << level);
            int stage = 1; // CE stores the original zero cuts at 1.
            int cuts = 0;
            while (stage < 5) {
                stage = KitchenToolEnchantments.chopProgress(stage, 5, step);
                cuts++;
            }
            expect(cuts, 4 >> level);
            expect(stage, 5);
            expect(KitchenToolEnchantments.chopProgress(5, 5, step), 5);
        }
        expect(KitchenToolEnchantments.chopStep(-1), 1);
        expect(KitchenToolEnchantments.chopStep(20), 4);
        expect(KitchenToolEnchantments.chopProgress(3, 5, 0), 3);
        expect(KitchenToolEnchantments.chopProgress(4, 5, 4), 5);
        for (int level = 0; level <= 3; level++) {
            expect(KitchenToolEnchantments.sweepRadius(2, 8, level), 2 + level);
            expect(KitchenToolEnchantments.sweepWear(1, level), 1 << level);
        }
        expect(KitchenToolEnchantments.sweepRadius(7, 8, 15), 8);
        expect(KitchenToolEnchantments.sweepWear(1, -1), 1);
        expect(KitchenToolEnchantments.sweepWear(0, 3), 0);
        expect(KitchenToolEnchantments.sweepWear(Integer.MAX_VALUE, 3), Integer.MAX_VALUE);
        System.out.println("Quick Knife and Sweep source progression passed");
    }
}
