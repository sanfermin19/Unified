package com.fermine.unified.collision;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public interface BoneListener {
    default void onTick(LivingEntity entity, String boneName, Vector3f worldPos, int ticks) {}
    default void onHit(Entity attacker, LivingEntity target, String boneName, Vec3 hitLocation) {}
    default void onDeath(LivingEntity entity, String boneName, Vector3f worldPos) {}
}