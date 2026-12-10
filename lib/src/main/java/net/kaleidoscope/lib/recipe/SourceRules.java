package net.kaleidoscope.lib.recipe;

/**
 * Pure repair/rule math helpers shared by addons.
 */
public final class SourceRules {
    private SourceRules() { }

    public static int repairedDamage(int maximum, int damage, int percentage, int flat) {
        if (maximum < 1 || damage < 0 || damage > maximum
                || percentage < 1 || percentage > 100 || flat < 1 || flat > 1000) {
            throw new IllegalArgumentException("Invalid repair parameters");
        }
        long repair = (long) (maximum * percentage / 100.0f) + flat;
        return (int) Math.max(0L, damage - repair);
    }
}
