package com.fermine.unified.client.animation.procedural;

import com.fermine.unified.Unified;
import com.fermine.unified.entity.ProceduralEntity;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Client-side procedural terrain stance, leg raycast solver, and spring-mass tail chain physics.
 * Based on TerrainLegSolver math from Naturalist (Starfish Studios, MIT License).
 */
@EventBusSubscriber(modid = Unified.MODID, value = Dist.CLIENT)
public class ProceduralSolver {

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide() && entity instanceof ProceduralEntity proceduralEntity) {
            ProceduralSolver solver = proceduralEntity.getProceduralSolver();
            if (solver != null) {
                solver.update(entity);
            }
        }
    }

    public enum LegSide { LEFT, RIGHT }
    public enum LegPosition { FRONT, BACK }

    public static class ChainConfig {
        private final String legBoneName;
        private final String targetBodyBoneName;
        private final LegSide side;
        private final LegPosition position;

        private final float forwardOffset;
        private final float sideOffset;

        private float minLegPitchRad = (float) Math.toRadians(-15.0);
        private float maxLegPitchRad = (float) Math.toRadians(15.0);
        private float minLegYPixels = -6.0f;
        private float maxLegYPixels = 6.0f;

        public ChainConfig(String legBoneName, String targetBodyBoneName, LegSide side, LegPosition position, float sideOffset, float forwardOffset) {
            this.legBoneName = legBoneName;
            this.targetBodyBoneName = targetBodyBoneName;
            this.side = side;
            this.position = position;
            this.sideOffset = sideOffset;
            this.forwardOffset = forwardOffset;
        }

        public ChainConfig clampLegRotation(float minPitchDeg, float maxPitchDeg) {
            this.minLegPitchRad = (float) Math.toRadians(minPitchDeg);
            this.maxLegPitchRad = (float) Math.toRadians(maxPitchDeg);
            return this;
        }

        public ChainConfig clampLegTranslation(float minPixels, float maxPixels) {
            this.minLegYPixels = minPixels;
            this.maxLegYPixels = maxPixels;
            return this;
        }

        public String getLegBoneName() { return legBoneName; }
        public String getTargetBodyBoneName() { return targetBodyBoneName; }
        public LegSide getSide() { return side; }
        public LegPosition getPosition() { return position; }
        public float getSideOffset() { return sideOffset; }
        public float getForwardOffset() { return forwardOffset; }
        public float getMinLegPitchRad() { return minLegPitchRad; }
        public float getMaxLegPitchRad() { return maxLegPitchRad; }
        public float getMinLegYPixels() { return minLegYPixels; }
        public float getMaxLegYPixels() { return maxLegYPixels; }
    }

    public static class TailConfig {
        private final List<String> boneNames;
        private float stiffness = 0.25f;
        private float damping = 0.65f;
        private float yawInertia = 0.4f;
        private float pitchInertia = 0.5f;

        public TailConfig(List<String> boneNames) {
            this.boneNames = boneNames;
        }

        public TailConfig setStiffness(float stiffness) {
            this.stiffness = stiffness;
            return this;
        }

        public TailConfig setDamping(float damping) {
            this.damping = damping;
            return this;
        }

        public TailConfig setInertia(float yawInertia, float pitchInertia) {
            this.yawInertia = yawInertia;
            this.pitchInertia = pitchInertia;
            return this;
        }

        public List<String> getBoneNames() { return boneNames; }
        public float getStiffness() { return stiffness; }
        public float getDamping() { return damping; }
        public float getYawInertia() { return yawInertia; }
        public float getPitchInertia() { return pitchInertia; }
    }

    public static class Builder {
        private final List<ChainConfig> chains = new ArrayList<>();
        private final List<TailConfig> tailConfigs = new ArrayList<>();
        private String headBoneName = null;
        private float legStrength = 1.0f;
        private float pitchStrength = 1.0f;
        private float rollStrength = 0.5f;

        private float minPitchRad = (float) Math.toRadians(-18.0);
        private float maxPitchRad = (float) Math.toRadians(18.0);
        private float minRollRad = (float) Math.toRadians(-10.0);
        private float maxRollRad = (float) Math.toRadians(10.0);

        private float minHeadPitchRad = (float) Math.toRadians(-20.0);
        private float maxHeadPitchRad = (float) Math.toRadians(20.0);

        private float minBodyYPixels = -6.0f;
        private float maxBodyYPixels = 4.0f;

        private float raycastUp = 1.2f;
        private float raycastDown = 2.0f;

        public ChainConfig addChain(String legBoneName, String targetBodyBoneName, LegSide side, LegPosition position, float sideOffset, float forwardOffset) {
            ChainConfig config = new ChainConfig(legBoneName, targetBodyBoneName, side, position, sideOffset, forwardOffset);
            this.chains.add(config);
            return config;
        }

        public TailConfig addTailChain(List<String> tailBoneNames) {
            TailConfig config = new TailConfig(tailBoneNames);
            this.tailConfigs.add(config);
            return config;
        }

        public Builder stabilizeHead(String headBoneName) {
            this.headBoneName = headBoneName;
            return this;
        }

        public Builder setStrengths(float legStrength, float pitchStrength, float rollStrength) {
            this.legStrength = legStrength;
            this.pitchStrength = pitchStrength;
            this.rollStrength = rollStrength;
            return this;
        }

        public Builder clampStanceRotation(float minPitchDeg, float maxPitchDeg, float minRollDeg, float maxRollDeg) {
            this.minPitchRad = (float) Math.toRadians(minPitchDeg);
            this.maxPitchRad = (float) Math.toRadians(maxPitchDeg);
            this.minRollRad = (float) Math.toRadians(minRollDeg);
            this.maxRollRad = (float) Math.toRadians(maxRollDeg);
            return this;
        }

        public Builder clampHeadRotation(float minHeadPitchDeg, float maxHeadPitchDeg) {
            this.minHeadPitchRad = (float) Math.toRadians(minHeadPitchDeg);
            this.maxHeadPitchRad = (float) Math.toRadians(maxHeadPitchDeg);
            return this;
        }

        public Builder clampBodyTranslation(float minPixels, float maxPixels) {
            this.minBodyYPixels = minPixels;
            this.maxBodyYPixels = maxPixels;
            return this;
        }

        public Builder setRaycastRange(float raycastUp, float raycastDown) {
            this.raycastUp = raycastUp;
            this.raycastDown = raycastDown;
            return this;
        }

        public ProceduralSolver build() {
            return new ProceduralSolver(
                    chains, tailConfigs, headBoneName, legStrength, pitchStrength, rollStrength,
                    minPitchRad, maxPitchRad, minRollRad, maxRollRad, minHeadPitchRad, maxHeadPitchRad,
                    minBodyYPixels, maxBodyYPixels, raycastUp, raycastDown
            );
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Leg {
        public final ChainConfig config;
        public float prevHeight;
        public float height;
        private float cachedTargetHeight;

        public Leg(ChainConfig config) {
            this.config = config;
        }

        public float getHeight(float partialTick) {
            return Mth.lerp(partialTick, this.prevHeight, this.height);
        }

        public void update(Entity entity, float raycastUp, float raycastDown) {
            this.prevHeight = this.height;

            // Throttle block raycasts to every 2 ticks (staggered by entity ID) while smoothing every tick
            if (((entity.tickCount + entity.getId()) & 1) == 0) {
                float bodyYaw = (entity instanceof LivingEntity living)
                        ? Mth.rotLerp(0.5f, living.yBodyRotO, living.yBodyRot)
                        : entity.getYRot();
                float yawRad = (float) Math.toRadians(-bodyYaw);

                double worldX = config.getSideOffset() * Math.cos(yawRad) - config.getForwardOffset() * Math.sin(yawRad);
                double worldZ = config.getSideOffset() * Math.sin(yawRad) + config.getForwardOffset() * Math.cos(yawRad);

                Vec3 rayStart = entity.position().add(worldX, raycastUp, worldZ);
                Vec3 rayEnd = entity.position().add(worldX, -raycastDown, worldZ);

                BlockHitResult hit = entity.level().clip(new ClipContext(
                        rayStart, rayEnd,
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        entity
                ));

                this.cachedTargetHeight = (hit.getType() == HitResult.Type.BLOCK)
                        ? (float) (hit.getLocation().y - entity.getY())
                        : 0.0f;
            }

            this.height += (this.cachedTargetHeight - this.height) * 0.15f;
        }
    }

    public static class TailNode {
        public final String boneName;
        public float prevPitch, pitch;
        public float prevYaw, yaw;
        public float pitchVelocity, yawVelocity;

        public TailNode(String boneName) {
            this.boneName = boneName;
        }

        public float getPitch(float partialTick) {
            return Mth.lerp(partialTick, prevPitch, pitch);
        }

        public float getYaw(float partialTick) {
            return Mth.lerp(partialTick, prevYaw, yaw);
        }
    }

    public static class TailSolver {
        public final TailConfig config;
        public final List<TailNode> nodes = new ArrayList<>();

        public TailSolver(TailConfig config) {
            this.config = config;
            for (String name : config.getBoneNames()) {
                nodes.add(new TailNode(name));
            }
        }

        public void update(float yawDelta, float pitchDelta) {
            for (int i = 0; i < nodes.size(); i++) {
                TailNode node = nodes.get(i);
                node.prevPitch = node.pitch;
                node.prevYaw = node.yaw;

                float depthFactor = 1.0f + (i * 0.35f);
                float targetYawForce = -yawDelta * config.getYawInertia() * depthFactor;
                float targetPitchForce = -pitchDelta * config.getPitchInertia() * depthFactor;

                float pitchAccel = (-config.getStiffness() * node.pitch) - (config.getDamping() * node.pitchVelocity) + targetPitchForce;
                node.pitchVelocity += pitchAccel;
                node.pitch += node.pitchVelocity;

                float yawAccel = (-config.getStiffness() * node.yaw) - (config.getDamping() * node.yawVelocity) + targetYawForce;
                node.yawVelocity += yawAccel;
                node.yaw += node.yawVelocity;
            }
        }
    }

    private final List<ChainConfig> chains;
    private final List<Leg> legs = new ArrayList<>();
    private final List<TailSolver> tails = new ArrayList<>();
    private final String headBoneName;

    private final float legStrength;
    private final float pitchStrength;
    private final float rollStrength;

    private final float minPitchRad;
    private final float maxPitchRad;
    private final float minRollRad;
    private final float maxRollRad;
    private final float minHeadPitchRad;
    private final float maxHeadPitchRad;

    private final float minBodyYPixels;
    private final float maxBodyYPixels;

    private final float raycastUp;
    private final float raycastDown;

    public float renderPitch;
    public float renderRoll;

    private float prevBodyYaw = 0.0f;
    private float prevRenderPitch = 0.0f;

    private float maxForwardDistance = 1.0f;
    private float maxSideDistance = 1.0f;

    private final Set<String> disabledParts = new HashSet<>();
    private float ikWeight = 1.0f;

    private ProceduralSolver(
            List<ChainConfig> chains, List<TailConfig> tailConfigs, String headBoneName,
            float legStrength, float pitchStrength, float rollStrength,
            float minPitchRad, float maxPitchRad, float minRollRad, float maxRollRad,
            float minHeadPitchRad, float maxHeadPitchRad,
            float minBodyYPixels, float maxBodyYPixels,
            float raycastUp, float raycastDown
    ) {
        this.chains = chains;
        this.headBoneName = headBoneName;
        this.legStrength = legStrength;
        this.pitchStrength = pitchStrength;
        this.rollStrength = rollStrength;
        this.minPitchRad = minPitchRad;
        this.maxPitchRad = maxPitchRad;
        this.minRollRad = minRollRad;
        this.maxRollRad = maxRollRad;
        this.minHeadPitchRad = minHeadPitchRad;
        this.maxHeadPitchRad = maxHeadPitchRad;
        this.minBodyYPixels = minBodyYPixels;
        this.maxBodyYPixels = maxBodyYPixels;
        this.raycastUp = raycastUp;
        this.raycastDown = raycastDown;

        for (ChainConfig config : chains) {
            this.legs.add(new Leg(config));
        }
        for (TailConfig config : tailConfigs) {
            this.tails.add(new TailSolver(config));
        }

        calculateDistances();
    }

    public ProceduralSolver stopProcedural(List<String> partNames) {
        this.disabledParts.addAll(partNames);
        return this;
    }

    public ProceduralSolver resumeProcedural(List<String> partNames) {
        partNames.forEach(this.disabledParts::remove);
        return this;
    }

    public ProceduralSolver setIkWeight(float weight) {
        this.ikWeight = Mth.clamp(weight, 0.0f, 1.0f);
        return this;
    }

    public boolean isPartDisabled(String partName) {
        return this.disabledParts.contains(partName);
    }

    public float getIkWeight() {
        return this.ikWeight;
    }

    private void calculateDistances() {
        float maxF = 0.1f, maxS = 0.1f;
        for (ChainConfig c : chains) {
            if (c.getPosition() == LegPosition.FRONT || c.getPosition() == LegPosition.BACK) {
                maxF = Math.max(maxF, Math.abs(c.getForwardOffset()));
            }
            maxS = Math.max(maxS, Math.abs(c.getSideOffset()));
        }
        this.maxForwardDistance = maxF;
        this.maxSideDistance = maxS;
    }

    public void update(Entity entity) {
        if (this.ikWeight <= 0.001f) return;

        for (Leg leg : legs) {
            leg.update(entity, raycastUp, raycastDown);
        }

        float currentBodyYaw = (entity instanceof LivingEntity living) ? living.yBodyRot : entity.getYRot();
        float yawDelta = Mth.wrapDegrees(currentBodyYaw - this.prevBodyYaw);
        float pitchDelta = (this.renderPitch - this.prevRenderPitch);

        this.prevBodyYaw = currentBodyYaw;
        this.prevRenderPitch = this.renderPitch;

        for (TailSolver tail : tails) {
            tail.update((float) Math.toRadians(yawDelta), pitchDelta);
        }
    }

    public void applyToModel(Map<String, ModelPart> partMap, float partialTick) {
        if (this.ikWeight <= 0.001f) return;

        float frontSum = 0.0f, backSum = 0.0f;
        float leftSum = 0.0f, rightSum = 0.0f;
        int frontCount = 0, backCount = 0, leftCount = 0, rightCount = 0;

        for (Leg leg : legs) {
            float h = leg.getHeight(partialTick);
            if (leg.config.getPosition() == LegPosition.FRONT) { frontSum += h; frontCount++; }
            else { backSum += h; backCount++; }

            if (leg.config.getSide() == LegSide.LEFT) { leftSum += h; leftCount++; }
            else { rightSum += h; rightCount++; }
        }

        float frontAvg = frontCount > 0 ? frontSum / frontCount : 0.0f;
        float backAvg = backCount > 0 ? backSum / backCount : 0.0f;
        float leftAvg = leftCount > 0 ? leftSum / leftCount : 0.0f;
        float rightAvg = rightCount > 0 ? rightSum / rightCount : 0.0f;

        float effectiveLegStrength = this.legStrength * this.ikWeight;
        float effectivePitchStrength = this.pitchStrength * this.ikWeight;
        float effectiveRollStrength = this.rollStrength * this.ikWeight;

        float rawPitch = (float) Math.atan2((frontAvg - backAvg), (2.0F * maxForwardDistance)) * effectivePitchStrength;
        float rawRoll = (float) Math.atan2((leftAvg - rightAvg), (2.0F * maxSideDistance)) * effectiveRollStrength;

        float pitch = Mth.clamp(rawPitch, minPitchRad, maxPitchRad);
        float roll = Mth.clamp(rawRoll, minRollRad, maxRollRad);

        this.renderPitch = pitch;
        this.renderRoll = roll;

        float rawBodyYOffset = -(backAvg + frontAvg) * 0.5F * 16.0F * effectiveLegStrength;
        float bodyYOffset = Mth.clamp(rawBodyYOffset, minBodyYPixels, maxBodyYPixels);

        Set<String> processedBodies = new HashSet<>();
        for (Leg leg : legs) {
            String bodyName = leg.config.getTargetBodyBoneName();
            if (bodyName != null && !isPartDisabled(bodyName) && processedBodies.add(bodyName)) {
                ModelPart bodyPart = partMap.get(bodyName);
                if (bodyPart != null) {
                    bodyPart.y += bodyYOffset;
                    bodyPart.xRot += pitch;
                    bodyPart.zRot += roll;
                }
            }
        }

        if (headBoneName != null && !isPartDisabled(headBoneName)) {
            ModelPart headPart = partMap.get(headBoneName);
            if (headPart != null) {
                float headPitchCorrection = Mth.clamp(-pitch, minHeadPitchRad, maxHeadPitchRad);
                headPart.xRot += headPitchCorrection;
                headPart.zRot -= roll;
            }
        }

        for (Leg leg : legs) {
            String legName = leg.config.getLegBoneName();
            if (isPartDisabled(legName)) continue;

            ModelPart legPart = partMap.get(legName);
            if (legPart != null) {
                float localLegPitch = Mth.clamp(-pitch, leg.config.getMinLegPitchRad(), leg.config.getMaxLegPitchRad());
                legPart.xRot += localLegPitch;
                legPart.zRot -= roll;

                float rawLegY = -leg.getHeight(partialTick) * 16.0F * effectiveLegStrength;
                legPart.y += Mth.clamp(rawLegY, leg.config.getMinLegYPixels(), leg.config.getMaxLegYPixels());
            }
        }

        for (TailSolver tail : tails) {
            for (TailNode node : tail.nodes) {
                if (isPartDisabled(node.boneName)) continue;

                ModelPart tailPart = partMap.get(node.boneName);
                if (tailPart != null) {
                    tailPart.xRot += node.getPitch(partialTick);
                    tailPart.yRot += node.getYaw(partialTick);
                }
            }
        }
    }
}