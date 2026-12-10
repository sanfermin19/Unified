package com.fermine.unified.navigation;

import net.minecraft.world.entity.LivingEntity;

public final class Robyn {

    private Robyn() {}

    public static RobynNavigator of(LivingEntity entity) {
        return ((RobynNavigable) entity).unified$getRobynNavigator();
    }
}