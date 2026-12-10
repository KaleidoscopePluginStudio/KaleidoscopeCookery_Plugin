package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.TipsyClientPrediction;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class DrinkCameraMixin {
    @Shadow @Final private static Vector3fc UP;
    @Shadow @Final private static Vector3fc LEFT;
    @Shadow @Final private Quaternionf rotation;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    @Shadow private int matrixPropertiesDirty;

    @Shadow public abstract float getCameraEntityPartialTicks(DeltaTracker time);

    @Inject(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER))
    private void kaleido$sourceDrinkCamera(DeltaTracker time, CallbackInfo ci) {
        // Vanilla alignment resets the quaternion each frame. Add only camera-local roll, before native culling/view matrices.
        float degrees = TipsyClientPrediction.roll(this.getCameraEntityPartialTicks(time));
        if (degrees == 0) {
            return;
        }
        this.rotation.rotateZ(-degrees * ((float) Math.PI / 180f));
        UP.rotate(this.rotation, this.up);
        LEFT.rotate(this.rotation, this.left);
        this.matrixPropertiesDirty |= 3;
    }
}
