package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.NumbClientPrediction;
import ict.minesunshineone.kaleido.tundra.TundraPredictionWire;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class NumbCrosshairMixin {
    @Unique private boolean kaleido$numbCrosshairPose;

    @Inject(method = "extractCrosshair", at = @At("HEAD"))
    private void kaleido$moveNumbCrosshair(GuiGraphicsExtractor graphics, DeltaTracker delta, CallbackInfo ci) {
        var mc = Minecraft.getInstance();
        kaleido$numbCrosshairPose = mc.options.getCameraType().isFirstPerson() && NumbClientPrediction.active(mc);
        if (!kaleido$numbCrosshairPose) return;
        double angle = TundraPredictionWire.numbAngle(System.nanoTime());
        graphics.pose().pushMatrix().translate(TundraPredictionWire.numbX(angle), TundraPredictionWire.numbY(angle));
    }

    @Inject(method = "extractCrosshair", at = @At("RETURN"))
    private void kaleido$restoreNumbCrosshair(GuiGraphicsExtractor graphics, DeltaTracker delta, CallbackInfo ci) {
        if (kaleido$numbCrosshairPose) graphics.pose().popMatrix();
        kaleido$numbCrosshairPose = false;
    }
}
