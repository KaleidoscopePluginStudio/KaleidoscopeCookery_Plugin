package ict.minesunshineone.kaleido.tundra.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import ict.minesunshineone.kaleido.tundra.OilPressClient;
import ict.minesunshineone.kaleido.tundra.OilPressMotion;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class OilPressThirdToolMixin {
    @Inject(method="submitArmWithItem",at=@At("HEAD"),cancellable=true)
    private void kaleido$independentTool(ArmedEntityRenderState vanilla,ItemStackRenderState item,ItemStack stack,HumanoidArm arm,
                                        PoseStack pose,SubmitNodeCollector nodes,int light,CallbackInfo ci){
        if(arm!=vanilla.mainArm||!(vanilla instanceof OilPressClient.Frame frame)||frame.kaleido$pressTime()<0||frame.kaleido$pressModel().isEmpty())return;
        OilPressClient.submit(OilPressMotion.thirdPerson(frame.kaleido$pressTime(),arm==HumanoidArm.RIGHT),frame.kaleido$pressModel(),pose,nodes,light,vanilla.outlineColor);
        ci.cancel();
    }
}
