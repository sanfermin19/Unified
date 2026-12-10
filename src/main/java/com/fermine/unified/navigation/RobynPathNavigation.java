package com.fermine.unified.navigation;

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

    public RobynPathNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    private RobynNavigator robyn() {
        return Robyn.of(this.mob);
    }

    @Override
    public boolean moveTo(double x, double y, double z, double speed) {
        this.speedModifier = speed;
        this.targetPos = BlockPos.containing(x, y, z);
        boolean started = robyn().speed(speed).goTo(x, y, z);
        this.path = started ? buildVanillaShadowPath(this.targetPos) : null;
        return started;
    }

    @Override
    public boolean moveTo(Entity entity, double speed) {
        this.speedModifier = speed;
        this.targetPos = entity.blockPosition();
        boolean started = robyn().speed(speed).follow(entity);
        this.path = started ? buildVanillaShadowPath(this.targetPos) : null;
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
        var robynPath = robyn().getActiveRobynPath();
        if (robynPath == null || robynPath.isDone()) {
            this.path = null;
            return;
        }

        // Keep the shadow Path synced with RobynPath's current waypoint so Brain behaviors
        // (MoveToTargetSink on Camels, Armadillos, Sniffers, etc.) see live progress
        if (this.path == null) {
            this.path = buildVanillaShadowPath(this.targetPos != null ? this.targetPos : this.mob.blockPosition());
        }
        if (this.path != null && !this.path.isDone()) {
            int syncedIndex = Math.min(robynPath.getCurrentWaypointIndex(), this.path.getNodeCount() - 1);
            this.path.setNextNodeIndex(syncedIndex);
        }
    }

    @Override
    public void stop() {
        this.path = null;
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

    @Nullable
    private Path buildVanillaShadowPath(BlockPos goal) {
        var robynPath = robyn().getActiveRobynPath();
        if (robynPath == null || robynPath.getWaypoints().isEmpty()) {
            return null;
        }
        List<Node> nodes = new ArrayList<>();
        for (Vec3 pt : robynPath.getWaypoints()) {
            nodes.add(new Node((int) Math.floor(pt.x), (int) Math.floor(pt.y), (int) Math.floor(pt.z)));
        }
        return new Path(nodes, goal, true);
    }
}