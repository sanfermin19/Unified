package com.fermine.unified.navigation.robyn;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Active smoothed micro-path composed of chained quadratic Bézier splines
 * and baked world-space waypoints for smooth per-tick steering.
 */
public class RobynPath {

    private final List<RobynSpline> splines;
    private final List<Vec3> waypoints;
    private final Vec3 destination;
    private int currentWaypointIndex = 0;

    public RobynPath(List<RobynSpline> splines, Vec3 destination) {
        this.splines = Collections.unmodifiableList(splines);
        this.destination = destination;
        this.waypoints = bakeWaypoints(splines);
    }

    private static List<Vec3> bakeWaypoints(List<RobynSpline> splines) {
        List<Vec3> baked = new ArrayList<>();
        for (RobynSpline spline : splines) {
            // Sample roughly every ~0.4 blocks so movement feels fluid without micro-stutter
            int steps = Math.max(4, (int) Math.ceil(spline.approximateLength() * 2.5D));
            List<Vec3> samples = spline.samplePoints(steps);
            if (!baked.isEmpty() && !samples.isEmpty()) {
                samples.remove(0); // Avoid duplicate seam point between chained splines
            }
            baked.addAll(samples);
        }
        return Collections.unmodifiableList(baked);
    }

    public List<RobynSpline> getSplines() {
        return splines;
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