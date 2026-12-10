package net.kaleidoscope.cookery.item.behavior;

/** Pure arithmetic from the two original Kitchen tool enchantments. */
public final class KitchenToolEnchantments {
    private KitchenToolEnchantments() {}

    public static int chopStep(int level) {
        return 1 << Math.clamp(level, 0, 2);
    }

    public static int chopProgress(int stage, int workRequired, int step) {
        if (stage >= workRequired || step <= 0) return stage;
        return stage + Math.min(step, workRequired - stage);
    }

    public static int sweepLevel(int level) {
        return Math.clamp(level, 0, 3);
    }

    public static int sweepRadius(int base, int ceiling, int level) {
        return Math.min(base + sweepLevel(level), ceiling);
    }

    public static int sweepWear(int base, int level) {
        return (int) Math.min((long) Math.max(0, base) << sweepLevel(level), Integer.MAX_VALUE);
    }
}
