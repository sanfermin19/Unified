package com.fermine.unified.spawn;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class UnifiedSpawner {
    public static final int SPAWN_GRID_CHUNKS = 8;
    public static final int REGION_TICK_INTERVAL = 80;
    private static final int WARMUP_TICKS = 120;
    private static final double MAX_PREDATOR_PREY_RATIO = 0.25;
    private static final double MIN_PLAYER_DIST_SQ = 24.0 * 24.0;
    private static final double MAX_PLAYER_DIST_SQ = 128.0 * 128.0;
    private static final int POSITION_ATTEMPTS = 8;

    private UnifiedSpawner() {}

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (level.players().isEmpty()) {
            return;
        }

        long gameTime = level.getGameTime();
        if (gameTime < WARMUP_TICKS) {
            return;
        }

        Set<Long> activeRegions = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            int prx = Math.floorDiv(player.chunkPosition().x, SPAWN_GRID_CHUNKS);
            int prz = Math.floorDiv(player.chunkPosition().z, SPAWN_GRID_CHUNKS);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    activeRegions.add(ChunkPos.asLong(prx + dx, prz + dz));
                }
            }
        }

        RegionEcologySavedData ecology = RegionEcologySavedData.get(level);

        for (long regionKey : activeRegions) {
            if (Math.floorMod(gameTime + regionKey, REGION_TICK_INTERVAL) != 0) {
                continue;
            }
            int rx = ChunkPos.getX(regionKey);
            int rz = ChunkPos.getZ(regionKey);
            tickRegion(level, rx, rz, ecology);
            break; // Max 1 region census/spawn per server tick
        }
    }

    private static void tickRegion(ServerLevel level, int rx, int rz, RegionEcologySavedData ecology) {
        int minChunkX = rx * SPAWN_GRID_CHUNKS;
        int minChunkZ = rz * SPAWN_GRID_CHUNKS;
        int centerChunkX = minChunkX + (SPAWN_GRID_CHUNKS / 2);
        int centerChunkZ = minChunkZ + (SPAWN_GRID_CHUNKS / 2);

        if (!level.hasChunk(centerChunkX, centerChunkZ)) {
            return;
        }

        BlockPos samplePos = new BlockPos((centerChunkX << 4) + 8, level.getSeaLevel(), (centerChunkZ << 4) + 8);
        Optional<ResourceLocation> biomeIdOpt = level.getBiome(samplePos).unwrapKey().map(k -> k.location());
        if (biomeIdOpt.isEmpty()) {
            return;
        }

        SpawnData data = SpawnListener.get(biomeIdOpt.get());
        if (data == null || data.entries().isEmpty()) {
            return;
        }

        long stateKey = RegionEcologySavedData.toRegionKey(centerChunkX, centerChunkZ);
        Census census = runCensus(level, minChunkX, minChunkZ, data);

        // Clear depletion flag if >= 2 entities were bred or placed back into the region
        for (Map.Entry<ResourceLocation, Integer> entry : census.speciesCounts.entrySet()) {
            if (entry.getValue() >= 2 && ecology.isDepleted(stateKey, entry.getKey())) {
                ecology.clearDepleted(stateKey, entry.getKey());
            }
        }

        long dayTime = level.getDayTime();
        List<WeightedEntry> candidates = new ArrayList<>();
        double totalWeight = 0.0;

        for (SpawnData.SpawnEntry entry : data.entries()) {
            if (!entry.time().matches(dayTime)) {
                continue;
            }
            if (ecology.isDepleted(stateKey, entry.entity())) {
                continue;
            }

            int speciesCount = census.speciesCounts.getOrDefault(entry.entity(), 0);
            if (speciesCount >= entry.maxPerRegion()) {
                continue;
            }

            int tierCount = census.sizeCounts.getOrDefault(entry.size(), 0);
            if (tierCount >= data.capFor(entry.size())) {
                continue;
            }

            if (!passesTierThresholds(entry, data, census)) {
                continue;
            }

            if (isPredatorCapped(entry, census)) {
                continue;
            }

            double weight = computeWeight(entry, speciesCount, census);
            if (weight > 0.0) {
                candidates.add(new WeightedEntry(entry, weight));
                totalWeight += weight;
            }
        }

        if (candidates.isEmpty() || totalWeight <= 0.0) {
            return;
        }

        SpawnData.SpawnEntry chosen = pickWeighted(candidates, totalWeight, level.random);
        int currentCount = census.speciesCounts.getOrDefault(chosen.entity(), 0);
        attemptGroupSpawn(level, minChunkX, minChunkZ, chosen, currentCount);
    }

    private static Census runCensus(ServerLevel level, int minChunkX, int minChunkZ, SpawnData data) {
        Map<ResourceLocation, SpawnData.SpawnEntry> entryLookup = new HashMap<>();
        for (SpawnData.SpawnEntry e : data.entries()) {
            entryLookup.put(e.entity(), e);
        }

        AABB box = regionBounds(level, minChunkX, minChunkZ);
        List<LivingEntity> entities = level.getEntitiesOfClass(LivingEntity.class, box, Entity::isAlive);

        Census census = new Census();
        for (LivingEntity entity : entities) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            SpawnData.SpawnEntry def = entryLookup.get(id);
            if (def == null) {
                continue;
            }
            census.speciesCounts.merge(id, 1, Integer::sum);
            census.sizeCounts.merge(def.size(), 1, Integer::sum);
            census.dietCounts.merge(def.diet().toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        return census;
    }

    private static boolean passesTierThresholds(SpawnData.SpawnEntry entry, SpawnData data, Census census) {
        int smallCount = census.sizeCounts.getOrDefault(SpawnData.SizeTier.SMALL, 0);
        int mediumCount = census.sizeCounts.getOrDefault(SpawnData.SizeTier.MEDIUM, 0);
        int preyCount = smallCount + mediumCount;

        return switch (entry.size()) {
            case SMALL -> true;
            case MEDIUM -> smallCount >= data.threshold("medium_requires_small", 0);
            case LARGE -> smallCount >= data.threshold("large_requires_small", 0);
            case APEX -> preyCount >= data.threshold("apex_requires_prey", 0);
        };
    }

    private static boolean isPredatorCapped(SpawnData.SpawnEntry entry, Census census) {
        if (!"predator".equalsIgnoreCase(entry.diet())) {
            return false;
        }
        int predators = census.dietCounts.getOrDefault("predator", 0);
        int prey = census.dietCounts.getOrDefault("herbivore", 0)
                + census.dietCounts.getOrDefault("omnivore", 0);

        if (prey < 4) {
            return true;
        }
        return (predators + 1) > Math.max(1, (int) Math.floor(prey * MAX_PREDATOR_PREY_RATIO));
    }

    private static double computeWeight(SpawnData.SpawnEntry entry, int speciesCount, Census census) {
        double weight = entry.weight();
        if (weight <= 0.0) {
            return 0.0;
        }

        // Slight boost when 1-3 exist to fill out group sizes
        if (speciesCount >= 1 && speciesCount <= 3) {
            weight *= 1.25;
        }

        // Additive bias bonus, capped at +100% (2.0x)
        double biasBonus = 0.0;
        for (String key : entry.biasedBy()) {
            String normalized = key.toLowerCase(Locale.ROOT);
            int matchCount = census.dietCounts.getOrDefault(normalized, 0);
            if (matchCount == 0) {
                for (SpawnData.SizeTier tier : SpawnData.SizeTier.values()) {
                    if (tier.getSerializedName().equals(normalized)) {
                        matchCount = census.sizeCounts.getOrDefault(tier, 0);
                        break;
                    }
                }
            }
            if (matchCount > 0) {
                biasBonus += 0.06 * Math.min(matchCount, 10);
            }
        }

        return weight * (1.0 + Math.min(biasBonus, 1.0));
    }

    private static SpawnData.SpawnEntry pickWeighted(List<WeightedEntry> list, double totalWeight, RandomSource rand) {
        double roll = rand.nextDouble() * totalWeight;
        double acc = 0.0;
        for (WeightedEntry item : list) {
            acc += item.weight;
            if (roll <= acc) {
                return item.entry;
            }
        }
        return list.get(list.size() - 1).entry;
    }

    private static void attemptGroupSpawn(
            ServerLevel level,
            int minChunkX,
            int minChunkZ,
            SpawnData.SpawnEntry entry,
            int currentCount
    ) {
        Optional<EntityType<?>> typeOpt = BuiltInRegistries.ENTITY_TYPE.getOptional(entry.entity());
        if (typeOpt.isEmpty()) {
            return;
        }
        EntityType<?> type = typeOpt.get();
        RandomSource rand = level.random;

        int minX = minChunkX << 4;
        int minZ = minChunkZ << 4;
        int span = SPAWN_GRID_CHUNKS << 4;

        BlockPos anchor = null;
        for (int i = 0; i < POSITION_ATTEMPTS; i++) {
            int x = minX + rand.nextInt(span);
            int z = minZ + rand.nextInt(span);
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue;
            }

            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (y < entry.minY() || y > entry.maxY()) {
                continue;
            }

            BlockPos candidate = new BlockPos(x, y, z);
            if (!isValidPlayerDistance(level, candidate)) {
                continue;
            }
            if (!SpawnPlacements.isSpawnPositionOk(type, level, candidate)) {
                continue;
            }
            if (!level.noCollision(type.getSpawnAABB(x + 0.5, y, z + 0.5))) {
                continue;
            }

            anchor = candidate;
            break;
        }

        if (anchor == null) {
            return;
        }

        int desired = entry.minGroup() + rand.nextInt(Math.max(1, entry.maxGroup() - entry.minGroup() + 1));
        int toSpawn = Math.min(desired, entry.maxPerRegion() - currentCount);

        for (int i = 0; i < toSpawn; i++) {
            int ox = anchor.getX() + rand.nextInt(7) - 3;
            int oz = anchor.getZ() + rand.nextInt(7) - 3;
            int oy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ox, oz);
            BlockPos pos = new BlockPos(ox, oy, oz);

            if (oy < entry.minY() || oy > entry.maxY() || !level.noCollision(type.getSpawnAABB(ox + 0.5, oy, oz + 0.5))) {
                continue;
            }

            Entity entity = type.create(level);
            if (entity == null) {
                continue;
            }
            entity.moveTo(ox + 0.5, oy, oz + 0.5, rand.nextFloat() * 360.0f, 0.0f);

            if (entity instanceof Mob mob) {
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null);
            }
            level.addFreshEntityWithPassengers(entity);
        }
    }

    private static boolean isValidPlayerDistance(ServerLevel level, BlockPos pos) {
        double nearestSq = Double.MAX_VALUE;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            double distSq = player.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            if (distSq < nearestSq) {
                nearestSq = distSq;
            }
        }
        return nearestSq >= MIN_PLAYER_DIST_SQ && nearestSq <= MAX_PLAYER_DIST_SQ;
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity dying = event.getEntity();
        if (!(dying.level() instanceof ServerLevel level) || dying instanceof ServerPlayer) {
            return;
        }

        BlockPos pos = dying.blockPosition();
        Optional<ResourceLocation> biomeIdOpt = level.getBiome(pos).unwrapKey().map(k -> k.location());
        if (biomeIdOpt.isEmpty()) {
            return;
        }

        SpawnData data = SpawnListener.get(biomeIdOpt.get());
        if (data == null) {
            return;
        }

        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(dying.getType());
        boolean tracked = data.entries().stream().anyMatch(e -> e.entity().equals(entityId));
        if (!tracked) {
            return;
        }

        int rx = Math.floorDiv(pos.getX() >> 4, SPAWN_GRID_CHUNKS);
        int rz = Math.floorDiv(pos.getZ() >> 4, SPAWN_GRID_CHUNKS);
        AABB box = regionBounds(level, rx * SPAWN_GRID_CHUNKS, rz * SPAWN_GRID_CHUNKS);

        List<? extends Entity> remaining = level.getEntities(
                dying.getType(),
                box,
                e -> e != dying && e.isAlive()
        );

        if (remaining.isEmpty()) {
            long stateKey = RegionEcologySavedData.toRegionKey(pos.getX() >> 4, pos.getZ() >> 4);
            RegionEcologySavedData.get(level).markDepleted(stateKey, entityId);
        }
    }

    private static AABB regionBounds(ServerLevel level, int minChunkX, int minChunkZ) {
        int minX = minChunkX << 4;
        int minZ = minChunkZ << 4;
        int size = SPAWN_GRID_CHUNKS << 4;
        return new AABB(minX, level.getMinBuildHeight(), minZ, minX + size, level.getMaxBuildHeight(), minZ + size);
    }

    private static final class Census {
        final Map<ResourceLocation, Integer> speciesCounts = new HashMap<>();
        final Map<SpawnData.SizeTier, Integer> sizeCounts = new EnumMap<>(SpawnData.SizeTier.class);
        final Map<String, Integer> dietCounts = new HashMap<>();
    }

    private record WeightedEntry(SpawnData.SpawnEntry entry, double weight) {}
}