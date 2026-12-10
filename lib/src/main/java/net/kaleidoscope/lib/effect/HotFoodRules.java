package net.kaleidoscope.lib.effect;

import java.math.BigInteger;

/**
 * Math helpers for scaling actual effect duration and saturation gains on hot food.
 */
public final class HotFoodRules {
    private HotFoodRules() { }

    public static int duration(int before, int after) {
        if (after <= before) {
            return after;
        }
        return (int) Math.min(Integer.MAX_VALUE, (long) before + ((long) after - before) * 2L);
    }

    public static float saturation(float before, float after, int food, int percent) {
        float gain = Math.max(0.0f, after - before);
        if (gain <= 0.0f || percent <= 100) {
            return after;
        }
        return Math.min(food, after + gain * (Math.clamp(percent, 100, 200) / 100.0f - 1.0f));
    }

    public static long averageHeat(long target, int count, long source, int moved) {
        if (target < 0 || source < 0 || count < 1 || moved < 1) {
            throw new IllegalArgumentException("Invalid heat merge quantities");
        }
        long total = (long) count + moved;
        try {
            return Math.addExact(Math.multiplyExact(target, count), Math.multiplyExact(source, moved)) / total;
        } catch (ArithmeticException largeTimestamp) {
            return BigInteger.valueOf(target).multiply(BigInteger.valueOf(count))
                    .add(BigInteger.valueOf(source).multiply(BigInteger.valueOf(moved)))
                    .divide(BigInteger.valueOf(total))
                    .longValueExact();
        }
    }
}
