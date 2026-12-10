package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.GrassStealthRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
abstract class GrassStealthStateMixin implements GrassStealthRenderState {
    @Unique private boolean kaleido$grassHidden;
    @Override public boolean kaleido$grassHidden(){ return kaleido$grassHidden; }
    @Override public void kaleido$grassHidden(boolean hidden){ kaleido$grassHidden = hidden; }
}
