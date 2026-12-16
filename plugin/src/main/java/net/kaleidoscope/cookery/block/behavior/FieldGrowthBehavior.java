package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.lib.compat.BlockGrowCompat;
import net.kaleidoscope.lib.recipe.CropSettings;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.CropBlockBehavior;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.core.block.behavior.BonemealableBlock;
import net.momirealms.craftengine.core.block.behavior.RandomTickBlock;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.world.context.UseOnContext;

/** Keep CE's survival and bonemeal rules. A multi-stage natural tick must stop at maturity. */
public final class FieldGrowthBehavior extends BukkitBlockBehavior implements BonemealableBlock, RandomTickBlock {
    private final CropBlockBehavior crop;
    private final int minLight;
    private final double speed;

    public static BukkitBlockBehavior create(BlockDefinition block, ConfigSection section) {
        var rule = CropSettings.of(block);
        var crop = CropBlockBehavior.FACTORY.create(block, rule.growthSection(section));
        if (rule.growth() == 1 && rule.light() < 0 && crop.baseGrowth < 2) return crop;
        return new FieldGrowthBehavior(block, crop, rule);
    }

    private FieldGrowthBehavior(BlockDefinition block, CropBlockBehavior crop, CropSettings.Rule rule) {
        super(block);
        this.crop = crop;
        this.minLight = rule.light(crop.minGrowLight);
        this.speed = Math.min(crop.ageProperty.max - crop.ageProperty.min, crop.growSpeed * rule.growth());
    }

    @Override public boolean canRandomlyTick(ImmutableBlockState state) {
        return speed > 0 && crop.canRandomlyTick(state);
    }

    @Override public void randomTick(Object block, Object[] args) {
        if (speed <= 0) return;
        var state = BlockStateUtils.getNullableCustomBlockState(args[0]);
        if (state == null || state.owner().value() != blockDefinition || crop.isMaxAge(state)) return;
        int light = CropBlockBehavior.getRawBrightness(args[1], args[2]);
        if (light < minLight || light > crop.maxGrowLight) return;
        int step = CropSettings.scale(1, speed);
        if (step == 0) return;
        int after = Math.min(crop.ageProperty.max, crop.getAge(state) + step);
        BlockGrowCompat.handleBlockGrowEvent(args[1], args[2],
                state.with(crop.ageProperty, after).customBlockState().minecraftState(), UpdateFlags.UPDATE_CLIENTS);
    }

    @Override public boolean canSurvive(Object block, Object[] args) { return crop.canSurvive(block, args); }
    @Override public boolean isValidBonemealTarget(Object block, Object[] args) { return crop.isValidBonemealTarget(block, args); }
    @Override public boolean isBonemealSuccess(Object block, Object[] args) { return crop.isBonemealSuccess(block, args); }
    @Override public void performBonemeal(Object block, Object[] args) { crop.performBonemeal(block, args); }
    @Override public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        return crop.useOnBlock(context, state);
    }
}
