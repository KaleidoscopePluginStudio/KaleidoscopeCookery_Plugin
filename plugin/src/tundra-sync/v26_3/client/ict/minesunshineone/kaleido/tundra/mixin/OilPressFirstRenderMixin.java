package ict.minesunshineone.kaleido.tundra.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import ict.minesunshineone.kaleido.tundra.OilPressClient;
import ict.minesunshineone.kaleido.tundra.OilPressMotion;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class OilPressFirstRenderMixin {
    @Inject(method="submitArmWithItem",at=@At("HEAD"),cancellable=true)
    private void kaleido$submitStrike(PlayerRenderState player,FirstPersonHandsAndItemsRenderState vanilla,float partial,float pitch,
                                      InteractionHand hand,float swing,ItemStack held,float equip,PoseStack pose,SubmitNodeCollector nodes,int light,CallbackInfo ci){
        var frame=(OilPressClient.Frame)vanilla;
        if(frame.kaleido$pressTime()<0||frame.kaleido$pressModel().isEmpty())return;
        if(hand==InteractionHand.MAIN_HAND)
            OilPressClient.submit(OilPressMotion.firstPerson(frame.kaleido$pressTime()),frame.kaleido$pressModel(),pose,nodes,light,0);
        // Original replaces the independent first-person tool and suppresses both ordinary hands.
        ci.cancel();
    }
}
