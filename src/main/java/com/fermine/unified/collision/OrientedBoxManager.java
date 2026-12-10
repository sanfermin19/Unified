package com.fermine.unified.collision;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Manages one merged OrientedBox per tracked bone on an entity, along with per-bone FX/hit listeners.
 */
public class OrientedBoxManager {

    private final Map<String, OrientedBox> boxes = new LinkedHashMap<>();
    private final Map<String, List<BoneListener>> boneListeners = new HashMap<>();
    private final Map<String, Integer> tickCounters = new HashMap<>();

    public OrientedBoxManager addBone(String boneName) {
        return addBone(boneName, 1.0F);
    }

    public OrientedBoxManager addBone(String boneName, float damageMultiplier) {
        this.boxes.put(boneName, new OrientedBox(boneName).multiplier(damageMultiplier));
        return this;
    }

    public OrientedBoxManager registerBox(OrientedBox box) {
        this.boxes.put(box.getBoneName(), box);
        return this;
    }

    public OrientedBoxManager addBoneListener(String boneName, BoneListener listener) {
        this.boneListeners.computeIfAbsent(boneName, k -> new ArrayList<>()).add(listener);
        return this;
    }

    public Map<String, OrientedBox> getBoxes() {
        return boxes;
    }

    @Nullable
    public OrientedBox getBox(String boneName) {
        return boxes.get(boneName);
    }

    public void tick(LivingEntity target, @Nullable Map<String, Matrix4f> boneMatrices) {
        if (boneListeners.isEmpty()) return;

        Vec3 targetPos = target.position();

        boneListeners.forEach((boneName, listeners) -> {
            Vector3f bonePos = new Vector3f(0, 0, 0);
            if (boneMatrices != null) {
                Matrix4f matrix = boneMatrices.get(boneName);
                if (matrix != null) {
                    matrix.transformPosition(bonePos);
                }
            }
            bonePos.add((float) targetPos.x, (float) targetPos.y, (float) targetPos.z);

            int ticks = tickCounters.compute(boneName, (k, v) -> v == null ? 1 : v + 1);
            for (BoneListener listener : listeners) {
                listener.onTick(target, boneName, bonePos, ticks);
            }
        });
    }

    public void onDeath(LivingEntity target, @Nullable Map<String, Matrix4f> boneMatrices) {
        if (boneListeners.isEmpty()) return;

        Vec3 targetPos = target.position();

        boneListeners.forEach((boneName, listeners) -> {
            Vector3f bonePos = new Vector3f(0, 0, 0);
            if (boneMatrices != null) {
                Matrix4f matrix = boneMatrices.get(boneName);
                if (matrix != null) {
                    matrix.transformPosition(bonePos);
                }
            }
            bonePos.add((float) targetPos.x, (float) targetPos.y, (float) targetPos.z);

            for (BoneListener listener : listeners) {
                listener.onDeath(target, boneName, bonePos);
            }
        });
    }

    public BoneHitResult rayTrace(Entity attacker, Entity target, Vec3 rayStart, Vec3 rayEnd, @Nullable Map<String, Matrix4f> boneMatrices) {
        if (!(target instanceof LivingEntity livingTarget) || boneMatrices == null || boneMatrices.isEmpty()) {
            return BoneHitResult.MISS;
        }

        OrientedBox closestBox = null;
        double closestDistSq = Double.MAX_VALUE;
        Vec3 closestHitVec = rayEnd;

        for (Map.Entry<String, OrientedBox> entry : boxes.entrySet()) {
            Matrix4f matrix = boneMatrices.get(entry.getKey());
            if (matrix == null) continue;

            OrientedBox box = entry.getValue();
            var hit = box.clipWorldRay(livingTarget, matrix, rayStart, rayEnd);
            if (hit.isPresent() && hit.get().distanceSq() < closestDistSq) {
                closestDistSq = hit.get().distanceSq();
                closestBox = box;
                closestHitVec = hit.get().hitLocation();
            }
        }

        if (closestBox != null) {
            BoneHitResult result = new BoneHitResult(
                    closestBox.getBoneName(),
                    closestHitVec,
                    closestBox.getDamageMultiplier(),
                    true
            );
            dispatchHit(attacker, livingTarget, closestBox.getBoneName(), closestHitVec);
            NeoForge.EVENT_BUS.post(new BoneHitEvent(attacker, livingTarget, result, rayStart, rayEnd));
            return result;
        }

        return BoneHitResult.MISS;
    }

    public void dispatchHit(Entity attacker, LivingEntity target, String boneName, Vec3 hitLocation) {
        List<BoneListener> listeners = boneListeners.get(boneName);
        if (listeners != null) {
            for (BoneListener listener : listeners) {
                listener.onHit(attacker, target, boneName, hitLocation);
            }
        }
    }
}