package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.OilPressClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItems.class)
abstract class OilPressFirstExtractMixin {
    @Inject(method="extractRenderState",at=@At("TAIL"))
    private void kaleido$extractStrike(LocalPlayer player,float partial,FirstPersonHandsAndItemsRenderState vanilla,CallbackInfo ci){
        var actor=(OilPressClient.Actor)player;var frame=(OilPressClient.Frame)vanilla;
        frame.kaleido$pressTime(-1);frame.kaleido$pressModel().clear();
        float progress=actor.kaleido$pressFraction(partial);
        if(progress<0)return;
        var tool=actor.kaleido$pressTool();if(tool.isEmpty())return;
        Minecraft.getInstance().getItemModelResolver().updateForLiving(frame.kaleido$pressModel(),tool,ItemDisplayContext.FIXED,player);
        frame.kaleido$pressTime(progress);
    }
}
