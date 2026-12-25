package com.fermine.unified.ai.jane;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Staggered neighborhood census for a single Mob.
 * Eliminates redundant AABB entity scans across Jane nodes and enables
 * species-count decision-making (e.g., "3 pigs and a hoglin nearby").
 */
public class AwarenessTracker {

    private final Mob mob;
    private final double horizontalRadius;
    private final double verticalRadius;
    private final int baseScanIntervalTicks;

    private final Map<EntityType<?>, Integer> speciesCounts = new HashMap<>();
    private final List<LivingEntity> nearbyLiving = new ArrayList<>();
    private int nextScanTick = -1;

    public AwarenessTracker(Mob mob, double horizontalRadius, double verticalRadius, int scanIntervalTicks) {
        this.mob = mob;
        this.horizontalRadius = horizontalRadius;
        this.verticalRadius = verticalRadius;
        this.baseScanIntervalTicks = Math.max(4, scanIntervalTicks);
    }

    public AwarenessTracker(Mob mob) {
        this(mob, 18.0D, 6.0D, 16);
    }

    public void tick() {
        tick(1);
    }

    /**
     * Runs a census if due. intervalMultiplier scales the scan interval
     * (e.g., 1 for NEAR, 2 for MID, 3 for FAR) so distant mobs scan less often.
     */
    public void tick(int intervalMultiplier) {
        int tick = mob.tickCount;
        int effectiveInterval = baseScanIntervalTicks * Math.max(1, intervalMultiplier);

        if (nextScanTick < 0) {
            // Stagger the initial scan across mobs using entity ID
            nextScanTick = tick + Math.floorMod(mob.getId(), effectiveInterval);
        }

        if (tick < nextScanTick) {
            return;
        }
        nextScanTick = tick + effectiveInterval;

        forceScan();
    }

    /**
     * Immediately refreshes the neighborhood census (useful on damage/alert events).
     */
    public void forceScan() {
        speciesCounts.clear();
        nearbyLiving.clear();

        AABB box = mob.getBoundingBox().inflate(horizontalRadius, verticalRadius, horizontalRadius);
        List<LivingEntity> found = mob.level().getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> e != mob && e.isAlive()
        );

        for (LivingEntity entity : found) {
            nearbyLiving.add(entity);
            speciesCounts.merge(entity.getType(), 1, Integer::sum);
        }
    }

    public double getHorizontalRadius() {
        return horizontalRadius;
    }

    public double getVerticalRadius() {
        return verticalRadius;
    }

    public int count(EntityType<?> type) {
        return speciesCounts.getOrDefault(type, 0);
    }

    public int totalNearby() {
        return nearbyLiving.size();
    }

    public Map<EntityType<?>, Integer> getSpeciesCounts() {
        return Collections.unmodifiableMap(speciesCounts);
    }

    public List<LivingEntity> getNearbyLiving() {
        return Collections.unmodifiableList(nearbyLiving);
    }

    public int countMatching(Predicate<LivingEntity> filter) {
        int count = 0;
        for (LivingEntity e : nearbyLiving) {
            if (e.isAlive() && filter.test(e)) {
                count++;
            }
        }
        return count;
    }

    public boolean hasAny(Predicate<LivingEntity> filter) {
        for (LivingEntity e : nearbyLiving) {
            if (e.isAlive() && filter.test(e)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public LivingEntity nearest(Predicate<LivingEntity> filter) {
        LivingEntity best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (LivingEntity e : nearbyLiving) {
            if (!e.isAlive() || !filter.test(e)) continue;
            double dSq = mob.distanceToSqr(e);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = e;
            }
        }
        return best;
    }

    @Nullable
    public <T extends LivingEntity> T nearestOfClass(Class<T> clazz, Predicate<? super T> filter) {
        T best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (LivingEntity e : nearbyLiving) {
            if (!e.isAlive() || !clazz.isInstance(e)) continue;
            T cast = clazz.cast(e);
            if (!filter.test(cast)) continue;
            double dSq = mob.distanceToSqr(cast);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = cast;
            }
        }
        return best;
    }

    @Nullable
    public Player nearestPlayer() {
        return nearestOfClass(Player.class, p -> !p.isSpectator());
    }
}