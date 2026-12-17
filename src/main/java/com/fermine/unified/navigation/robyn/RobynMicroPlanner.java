package com.fermine.unified.navigation.robyn;

import com.fermine.unified.navigation.macro.MacroField;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Robyn* Micro-Smoother: consumes coarse anchors from MacroField and threads
 * collision-checked quadratic Bézier splines using precomputed compass deflections.
 */
public class RobynMicroPlanner {

    // Precomputed (cos, sin) pairs for 45°, -45°, 90°, -90°, 135°, -135°, 180°
    private static final double SQRT_HALF = 0.7071067811865476D;
    private static final double[][] COMPASS_ROTATIONS = {
            {SQRT_HALF, SQRT_HALF},
            {SQRT_HALF, -SQRT_HALF},
            {0.0D, 1.0D},
            {0.0D, -1.0D},
            {-SQRT_HALF, SQRT_HALF},
            {-SQRT_HALF, -SQRT_HALF},
            {-1.0D, 0.0D}
    };

    private static final int MAX_LOCAL_ANCHORS = 4;

    @Nullable
    public static RobynPath plan(LivingEntity entity, MacroField field) {
        List<Vec3> anchors = field.getMacroAnchors();
        if (anchors.isEmpty()) {
            return null;
        }

        BlockGetter level = entity.level();
        Vec3 cursor = entity.position();
        Vec3 prevExitTangent = entity.getLookAngle().multiply(1.0D, 0.0D, 1.0D);
        if (prevExitTangent.lengthSqr() > 1.0E-4D) {
            prevExitTangent = prevExitTangent.normalize();
        }

        int count = Math.min(MAX_LOCAL_ANCHORS, anchors.size());
        List<RobynSpline> splines = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            Vec3 anchor = anchors.get(i);
            RobynSpline spline = buildClearSpline(level, entity, cursor, anchor, prevExitTangent);
            splines.add(spline);

            // Exit tangent of quadratic Bézier at t=1 is (P2 - P1), flattened to XZ
            Vec3 exitVec = spline.getEnd().subtract(spline.getControl()).multiply(1.0D, 0.0D, 1.0D);
            if (exitVec.lengthSqr() > 1.0E-4D) {
                prevExitTangent = exitVec.normalize();
            } else {
                Vec3 chordHoriz = anchor.subtract(cursor).multiply(1.0D, 0.0D, 1.0D);
                prevExitTangent = chordHoriz.lengthSqr() > 1.0E-4D ? chordHoriz.normalize() : Vec3.ZERO;
            }
            cursor = anchor;
        }

