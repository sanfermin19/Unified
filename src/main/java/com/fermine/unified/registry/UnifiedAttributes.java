package com.fermine.unified.registry;

import com.fermine.unified.Unified;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = Unified.MODID)
public class UnifiedAttributes {

    public static final DeferredRegister<Attribute> ATTRIBUTES =
            DeferredRegister.create(BuiltInRegistries.ATTRIBUTE, Unified.MODID);

    /**
     * Macro spatial awareness radius (in blocks) for Robyn* navigation.
     * Baseline: 12.0 blocks outward (a 24x24x24 radius envelope around the entity).
     * Synced to client so debug visualizers and client HUDs can read it directly.
     */
    public static final DeferredHolder<Attribute, Attribute> DETECTION_RADIUS = ATTRIBUTES.register(
            "detection_radius",
            () -> new RangedAttribute(
                    "attribute.name.unified.detection_radius",
                    12.0D, // default
                    0.0D,  // min
                    128.0D // max
            ).setSyncable(true)
    );

    public static void register(IEventBus modEventBus) {
        ATTRIBUTES.register(modEventBus);
    }

    @SubscribeEvent
    public static void onEntityAttributeModification(EntityAttributeModificationEvent event) {
        // Attach detection_radius to EVERY LivingEntity type (vanilla, modded, and players)
        for (EntityType<? extends LivingEntity> entityType : event.getTypes()) {
            if (!event.has(entityType, DETECTION_RADIUS)) {
                event.add(entityType, DETECTION_RADIUS);
            }
        }
    }
}