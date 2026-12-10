package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.GrassClientPrediction;
import ict.minesunshineone.kaleido.tundra.GrassStealthRenderState;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
abstract class GrassStealthExtractMixin {
    @Inject(method = "extractEntity", at = @At("RETURN"))
    private void kaleido$grassState(Entity actor, float tick, CallbackInfoReturnable<EntityRenderState> ci) {
        if (ci.getReturnValue() instanceof GrassStealthRenderState state)
            state.kaleido$grassHidden(GrassClientPrediction.hidden(actor));
    }
}
