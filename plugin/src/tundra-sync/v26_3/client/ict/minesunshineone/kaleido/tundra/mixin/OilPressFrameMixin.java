package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.OilPressClient;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin({AvatarRenderState.class, FirstPersonHandsAndItemsRenderState.class})
abstract class OilPressFrameMixin implements OilPressClient.Frame {
    @Unique private float kaleido$pressFrameTime=-1;
    @Unique private final ItemStackRenderState kaleido$pressFrameModel=new ItemStackRenderState();

    @Override public float kaleido$pressTime(){return kaleido$pressFrameTime;}
    @Override public void kaleido$pressTime(float time){kaleido$pressFrameTime=time;}
    @Override public ItemStackRenderState kaleido$pressModel(){return kaleido$pressFrameModel;}
}
