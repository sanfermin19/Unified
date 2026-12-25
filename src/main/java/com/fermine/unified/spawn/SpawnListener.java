package com.fermine.unified.spawn;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SpawnListener extends SimpleJsonResourceReloadListener {
    private static final Logger LOG = LoggerFactory.getLogger("unified/spawns");
    private static final Gson GSON = new Gson();
    private static Map<ResourceLocation, SpawnData> BY_BIOME = Map.of();

    public SpawnListener() {
        super(GSON, "spawns");
    }

    @Override
    protected void apply(
            Map<ResourceLocation, JsonElement> objects,
            ResourceManager manager,
            ProfilerFiller profiler
    ) {
        Map<ResourceLocation, SpawnData> parsed = new HashMap<>();

        for (Map.Entry<ResourceLocation, JsonElement> entry : objects.entrySet()) {
            ResourceLocation fileId = entry.getKey();
            SpawnData.CODEC.parse(JsonOps.INSTANCE, entry.getValue())
                    .resultOrPartial(err -> LOG.error("Failed to parse spawn data {}: {}", fileId, err))
                    .ifPresent(data -> {
                        if (parsed.put(data.biome(), data) != null) {
                            LOG.warn("Overwrote spawn data for biome {} from {}", data.biome(), fileId);
                        }
                    });
        }

        BY_BIOME = Map.copyOf(parsed);
        LOG.info("Loaded {} spawn data definitions", BY_BIOME.size());
    }

    public static SpawnData get(ResourceLocation biomeId) {
        return BY_BIOME.get(biomeId);
    }

    public static boolean isManaged(ResourceLocation biomeId) {
        return BY_BIOME.containsKey(biomeId);
    }

    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new SpawnListener());
    }

    public static void onPositionCheck(MobSpawnEvent.PositionCheck event) {
        MobCategory category = event.getEntity().getType().getCategory();
        if (category != MobCategory.CREATURE && category != MobCategory.AMBIENT) {
            return;
        }

        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        event.getLevel().getBiome(pos).unwrapKey().ifPresent(key -> {
            if (isManaged(key.location())) {
                event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
            }
        });
    }
}
