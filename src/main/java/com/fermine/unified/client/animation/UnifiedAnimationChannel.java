package com.fermine.unified.client.animation;

import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.Keyframe;

public final class UnifiedAnimationChannel {

    private UnifiedAnimationChannel() {}

    public static AnimationChannel create(AnimationChannel.Target target, Keyframe... keyframes) {
        return new AnimationChannel(target, keyframes);
    }

    public static final class Interpolations {

        private Interpolations() {}

        public static final AnimationChannel.Interpolation LINEAR = AnimationChannel.Interpolations.LINEAR;
        public static final AnimationChannel.Interpolation CATMULLROM = AnimationChannel.Interpolations.CATMULLROM;

        public static final AnimationChannel.Interpolation STEP = (out, delta, keyframes, currentIdx, nextIdx, scale) -> {
            var target = keyframes[currentIdx].target();
            out.set(target.x() * scale, target.y() * scale, target.z() * scale);
            return out;
        };

        /**
         * Blockbench-compatible cubic Bézier interpolation with [-0.5, 1.5] overshoot allowance
         * and NaN/Infinity guards.
         */
        public static AnimationChannel.Interpolation BEZIER(
                float rightTime, float rightValue,
                float leftTime, float leftValue
        ) {
            return (out, delta, keyframes, currentIdx, nextIdx, scale) -> {
                var start = keyframes[currentIdx].target();
                var end = keyframes[nextIdx].target();

                float duration = Math.max(0.001F, keyframes[nextIdx].timestamp() - keyframes[currentIdx].timestamp());

                float p1x = Math.max(0.0F, Math.min(1.0F, Math.abs(rightTime) / duration));
                float p2x = Math.max(0.0F, Math.min(1.0F, 1.0F - (Math.abs(leftTime) / duration)));

                float dx = end.x() - start.x();
                float dy = end.y() - start.y();
                float dz = end.z() - start.z();

                float p1yX = clampHandle(rightValue, dx, 0.0F);
                float p2yX = clampHandle(leftValue, dx, 1.0F);

                float p1yY = clampHandle(rightValue, dy, 0.0F);
                float p2yY = clampHandle(leftValue, dy, 1.0F);

                float p1yZ = clampHandle(rightValue, dz, 0.0F);
                float p2yZ = clampHandle(leftValue, dz, 1.0F);

                float t = solveBezierX(p1x, p2x, delta);

                float easedX = evalCubic(0.0F, p1yX, p2yX, 1.0F, t);
                float easedY = evalCubic(0.0F, p1yY, p2yY, 1.0F, t);
                float easedZ = evalCubic(0.0F, p1yZ, p2yZ, 1.0F, t);

                if (Float.isNaN(easedX) || Float.isInfinite(easedX)) easedX = delta;
                if (Float.isNaN(easedY) || Float.isInfinite(easedY)) easedY = delta;
                if (Float.isNaN(easedZ) || Float.isInfinite(easedZ)) easedZ = delta;

                out.set(
                        (start.x() + easedX * dx) * scale,
                        (start.y() + easedY * dy) * scale,
                        (start.z() + easedZ * dz) * scale
                );
                return out;
            };
        }

        private static float clampHandle(float handleOffset, float delta, float base) {
            if (Math.abs(delta) < 0.001F) {
                return base;
            }
            float normalized = handleOffset / delta;
            float raw = (base == 0.0F) ? normalized : (1.0F + normalized);
            // Allow subtle overshoot/anticipation curves while preventing runaway values
            return Math.max(-0.5F, Math.min(1.5F, raw));
        }

        private static float solveBezierX(float p1x, float p2x, float x) {
            if (x <= 0.0F) return 0.0F;
            if (x >= 1.0F) return 1.0F;

            float t = x;
            for (int i = 0; i < 4; i++) {
                float currentX = evalCubic(0.0F, p1x, p2x, 1.0F, t) - x;
                float deriv = evalCubicDerivative(0.0F, p1x, p2x, 1.0F, t);

                if (Math.abs(currentX) < 1e-4F) return t;
                if (Math.abs(deriv) < 1e-6F) break;
                t = Math.max(0.0F, Math.min(1.0F, t - currentX / deriv));
            }

            float t0 = 0.0F, t1 = 1.0F;
            t = x;
            for (int i = 0; i < 8; i++) {
                float currentX = evalCubic(0.0F, p1x, p2x, 1.0F, t) - x;
                if (Math.abs(currentX) < 1e-4F) break;
                if (currentX > 0.0F) {
                    t1 = t;
                } else {
                    t0 = t;
                }
                t = (t0 + t1) * 0.5F;
            }
            return t;
        }

        private static float evalCubic(float p0, float p1, float p2, float p3, float t) {
            float invT = 1.0F - t;
            return invT * invT * invT * p0
                    + 3.0F * invT * invT * t * p1
                    + 3.0F * invT * t * t * p2
                    + t * t * t * p3;
        }

        private static float evalCubicDerivative(float p0, float p1, float p2, float p3, float t) {
            float invT = 1.0F - t;
            return 3.0F * invT * invT * (p1 - p0)
                    + 6.0F * invT * t * (p2 - p1)
                    + 3.0F * t * t * (p3 - p2);
        }
    }
}