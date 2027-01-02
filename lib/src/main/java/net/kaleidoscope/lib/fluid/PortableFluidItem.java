package net.kaleidoscope.lib.fluid;

import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.UseOnContext;

/**
 * Optional CE item capability for machines which handle sneak-clicks themselves.
 * The machine resolves its actual root and checks access before forwarding the interaction.
 */
public interface PortableFluidItem {
    InteractionResult transferToPort(UseOnContext context, BlockPos root, FluidPort port);

    static PortableFluidItem sneaking(UseOnContext context) {
        if (context.getPlayer() == null || !context.getPlayer().isSecondaryUseActive() || context.getItem().isEmpty()) return null;
        return context.getItem().getBehavior().map(behavior -> behavior.getFirst(PortableFluidItem.class)).orElse(null);
    }
}
