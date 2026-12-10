package com.fermine.unified.collision;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/**
 * Fired when an attack or raycast intersects an OrientedBox bone hitbox.
 * Listeners (like Cunabula weakpoint rules) can read or adjust getDamageMultiplier().
 */
public class BoneHitEvent extends Event implements ICancellableEvent {

    private final Entity attacker;
    private final LivingEntity target;
    private final BoneHitResult hitResult;
    private final Vec3 rayStart;
    private final Vec3 rayEnd;
    private float damageMultiplier;

    public BoneHitEvent(Entity attacker, LivingEntity target, BoneHitResult hitResult, Vec3 rayStart, Vec3 rayEnd) {
        this.attacker = attacker;
        this.target = target;
        this.hitResult = hitResult;
        this.rayStart = rayStart;
        this.rayEnd = rayEnd;
        this.damageMultiplier = hitResult.damageMultiplier();
    }

    public Entity getAttacker() { return attacker; }
    public LivingEntity getTarget() { return target; }
    public BoneHitResult getHitResult() { return hitResult; }
    public String getHitBone() { return hitResult.getBoneName(); }
    public Vec3 getRayStart() { return rayStart; }
    public Vec3 getRayEnd() { return rayEnd; }

    public float getDamageMultiplier() { return damageMultiplier; }
    public void setDamageMultiplier(float damageMultiplier) { this.damageMultiplier = damageMultiplier; }
}