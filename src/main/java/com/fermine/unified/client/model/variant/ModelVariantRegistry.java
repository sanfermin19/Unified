package com.fermine.unified.client.model.variant;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

public final class ModelVariantRegistry<V extends Enum<V> & ModelVariant<?>> {

    private final Map<Integer, V> idToVariantMap = new HashMap<>();
    private final V defaultVariant;

    public ModelVariantRegistry(V[] variants, V defaultVariant) {
        this.defaultVariant = defaultVariant;
        for (V variant : variants) {
            this.idToVariantMap.put(variant.getId(), variant);
        }
    }

    public V getById(int id) {
        return this.idToVariantMap.getOrDefault(id, this.defaultVariant);
    }

    public static <V extends Enum<V> & ModelVariant<?>> Function<Integer, V> createLookup(V[] values, V fallback) {
        ModelVariantRegistry<V> registry = new ModelVariantRegistry<>(values, fallback);
        return registry::getById;
    }
}