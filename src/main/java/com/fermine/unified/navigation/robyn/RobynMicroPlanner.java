package com.fermine.unified.navigation.robyn;

import com.fermine.unified.navigation.macro.MacroField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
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

        Vec3 p0 = spline.getStart();
        Vec3 p1 = spline.getControl();
        Vec3 p2 = spline.getEnd();
        boolean climbing = p2.y > p0.y + 0.1D;

        LevelReader reader = (level instanceof LevelReader lr) ? lr : null;
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        boolean[] hitScratch = new boolean[1];

        for (int i = 1; i < steps; i++) {
            double t = (double) i / (double) steps;
            double u = 1.0D - t;
            double uu = u * u;
            double ut2 = 2.0D * u * t;
            double tt = t * t;

            double px = (uu * p0.x) + (ut2 * p1.x) + (tt * p2.x);
            double py = (uu * p0.y) + (ut2 * p1.y) + (tt * p2.y);
            double pz = (uu * p0.z) + (ut2 * p1.z) + (tt * p2.z);

            double checkY = (climbing && t >= 0.55D) ? Math.max(py, p2.y) : py;

            if (!isBoxClear(
                    level, reader, mut, hitScratch,
                    px - halfWidth, checkY + 0.08D, pz - halfWidth,
                    px + halfWidth, checkY + height, pz + halfWidth
            )) {
                return false;
            }

            if (requireGroundSupport && !hasGroundNear(level, reader, px, py, pz, mut)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasGroundNear(
            BlockGetter level,
            @Nullable LevelReader reader,
            double x, double y, double z,
            BlockPos.MutableBlockPos mut
    ) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        if (reader != null && !reader.hasChunk(bx >> 4, bz >> 4)) {
            return false;
        }
        int startY = Mth.floor(y);
        for (int dy = 0; dy >= -2; dy--) {
            mut.set(bx, startY + dy, bz);
            BlockState state = level.getBlockState(mut);
            if (!state.getCollisionShape(level, mut).isEmpty() || !state.getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBoxClear(
            BlockGetter level,
            @Nullable LevelReader reader,
            BlockPos.MutableBlockPos mut,
            boolean[] hit,
            double boxMinX, double boxMinY, double boxMinZ,
            double boxMaxX, double boxMaxY, double boxMaxZ
    ) {
        int minX = Mth.floor(boxMinX);
        int minY = Mth.floor(boxMinY) - 1; // Catch 1.5-tall fences/walls/gates protruding from below
        int minZ = Mth.floor(boxMinZ);
        int maxX = Mth.floor(boxMaxX);
        int maxY = Mth.floor(boxMaxY);
        int maxZ = Mth.floor(boxMaxZ);

        int lastChunkX = Integer.MIN_VALUE;
        int lastChunkZ = Integer.MIN_VALUE;

        for (int x = minX; x <= maxX; x++) {
            int chunkX = x >> 4;
            for (int z = minZ; z <= maxZ; z++) {
                int chunkZ = z >> 4;
                if (reader != null && (chunkX != lastChunkX || chunkZ != lastChunkZ)) {
                    if (!reader.hasChunk(chunkX, chunkZ)) {
                        return false;
                    }
                    lastChunkX = chunkX;
                    lastChunkZ = chunkZ;
                }

                for (int y = minY; y <= maxY; y++) {
                    mut.set(x, y, z);
                    VoxelShape shape = level.getBlockState(mut).getCollisionShape(level, mut);
                    if (shape.isEmpty()) continue;

                    // Fast path for full solid cubes (avoids forAllBoxes + lambda allocation)
                    if (shape == Shapes.block()) {
                        if (boxIntersects(
                                boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ,
                                x, y, z, x + 1.0D, y + 1.0D, z + 1.0D
                        )) {
                            return false;
                        }
                        continue;
                    }

                    // Zero-allocation outer-bounds rejection for partial shapes (slabs, fences, stairs)
                    if (!boxIntersects(
                            boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ,
                            x + shape.min(Direction.Axis.X), y + shape.min(Direction.Axis.Y), z + shape.min(Direction.Axis.Z),
                            x + shape.max(Direction.Axis.X), y + shape.max(Direction.Axis.Y), z + shape.max(Direction.Axis.Z)
                    )) {
                        continue;
                    }

                    hit[0] = false;
                    final int bx = x, by = y, bz = z;
                    shape.forAllBoxes((sx0, sy0, sz0, sx1, sy1, sz1) -> {
                        if (!hit[0] && boxIntersects(
                                boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ,
                                bx + sx0, by + sy0, bz + sz0,
                                bx + sx1, by + sy1, bz + sz1
                        )) {
                            hit[0] = true;
                        }
                    });
                    if (hit[0]) return false;
                }
            }
        }
        return true;
    }

    private static boolean boxIntersects(
            double aMinX, double aMinY, double aMinZ, double aMaxX, double aMaxY, double aMaxZ,
            double bMinX, double bMinY, double bMinZ, double bMaxX, double bMaxY, double bMaxZ
    ) {
        return aMinX < bMaxX && aMaxX > bMinX
                && aMinY < bMaxY && aMaxY > bMinY
                && aMinZ < bMaxZ && aMaxZ > bMinZ;
    }
}