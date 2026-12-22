package com.fermine.unified.navigation.macro;

import com.fermine.unified.registry.UnifiedAttributes;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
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

    private static final int MAX_EXPLORE_RADIUS = 12;
    private static final int MAX_A_STAR_EXPANSIONS = 1024;
    private static final double SQRT_2 = 1.41421356D;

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
        LevelReader reader = (level instanceof LevelReader lr) ? lr : null;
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
                level, reader, entity, origin.getX(), origin.getY(), origin.getZ(),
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
                int cx = ox + dx;
                int chunkX = cx >> 4;
                for (int dz = -exploreRadius; dz <= exploreRadius; dz++) {
                    int cz = oz + dz;
                    if (reader != null && !reader.hasChunk(chunkX, cz >> 4)) {
                        continue;
                    }
                    for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        int cy = oy + dy;

                        CellData data = evaluateCell(
                                level, reader, entity, cx, cy, cz, entityHeightBlocks,
                                evaluator, evaluatedCells, impassableCache, scratchPos
                        );
                        if (data == null) continue;

                        double distSqr = dx * dx + dy * dy + dz * dz;
                        if (data.weight > 0.0D) {
                            if (data.weight > bestPoiScore
                                    || (data.weight == bestPoiScore && (bestPoi == null || distSqr < bestPoiDistSqr))) {
                                bestPoiScore = data.weight;
                                bestPoiDistSqr = distSqr;
                                bestPoi = new BlockPos(cx, cy, cz);
                            }
                        } else if (data.weight == 0.0D && distSqr > bestFallbackDistSqr) {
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
                level, reader, entity, origin, goalCell, radius, verticalRadius, entityHeightBlocks,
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
            @Nullable LevelReader reader,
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

        if (reader != null && !reader.hasChunk(x >> 4, z >> 4)) {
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

        // Reuse scratch position (evaluators should call .immutable() if retaining feetPos)
        scratch.set(x, y, z);
        double weight = evaluator.evaluate(level, entity, scratch, feetState, groundState);
        if (Double.isInfinite(weight) && weight < 0.0D) {
            blockedCache.add(key);
            return null;
        }

        CellData data = new CellData(weight, surfaceY);
        validCache.put(key, data);
        return data;
    }

    private static boolean hasHeadroom(
            BlockGetter level, @Nullable LevelReader reader, int x, int y, int z, BlockPos.MutableBlockPos scratch
    ) {
        if (reader != null && !reader.hasChunk(x >> 4, z >> 4)) {
            return false;
        }
        scratch.set(x, y, z);
        return level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty();
    }

    private static boolean hasDropColumnClear(
            BlockGetter level,
            @Nullable LevelReader reader,
            int x, int z, int fromY, int toY,
            int entityHeightBlocks,
            BlockPos.MutableBlockPos scratch
    ) {
        if (reader != null && !reader.hasChunk(x >> 4, z >> 4)) {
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
            @Nullable LevelReader reader,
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
        int sx = start.getX(), sy = start.getY(), sz = start.getZ();

        gScore.put(startKey, 0.0D);
        open.add(new GridNode(startKey, 0.0D, heuristic(sx, sy, sz, gx, gy, gz)));

        long bestReachedKey = startKey;
        double bestHeuristicSqr = start.distSqr(goal);

        int expandedCount = 0;
        int maxExpansions = Math.min((radius * 2 + 1) * (radius * 2 + 1), MAX_A_STAR_EXPANSIONS);

        while (!open.isEmpty() && expandedCount < maxExpansions) {
            GridNode current = open.poll();
            long currKey = current.posKey;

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

                if (Math.abs(nx - sx) > radius || Math.abs(nz - sz) > radius) {
                    continue;
                }

                for (int dy = 1; dy >= -3; dy--) {
                    int ny = cy + dy;
                    if (Math.abs(ny - sy) > verticalRadius) continue;

                    long neighborKey = BlockPos.asLong(nx, ny, nz);
                    if (closed.contains(neighborKey)) continue;

                    CellData neighborData = evaluateCell(
                            level, reader, entity, nx, ny, nz, entityHeightBlocks,
                            evaluator, validCache, blockedCache, scratch
                    );
                    if (neighborData == null) continue;

                    if (dy == 1 && !hasHeadroom(level, reader, cx, cy + entityHeightBlocks, cz, scratch)) {
                        continue;
                    }
                    if (dy < 0 && !hasDropColumnClear(level, reader, nx, nz, cy, ny, entityHeightBlocks, scratch)) {
                        continue;
                    }

                    // Prevent diagonal corner-clipping at the higher of the two elevations
                    if (dir[0] != 0 && dir[1] != 0) {
                        int checkY = Math.max(cy, ny);
                        if (evaluateCell(level, reader, entity, cx + dir[0], checkY, cz, entityHeightBlocks, evaluator, validCache, blockedCache, scratch) == null
                                || evaluateCell(level, reader, entity, cx, checkY, cz + dir[1], entityHeightBlocks, evaluator, validCache, blockedCache, scratch) == null) {
                            continue;
                        }
                    }

                    double stepDist = (dir[0] != 0 && dir[1] != 0) ? SQRT_2 : 1.0D;
                    double dropPenalty = dy < 0 ? Math.abs(dy) * 0.5D : (dy > 0 ? 0.6D : 0.0D);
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

        // Reconstruct raw cell path without Long boxing
        LongArrayList rawKeys = new LongArrayList();
        long stepKey = bestReachedKey;
        while (stepKey != Long.MIN_VALUE && stepKey != startKey) {
            rawKeys.add(stepKey);
            stepKey = cameFrom.get(stepKey);
        }

        // Reverse in place
        for (int lo = 0, hi = rawKeys.size() - 1; lo < hi; lo++, hi--) {
            long tmp = rawKeys.getLong(lo);
            rawKeys.set(lo, rawKeys.getLong(hi));
            rawKeys.set(hi, tmp);
        }

        // Corner-preserving anchor thinning: keep turns, Y-changes, every 3rd cell, and final goal
        List<Vec3> anchors = new ArrayList<>();
        int lastIdx = rawKeys.size() - 1;
        int prevDx = 0, prevDz = 0, prevY = sy;

        for (int i = 0; i <= lastIdx; i++) {
            long key = rawKeys.getLong(i);
            int kx = BlockPos.getX(key);
            int ky = BlockPos.getY(key);
            int kz = BlockPos.getZ(key);

            boolean isEnd = (i == lastIdx);
            boolean keep = isEnd || (i % 3 == 2);

            if (i == 0) {
                prevDx = kx - sx;
                prevDz = kz - sz;
                prevY = ky;
            } else {
                long prevKey = rawKeys.getLong(i - 1);
                int curDx = kx - BlockPos.getX(prevKey);
                int curDz = kz - BlockPos.getZ(prevKey);
                if (curDx != prevDx || curDz != prevDz || ky != prevY) {
                    keep = true;
                }
                prevDx = curDx;
                prevDz = curDz;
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

    /**
     * Admissible 3D octile heuristic matching cardinal (1.0), diagonal (sqrt(2)),
     * and minimum vertical penalty (0.5 per block).
     */
    private static double heuristic(int x1, int y1, int z1, int x2, int y2, int z2) {
        int dx = Math.abs(x1 - x2);
        int dy = Math.abs(y1 - y2);
        int dz = Math.abs(z1 - z2);
        int minXZ = Math.min(dx, dz);
        int maxXZ = Math.max(dx, dz);
        return (maxXZ - minXZ) + (SQRT_2 * minXZ) + (0.5D * dy);
    }
}