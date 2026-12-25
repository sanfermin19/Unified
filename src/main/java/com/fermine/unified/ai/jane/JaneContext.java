package com.fermine.unified.ai.jane;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class JaneContext {

    private final Mob mob;
    private final Map<String, Object> blackboard = new HashMap<>();
    private AwarenessTracker awareness;
    private int deltaTicks = 1;

    public JaneContext(Mob mob) {
        this(mob, new AwarenessTracker(mob));
    }

    public JaneContext(Mob mob, AwarenessTracker awareness) {
        this.mob = mob;
        this.awareness = awareness;
    }

    public Mob getMob() {
        return mob;
    }

    public AwarenessTracker getAwareness() {
        return awareness;
    }

    public void setAwareness(AwarenessTracker awareness) {
        this.awareness = awareness;
    }

    public int getDeltaTicks() {
        return deltaTicks;
    }

    void setDeltaTicks(int deltaTicks) {
        this.deltaTicks = Math.max(1, deltaTicks);
    }

    // --- String-Based Blackboard ---
    public <T> void set(String key, T value) {
        blackboard.put(key, value);
    }

    @SuppressWarnings("unchecked")
    public <T> Optional<T> get(String key, Class<T> type) {
        Object val = blackboard.get(key);
        return type.isInstance(val) ? Optional.of((T) val) : Optional.empty();
    }

    public boolean has(String key) {
        return blackboard.containsKey(key);
    }

    public void remove(String key) {
        blackboard.remove(key);
    }

    public void setTimer(String key, int ticks) {
        set(key, ticks);
    }

    public int decrementTimer(String key) {
        int next = get(key, Integer.class).orElse(0) - deltaTicks;
        set(key, next);
        return next;
    }

    public boolean tickDown(String key) {
        return decrementTimer(key) <= 0;
    }

    public boolean isTimerExpired(String key) {
        return get(key, Integer.class).orElse(0) <= 0;
    }

    // --- Tick-Count Cooldowns (inherently LOD-safe) ---
    public void setCooldown(JaneKey<Integer> key, int durationTicks) {
        set(key, mob.tickCount + durationTicks);
    }

    public boolean isCooldownReady(JaneKey<Integer> key) {
        return mob.tickCount >= get(key).orElse(0);
    }

    public int getCooldownRemaining(JaneKey<Integer> key) {
        return Math.max(0, get(key).orElse(0) - mob.tickCount);
    }

    // --- Type-Safe JaneKey<T> Operations ---
    public <T> void set(JaneKey<T> key, T value) {
        set(key.name(), value);
    }

    public <T> Optional<T> get(JaneKey<T> key) {
        return get(key.name(), key.type());
    }

    public boolean has(JaneKey<?> key) {
        return has(key.name());
    }

    public void remove(JaneKey<?> key) {
        remove(key.name());
    }

    public void setTimer(JaneKey<Integer> key, int ticks) {
        set(key, ticks);
    }

    public int decrementTimer(JaneKey<Integer> key) {
        return decrementTimer(key.name());
    }

    public boolean tickDown(JaneKey<Integer> key) {
        return decrementTimer(key) <= 0;
    }

    public boolean isTimerExpired(JaneKey<Integer> key) {
        return isTimerExpired(key.name());
    }

    // --- Convenience Helpers ---
    public Optional<Vec3> getVec3(String key) {
        return get(key, Vec3.class);
    }

    public Optional<Vec3> getVec3(JaneKey<Vec3> key) {
        return get(key);
    }

    public <E extends Enum<E>> Optional<E> getEnum(String key, Class<E> enumClass) {
        return get(key, enumClass);
    }

    public <E extends Enum<E>> Optional<E> getEnum(JaneKey<E> key) {
        return get(key);
    }

    public Optional<LivingEntity> getTarget() {
        return Optional.ofNullable(mob.getTarget());
    }

    public double getTargetDistance() {
        LivingEntity target = mob.getTarget();
        return target != null ? mob.distanceTo(target) : Double.MAX_VALUE;
    }

    public Vec3 getMobPos() {
        return mob.position();
    }

    public boolean hasTarget() {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive();
    }
}