        // Local destination matches the last anchor actually planned
        Vec3 localGoal = anchors.get(count - 1);
        return new RobynPath(splines, localGoal);
    }

    private static RobynSpline buildClearSpline(
            BlockGetter level,
            LivingEntity entity,
            Vec3 start,
            Vec3 end,
            Vec3 incomingTangent
    ) {
        Vec3 chord = end.subtract(start);
        double dist = chord.length();
        Vec3 midpoint = start.add(end).scale(0.5D);

        boolean climbing = end.y > start.y + 0.1D;
        double arcY = climbing ? (end.y + 0.15D) : midpoint.y;

        // 1. Try momentum-preserving curve using incoming XZ heading
        if (dist > 0.5D && incomingTangent.lengthSqr() > 1.0E-4D) {
            Vec3 momentumControl = start.add(incomingTangent.scale(dist * 0.45D));
            momentumControl = new Vec3(momentumControl.x, arcY, momentumControl.z);
            RobynSpline momentumSpline = new RobynSpline(start, momentumControl, end);
            if (isSplineClear(level, entity, momentumSpline, true)) {
                return momentumSpline;
            }
        }

        // 2. Try direct linear control point
        Vec3 directControl = new Vec3(midpoint.x, arcY, midpoint.z);
        RobynSpline directSpline = new RobynSpline(start, directControl, end);
        if (isSplineClear(level, entity, directSpline, false)) {
            return directSpline;
        }

        // 3. Test precomputed compass deflections around the midpoint
        Vec3 baseDir = chord.multiply(1.0D, 0.0D, 1.0D);
        if (baseDir.lengthSqr() < 1.0E-4D) {
            return directSpline;
        }
        baseDir = baseDir.normalize();
        double deflectionRadius = Math.max(0.6D, Math.min(1.5D, dist * 0.4D));

        for (double[] rot : COMPASS_ROTATIONS) {
            double cos = rot[0];
            double sin = rot[1];

            double dx = baseDir.x * cos - baseDir.z * sin;
            double dz = baseDir.x * sin + baseDir.z * cos;
            Vec3 deflectedControl = new Vec3(
                    midpoint.x + dx * deflectionRadius,
                    arcY,
                    midpoint.z + dz * deflectionRadius
            );

            RobynSpline candidate = new RobynSpline(start, deflectedControl, end);
            if (isSplineClear(level, entity, candidate, true)) {
                return candidate;
            }
        }

        return directSpline;
    }

    public static boolean isSplineClear(BlockGetter level, LivingEntity entity, RobynSpline spline) {
        return isSplineClear(level, entity, spline, false);
    }

    public static boolean isSplineClear(
            BlockGetter level,
            LivingEntity entity,
            RobynSpline spline,
            boolean requireGroundSupport
    ) {
        double length = spline.approximateLength();
        int steps = Math.max(6, (int) Math.ceil(length * 4.0D));

        double halfWidth = Math.max(0.05D, (entity.getBbWidth() * 0.5D) - 0.05D);
        double height = entity.getBbHeight();
        boolean climbing = spline.getEnd().y > spline.getStart().y + 0.1D;
        BlockPos.MutableBlockPos groundCheck = new BlockPos.MutableBlockPos();

        for (int i = 1; i < steps; i++) {
            double t = (double) i / (double) steps;
            Vec3 pt = spline.evaluate(t);

            double checkY = (climbing && t >= 0.55D)
                    ? Math.max(pt.y, spline.getEnd().y)
                    : pt.y;

            AABB box = new AABB(
                    pt.x - halfWidth, checkY + 0.08D, pt.z - halfWidth,
                    pt.x + halfWidth, checkY + height, pt.z + halfWidth
            );

            if (!isBoxClear(level, box)) {
                return false;
            }

            if (requireGroundSupport && !hasGroundNear(level, pt.x, pt.y, pt.z, groundCheck)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasGroundNear(
            BlockGetter level, double x, double y, double z, BlockPos.MutableBlockPos mut
    ) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        if (level instanceof LevelReader reader && !reader.hasChunk(bx >> 4, bz >> 4)) {
            return false;
        }
        int startY = Mth.floor(y);
        for (int dy = 0; dy >= -2; dy--) {
            mut.set(bx, startY + dy, bz);
            BlockState state = level.getBlockState(mut);
            if (!state.getCollisionShape(level, mut).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBoxClear(BlockGetter level, AABB box) {
        int minX = Mth.floor(box.minX);
        int minY = Mth.floor(box.minY) - 1; // Catch 1.5-tall fences/walls/gates protruding from below
        int minZ = Mth.floor(box.minZ);
        int maxX = Mth.floor(box.maxX);
        int maxY = Mth.floor(box.maxY);
        int maxZ = Mth.floor(box.maxZ);

        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        boolean[] hit = {false};

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (level instanceof LevelReader reader && !reader.hasChunk(x >> 4, z >> 4)) {
                    return false;
                }
                for (int y = minY; y <= maxY; y++) {
                    mut.set(x, y, z);
                    VoxelShape shape = level.getBlockState(mut).getCollisionShape(level, mut);
                    if (shape.isEmpty()) continue;

                    final int bx = x, by = y, bz = z;
                    shape.forAllBoxes((sx0, sy0, sz0, sx1, sy1, sz1) -> {
                        if (!hit[0] && box.intersects(
                                bx + sx0, by + sy0, bz + sz0,
                                bx + sx1, by + sy1, bz + sz1)) {
                            hit[0] = true;
                        }
                    });
                    if (hit[0]) return false;
                }
            }
        }
        return true;
    }
}