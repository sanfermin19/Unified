package com.fermine.unified.navigation.macro;

import com.fermine.unified.registry.UnifiedAttributes;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Scans the 3D voxel volume defined by an entity's unified:detection_radius attribute.
 * Uses lazy on-demand cell evaluation when routing to an explicit target, and bounded
 * POI scanning only when exploring without a target (target == null).
 */
public class MacroPoiScanner {

    private static final int[][] CARDINAL_AND_DIAGONAL = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private static final int MAX_EXPLORE_RADIUS = 16;

    private record CellData(double weight, double surfaceY) {}
    private record GridNode(long posKey, double g, double f) {}

    public static MacroField scan(LivingEntity entity, @Nullable Vec3 target, PoiEvaluator evaluator) {
        return scan(entity, target, evaluator, false);
    }

    public static MacroField scan(
            LivingEntity entity,
            @Nullable Vec3 target,
            PoiEvaluator evaluator,
            boolean includeDebugWeights
    ) {
        BlockGetter level = entity.level();
        BlockPos origin = entity.blockPosition();

        double rawRadius = entity.getAttributes().hasAttribute(UnifiedAttributes.DETECTION_RADIUS)
                ? entity.getAttributeValue(UnifiedAttributes.DETECTION_RADIUS)
                : 12.0D;

        int radius = Mth.clamp(Mth.floor(rawRadius), 1, 64);
        int verticalRadius = Math.min(radius, 4);
        int entityHeightBlocks = Math.max(1, Mth.ceil(entity.getBbHeight()));

        Long2ObjectOpenHashMap<CellData> evaluatedCells = new Long2ObjectOpenHashMap<>();
        LongOpenHashSet impassableCache = new LongOpenHashSet();
        BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();

        // Always evaluate origin so A* has a valid starting surface
        evaluateCell(
                level, entity, origin.getX(), origin.getY(), origin.getZ(),
                entityHeightBlocks, evaluator, evaluatedCells, impassableCache, scratchPos
        );

        BlockPos bestPoi = null;
        BlockPos goalCell;

        if (target != null) {
            goalCell = clampTargetToBounds(origin, BlockPos.containing(target), radius, verticalRadius);
        } else {
            int exploreRadius = Math.min(radius, MAX_EXPLORE_RADIUS);
            double bestPoiScore = 0.0D;
            double bestPoiDistSqr = Double.NEGATIVE_INFINITY;
            BlockPos fallbackPoi = null;
            double bestFallbackDistSqr = -1.0D;

            int ox = origin.getX();
            int oy = origin.getY();
            int oz = origin.getZ();

            for (int dx = -exploreRadius; dx <= exploreRadius; dx++) {
                for (int dz = -exploreRadius; dz <= exploreRadius; dz++) {
                    for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        int cx = ox + dx;
                        int cy = oy + dy;
                        int cz = oz + dz;

                        CellData data = evaluateCell(
                                level, entity, cx, cy, cz, entityHeightBlocks,
                                evaluator, evaluatedCells, impassableCache, scratchPos
                        );
                        if (data == null) continue;

                        double distSqr = dx * dx + dy * dy + dz * dz;
                        if (data.weight > 0.0D) {
                            // Pick highest-weight POI; break ties toward closer cells
                            if (data.weight > bestPoiScore
                                    || (data.weight == bestPoiScore && (bestPoi == null || distSqr < bestPoiDistSqr))) {
                                bestPoiScore = data.weight;
                                bestPoiDistSqr = distSqr;
                                bestPoi = new BlockPos(cx, cy, cz);
                            }
                        } else if (data.weight == 0.0D && distSqr > bestFallbackDistSqr) {
                            // Avoid always picking the NW corner when all terrain is neutral
                            if (fallbackPoi == null || entity.getRandom().nextInt(4) == 0) {
                                bestFallbackDistSqr = distSqr;
                                fallbackPoi = new BlockPos(cx, cy, cz);
                            }
                        }
                    }
                }
            }
            goalCell = (bestPoi != null) ? bestPoi : fallbackPoi;
        }

