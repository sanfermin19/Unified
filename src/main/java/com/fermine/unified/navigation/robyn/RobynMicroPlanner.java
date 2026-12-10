package com.fermine.unified.navigation.robyn;

import com.fermine.unified.navigation.macro.MacroField;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Robyn* Micro-Smoother: consumes coarse anchors from MacroField and threads
 * collision-checked quadratic Bézier splines using 8 compass deflection angles.
 */
public class RobynMicroPlanner {

    // 8 compass angles (in degrees) for testing smooth control-point deflections around corners
    private static final double[] COMPASS_ANGLES = {0.0D, 45.0D, -45.0D, 90.0D, -90.0D, 135.0D, -135.0D, 180.0D};
    private static final int MAX_LOCAL_ANCHORS = 4;

    /**
     * Builds a smooth RobynPath threading through the next few anchors in the given MacroField.
     */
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

        List<RobynSpline> splines = new ArrayList<>();
        int count = Math.min(MAX_LOCAL_ANCHORS, anchors.size());

        for (int i = 0; i < count; i++) {
            Vec3 anchor = anchors.get(i);
            RobynSpline spline = buildClearSpline(level, entity, cursor, anchor, prevExitTangent);
            splines.add(spline);

            // Exit tangent of quadratic Bézier at t=1 is (P2 - P1)
            Vec3 exitVec = spline.getEnd().subtract(spline.getControl());
            prevExitTangent = exitVec.lengthSqr() > 1.0E-4D ? exitVec.normalize() : anchor.subtract(cursor).normalize();
            cursor = anchor;
        }

        Vec3 finalGoal = anchors.getLast();
        return new RobynPath(splines, finalGoal);
    }

    /**
     * Attempts a natural tangent-guided curve first; if blocked, tests the 8 compass angles
     * to find a clean deflection arc around the obstacle.
     */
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

        // Raise control Y above the destination ledge when climbing so the arc clears the step lip
        boolean climbing = end.y > start.y + 0.1D;
        double arcY = climbing ? (end.y + 0.15D) : midpoint.y;

        // 1. Try a natural momentum-preserving curve using the incoming heading
        if (dist > 0.5D && incomingTangent.lengthSqr() > 1.0E-4D) {
            Vec3 momentumControl = start.add(incomingTangent.scale(dist * 0.45D));
            momentumControl = new Vec3(momentumControl.x, arcY, momentumControl.z);
            RobynSpline momentumSpline = new RobynSpline(start, momentumControl, end);
            if (isSplineClear(level, entity, momentumSpline)) {
                return momentumSpline;
            }
        }

        // 2. Try straight linear control point (with step-up arc Y if climbing)
        Vec3 directControl = new Vec3(midpoint.x, arcY, midpoint.z);
        RobynSpline directSpline = new RobynSpline(start, directControl, end);
        if (isSplineClear(level, entity, directSpline)) {
            return directSpline;
        }

        // 3. Test 8 compass deflections around the midpoint to arc smoothly around corners
        Vec3 baseDir = chord.multiply(1.0D, 0.0D, 1.0D);
        if (baseDir.lengthSqr() < 1.0E-4D) {
            return directSpline;
        }
        baseDir = baseDir.normalize();
        double deflectionRadius = Math.max(0.6D, Math.min(1.5D, dist * 0.4D));

        for (double angleDeg : COMPASS_ANGLES) {
            if (angleDeg == 0.0D) continue;
            double rad = Math.toRadians(angleDeg);
            double cos = Math.cos(rad);
            double sin = Math.sin(rad);

            double dx = baseDir.x * cos - baseDir.z * sin;
            double dz = baseDir.x * sin + baseDir.z * cos;
            Vec3 deflectedControl = new Vec3(
                    midpoint.x + dx * deflectionRadius,
                    arcY,
                    midpoint.z + dz * deflectionRadius
            );

            RobynSpline candidate = new RobynSpline(start, deflectedControl, end);
            if (isSplineClear(level, entity, candidate)) {
                return candidate;
            }
        }

        // Fallback to direct chord (MacroField already verified walkability)
        return directSpline;
    }

    /**
     * Samples the entity's AABB along the spline every ~0.25 blocks to verify zero wall clipping.
     */
    public static boolean isSplineClear(BlockGetter level, LivingEntity entity, RobynSpline spline) {
        double length = spline.approximateLength();
        int steps = Math.max(6, (int) Math.ceil(length * 4.0D));

        double halfWidth = Math.max(0.05D, (entity.getBbWidth() * 0.5D) - 0.05D);
        double height = entity.getBbHeight();
        boolean climbing = spline.getEnd().y > spline.getStart().y + 0.1D;

        for (int i = 1; i < steps; i++) {
            double t = (double) i / (double) steps;
            Vec3 pt = spline.evaluate(t);

            // When stepping up a ledge, clear the upper surface height in the latter portion of the curve
            double checkY = (climbing && t >= 0.35D)
                    ? Math.max(pt.y, spline.getEnd().y)
                    : pt.y;

            AABB box = new AABB(
                    pt.x - halfWidth, checkY + 0.08D, pt.z - halfWidth,
                    pt.x + halfWidth, checkY + height, pt.z + halfWidth
            );

            if (!isBoxClear(level, box)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBoxClear(BlockGetter level, AABB box) {
        BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ);
        BlockPos max = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();

        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    mut.set(x, y, z);
                    BlockState state = level.getBlockState(mut);

                    if (state.getBlock() instanceof FenceBlock || state.getBlock() instanceof WallBlock) {
                        AABB fenceBox = new AABB(x, y, z, x + 1.0D, y + 1.5D, z + 1.0D);
                        if (box.intersects(fenceBox)) {
                            return false;
                        }
                    }

                    VoxelShape shape = state.getCollisionShape(level, mut);
                    if (!shape.isEmpty() && box.intersects(shape.bounds().move(mut))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}