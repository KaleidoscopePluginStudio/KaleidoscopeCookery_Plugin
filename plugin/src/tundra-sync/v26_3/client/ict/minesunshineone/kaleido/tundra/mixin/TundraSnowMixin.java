package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.TundraClientPrediction;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.PowderSnowBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PowderSnowBlock.class)
abstract class TundraSnowMixin {
    @Inject(method = "canEntityWalkOnPowderSnow", at = @At("HEAD"), cancellable = true)
    private static void kaleido$effectOnThisEntity(Entity actor, CallbackInfoReturnable<Boolean> cir) {
        if (TundraClientPrediction.hasEffect(actor)) cir.setReturnValue(true);
    }

    @Redirect(method = "canEntityWalkOnPowderSnow", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;is(Lnet/minecraft/tags/TagKey;)Z"))
    private static boolean kaleido$omitPlayerTypeOverlayForOtherPlayers(Entity actor, TagKey<EntityType<?>> tag) {
        // Do not disable the vanilla leather-boots check or a real datapack's Player membership.
        return !TundraClientPrediction.ignoreSyntheticSnow(actor) && actor.is(tag);
    }
}
