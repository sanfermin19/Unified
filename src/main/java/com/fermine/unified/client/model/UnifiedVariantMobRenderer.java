package com.fermine.unified.client.model;

import com.fermine.unified.client.model.variant.ModelVariant;
import com.fermine.unified.client.model.variant.ModelVariantRegistry;
import com.fermine.unified.entity.VariantEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Drop-in MobRenderer that bakes one model instance per variant enum entry
 * and automatically swaps both geometry and texture based on VariantEntity#getVariantId().
 */
public class UnifiedVariantMobRenderer<T extends Mob & VariantEntity, M extends EntityModel<T>, V extends Enum<V> & ModelVariant<?>>
        extends MobRenderer<T, M> {

    private final ModelVariantRegistry<V> registry;
    private final Map<V, M> bakedModels;

    public UnifiedVariantMobRenderer(
            EntityRendererProvider.Context context,
            Class<V> variantClass,
            V[] variants,
            V defaultVariant,
            Function<ModelPart, M> modelFactory,
            float shadowRadius
    ) {
        super(context, modelFactory.apply(context.bakeLayer(defaultVariant.getLayerLocation())), shadowRadius);
        this.registry = new ModelVariantRegistry<>(variants, defaultVariant);
        this.bakedModels = new EnumMap<>(variantClass);

        for (V variant : variants) {
            ModelPart root = context.bakeLayer(variant.getLayerLocation());
            this.bakedModels.put(variant, modelFactory.apply(root));
        }
    }

    protected V resolveVariant(T entity) {
        return this.registry.getById(entity.getVariantId());
    }

    @Override
    public void render(T entity, float entityYaw, float partialTicks, PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        V variant = resolveVariant(entity);
        M variantModel = this.bakedModels.get(variant);
        if (variantModel != null) {
            this.model = variantModel;
        }
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return resolveVariant(entity).getTextureLocation();
    }
}