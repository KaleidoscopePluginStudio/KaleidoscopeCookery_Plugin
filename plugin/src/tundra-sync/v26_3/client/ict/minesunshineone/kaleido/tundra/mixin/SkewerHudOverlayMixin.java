package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.SkewerHudOverlay;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class SkewerHudOverlayMixin {
    @Inject(method="extractItemHotbar",at=@At("RETURN"))
    private void kaleido$extractSkewer(GuiGraphicsExtractor graphics,DeltaTracker delta,CallbackInfo ci){
        SkewerHudOverlay.extract(graphics,delta);
    }
}
