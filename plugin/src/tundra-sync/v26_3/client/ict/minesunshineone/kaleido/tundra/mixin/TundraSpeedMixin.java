package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.TundraClientPrediction;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class TundraSpeedMixin {
    @Inject(method = "getBlockSpeedFactor", at = @At("HEAD"), cancellable = true)
    private void kaleido$sourceFactor(CallbackInfoReturnable<Float> cir) {
        Float factor = TundraClientPrediction.factor((Entity) (Object) this);
        if (factor != null) cir.setReturnValue(factor);
    }
}
