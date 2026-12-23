package com.fermine.unified.navigation;

import com.fermine.unified.navigation.macro.MacroField;
import com.fermine.unified.navigation.macro.MacroPoiScanner;
import com.fermine.unified.navigation.macro.PoiEvaluator;
import com.fermine.unified.navigation.robyn.RobynMicroPlanner;
import com.fermine.unified.navigation.robyn.RobynPath;
import com.fermine.unified.navigation.robyn.RobynSpline;
import com.fermine.unified.network.SyncRobynDebugPayload;
import com.fermine.unified.registry.UnifiedAttributes;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Unified navigation controller attached to every LivingEntity.
 * Refreshes the MacroField on demand and steers smoothly along Robyn* Bézier waypoints each tick.
 */
public class RobynNavigator {

    private static final double ARRIVAL_DIST_SQR = 1.1D;
    private static final double TARGET_MOVE_REPLAN_SQR = 2.25D; // 1.5 blocks
    private static final int REPLAN_CHECK_INTERVAL = 12;
    private static final int REPLAN_FAILURE_BACKOFF = 20;

    private final LivingEntity entity;
    private PoiEvaluator poiEvaluator = PoiEvaluator.defaultTerrain();

    @Nullable
    private Vec3 targetDestination;
    @Nullable
    private Vec3 lastPlannedTarget;
    @Nullable
    private Entity targetEntity;
    private double speedModifier = 1.0D;
    private boolean autoExplorePois = false;
    private boolean debugSyncEnabled = false;

    @Nullable
    private MacroField activeMacroField;
    @Nullable
    private RobynPath activeRobynPath;

    private int tickCounter = 0;
    private int nextAllowedReplanTick = 0;
    private int stuckTicks = 0;
    private Vec3 lastCheckPos = Vec3.ZERO;

    public RobynNavigator(LivingEntity entity) {
        this.entity = entity;
    }

    // --- Fluent API ---

    public RobynNavigator speed(double speedModifier) {
        this.speedModifier = speedModifier;
        return this;
    }

    public RobynNavigator evaluator(PoiEvaluator evaluator) {
        this.poiEvaluator = evaluator;
        return this;
    }

    public RobynNavigator debugSync(boolean enabled) {
        this.debugSyncEnabled = enabled;
        return this;
    }

    public boolean goTo(double x, double y, double z) {
        return goTo(new Vec3(x, y, z));
    }

    public boolean goTo(BlockPos pos) {
        return goTo(Vec3.atBottomCenterOf(pos));
    }

    public boolean goTo(Vec3 destination) {
        // Avoid hammering replan() every tick if a caller retries the same unreachable goal
        if (this.targetEntity == null
                && !this.autoExplorePois
                && this.targetDestination != null
                && this.targetDestination.distanceToSqr(destination) < 0.25D
                && !isNavigating()
                && this.tickCounter < this.nextAllowedReplanTick) {
            return false;
        }

        this.targetEntity = null;
        this.autoExplorePois = false;
        this.targetDestination = destination;
        this.lastCheckPos = entity.position();
        this.stuckTicks = 0;
        this.nextAllowedReplanTick = 0;
        return replan();
    }

    public boolean follow(Entity target) {
        if (this.targetEntity == target) {
            this.targetDestination = target.position();
            if (isNavigating()) {
                return true;
            }
            if (this.tickCounter < this.nextAllowedReplanTick) {
                return false;
            }
        }

        this.targetEntity = target;
        this.autoExplorePois = false;
        this.targetDestination = target.position();
        this.lastCheckPos = entity.position();
        this.stuckTicks = 0;
        this.nextAllowedReplanTick = 0;
        return replan();
    }

    public boolean explorePois() {
        this.targetEntity = null;
        this.targetDestination = null;
        this.autoExplorePois = true;
        this.lastCheckPos = entity.position();
        this.stuckTicks = 0;
        this.nextAllowedReplanTick = 0;
        return replan();
    }

