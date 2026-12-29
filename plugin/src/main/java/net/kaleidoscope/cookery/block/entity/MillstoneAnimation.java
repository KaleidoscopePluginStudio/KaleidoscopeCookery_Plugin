package net.kaleidoscope.cookery.block.entity;

import org.joml.Quaternionf;
import org.joml.Vector3f;

final class MillstoneAnimation {

    private MillstoneAnimation() {
    }

    static float baseYawRad(float yRotDeg) {
        return (float) Math.toRadians(-yRotDeg - 90);
    }

    // All stored angles are local to the furniture. The displayed arm runs along local +Z.
    static float armYaw(float baseYawRad, float angleY) {
        return baseYawRad + (float) Math.toRadians(angleY);
    }

    static Quaternionf armRotation(float baseYawRad, float angleY) {
        return new Quaternionf().rotateY(armYaw(baseYawRad, angleY));
    }

    static Vector3f stoneTranslation(float baseYawRad, float angleY) {
        // The roller's 6 px radius rests on the 15 px center of the mill.
        return new Vector3f(0f, 21 / 16f, 0.5f).rotateY(armYaw(baseYawRad, angleY));
    }

    static Quaternionf stoneRotation(float baseYawRad, float angleY) {
        return armRotation(baseYawRad, angleY).rotateZ((float) Math.toRadians(angleY) * 6.0f);
    }

    // 研磨槽 八个槽沿环形均布并朝内倾斜
    static Vector3f grindTranslation(int slot) {
        float rad = (float) Math.toRadians(slot * 45f);
        return new Vector3f(0.6f, 14 / 16f, 0f).rotateY(rad);
    }

    static Quaternionf grindRotation(int slot) {
        float rad = (float) Math.toRadians(slot * 45f);
        return new Quaternionf().rotateY(rad).rotateX((float) Math.toRadians(-80));
    }
}
