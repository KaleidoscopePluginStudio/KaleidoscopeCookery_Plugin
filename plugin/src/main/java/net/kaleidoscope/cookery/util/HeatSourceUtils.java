package net.kaleidoscope.cookery.util;

import net.kaleidoscope.lib.compat.NmsCompat;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.StateHolderProxy;

public final class HeatSourceUtils {
    private HeatSourceUtils() {}

    private static final Object LIT_PROPERTY = NmsCompat.litBlockStateProperty();

    private static final Key MAGMA_BLOCK = Key.of("minecraft:magma_block");
    private static final Key FIRE = Key.of("minecraft:fire");
    private static final Key SOUL_FIRE = Key.of("minecraft:soul_fire");
    private static final Key LAVA = Key.of("minecraft:lava");
    private static final Key CAMPFIRE = Key.of("minecraft:campfire");
    private static final Key SOUL_CAMPFIRE = Key.of("minecraft:soul_campfire");

    public static boolean isHeatSourceBelow(UseOnContext context) {
        Object level = context.getLevel().minecraftWorld();
        Object blockPos = LocationUtils.toBlockPos(context.getClickedPos());
        return isHeatSource(level, LocationUtils.below(blockPos));
    }

    public static boolean isHeatSource(Object level, Object blockPos) {
        Object blockState = BlockGetterProxy.INSTANCE.getBlockState(level, blockPos);
        if (blockState == null) {
            return false;
        }

        if (StateHolderProxy.INSTANCE.hasProperty(blockState, LIT_PROPERTY)) {
            Object litValue = StateHolderProxy.INSTANCE.getValue(blockState, LIT_PROPERTY);
            if (Boolean.TRUE.equals(litValue)) {
                return true;
            }
        }

        Key blockId = BlockStateUtils.getBlockOwnerIdFromState(blockState);
        if (isAlwaysLitHeatSource(blockId)) {
            return true;
        }
        // Unlit campfires already failed the LIT_PROPERTY check above.
        if (blockId.equals(CAMPFIRE) || blockId.equals(SOUL_CAMPFIRE)) {
            return false;
        }

        return isCustomHeatSource(blockState);
    }

    private static boolean isAlwaysLitHeatSource(Key blockId) {
        return blockId.equals(MAGMA_BLOCK)
                || blockId.equals(FIRE)
                || blockId.equals(SOUL_FIRE)
                || blockId.equals(LAVA);
    }

    private static boolean isCustomHeatSource(Object blockState) {
        try {
            ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(blockState);
            if (state != null) {
                var litProperty = state.owner().value().getProperty("lit");
                if (litProperty != null) {
                    return Boolean.TRUE.equals(state.get(litProperty));
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
