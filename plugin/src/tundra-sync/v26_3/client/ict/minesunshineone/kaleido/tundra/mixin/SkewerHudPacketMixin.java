package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.SkewerHudOverlay;
import ict.minesunshineone.kaleido.tundra.SkewerLocalAudio;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class SkewerHudPacketMixin {
    @Redirect(method="setActionBarText",at=@At(value="INVOKE",target="Lnet/minecraft/client/gui/Hud;setOverlayMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void kaleido$separateSkewerHud(Hud hud, Component text,boolean animated){
        if(!SkewerHudOverlay.receive((ClientPacketListener)(Object)this,text))hud.setOverlayMessage(text,animated);
    }
    @Inject(method="handleRemoveEntities",at=@At("RETURN"))
    private void kaleido$stopRemovedSkewerAudio(ClientboundRemoveEntitiesPacket packet,CallbackInfo ci){
        SkewerLocalAudio.remove(packet.entityIds());
    }
}
