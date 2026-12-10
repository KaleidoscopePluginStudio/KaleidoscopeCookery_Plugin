package net.kaleidoscope.lib.block.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;

/**
 * Compat backend for {@link net.kaleidoscope.lib.block.NativeCropGrowth}.
 */
public final class NativeCropGrowthCompat {
    private NativeCropGrowthCompat() { }

    public static int nextInt(Object randomSource, int bound) {
        return ((RandomSource) randomSource).nextInt(bound);
    }

    public static boolean canSeeSky(Object level, Object pos) {
        return ((LevelReader) level).canSeeSky((BlockPos) pos);
    }
}
