package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.TundraTrackedPayload;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.ArrayList;
import java.util.List;

@Mixin(ClientboundCustomPayloadPacket.class)
abstract class TundraPayloadCodecMixin {
    @ModifyArg(method = "<clinit>", index = 1, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;codec(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$FallbackProvider;Ljava/util/List;)Lnet/minecraft/network/codec/StreamCodec;"))
    private static List<CustomPacketPayload.TypeAndCodec<? super RegistryFriendlyByteBuf, ?>> kaleido$gameplayCodec(
            List<CustomPacketPayload.TypeAndCodec<? super RegistryFriendlyByteBuf, ?>> vanilla) {
        List<CustomPacketPayload.TypeAndCodec<? super RegistryFriendlyByteBuf, ?>> types = new ArrayList<>(vanilla);
        types.add(new CustomPacketPayload.TypeAndCodec<>(TundraTrackedPayload.TYPE, TundraTrackedPayload.CODEC));
        types.add(new CustomPacketPayload.TypeAndCodec<>(TundraTrackedPayload.GRASS_TYPE, TundraTrackedPayload.GRASS_CODEC));
        types.add(new CustomPacketPayload.TypeAndCodec<>(TundraTrackedPayload.NUMB_TYPE, TundraTrackedPayload.NUMB_CODEC));
        types.add(new CustomPacketPayload.TypeAndCodec<>(TundraTrackedPayload.TIPSY_TYPE, TundraTrackedPayload.TIPSY_CODEC));
        types.add(new CustomPacketPayload.TypeAndCodec<>(TundraTrackedPayload.WET_FLOOR_PAINTING, TundraTrackedPayload.WET_FLOOR_PAINTING_CODEC));
        types.add(new CustomPacketPayload.TypeAndCodec<>(TundraTrackedPayload.PAINTING_SHAPES, TundraTrackedPayload.PAINTING_SHAPES_CODEC));
        types.add(new CustomPacketPayload.TypeAndCodec<>(TundraTrackedPayload.OIL_PRESS, TundraTrackedPayload.OIL_PRESS_CODEC));
        return types;
    }
}
