package com.fermine.unified.client.model.variant;

import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.resources.ResourceLocation;

/**
 * Standard contract pairing a numeric variant ID with a baked ModelLayerLocation,
 * a geometry type key, and a texture ResourceLocation.
 */
public interface ModelVariant<M> {
    int getId();
    ModelLayerLocation getLayerLocation();
    M getModelType();
    ResourceLocation getTextureLocation();
}