package com.fermine.unified.navigation.robyn;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Quadratic Bézier spline connecting a start point, control point, and end anchor.
 * Formula: B(t) = (1 - t)^2 * P0 + 2(1 - t)t * P1 + t^2 * P2
 */
public class RobynSpline {

    private final Vec3 start;
    private final Vec3 control;
    private final Vec3 end;

    public RobynSpline(Vec3 start, Vec3 control, Vec3 end) {
        this.start = start;
        this.control = control;
        this.end = end;
    }

    public Vec3 evaluate(double t) {
        double u = 1.0D - t;
        double tt = t * t;
        double uu = u * u;
        double ut2 = 2.0D * u * t;

        double x = (uu * start.x) + (ut2 * control.x) + (tt * end.x);
        double y = (uu * start.y) + (ut2 * control.y) + (tt * end.y);
        double z = (uu * start.z) + (ut2 * control.z) + (tt * end.z);
        return new Vec3(x, y, z);
    }

    public List<Vec3> samplePoints(int segments) {
        int count = Math.max(2, segments);
        List<Vec3> points = new ArrayList<>(count + 1);
        for (int i = 0; i <= count; i++) {
            double t = (double) i / (double) count;
            points.add(evaluate(t));
        }
        return points;
    }

    public double approximateLength() {
        return start.distanceTo(control) + control.distanceTo(end);
    }

    public Vec3 getStart() {
        return start;
    }

    public Vec3 getControl() {
        return control;
    }

    public Vec3 getEnd() {
        return end;
    }
}