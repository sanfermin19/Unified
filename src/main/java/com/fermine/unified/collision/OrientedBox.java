package com.fermine.unified.collision;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Optional;

/**
 * Bone-attached Oriented Bounding Box (OBB) representing a single merged collider
 * for a named ModelPart, with built-in weakpoint damage scaling.
 */
public class OrientedBox {

    public record ClipHit(Vec3 hitLocation, double distanceSq) {}

    private final String boneName;
    private AABB localBox;
    private float damageMultiplier = 1.0F;
    private boolean initializedFromModel = false;

    public OrientedBox(String boneName) {
        this.boneName = boneName;
        this.localBox = new AABB(-0.25D, -0.25D, -0.25D, 0.25D, 0.25D, 0.25D);
    }

    public OrientedBox(String boneName, AABB customLocalBox) {
        this.boneName = boneName;
        this.localBox = customLocalBox;
        this.initializedFromModel = true;
    }

    public OrientedBox multiplier(float damageMultiplier) {
        this.damageMultiplier = damageMultiplier;
        return this;
    }

    public void setMergedModelBounds(AABB mergedBounds) {
        this.localBox = mergedBounds;
        this.initializedFromModel = true;
    }

    public boolean isInitializedFromModel() {
        return initializedFromModel;
    }

    public String getBoneName() {
        return boneName;
    }

    public AABB getLocalBox() {
        return localBox;
    }

    public float getDamageMultiplier() {
        return damageMultiplier;
    }

    /**
     * Transforms a world-space ray into this bone's local coordinate space and clips against localBox.
     */
    public Optional<ClipHit> clipWorldRay(LivingEntity target, Matrix4f boneToEntityMatrix, Vec3 worldStart, Vec3 worldEnd) {
        Vec3 entityPos = target.position();

        // Convert world coordinates into entity-relative space
        Vector3f relStart = new Vector3f(
                (float) (worldStart.x - entityPos.x),
                (float) (worldStart.y - entityPos.y),
                (float) (worldStart.z - entityPos.z)
        );
        Vector3f relEnd = new Vector3f(
                (float) (worldEnd.x - entityPos.x),
                (float) (worldEnd.y - entityPos.y),
                (float) (worldEnd.z - entityPos.z)
        );

        // Invert bone transform to project ray into local bone space
        Matrix4f invBone = new Matrix4f(boneToEntityMatrix).invert();
        invBone.transformPosition(relStart);
        invBone.transformPosition(relEnd);

        Vec3 localStart = new Vec3(relStart.x, relStart.y, relStart.z);
        Vec3 localEnd = new Vec3(relEnd.x, relEnd.y, relEnd.z);

        Optional<Vec3> localHit = this.localBox.clip(localStart, localEnd);
        if (localHit.isEmpty()) {
            return Optional.empty();
        }

        // Transform local hit back into world space to measure exact ray distance
        Vec3 hitPt = localHit.get();
        Vector3f worldHitRel = new Vector3f((float) hitPt.x, (float) hitPt.y, (float) hitPt.z);
        boneToEntityMatrix.transformPosition(worldHitRel);

        Vec3 worldHit = new Vec3(
                worldHitRel.x + entityPos.x,
                worldHitRel.y + entityPos.y,
                worldHitRel.z + entityPos.z
        );

        return Optional.of(new ClipHit(worldHit, worldStart.distanceToSqr(worldHit)));
    }
}