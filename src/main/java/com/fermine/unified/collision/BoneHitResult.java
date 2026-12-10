package com.fermine.unified.collision;

import net.minecraft.world.phys.Vec3;

public record BoneHitResult(String boneName, Vec3 hitLocation, float damageMultiplier, boolean hit) {

    public static final BoneHitResult MISS = new BoneHitResult("", Vec3.ZERO, 1.0F, false);

    public boolean isHit() {
        return this.hit;
    }

    public String getBoneName() {
        return this.boneName != null ? this.boneName : "";
    }
}