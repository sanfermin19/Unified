package com.fermine.unified.entity;

import com.fermine.unified.collision.BoneHitResult;
import com.fermine.unified.collision.OrientedBoxManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import javax.annotation.Nullable;
import java.util.Map;

public interface OrientedBoxEntity {

    @Nullable
    OrientedBoxManager getOrientedBoxManager();

    Map<String, Matrix4f> getAnimatedBoneMatrices();

    default BoneHitResult performOrientedBoxTrace(Entity attacker, Vec3 rayStart, Vec3 rayEnd) {
        OrientedBoxManager manager = getOrientedBoxManager();
        if (manager == null || !(this instanceof Entity target)) {
            return BoneHitResult.MISS;
        }
        return manager.rayTrace(attacker, target, rayStart, rayEnd, getAnimatedBoneMatrices());
    }
}