    public void stop() {
        this.targetDestination = null;
        this.lastPlannedTarget = null;
        this.targetEntity = null;
        this.autoExplorePois = false;
        this.activeRobynPath = null;
        this.lastCheckPos = entity.position();
        this.stuckTicks = 0;
        this.nextAllowedReplanTick = 0;
        syncDebugToClients();
    }

    public boolean isNavigating() {
        return this.activeRobynPath != null && !this.activeRobynPath.isDone();
    }

    @Nullable
    public MacroField getActiveMacroField() {
        return this.activeMacroField;
    }

    @Nullable
    public RobynPath getActiveRobynPath() {
        return this.activeRobynPath;
    }

    // --- Lifecycle & Planning ---

    public void tick() {
        if (entity.level().isClientSide()) return;
        tickCounter++;

        if (targetEntity != null) {
            if (!targetEntity.isAlive()) {
                stop();
                return;
            }
            targetDestination = targetEntity.position();
        }

        if (targetDestination == null && !autoExplorePois) {
            return;
        }

        // Check arrival against explicit target, or local POI destination in explore mode
        Vec3 goalCheck = (targetDestination != null)
                ? targetDestination
                : (activeRobynPath != null ? activeRobynPath.getDestination() : null);

        if (goalCheck != null && entity.position().distanceToSqr(goalCheck) <= ARRIVAL_DIST_SQR) {
            stop();
            return;
        }

        boolean staggeredTurn = ((tickCounter + entity.getId()) % REPLAN_CHECK_INTERVAL == 0);
        boolean needsReplan = activeRobynPath == null || activeRobynPath.isDone();

        if (!needsReplan && staggeredTurn) {
            boolean targetMoved = targetDestination != null
                    && (lastPlannedTarget == null
                    || targetDestination.distanceToSqr(lastPlannedTarget) > TARGET_MOVE_REPLAN_SQR);
            boolean nearingEndOfWindow = activeRobynPath.getCurrentWaypointIndex() >= activeRobynPath.getWaypoints().size() - 2;
            RobynSpline currentSpline = activeRobynPath.getCurrentSpline();
            boolean blockedAhead = currentSpline != null
                    && !RobynMicroPlanner.isSplineClear(entity.level(), entity, currentSpline);

            needsReplan = targetMoved || nearingEndOfWindow || blockedAhead;
        }

        if (needsReplan && tickCounter >= nextAllowedReplanTick) {
            replan();
        }

        if (activeRobynPath == null || activeRobynPath.isDone()) {
            return;
        }

        // Staggered stuck detection
        if ((tickCounter + entity.getId()) % 10 == 0) {
            if (entity.position().distanceToSqr(lastCheckPos) < 0.04D) {
                stuckTicks += 10;
                if (stuckTicks >= 30 && tickCounter >= nextAllowedReplanTick) {
                    stuckTicks = 0;
                    lastCheckPos = entity.position();
                    replan();
                    return;
                }
            } else {
                stuckTicks = 0;
            }
            lastCheckPos = entity.position();
        }

        // Advance cleanly through any tightly spaced waypoints already within reach
        Vec3 pos = entity.position();
        double reachRadius = Math.max(0.45D, entity.getBbWidth() * 0.55D);
        double reachRadiusSqr = reachRadius * reachRadius;

        while (!activeRobynPath.isDone()) {
            Vec3 wp = activeRobynPath.getCurrentWaypoint();
            double dx = pos.x - wp.x;
            double dz = pos.z - wp.z;
            if ((dx * dx + dz * dz) <= reachRadiusSqr && Math.abs(pos.y - wp.y) <= 1.25D) {
                activeRobynPath.advanceWaypoint();
            } else {
                break;
            }
        }

        if (activeRobynPath.isDone()) {
            if (targetDestination != null
                    && pos.distanceToSqr(targetDestination) > ARRIVAL_DIST_SQR
                    && tickCounter >= nextAllowedReplanTick) {
                replan();
            }
            return;
        }

        steerToward(activeRobynPath.getCurrentWaypoint());
    }

