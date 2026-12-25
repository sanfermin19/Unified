package com.fermine.unified.spawn;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class RegionEcologySavedData extends SavedData {
    public static final int STATE_GRID_CHUNKS = 16;
    private static final String DATA_NAME = "unified_region_ecology";

    private static final Factory<RegionEcologySavedData> FACTORY =
            new Factory<>(RegionEcologySavedData::new, RegionEcologySavedData::load);

    private final Map<Long, RegionState> regions = new HashMap<>();

    public static RegionEcologySavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static long toRegionKey(int chunkX, int chunkZ) {
        int rx = Math.floorDiv(chunkX, STATE_GRID_CHUNKS);
        int rz = Math.floorDiv(chunkZ, STATE_GRID_CHUNKS);
        return ChunkPos.asLong(rx, rz);
    }

    public RegionState getOrCreate(long regionKey) {
        return regions.computeIfAbsent(regionKey, k -> new RegionState());
    }

    public boolean isDepleted(long regionKey, ResourceLocation entityId) {
        RegionState state = regions.get(regionKey);
        return state != null && state.depletedEntities.contains(entityId);
    }

    public void markDepleted(long regionKey, ResourceLocation entityId) {
        RegionState state = getOrCreate(regionKey);
        if (state.depletedEntities.add(entityId)) {
            state.recoveryDays.remove(entityId);
            setDirty();
        }
    }

    public void clearDepleted(long regionKey, ResourceLocation entityId) {
        RegionState state = regions.get(regionKey);
        if (state != null && state.depletedEntities.remove(entityId)) {
            state.recoveryDays.remove(entityId);
            setDirty();
        }
    }

    public int incrementRecoveryDay(long regionKey, ResourceLocation entityId) {
        RegionState state = getOrCreate(regionKey);
        int days = state.recoveryDays.merge(entityId, 1, Integer::sum);
        setDirty();
        return days;
    }

    public void updateSurfaceMetrics(long regionKey, SurfaceMetrics metrics) {
        RegionState state = getOrCreate(regionKey);
        state.surface = metrics;
        setDirty();
    }

    public SurfaceMetrics getSurfaceMetrics(long regionKey) {
        RegionState state = regions.get(regionKey);
        return state != null ? state.surface : SurfaceMetrics.EMPTY;
    }

    @Override
    public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, RegionState> entry : regions.entrySet()) {
            RegionState state = entry.getValue();
            if (state.depletedEntities.isEmpty()
                    && state.recoveryDays.isEmpty()
                    && state.surface.lastSampleTick() < 0L) {
                continue;
            }
            CompoundTag tag = state.save();
            tag.putLong("key", entry.getKey());
            list.add(tag);
        }
        root.put("regions", list);
        return root;
    }

    private static RegionEcologySavedData load(CompoundTag root, HolderLookup.Provider registries) {
        RegionEcologySavedData data = new RegionEcologySavedData();
        ListTag list = root.getList("regions", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            long key = tag.getLong("key");
            data.regions.put(key, RegionState.load(tag));
        }
        return data;
    }

    public static final class RegionState {
        public final Set<ResourceLocation> depletedEntities = new HashSet<>();
        public final Map<ResourceLocation, Integer> recoveryDays = new HashMap<>();
        public SurfaceMetrics surface = SurfaceMetrics.EMPTY;

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();

            ListTag depleted = new ListTag();
            for (ResourceLocation id : depletedEntities) {
                depleted.add(StringTag.valueOf(id.toString()));
            }
            tag.put("depleted", depleted);

            CompoundTag recovery = new CompoundTag();
            for (Map.Entry<ResourceLocation, Integer> e : recoveryDays.entrySet()) {
                recovery.putInt(e.getKey().toString(), e.getValue());
            }
            tag.put("recovery_days", recovery);
            tag.put("surface", surface.save());
            return tag;
        }

        private static RegionState load(CompoundTag tag) {
            RegionState state = new RegionState();

            ListTag depleted = tag.getList("depleted", Tag.TAG_STRING);
            for (int i = 0; i < depleted.size(); i++) {
                ResourceLocation id = ResourceLocation.tryParse(depleted.getString(i));
                if (id != null) {
                    state.depletedEntities.add(id);
                }
            }

            CompoundTag recovery = tag.getCompound("recovery_days");
            for (String key : recovery.getAllKeys()) {
                ResourceLocation id = ResourceLocation.tryParse(key);
                if (id != null) {
                    state.recoveryDays.put(id, recovery.getInt(key));
                }
            }

            if (tag.contains("surface", Tag.TAG_COMPOUND)) {
                state.surface = SurfaceMetrics.load(tag.getCompound("surface"));
            }
            return state;
        }
    }

    public record SurfaceMetrics(
            float grassRatio,
            float coarseDirtRatio,
            int flowerCount,
            int leafCanopyCount,
            long lastSampleTick
    ) {
        public static final SurfaceMetrics EMPTY = new SurfaceMetrics(0f, 0f, 0, 0, -1L);

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putFloat("grass", grassRatio);
            tag.putFloat("coarse_dirt", coarseDirtRatio);
            tag.putInt("flowers", flowerCount);
            tag.putInt("canopy", leafCanopyCount);
            tag.putLong("tick", lastSampleTick);
            return tag;
        }

        public static SurfaceMetrics load(CompoundTag tag) {
            return new SurfaceMetrics(
                    tag.getFloat("grass"),
                    tag.getFloat("coarse_dirt"),
                    tag.getInt("flowers"),
                    tag.getInt("canopy"),
                    tag.getLong("tick")
            );
        }
    }
}