package net.kaleidoscope.lib.item;

/**
 * Vanilla anvil material repair math using floor(maxDamage/4).
 */
public final class KnifeRepairRules {
    public record Repair(int damage, int materials, int levels, int priorWork) { }

    private KnifeRepairRules() { }

    public static Repair repair(int maximum, int damage, int materials, int leftPrior, int rightPrior, boolean rename) {
        if (maximum < 1 || damage < 0 || damage >= maximum || materials < 0 || leftPrior < 0 || rightPrior < 0) {
            throw new IllegalArgumentException("Invalid anvil inputs");
        }
        int unit = maximum / 4;
        if (unit == 0 || damage == 0 || materials == 0) {
            return null;
        }
        int used = (int) Math.min(materials, ((long) damage + unit - 1L) / unit);
        int remaining = (int) Math.max(0L, (long) damage - (long) unit * used);
        int levels = (int) Math.min(Integer.MAX_VALUE, (long) leftPrior + rightPrior + used + (rename ? 1L : 0L));
        int priorWork = (int) Math.min(Integer.MAX_VALUE, (long) Math.max(leftPrior, rightPrior) * 2L + 1L);
        return new Repair(remaining, used, levels, priorWork);
    }
}
