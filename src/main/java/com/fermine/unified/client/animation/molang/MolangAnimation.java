package com.fermine.unified.client.animation.molang;

import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.Keyframe;
import org.joml.Vector3f;

public class MolangAnimation {

    /**
     * Direct interpolation channel that evaluates MoLang keyframe vectors on each render tick.
     */
    public static final AnimationChannel.Interpolation MOLANG_DIRECT =
            (destResult, delta, keyframes, startIdx, endIdx, scale) -> {
                Vector3f dynamicVec = keyframes[startIdx].target();
                destResult.set(dynamicVec.x() * scale, dynamicVec.y() * scale, dynamicVec.z() * scale);
                return destResult;
            };

    public static Keyframe[] continuousRotation(String x, String y, String z) {
        return createChannel(new Vector(x, y, z, true));
    }

    public static Keyframe[] continuousPosition(String x, String y, String z) {
        return createChannel(new Vector(x, y, z, false));
    }

    public static Keyframe[] continuousScale(String x, String y, String z) {
        return createChannel(new Vector(x, y, z, false));
    }

    private static Keyframe[] createChannel(Vector vector) {
        return new Keyframe[] {
                new Keyframe(0.0F, vector, MOLANG_DIRECT),
                new Keyframe(1.0F, vector, MOLANG_DIRECT)
        };
    }

    // Dynamic JOML Vector Wrapper
    public static class Vector extends Vector3f {
        private final MolangExpression compiledX;
        private final MolangExpression compiledY;
        private final MolangExpression compiledZ;
        private final boolean isRotation;

        public Vector(String exprX, String exprY, String exprZ, boolean isRotation) {
            this.isRotation = isRotation;
            this.compiledX = MolangRuntime.parse(exprX);
            this.compiledY = MolangRuntime.parse(exprY);
            this.compiledZ = MolangRuntime.parse(exprZ);
        }

        // Direct MoLang degree output
        public float degreesX() { return compiledX.eval(MolangRuntime.Context.get()); }
        public float degreesY() { return compiledY.eval(MolangRuntime.Context.get()); }
        public float degreesZ() { return compiledZ.eval(MolangRuntime.Context.get()); }

        // Converts to Radians for direct ModelPart assignment (xRot, yRot, zRot)
        @Override
        public float x() {
            float val = degreesX();
            return isRotation ? (float) Math.toRadians(-val) : val;
        }

        @Override
        public float y() {
            float val = degreesY();
            return isRotation ? (float) Math.toRadians(-val) : val;
        }

        @Override
        public float z() {
            float val = degreesZ();
            return isRotation ? (float) Math.toRadians(val) : val;
        }
    }
}