        List<Vec3> anchors = (goalCell != null && !origin.equals(goalCell))
                ? buildLazyCoarseAnchors(
                level, entity, origin, goalCell, radius, verticalRadius, entityHeightBlocks,
                evaluator, evaluatedCells, impassableCache, scratchPos
        )
                : Collections.emptyList();

        Map<BlockPos, Double> weightSnapshot;
        if (includeDebugWeights) {
            weightSnapshot = new HashMap<>(evaluatedCells.size());
            var iter = evaluatedCells.long2ObjectEntrySet().fastIterator();
            while (iter.hasNext()) {
                var entry = iter.next();
                weightSnapshot.put(BlockPos.of(entry.getLongKey()), entry.getValue().weight);
            }
        } else {
            weightSnapshot = Collections.emptyMap();
        }

        return new MacroField(origin, radius, weightSnapshot, anchors, bestPoi);
    }

    @Nullable
    private static CellData evaluateCell(
            BlockGetter level,
            LivingEntity entity,
            int x, int y, int z,
            int entityHeightBlocks,
            PoiEvaluator evaluator,
            Long2ObjectOpenHashMap<CellData> validCache,
            LongOpenHashSet blockedCache,
            BlockPos.MutableBlockPos scratch
    ) {
        long key = BlockPos.asLong(x, y, z);
        CellData cached = validCache.get(key);
        if (cached != null) return cached;
        if (blockedCache.contains(key)) return null;

        if (level instanceof LevelReader reader && !reader.hasChunk(x >> 4, z >> 4)) {
            blockedCache.add(key);
            return null;
        }

        // Check ground block directly beneath feet
        scratch.set(x, y - 1, z);
        BlockState groundState = level.getBlockState(scratch);
        if (groundState.getBlock() instanceof FenceBlock || groundState.getBlock() instanceof WallBlock) {
            blockedCache.add(key);
            return null;
        }

        VoxelShape groundShape = groundState.getCollisionShape(level, scratch);
        if (groundShape.isEmpty()) {
            blockedCache.add(key);
            return null;
        }
        double surfaceY = (y - 1) + groundShape.max(Direction.Axis.Y);

        // Allow low blocks at feet (carpets, snow layers, bottom slabs) if there is headroom above them
        scratch.set(x, y, z);
        BlockState feetState = level.getBlockState(scratch);
        VoxelShape feetShape = feetState.getCollisionShape(level, scratch);
        if (!feetShape.isEmpty()) {
            double feetTop = feetShape.max(Direction.Axis.Y);
            if (feetTop > 0.5D) {
                blockedCache.add(key);
                return null;
            }
            surfaceY = y + feetTop;
        }

        // Check entity headroom above feet
        int clearanceStart = feetShape.isEmpty() ? 0 : 1;
        for (int h = clearanceStart; h < entityHeightBlocks; h++) {
            scratch.set(x, y + h, z);
            if (!level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
                blockedCache.add(key);
                return null;
            }
        }

        BlockPos immutablePos = new BlockPos(x, y, z);
        double weight = evaluator.evaluate(level, entity, immutablePos, feetState, groundState);
        if (Double.isInfinite(weight) && weight < 0.0D) {
            blockedCache.add(key);
            return null;
        }

        CellData data = new CellData(weight, surfaceY);
        validCache.put(key, data);
        return data;
    }

    private static boolean hasHeadroom(
            BlockGetter level, int x, int y, int z, BlockPos.MutableBlockPos scratch
    ) {
        if (level instanceof LevelReader reader && !reader.hasChunk(x >> 4, z >> 4)) {
            return false;
        }
        scratch.set(x, y, z);
        return level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty();
    }

    private static boolean hasVerticalDropClearance(
            BlockGetter level, int x, int fromY, int toY, int entityHeightBlocks, BlockPos.MutableBlockPos scratch
    ) {
        // Ensure entity does not clip through thin floors/ceilings between fromY and toY
        int topY = fromY + entityHeightBlocks - 1;
        for (int y = toY + entityHeightBlocks; y <= topY; y++) {
            if (!hasHeadroom(level, x, y, 0, scratch)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasDropColumnClear(
            BlockGetter level, int x, int z, int fromY, int toY, int entityHeightBlocks, BlockPos.MutableBlockPos scratch
    ) {
        if (level instanceof LevelReader reader && !reader.hasChunk(x >> 4, z >> 4)) {
            return false;
        }
        int minClearY = toY + 1;
        int maxClearY = fromY + entityHeightBlocks - 1;
        for (int y = minClearY; y <= maxClearY; y++) {
            scratch.set(x, y, z);
            if (!level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
                return false;
            }
        }
        return true;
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
            Long2ObjectOpenHashMap<CellData> validCache,
            LongOpenHashSet blockedCache,
            BlockPos.MutableBlockPos scratch
    ) {
        PriorityQueue<GridNode> open = new PriorityQueue<>(Comparator.comparingDouble(GridNode::f));
        LongOpenHashSet closed = new LongOpenHashSet();
        Long2LongOpenHashMap cameFrom = new Long2LongOpenHashMap();
        cameFrom.defaultReturnValue(Long.MIN_VALUE);
        Long2DoubleOpenHashMap gScore = new Long2DoubleOpenHashMap();
        gScore.defaultReturnValue(Double.POSITIVE_INFINITY);

        long startKey = start.asLong();
        long goalKey = goal.asLong();
        int gx = goal.getX(), gy = goal.getY(), gz = goal.getZ();
        int sx = start.getX(), sy = start.getY();

        gScore.put(startKey, 0.0D);
        open.add(new GridNode(startKey, 0.0D, heuristic(sx, sy, start.getZ(), gx, gy, gz)));

        long bestReachedKey = startKey;
        double bestHeuristicSqr = start.distSqr(goal);

        int expandedCount = 0;
        int maxExpansions = (radius * 2 + 1) * (radius * 2 + 1);

        while (!open.isEmpty() && expandedCount < maxExpansions) {
            GridNode current = open.poll();
            long currKey = current.posKey;

            // Skip stale/duplicate PQ entries
            if (!closed.add(currKey)) continue;
            if (current.g > gScore.get(currKey)) continue;
            expandedCount++;

            int cx = BlockPos.getX(currKey);
            int cy = BlockPos.getY(currKey);
            int cz = BlockPos.getZ(currKey);

            double hSqr = distSqr(cx, cy, cz, gx, gy, gz);
            if (hSqr < bestHeuristicSqr) {
                bestHeuristicSqr = hSqr;
                bestReachedKey = currKey;
            }

            if (currKey == goalKey || hSqr <= 1.0D) {
                bestReachedKey = currKey;
                break;
            }

            double currentG = current.g;

            for (int[] dir : CARDINAL_AND_DIAGONAL) {
                int nx = cx + dir[0];
                int nz = cz + dir[1];

                if (Math.abs(nx - sx) > radius || Math.abs(nz - start.getZ()) > radius) {
                    continue;
                }

                for (int dy = 1; dy >= -3; dy--) {
                    int ny = cy + dy;
                    if (Math.abs(ny - sy) > verticalRadius) continue;

                    long neighborKey = BlockPos.asLong(nx, ny, nz);
                    if (closed.contains(neighborKey)) continue;

                    CellData neighborData = evaluateCell(
                            level, entity, nx, ny, nz, entityHeightBlocks,
                            evaluator, validCache, blockedCache, scratch
                    );
                    if (neighborData == null) continue;

                    // Vertical clearance checks for step-ups and drops
                    if (dy == 1 && !hasHeadroom(level, cx, cy + entityHeightBlocks, cz, scratch)) {
                        continue;
                    }
                    if (dy < 0 && !hasDropColumnClear(level, nx, nz, cy, ny, entityHeightBlocks, scratch)) {
                        continue;
                    }

                    // Prevent diagonal corner-clipping at the higher of the two elevations
                    if (dir[0] != 0 && dir[1] != 0) {
                        int checkY = Math.max(cy, ny);
                        if (evaluateCell(level, entity, cx + dir[0], checkY, cz, entityHeightBlocks, evaluator, validCache, blockedCache, scratch) == null
                                || evaluateCell(level, entity, cx, checkY, cz + dir[1], entityHeightBlocks, evaluator, validCache, blockedCache, scratch) == null) {
                            continue;
                        }
                    }

                    double stepDist = (dir[0] != 0 && dir[1] != 0) ? 1.41421356D : 1.0D;
                    double dropPenalty = dy < 0 ? Math.abs(dy) * 0.5D : (dy > 0 ? 0.6D : 0.0D);
                    // Additive non-negative penalty keeps A* heuristic admissible
                    double terrainPenalty = Math.max(0.0D, -neighborData.weight);
                    double stepCost = stepDist + dropPenalty + terrainPenalty;
                    double tentativeG = currentG + stepCost;

                    if (tentativeG < gScore.get(neighborKey)) {
                        cameFrom.put(neighborKey, currKey);
                        gScore.put(neighborKey, tentativeG);
                        double f = tentativeG + heuristic(nx, ny, nz, gx, gy, gz);
                        open.add(new GridNode(neighborKey, tentativeG, f));
                    }
                    break;
                }
            }
        }

        // Reconstruct raw cell path
        List<Long> rawKeys = new ArrayList<>();
        long stepKey = bestReachedKey;
        while (stepKey != Long.MIN_VALUE && stepKey != startKey) {
            rawKeys.add(stepKey);
            stepKey = cameFrom.get(stepKey);
        }
        Collections.reverse(rawKeys);

        // Corner-preserving anchor thinning: keep turns, Y-changes, every 3rd cell, and final goal
        List<Vec3> anchors = new ArrayList<>();
        int lastIdx = rawKeys.size() - 1;
        int prevDx = 0, prevDz = 0, prevY = sy;

        for (int i = 0; i <= lastIdx; i++) {
            long key = rawKeys.get(i);
            int kx = BlockPos.getX(key);
            int ky = BlockPos.getY(key);
            int kz = BlockPos.getZ(key);

            boolean isEnd = (i == lastIdx);
            boolean keep = isEnd || (i % 3 == 2);

            if (!keep && i > 0) {
                long prevKey = rawKeys.get(i - 1);
                int curDx = kx - BlockPos.getX(prevKey);
                int curDz = kz - BlockPos.getZ(prevKey);
                if (curDx != prevDx || curDz != prevDz || ky != prevY) {
                    keep = true;
                }
                prevDx = curDx;
                prevDz = curDz;
                prevY = ky;
            } else if (i == 0) {
                prevDx = kx - sx;
                prevDz = kz - start.getZ();
                prevY = ky;
            }

            if (keep) {
                CellData data = validCache.get(key);
                double groundY = data != null ? data.surfaceY : (double) ky;
                anchors.add(new Vec3(kx + 0.5D, groundY, kz + 0.5D));
            }
        }

        return anchors;
    }

    private static double distSqr(int x1, int y1, int z1, int x2, int y2, int z2) {
        double dx = x1 - x2;
        double dy = y1 - y2;
        double dz = z1 - z2;
        return dx * dx + dy * dy + dz * dz;
    }

    private static double heuristic(int x1, int y1, int z1, int x2, int y2, int z2) {
        return Math.sqrt(distSqr(x1, y1, z1, x2, y2, z2));
    }
}