package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.GrassClientPrediction;
import ict.minesunshineone.kaleido.tundra.NumbClientPrediction;
import ict.minesunshineone.kaleido.tundra.OilPressClient;
import ict.minesunshineone.kaleido.tundra.PaintingShapeConnection;
import ict.minesunshineone.kaleido.tundra.TipsyClientPrediction;
import ict.minesunshineone.kaleido.tundra.TundraClientPrediction;
import ict.minesunshineone.kaleido.tundra.TundraTrackedPayload;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class TundraTagsMixin implements PaintingShapeConnection {
    @Unique
    private int kaleido$paintingMask;
    @Unique
    private boolean kaleido$hasPaintingMask;

    @Override
    public int kaleido$paintingShapeMask() {
        return this.kaleido$paintingMask;
    }

    @Inject(method = "handleUpdateTags", at = @At("RETURN"))
    private void kaleido$receive(ClientboundUpdateTagsPacket packet, CallbackInfo ci) {
        TundraClientPrediction.receive((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleCustomPayload(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V", at = @At("HEAD"), cancellable = true)
    private void kaleido$receiveTracked(CustomPacketPayload payload, CallbackInfo ci) {
        if (payload instanceof TundraTrackedPayload tracked) {
            ClientPacketListener listener = (ClientPacketListener) (Object) this;
            if (tracked.type() == TundraTrackedPayload.GRASS_TYPE) {
                GrassClientPrediction.receive(listener, tracked.data());
            } else if (tracked.type() == TundraTrackedPayload.NUMB_TYPE) {
                NumbClientPrediction.receive(listener, tracked.data());
            } else if (tracked.type() == TundraTrackedPayload.TIPSY_TYPE) {
                TipsyClientPrediction.receive(listener, tracked.data());
            } else if (tracked.type() == TundraTrackedPayload.OIL_PRESS) {
                OilPressClient.receive(listener, tracked.data());
            } else if (tracked.type() == TundraTrackedPayload.PAINTING_SHAPES) {
                byte[] body = tracked.data();
                this.kaleido$hasPaintingMask = true;
                this.kaleido$paintingMask = body != null && body.length == 1 && (body[0] & ~0x3f) == 0 ? body[0] : 0;
            } else if (tracked.type() == TundraTrackedPayload.WET_FLOOR_PAINTING) {
                byte[] body = tracked.data();
                if (!this.kaleido$hasPaintingMask) {
                    this.kaleido$paintingMask = body != null && body.length == 1 && body[0] == 1 ? 1 : 0;
                }
            } else {
                TundraClientPrediction.receiveTracked(listener, tracked.data());
            }
            ci.cancel();
        }
    }

    @Inject(method = "handleRemoveEntities", at = @At("RETURN"))
    private void kaleido$forget(ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        ClientPacketListener listener = (ClientPacketListener) (Object) this;
        packet.entityIds().forEach((int id) -> {
            TundraClientPrediction.forget(listener, id);
            TipsyClientPrediction.forget(listener, id);
            GrassClientPrediction.forget(listener, id);
        });
    }
}
