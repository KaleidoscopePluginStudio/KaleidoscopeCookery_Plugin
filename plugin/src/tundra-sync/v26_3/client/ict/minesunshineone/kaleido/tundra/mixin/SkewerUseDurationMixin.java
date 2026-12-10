package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.AlternateSkewerClock;
import ict.minesunshineone.kaleido.tundra.SkewerClockState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
abstract class SkewerUseDurationMixin {
    @Inject(method="getUseDuration",at=@At("RETURN"),cancellable=true)
    private void kaleido$nativeSkewerDuration(LivingEntity actor,CallbackInfoReturnable<Integer> ci){
        if(actor instanceof SkewerClockState clock && clock.kaleido$alternateSkewerClock((ItemStack)(Object)this)
                && ci.getReturnValueI()==AlternateSkewerClock.DEFAULT_TICKS)
            ci.setReturnValue(AlternateSkewerClock.ALTERNATE_TICKS);
    }
}
