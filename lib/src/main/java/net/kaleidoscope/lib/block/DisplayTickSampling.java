package net.kaleidoscope.lib.block;

import java.util.random.RandomGenerator;

/**
 * Statistically matches vanilla random display-tick sampling without running 1334 trials per viewer.
 */
public final class DisplayTickSampling {
    private DisplayTickSampling() { }

    public static double chance(int dx, int dy, int dz, int range) {
        if (Math.abs((long) dx) >= range || Math.abs((long) dy) >= range || Math.abs((long) dz) >= range) {
            return 0.0;
        }
        return (range - Math.abs(dx)) * (double) (range - Math.abs(dy)) * (range - Math.abs(dz)) / Math.pow(range, 6);
    }

    public static int sample(int dx, int dy, int dz, RandomGenerator random) {
        return sample(dx, dy, dz, 1.0, random);
    }

    public static int sample(int dx, int dy, int dz, double acceptance, RandomGenerator random) {
        if (!Double.isFinite(acceptance) || acceptance < 0.0 || acceptance > 1.0) {
            throw new IllegalArgumentException("Invalid display-tick chance");
        }
        return binomial(chance(dx, dy, dz, 16) * acceptance, random)
                + binomial(chance(dx, dy, dz, 32) * acceptance, random);
    }

    private static int binomial(double chance, RandomGenerator random) {
        if (chance <= 0.0) {
            return 0;
        }
        double divisor = Math.log1p(-chance);
        int trial = 0;
        int result = 0;
        while (trial < 667) {
            long skipped = (long) (Math.log1p(-random.nextDouble()) / divisor);
            if (skipped >= 667 - trial) {
                break;
            }
            trial += (int) skipped + 1;
            result++;
        }
        return result;
    }
}
