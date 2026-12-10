package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.OilPressClient;
import ict.minesunshineone.kaleido.tundra.OilPressMotion;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
abstract class OilPressArmsMixin {
    @Shadow @Final public ModelPart leftArm;
    @Shadow @Final public ModelPart rightArm;

    @Inject(method="setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",at=@At("TAIL"))
    private void kaleido$strikeArms(HumanoidRenderState vanilla,CallbackInfo ci){
        if(!(vanilla instanceof OilPressClient.Frame frame)||frame.kaleido$pressTime()<0)return;
        rightArm.xRot=leftArm.xRot=OilPressMotion.arm(frame.kaleido$pressTime(),rightArm.xRot);
        rightArm.yRot=-.16F;leftArm.yRot=.16F;rightArm.zRot=.08F;leftArm.zRot=-.08F;
    }
}
