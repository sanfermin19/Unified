package com.fermine.unified;

import com.fermine.unified.registry.UnifiedAttributes;
import com.fermine.unified.spawn.SpawnListener;
import com.fermine.unified.spawn.UnifiedSpawner;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod(Unified.MODID)
public class Unified {
    public static final String MODID = "unified";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Unified(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(this::commonSetup);
        NeoForge.EVENT_BUS.addListener(SpawnListener::onAddReloadListeners);
        NeoForge.EVENT_BUS.addListener(SpawnListener::onPositionCheck);
        NeoForge.EVENT_BUS.addListener(UnifiedSpawner::onLevelTick);
        NeoForge.EVENT_BUS.addListener(UnifiedSpawner::onLivingDeath);
        UnifiedAttributes.register(modEventBus);
    }

    public static double getDetectionRadius(LivingEntity entity) {
        return entity.getAttributes().hasAttribute(UnifiedAttributes.DETECTION_RADIUS)
                ? entity.getAttributeValue(UnifiedAttributes.DETECTION_RADIUS)
                : 12.0D;
    }


    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("Unified core initialized.");
    }
}