    public boolean replan() {
        this.activeMacroField = MacroPoiScanner.scan(entity, targetDestination, poiEvaluator, debugSyncEnabled);
        this.lastPlannedTarget = this.targetDestination;

        if (this.activeMacroField.isEmpty()) {
            this.activeRobynPath = null;
            this.nextAllowedReplanTick = this.tickCounter + REPLAN_FAILURE_BACKOFF;
            syncDebugToClients();
            return false;
        }

        this.activeRobynPath = RobynMicroPlanner.plan(entity, this.activeMacroField);
        boolean ok = this.activeRobynPath != null && !this.activeRobynPath.isDone();
        this.nextAllowedReplanTick = ok ? 0 : (this.tickCounter + REPLAN_FAILURE_BACKOFF);
        syncDebugToClients();
        return ok;
    }

    private void steerToward(Vec3 waypoint) {
        if (entity instanceof Mob mob) {
            mob.getMoveControl().setWantedPosition(waypoint.x, waypoint.y, waypoint.z, speedModifier);
            mob.getLookControl().setLookAt(waypoint.x, waypoint.y + entity.getEyeHeight(), waypoint.z);

            if (mob.isInWater()) {
                Vec3 delta = waypoint.subtract(mob.position());
                double distSqr = delta.lengthSqr();
                if (distSqr > 1.0E-4D) {
                    Vec3 dir = delta.normalize();
                    double swimSpeed = 0.11D * speedModifier;
                    Vec3 vel = mob.getDeltaMovement();

                    double targetY = mob.horizontalCollision
                            ? 0.20D // Climb out onto riverbank
                            : dir.y * swimSpeed;

                    mob.setDeltaMovement(
                            Mth.lerp(0.25D, vel.x, dir.x * swimSpeed),
                            Mth.lerp(0.25D, vel.y, targetY),
                            Mth.lerp(0.25D, vel.z, dir.z * swimSpeed)
                    );
                }
                return;
            }

            boolean needsStepUp = (waypoint.y - mob.getY()) > mob.maxUpStep()
                    || (mob.horizontalCollision && waypoint.y > mob.getY() + 0.1D);

            if (needsStepUp && mob.onGround()) {
                mob.getJumpControl().jump();
            }
        } else {
            Vec3 delta = waypoint.subtract(entity.position());
            Vec3 horiz = new Vec3(delta.x, 0.0D, delta.z);
            if (horiz.lengthSqr() > 1.0E-4D) {
                Vec3 dir = horiz.normalize();
                float targetYaw = (float) (Mth.atan2(dir.z, dir.x) * (180.0D / Math.PI)) - 90.0F;
                entity.setYRot(targetYaw);
                entity.setYHeadRot(targetYaw);

                double baseSpeed = entity.getAttributes().hasAttribute(Attributes.MOVEMENT_SPEED)
                        ? entity.getAttributeValue(Attributes.MOVEMENT_SPEED)
                        : 0.1D;
                double moveSpeed = baseSpeed * speedModifier;

                Vec3 vel = entity.getDeltaMovement();
                entity.setDeltaMovement(
                        Mth.lerp(0.35D, vel.x, dir.x * moveSpeed),
                        vel.y,
                        Mth.lerp(0.35D, vel.z, dir.z * moveSpeed)
                );
                if (delta.y > 0.5D && entity.onGround()) {
                    entity.jumpFromGround();
                }
            }
        }
    }

    private void syncDebugToClients() {
        if (!debugSyncEnabled || entity.level().isClientSide()) return;

        double radius = entity.getAttributes().hasAttribute(UnifiedAttributes.DETECTION_RADIUS)
                ? entity.getAttributeValue(UnifiedAttributes.DETECTION_RADIUS)
                : 12.0D;

        List<Vec3> anchors = (activeMacroField != null)
                ? activeMacroField.getMacroAnchors()
                : List.of();

        List<RobynSpline> splines = (activeRobynPath != null)
                ? activeRobynPath.getSplines()
                : List.of();

        SyncRobynDebugPayload payload = new SyncRobynDebugPayload(
                entity.getId(),
                radius,
                anchors,
                splines
        );

        PacketDistributor.sendToPlayersTrackingEntity(entity, payload);
    }
}