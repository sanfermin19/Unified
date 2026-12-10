package com.fermine.unified.client.animation;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.AnimationState;

public class SmoothAnimationState extends AnimationState {

    private static final float STOP_THRESHOLD = 0.001F;

    public float prevFactor;
    public float factor;
    public final float lerpSpeed;

    public SmoothAnimationState() {
        this(0.5F);
    }

    public SmoothAnimationState(float lerpSpeed) {
        this.lerpSpeed = lerpSpeed;
    }

    @Override
    public void animateWhen(boolean condition, int tickCount) {
        float target = condition ? 1.0F : 0.0F;
        this.prevFactor = this.factor;
        this.factor += (target - this.factor) * this.lerpSpeed;
        this.factor = Mth.clamp(this.factor, 0.0F, 1.0F);

        if (condition) {
            this.startIfStopped(tickCount);
        } else if (this.factor < STOP_THRESHOLD) {
            this.stop(); // Stops tracking time cleanly when factor reaches 0
        }
    }

    /**
     * Force-starts an action animation, resetting keyframe time to 0.0s.
     */
    public void restart(int tickCount) {
        this.stop();
        this.start(tickCount);
        this.factor = 1.0F;
        this.prevFactor = 0.0F;
    }

    public float factor(float partialTicks) {
        return Mth.lerp(Mth.clamp(partialTicks, 0.0F, 1.0F), this.prevFactor, this.factor);
    }

    public float getFactor() { return this.factor; }
    public float getPrevFactor() { return this.prevFactor; }
    public float getLerpSpeed() { return this.lerpSpeed; }
}