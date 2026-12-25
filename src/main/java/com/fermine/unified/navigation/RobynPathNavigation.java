package com.fermine.unified.navigation;

import com.fermine.unified.navigation.robyn.RobynPath;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Bridges vanilla GoalSelector AND modern Brain (MoveToTargetSink) PathNavigation calls
 * directly into RobynNavigator.
 */
public class RobynPathNavigation extends GroundPathNavigation {

    @Nullable
    private RobynPath lastSyncedRobynPath;

    public RobynPathNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    private RobynNavigator robyn() {
        return Robyn.of(this.mob);
    }

    @Override
    @Nullable
    public BlockPos getTargetPos() {
        if (this.targetPos != null) {
            return this.targetPos;
        }
        RobynPath robynPath = robyn().getActiveRobynPath();
        if (robynPath != null && robynPath.getDestination() != null) {
            return BlockPos.containing(robynPath.getDestination());
        }
        return robyn().isNavigating() ? this.mob.blockPosition() : null;
    }

    @Override
    public boolean moveTo(double x, double y, double z, double speed) {
        this.speedModifier = speed;
        this.targetPos = BlockPos.containing(x, y, z);
        boolean started = robyn().speed(speed).goTo(x, y, z);
        syncShadowPath(robyn().getActiveRobynPath());
        return started;
    }

    @Override
    public boolean moveTo(Entity entity, double speed) {
        this.speedModifier = speed;
        this.targetPos = entity.blockPosition();
        boolean started = robyn().speed(speed).follow(entity);
        syncShadowPath(robyn().getActiveRobynPath());
        return started;
    }

    @Override
    public boolean moveTo(@Nullable Path newPath, double speed) {
        if (newPath == null) {
            stop();
            return false;
        }
        Node end = newPath.getEndNode();
        if (end == null) {
            stop();
            return false;
        }
        return moveTo(end.x + 0.5D, end.y, end.z + 0.5D, speed);
    }

    @Override
    public void tick() {
        this.tick++;
        RobynPath robynPath = robyn().getActiveRobynPath();
        if (robynPath == null || robynPath.isDone()) {
            this.path = null;
            this.targetPos = null;
            this.lastSyncedRobynPath = null;
            return;
        }

        // Rebuild shadow Path if RobynNavigator replaced the active path
        if (this.path == null || robynPath != this.lastSyncedRobynPath) {
            syncShadowPath(robynPath);
        }

        if (this.path != null && !this.path.isDone()) {
            int syncedIndex = Math.min(robynPath.getCurrentWaypointIndex(), this.path.getNodeCount() - 1);
            this.path.setNextNodeIndex(syncedIndex);
        }
    }

    @Override
    public void stop() {
        this.path = null;
        this.targetPos = null;
        this.lastSyncedRobynPath = null;
        robyn().stop();
    }

    @Override
    public boolean isDone() {
        return !robyn().isNavigating();
    }

    @Override
    public boolean isInProgress() {
        return robyn().isNavigating();
    }

    private void syncShadowPath(@Nullable RobynPath robynPath) {
        this.lastSyncedRobynPath = robynPath;
        if (robynPath == null || robynPath.getWaypoints().isEmpty()) {
            this.path = null;
            return;
        }

        Vec3 dest = robynPath.getDestination();
        if (dest != null) {
            this.targetPos = BlockPos.containing(dest);
        }

        BlockPos goal = this.targetPos != null ? this.targetPos : this.mob.blockPosition();
        List<Vec3> waypoints = robynPath.getWaypoints();
        List<Node> nodes = new ArrayList<>(waypoints.size());
        for (Vec3 pt : waypoints) {
            nodes.add(new Node(
                    (int) Math.floor(pt.x),
                    (int) Math.floor(pt.y),
                    (int) Math.floor(pt.z)
            ));
        }

        boolean canReach = dest != null && dest.distanceToSqr(Vec3.atBottomCenterOf(goal)) <= 2.25D;
        this.path = new Path(nodes, goal, canReach);
    }
}