package net.kaleidoscope.cookery.block.entity;

/** Original fixed tea phase work is sampled at 23 ticks, with a separate transition poll. */
final class TeapotSourceCadence {
    private static final int PERIOD = 23;
    private TeapotSourceCadence() { }

    static boolean applies(String id, int servings) {
        return servings > 0 && (id.startsWith("kaleidoscopecookery:source_tea/")
                || id.equals("kaleidoscopecookery:source_mystery_tea")
                || id.startsWith("kaleidoscope_chinesefood:imported/kaleidoscope_chinesefood/teapot/")
                || id.startsWith("kaleidoscope_end:imported/kaleidoscope_end/teapot/"));
    }

    static boolean due(long worldTick, int vanillaPositionHash) {
        return Math.floorMod(worldTick + vanillaPositionHash, PERIOD) == 0;
    }

    static int afterPoll(int remaining, boolean original) {
        return Math.max(0, remaining - (original ? PERIOD : 1));
    }

    static boolean waitForNextPoll(int remaining, boolean original) {
        return original || remaining > 0;
    }
}
