package com.fermine.unified.navigation.macro;

import com.fermine.unified.registry.UnifiedAttributes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Scans the 3D voxel volume defined by an entity's unified:detection_radius attribute.
 * Uses lazy on-demand cell evaluation when routing to an explicit target, and full-volume
 * scanning only when searching for unknown POIs (target == null).
 */
public class MacroPoiScanner {

    private static final int[][] CARDINAL_AND_DIAGONAL = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private record CellData(double weight, double surfaceY) {}

    public static MacroField scan(LivingEntity entity, @Nullable Vec3 target, PoiEvaluator evaluator) {
        BlockGetter level = entity.level();
        BlockPos origin = entity.blockPosition();

        double rawRadius = entity.getAttributes().hasAttribute(UnifiedAttributes.DETECTION_RADIUS)
                ? entity.getAttributeValue(UnifiedAttributes.DETECTION_RADIUS)
                : 12.0D;

        int radius = Mth.clamp(Mth.floor(rawRadius), 1, 64);
        int verticalRadius = Math.min(radius, 4);
        int entityHeightBlocks = Math.max(1, Mth.ceil(entity.getBbHeight()));

        Map<BlockPos, CellData> evaluatedCells = new HashMap<>();
        Set<BlockPos> impassableCache = new HashSet<>();
        BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();

        // Always evaluate origin so A* has a valid starting surface
        evaluateCell(level, entity, origin, entityHeightBlocks, evaluator, evaluatedCells, impassableCache, scratchPos);

        BlockPos bestPoi = null;
        BlockPos goalCell;

        if (target != null) {
            // LAZY MODE: Clamp target to the radius box and let A* evaluate cells on demand
            goalCell = clampTargetToBounds(origin, BlockPos.containing(target), radius, verticalRadius);
        } else {
            // FULL POI DISCOVERY MODE: Only runs when exploring without an explicit target
            double bestPoiScore = Double.NEGATIVE_INFINITY;
            BlockPos.MutableBlockPos scanCursor = new BlockPos.MutableBlockPos();

            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
                        scanCursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                        CellData data = evaluateCell(
                                level, entity, scanCursor, entityHeightBlocks,
                                evaluator, evaluatedCells, impassableCache, scratchPos
                        );
                        if (data != null && !scanCursor.equals(origin) && data.weight > bestPoiScore) {
                            bestPoiScore = data.weight;
                            bestPoi = scanCursor.immutable();
                        }
                    }
                }
            }
            goalCell = bestPoi;
        }

        List<Vec3> anchors = (goalCell != null && !origin.equals(goalCell))
                ? buildLazyCoarseAnchors(
                level, entity, origin, goalCell, radius, verticalRadius, entityHeightBlocks,
                evaluator, evaluatedCells, impassableCache, scratchPos
        )
                : Collections.emptyList();

        // Expose evaluated weights map for inspection/debugging
        Map<BlockPos, Double> weightSnapshot = new HashMap<>(evaluatedCells.size());
        for (var entry : evaluatedCells.entrySet()) {
            weightSnapshot.put(entry.getKey(), entry.getValue().weight);
        }

        return new MacroField(origin, radius, weightSnapshot, anchors, bestPoi);
    }

    /**
     * Lazily checks walkability, headroom, and POI weight for a single cell, caching both
     * valid and blocked results so no block is ever queried twice per scan.
     */
    @Nullable
    private static CellData evaluateCell(
            BlockGetter level,
            LivingEntity entity,
            BlockPos pos,
            int entityHeightBlocks,
            PoiEvaluator evaluator,
            Map<BlockPos, CellData> validCache,
            Set<BlockPos> blockedCache,
            BlockPos.MutableBlockPos scratch
    ) {
        CellData cached = validCache.get(pos);
        if (cached != null) return cached;
        if (blockedCache.contains(pos)) return null;

        BlockPos immutablePos = pos.immutable();

        // Check ground block directly beneath feet
        scratch.set(immutablePos.getX(), immutablePos.getY() - 1, immutablePos.getZ());
        BlockState groundState = level.getBlockState(scratch);
        if (groundState.getBlock() instanceof FenceBlock || groundState.getBlock() instanceof WallBlock) {
            blockedCache.add(immutablePos);
            return null;
        }

        VoxelShape groundShape = groundState.getCollisionShape(level, scratch);
        if (groundShape.isEmpty()) {
            blockedCache.add(immutablePos);
            return null;
        }
        double surfaceY = (immutablePos.getY() - 1) + groundShape.max(Direction.Axis.Y);

        // Check entity headroom using true collision shapes
        for (int h = 0; h < entityHeightBlocks; h++) {
            scratch.set(immutablePos.getX(), immutablePos.getY() + h, immutablePos.getZ());
            if (!level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
                blockedCache.add(immutablePos);
                return null;
            }
        }

        BlockState feetState = level.getBlockState(immutablePos);
        double weight = evaluator.evaluate(level, entity, immutablePos, feetState, groundState);
        if (Double.isInfinite(weight) && weight < 0) {
            blockedCache.add(immutablePos);
            return null;
        }

        CellData data = new CellData(weight, surfaceY);
        validCache.put(immutablePos, data);
        return data;
    }

    private static BlockPos clampTargetToBounds(BlockPos origin, BlockPos target, int radius, int verticalRadius) {
        int clampedX = Mth.clamp(target.getX(), origin.getX() - radius, origin.getX() + radius);
        int clampedY = Mth.clamp(target.getY(), origin.getY() - verticalRadius, origin.getY() + verticalRadius);
        int clampedZ = Mth.clamp(target.getZ(), origin.getZ() - radius, origin.getZ() + radius);
        return new BlockPos(clampedX, clampedY, clampedZ);
    }

    private static List<Vec3> buildLazyCoarseAnchors(
            BlockGetter level,
            LivingEntity entity,
            BlockPos start,
            BlockPos goal,
            int radius,
            int verticalRadius,
            int entityHeightBlocks,
            PoiEvaluator evaluator,
            Map<BlockPos, CellData> validCache,
            Set<BlockPos> blockedCache,
            BlockPos.MutableBlockPos scratch
    ) {
        PriorityQueue<GridNode> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
        Map<BlockPos, Double> gScore = new HashMap<>();

        gScore.put(start, 0.0D);
        open.add(new GridNode(start, Math.sqrt(start.distSqr(goal))));

        BlockPos bestReached = start;
        double bestHeuristic = start.distSqr(goal);

        // Hard expansion cap prevents worst-case stall if goal is completely walled off
        int expandedCount = 0;
        int maxExpansions = (radius * 2 + 1) * (radius * 2 + 1);

        while (!open.isEmpty() && expandedCount < maxExpansions) {
            GridNode current = open.poll();
            BlockPos currPos = current.pos;
            expandedCount++;

            double h = currPos.distSqr(goal);
            if (h < bestHeuristic) {
                bestHeuristic = h;
                bestReached = currPos;
            }

            // Stop immediately once we reach the goal cell (or adjacent to an airborne/unwalkable target)
            if (currPos.equals(goal) || h <= 1.0D) {
                bestReached = currPos;
                break;
            }

            double currentG = gScore.getOrDefault(currPos, Double.MAX_VALUE);

            for (int[] dir : CARDINAL_AND_DIAGONAL) {
                int nx = currPos.getX() + dir[0];
                int nz = currPos.getZ() + dir[1];

                if (Math.abs(nx - start.getX()) > radius || Math.abs(nz - start.getZ()) > radius) {
                    continue;
                }

                // Lazily evaluate vertical column (+1 step up down to -3 safe drop)
                for (int dy = 1; dy >= -3; dy--) {
                    int ny = currPos.getY() + dy;
                    if (Math.abs(ny - start.getY()) > verticalRadius) continue;

                    BlockPos neighbor = new BlockPos(nx, ny, nz);
                    CellData neighborData = evaluateCell(
                            level, entity, neighbor, entityHeightBlocks,
                            evaluator, validCache, blockedCache, scratch
                    );
                    if (neighborData == null) continue;

                    // Prevent diagonal corner-clipping through solid walls
                    if (dir[0] != 0 && dir[1] != 0) {
                        BlockPos sideA = new BlockPos(currPos.getX() + dir[0], currPos.getY(), currPos.getZ());
                        BlockPos sideB = new BlockPos(currPos.getX(), currPos.getY(), currPos.getZ() + dir[1]);
                        if (evaluateCell(level, entity, sideA, entityHeightBlocks, evaluator, validCache, blockedCache, scratch) == null
                                || evaluateCell(level, entity, sideB, entityHeightBlocks, evaluator, validCache, blockedCache, scratch) == null) {
                            continue;
                        }
                    }

                    double stepDist = (dir[0] != 0 && dir[1] != 0) ? 1.414D : 1.0D;
                    double dropPenalty = dy < 0 ? Math.abs(dy) * 0.5D : (dy > 0 ? 0.6D : 0.0D);
                    double stepCost = Math.max(0.1D, stepDist + dropPenalty - neighborData.weight);
                    double tentativeG = currentG + stepCost;

                    if (tentativeG < gScore.getOrDefault(neighbor, Double.MAX_VALUE)) {
                        cameFrom.put(neighbor, currPos);
                        gScore.put(neighbor, tentativeG);
                        open.add(new GridNode(neighbor, tentativeG + Math.sqrt(neighbor.distSqr(goal))));
                    }
                    break;
                }
            }
        }

        // Reconstruct block path
        List<BlockPos> rawCells = new ArrayList<>();
        BlockPos step = bestReached;
        while (step != null && !step.equals(start)) {
            rawCells.add(step);
            step = cameFrom.get(step);
        }
        Collections.reverse(rawCells);

        // Thin into coarse macro anchors every ~3 blocks so Robyn* can curve smoothly
        List<Vec3> anchors = new ArrayList<>();
        for (int i = 0; i < rawCells.size(); i++) {
            if (i % 3 == 2 || i == rawCells.size() - 1) {
                BlockPos cell = rawCells.get(i);
                CellData data = validCache.get(cell);
                double groundY = data != null ? data.surfaceY : (double) cell.getY();
                anchors.add(new Vec3(cell.getX() + 0.5D, groundY, cell.getZ() + 0.5D));
            }
        }
        return anchors;
    }

    private record GridNode(BlockPos pos, double f) {}
}