package com.fermine.unified.client.model;

import com.fermine.unified.client.animation.SmoothAnimationState;
import com.fermine.unified.client.animation.molang.MolangRuntime;
import com.fermine.unified.entity.ProceduralEntity;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

public abstract class UnifiedAnimatedModel<T extends LivingEntity> extends HierarchicalModel<T> {

    private final Vector3f localAnimationCache = new Vector3f();

    @Nullable
    private Map<String, ModelPart> cachedPartMap;

    protected static final float IDLE_FADE_SCALE = 2.5F;
    protected static final float ACTIVE_THRESHOLD = 0.05F;

    public UnifiedAnimatedModel() {
        super();
    }

    public UnifiedAnimatedModel(Function<ResourceLocation, RenderType> renderType) {
        super(renderType);
    }

    @Override
    public void setupAnim(T entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        this.root().getAllParts().forEach(ModelPart::resetPose);

        float partialTicks = ageInTicks - entity.tickCount;

        MolangRuntime.Context.set(
                entity,
                ageInTicks / 20.0F,
                ageInTicks,
                limbSwing,
                limbSwingAmount,
                netHeadYaw,
                headPitch
        );

        // 1. Keyframe & MoLang animation channels
        this.setupAnimations(entity, limbSwing, limbSwingAmount, ageInTicks, partialTicks, netHeadYaw, headPitch);

        // 2. Procedural IK / terrain stance / tail spring pass strictly AFTER keyframes
        this.applyProcedural(entity, limbSwing, limbSwingAmount, ageInTicks, partialTicks, netHeadYaw, headPitch);
    }

    protected abstract void setupAnimations(T entity, float limbSwing, float limbSwingAmount, float ageInTicks, float partialTicks, float netHeadYaw, float headPitch);

    protected void applyProcedural(T entity, float limbSwing, float limbSwingAmount, float ageInTicks, float partialTick, float netHeadYaw, float headPitch) {
        if (entity instanceof ProceduralEntity procedural) {
            var solver = procedural.getProceduralSolver();
            if (solver != null) {
                solver.applyToModel(getPartMap(), partialTick);
            }
        }
    }

    protected Map<String, ModelPart> getPartMap() {
        if (this.cachedPartMap == null) {
            Map<String, ModelPart> map = new HashMap<>();
            collectParts(this.root(), map);
            this.cachedPartMap = Collections.unmodifiableMap(map);
        }
        return this.cachedPartMap;
    }

    private static void collectParts(ModelPart part, Map<String, ModelPart> out) {
        part.children.forEach((name, child) -> {
            out.put(name, child);
            collectParts(child, out);
        });
    }

    @Override
    protected void applyStatic(AnimationDefinition definition) {
        KeyframeAnimations.animate(this, definition, 0L, 1.0F, this.localAnimationCache);
    }

    protected void animateSmooth(SmoothAnimationState state, AnimationDefinition definition, float ageInTicks, float partialTicks) {
        this.animateSmooth(state, definition, ageInTicks, partialTicks, 1.0F);
    }

    protected void animateSmooth(SmoothAnimationState state, AnimationDefinition definition, float ageInTicks, float partialTicks, float speed) {
        float factor = state.factor(partialTicks);
        if (factor <= ACTIVE_THRESHOLD) return;
        state.updateTime(ageInTicks, speed);
        KeyframeAnimations.animate(this, definition, state.getAccumulatedTime(), factor, this.localAnimationCache);
    }

    protected void animateWalkSmooth(SmoothAnimationState state, AnimationDefinition definition, float limbSwing, float limbSwingAmount, float partialTicks) {
        this.animateWalkSmooth(state, definition, limbSwing, limbSwingAmount, 1.5F, 2.5F, partialTicks);
    }

    protected void animateWalkSmooth(SmoothAnimationState state, AnimationDefinition definition, float limbSwing, float limbSwingAmount, float maxAnimationSpeed, float animationScaleFactor, float partialTicks) {
        float factor = state.factor(partialTicks);
        if (factor <= ACTIVE_THRESHOLD || limbSwingAmount <= 0.0F) return;
        long time = (long) (limbSwing * 50.0F * maxAnimationSpeed);
        float scale = Math.min(limbSwingAmount * animationScaleFactor, 1.0F) * factor;
        KeyframeAnimations.animate(this, definition, time, scale, this.localAnimationCache);
    }

    protected void animateIdleSmooth(SmoothAnimationState state, AnimationDefinition definition, float ageInTicks, float partialTicks, float limbSwingAmount) {
        this.animateIdleSmooth(state, definition, ageInTicks, partialTicks, limbSwingAmount, IDLE_FADE_SCALE, 1.0F);
    }

    protected void animateIdleSmooth(SmoothAnimationState state, AnimationDefinition definition, float ageInTicks, float partialTicks, float limbSwingAmount, float animationScaleFactor, float speed) {
        float factor = state.factor(partialTicks) * (1.0F - Math.min(limbSwingAmount * animationScaleFactor, 1.0F));
        if (factor <= ACTIVE_THRESHOLD) return;
        state.updateTime(ageInTicks, speed);
        KeyframeAnimations.animate(this, definition, state.getAccumulatedTime(), factor, this.localAnimationCache);
    }

    protected void rotatePart(ModelPart part, float xRot, float yRot, float zRot) {
        part.xRot += xRot;
        part.yRot += yRot;
        part.zRot += zRot;
    }

    protected void applyProceduralRotation(ModelPart part, float xRot, float yRot, float zRot, float weight) {
        part.xRot += xRot * weight;
        part.yRot += yRot * weight;
        part.zRot += zRot * weight;
    }
}