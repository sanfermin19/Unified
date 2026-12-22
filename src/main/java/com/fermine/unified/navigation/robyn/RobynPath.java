package com.fermine.unified.navigation.robyn;

import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Active smoothed micro-path composed of chained quadratic Bézier splines
 * and baked world-space waypoints for smooth per-tick steering.
 */
public class RobynPath {

    private final List<RobynSpline> splines;
    private final List<Vec3> waypoints;
    private final int[] splineEndWaypointIndices;
    private final Vec3 destination;
    private int currentWaypointIndex = 0;

    public RobynPath(List<RobynSpline> splines, Vec3 destination) {
        this.splines = List.copyOf(splines);
        this.destination = destination;
        this.splineEndWaypointIndices = new int[this.splines.size()];
        this.waypoints = bakeWaypoints(this.splines, this.splineEndWaypointIndices);
    }

    private static List<Vec3> bakeWaypoints(List<RobynSpline> splines, int[] endIndices) {
        List<Vec3> baked = new ArrayList<>();
        for (int s = 0; s < splines.size(); s++) {
            RobynSpline spline = splines.get(s);
            int steps = Math.max(4, (int) Math.ceil(spline.approximateLength() * 2.5D));
            int start = (s == 0) ? 0 : 1; // Skip duplicate seam point
            for (int i = start; i <= steps; i++) {
                baked.add(spline.evaluate((double) i / (double) steps));
            }
            endIndices[s] = baked.size();
        }
        return List.copyOf(baked);
    }

    public List<RobynSpline> getSplines() {
        return splines;
    }

    @Nullable
    public RobynSpline getCurrentSpline() {
        if (splines.isEmpty()) return null;
        for (int i = 0; i < splineEndWaypointIndices.length; i++) {
            if (currentWaypointIndex < splineEndWaypointIndices[i]) {
                return splines.get(i);
            }
        }
        return splines.getLast();
    }

    public List<Vec3> getWaypoints() {
        return waypoints;
    }

    public Vec3 getDestination() {
        return destination;
    }

    public int getCurrentWaypointIndex() {
        return currentWaypointIndex;
    }

    public Vec3 getCurrentWaypoint() {
        if (isDone()) return destination;
        return waypoints.get(currentWaypointIndex);
    }

    public void advanceWaypoint() {
        currentWaypointIndex++;
    }

    public boolean isDone() {
        return waypoints.isEmpty() || currentWaypointIndex >= waypoints.size();
    }
}