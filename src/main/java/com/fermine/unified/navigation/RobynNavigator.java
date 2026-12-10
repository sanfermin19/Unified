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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Unified navigation controller attached to every LivingEntity.
 * Refreshes the MacroField periodically and steers smoothly along Robyn* Bézier waypoints each tick.
 */
public class RobynNavigator {

    private final LivingEntity entity;
    private PoiEvaluator poiEvaluator = PoiEvaluator.defaultTerrain();

    @Nullable
    private Vec3 targetDestination;
    @Nullable
    private Entity targetEntity;
    private double speedModifier = 1.0D;
    private boolean autoExplorePois = false;

    @Nullable
    private MacroField activeMacroField;
    @Nullable
    private RobynPath activeRobynPath;

    private int tickCounter = 0;
    private int stuckTicks = 0;
    private Vec3 lastCheckPos = Vec3.ZERO;

    public RobynNavigator(LivingEntity entity) {
        this.entity = entity;
    }

    // --- Fluent, Kid-Readable API ---

    public RobynNavigator speed(double speedModifier) {
        this.speedModifier = speedModifier;
        return this;
    }

    public RobynNavigator evaluator(PoiEvaluator evaluator) {
        this.poiEvaluator = evaluator;
        return this;
    }

    public boolean goTo(double x, double y, double z) {
        return goTo(new Vec3(x, y, z));
    }

    public boolean goTo(BlockPos pos) {
        return goTo(Vec3.atBottomCenterOf(pos));
    }

    public boolean goTo(Vec3 destination) {
        this.targetEntity = null;
        this.autoExplorePois = false;
        this.targetDestination = destination;
        this.stuckTicks = 0;
        return replan();
    }

    public boolean follow(Entity target) {
        this.targetEntity = target;
        this.autoExplorePois = false;
        this.targetDestination = target.position();
        this.stuckTicks = 0;
        return replan();
    }

    /**
     * Enables autonomous POI wandering: scans detection_radius and routes toward the highest-weight block.
     */
    public boolean explorePois() {
        this.targetEntity = null;
        this.targetDestination = null;
        this.autoExplorePois = true;
        this.stuckTicks = 0;
        return replan();
    }

    public void stop() {
        this.targetDestination = null;
        this.targetEntity = null;
        this.autoExplorePois = false;
        this.activeRobynPath = null;
        this.stuckTicks = 0;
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

        // Update dynamic entity target position if following a moving entity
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

        // Refresh MacroField & Robyn* spline every 8 ticks (or immediately if path finished/missing)
        // Stagger MacroField replans every 12 ticks using entity ID so all mobs don't scan on the same tick
        int replanInterval = 12;
        boolean staggeredTurn = ((tickCounter + entity.getId()) % replanInterval == 0);
        boolean needsReplan = activeRobynPath == null || activeRobynPath.isDone() || staggeredTurn;

        if (needsReplan) {
            if (targetDestination != null && entity.position().distanceToSqr(targetDestination) <= 1.1D) {
                stop();
                return;
            }
            replan();
        }

        if (activeRobynPath == null || activeRobynPath.isDone()) {
            return;
        }

        // Stuck detection every 10 ticks
        if (tickCounter % 10 == 0) {
            if (entity.position().distanceToSqr(lastCheckPos) < 0.04D) {
                stuckTicks += 10;
                if (stuckTicks >= 30) {
                    stuckTicks = 0;
                    replan();
                    return;
                }
            } else {
                stuckTicks = 0;
            }
            lastCheckPos = entity.position();
        }

        // Advance along baked Bézier waypoints
        Vec3 currentWaypoint = activeRobynPath.getCurrentWaypoint();
        Vec3 pos = entity.position();
        double horizDistSqr = (pos.x - currentWaypoint.x) * (pos.x - currentWaypoint.x)
                + (pos.z - currentWaypoint.z) * (pos.z - currentWaypoint.z);
        double reachRadius = Math.max(0.45D, entity.getBbWidth() * 0.55D);

        if (horizDistSqr <= reachRadius * reachRadius && Math.abs(pos.y - currentWaypoint.y) <= 1.25D) {
            activeRobynPath.advanceWaypoint();
            if (activeRobynPath.isDone()) {
                return;
            }
            currentWaypoint = activeRobynPath.getCurrentWaypoint();
        }

        steerToward(currentWaypoint);
    }

    public boolean replan() {
        this.activeMacroField = MacroPoiScanner.scan(entity, targetDestination, poiEvaluator);
        if (this.activeMacroField.isEmpty()) {
            this.activeRobynPath = null;
            syncDebugToClients();
            return false;
        }

        this.activeRobynPath = RobynMicroPlanner.plan(entity, this.activeMacroField);
        syncDebugToClients();
        return this.activeRobynPath != null && !this.activeRobynPath.isDone();
    }

    private void steerToward(Vec3 waypoint) {
        if (entity instanceof Mob mob) {
            mob.getMoveControl().setWantedPosition(waypoint.x, waypoint.y, waypoint.z, speedModifier);
            mob.getLookControl().setLookAt(waypoint.x, waypoint.y + entity.getEyeHeight(), waypoint.z);

            // Explicitly trigger a jump when climbing a ledge or pressing against a steppable wall
            double goalY = activeRobynPath != null ? activeRobynPath.getDestination().y : waypoint.y;
            boolean needsStepUp = (waypoint.y - mob.getY()) > mob.maxUpStep()
                    || (mob.horizontalCollision && (goalY > mob.getY() + 0.1D));

            if (needsStepUp && mob.onGround()) {
                mob.getJumpControl().jump();
            }
        } else {
            // Direct steering fallback for non-Mob LivingEntities (e.g., automated player puppets)
            Vec3 delta = waypoint.subtract(entity.position());
            Vec3 horiz = new Vec3(delta.x, 0.0D, delta.z);
            if (horiz.lengthSqr() > 1.0E-4D) {
                Vec3 dir = horiz.normalize();
                float targetYaw = (float) (Mth.atan2(dir.z, dir.x) * (180.0D / Math.PI)) - 90.0F;
                entity.setYRot(targetYaw);
                entity.setYHeadRot(targetYaw);

                double moveSpeed = 0.1D * speedModifier;
                entity.setDeltaMovement(
                        dir.x * moveSpeed,
                        entity.getDeltaMovement().y,
                        dir.z * moveSpeed
                );
                if (delta.y > 0.5D && entity.onGround()) {
                    entity.jumpFromGround();
                }
            }
        }
    }

    private void syncDebugToClients() {
        if (entity.level().isClientSide()) return;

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