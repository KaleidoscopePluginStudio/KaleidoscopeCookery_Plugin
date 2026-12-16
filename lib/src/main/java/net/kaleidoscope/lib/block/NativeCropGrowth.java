package net.kaleidoscope.lib.block;

import net.kaleidoscope.lib.recipe.CropSettings;
import java.lang.reflect.Method;
import net.momirealms.craftengine.bukkit.block.behavior.CropBlockBehavior;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.KeyUtils;
import net.momirealms.craftengine.bukkit.util.RegistryUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.core.block.property.IntegerProperty;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.event.CraftEventFactoryProxy;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.core.Vec3iProxy;
import net.momirealms.craftengine.proxy.minecraft.core.registries.BuiltInRegistriesProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BlockProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.StateDefinitionProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.StateHolderProxy;
import org.bukkit.Bukkit;
import org.bukkit.World;

/**
 * Vanilla soil/crowding crop growth logic restricted to loaded cells on the current Folia region.
 */
public final class NativeCropGrowth {
    private static volatile Method nextIntMethod;
    private static volatile Method canSeeSkyMethod;

    private NativeCropGrowth() { }

    public static int growthBound(float soilBonus, boolean eastWest, boolean northSouth, boolean diagonal) {
        float speed = 1.0f + soilBonus;
        if ((eastWest && northSouth) || diagonal) {
            speed /= 2.0f;
        }
        return (int) (25.0f / speed) + 1;
    }

    public static void randomTick(BlockDefinition definition, IntegerProperty age, Object[] args) {
        var rule = CropSettings.of(definition);
        if (rule.growth() == 0) return;
        ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(args[0]);
        if (state == null || state.owner().value() != definition || state.get(age) >= age.max
                || CropBlockBehavior.getRawBrightness(args[1], args[2]) < rule.light(9)) {
            return;
        }
        int x = Vec3iProxy.INSTANCE.getX(args[2]);
        int y = Vec3iProxy.INSTANCE.getY(args[2]);
        int z = Vec3iProxy.INSTANCE.getZ(args[2]);
        World world = LevelProxy.INSTANCE.getWorld(args[1]);
        for (int cx = (x - 1) >> 4; cx <= ((x + 1) >> 4); cx++) {
            for (int cz = (z - 1) >> 4; cz <= ((z + 1) >> 4); cz++) {
                if (!world.isChunkLoaded(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                    return;
                }
            }
        }
        float soilBonus = 0.0f;
        boolean ew = false;
        boolean ns = false;
        boolean diagonal = false;
        Object sample = BlockPosProxy.MutableBlockPosProxy.INSTANCE.newInstance();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Vec3iProxy.INSTANCE.setX(sample, x + dx);
                Vec3iProxy.INSTANCE.setY(sample, y - 1);
                Vec3iProxy.INSTANCE.setZ(sample, z + dz);
                Object soil = BlockGetterProxy.INSTANCE.getBlockState(args[1], sample);
                if (BlockStateUtils.getBlockOwner(soil) == Soil.FARMLAND) {
                    int moisture = StateHolderProxy.INSTANCE.<Integer>getValue(soil, Soil.MOISTURE);
                    soilBonus += (moisture > 0 ? 3.0f : 1.0f) / ((dx == 0 && dz == 0) ? 1.0f : 4.0f);
                }
                if (dx == 0 && dz == 0) {
                    continue;
                }
                Vec3iProxy.INSTANCE.setY(sample, y);
                ImmutableBlockState neighbor = BlockStateUtils.getNullableCustomBlockState(
                        BlockGetterProxy.INSTANCE.getBlockState(args[1], sample));
                if (neighbor == null || neighbor.owner().value() != definition) {
                    continue;
                }
                if (dz == 0) {
                    ew = true;
                } else if (dx == 0) {
                    ns = true;
                } else {
                    diagonal = true;
                }
            }
        }
        int bound = growthBound(soilBonus, ew, ns, diagonal);
        if (rule.growth() == 1 ? nextInt(args[3], bound) == 0 : rule.grows(bound)) {
            CraftEventFactoryProxy.INSTANCE.handleBlockGrowEvent(
                    args[1], args[2],
                    state.with(age, state.get(age) + 1).customBlockState().minecraftState(),
                    UpdateFlags.UPDATE_CLIENTS);
        }
    }

    public static boolean canSeeSky(Object level, Object pos) {
        try {
            ensureCompat();
            return (boolean) canSeeSkyMethod.invoke(null, level, pos);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot evaluate canSeeSky", error);
        }
    }

    private static int nextInt(Object randomSource, int bound) {
        try {
            ensureCompat();
            return (int) nextIntMethod.invoke(null, randomSource, bound);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot sample RandomSource", error);
        }
    }

    private static void ensureCompat() throws ReflectiveOperationException {
        if (nextIntMethod == null) {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.block.compat.NativeCropGrowthCompat");
            nextIntMethod = compat.getMethod("nextInt", Object.class, int.class);
            canSeeSkyMethod = compat.getMethod("canSeeSky", Object.class, Object.class);
        }
    }

    private static final class Soil {
        private static final Object FARMLAND = RegistryUtils.getRegistryValue(
                BuiltInRegistriesProxy.BLOCK, KeyUtils.toIdentifier(Key.of("minecraft:farmland")));
        private static final Object MOISTURE = StateDefinitionProxy.INSTANCE.getProperty(
                BlockProxy.INSTANCE.getStateDefinition(FARMLAND), "moisture");
    }
}
