package com.fermine.unified.entity;

import com.fermine.unified.ai.jane.JaneEngine;
import javax.annotation.Nullable;

public interface JaneEntity {
    @Nullable
    JaneEngine getJaneEngine();

    default boolean shouldFloatInWater() {
        return true;
    }
}