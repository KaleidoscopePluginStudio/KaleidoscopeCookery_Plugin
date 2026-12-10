package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.OilPressClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
abstract class OilPressAvatarExtractMixin {
    @Inject(method="extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",at=@At("TAIL"))
    private void kaleido$extractStrike(Avatar entity,AvatarRenderState vanilla,float partial,CallbackInfo ci){
        var frame=(OilPressClient.Frame)vanilla;frame.kaleido$pressTime(-1);frame.kaleido$pressModel().clear();
        if(!(entity instanceof OilPressClient.Actor actor))return;
        var progress=actor.kaleido$pressFraction(partial);if(progress<0)return;
        frame.kaleido$pressTime(progress);
        var tool=actor.kaleido$pressTool();
        if(!tool.isEmpty())Minecraft.getInstance().getItemModelResolver().updateForLiving(frame.kaleido$pressModel(),tool,ItemDisplayContext.FIXED,entity);
    }
}
