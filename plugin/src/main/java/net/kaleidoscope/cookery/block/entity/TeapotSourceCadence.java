package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;

/** Original fixed tea phase work is sampled at 23 ticks, with a separate transition poll. */
final class TeapotSourceCadence {
    private static final int PERIOD = 23;
    private TeapotSourceCadence() { }

    static boolean applies(String id, int servings) {
        return servings > 0 && id != null && (id.startsWith("kaleidoscopecookery:source_tea/")
                || id.equals("kaleidoscopecookery:source_mystery_tea")
                || (id.contains(":imported/") && id.contains("/teapot/"))
                || CookeryExtensionRegistry.instance().matchesTeapotCadencePrefix(id));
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
