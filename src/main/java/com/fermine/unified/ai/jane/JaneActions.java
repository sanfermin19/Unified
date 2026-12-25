package com.fermine.unified.ai.jane;

import com.fermine.unified.navigation.Robyn;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Reusable Jane behavior nodes wired directly into Robyn* curved navigation.
 */
public final class JaneActions {

    private static final int RETRY_COOLDOWN_TICKS = 15;

    private JaneActions() {}

    public static <T extends LivingEntity> Jane scanForTarget(
            String id,
            double radius,
            int intervalTicks,
            Class<T> targetClass,
            Predicate<? super T> filter
    ) {
        double radiusSq = radius * radius;
        return Jane.builder(id)
                .during(ctx -> {
                    var mob = ctx.getMob();
                    AwarenessTracker awareness = ctx.getAwareness();

                    // Fast path: reuse shared AwarenessTracker census (zero extra AABB scans)
                    if (radius <= awareness.getHorizontalRadius()) {
                        T target = awareness.nearestOfClass(
                                targetClass,
                                e -> mob.distanceToSqr(e) <= radiusSq && filter.test(e)
                        );
                        if (target != null) {
                            mob.setTarget(target);
                            return JaneStatus.SUCCESS;
                        }
                        return JaneStatus.RUNNING;
                    }

                    // Fallback for long-range scans wider than AwarenessTracker's radius
                    if ((mob.tickCount + mob.getId()) % intervalTicks == 0) {
                        AABB searchArea = mob.getBoundingBox().inflate(radius, radius / 2.0D, radius);
                        List<T> targets = mob.level().getEntitiesOfClass(
                                targetClass,
                                searchArea,
                                e -> e.isAlive() && filter.test(e)
                        );
                        if (!targets.isEmpty()) {
                            mob.setTarget(targets.getFirst());
                            return JaneStatus.SUCCESS;
                        }
                    }
                    return JaneStatus.RUNNING;
                })
                .build();
    }

    public static Jane goTo(String id, JaneKey<Vec3> targetKey, double speed, double arrivalRadius) {
        double arrivalSq = arrivalRadius * arrivalRadius;
        JaneKey<Integer> retryKey = JaneKey.of("jane_retry:" + id, Integer.class);
        return Jane.builder(id)
                .when(ctx -> ctx.has(targetKey))
                .onStart(ctx -> {
                    ctx.setTimer(retryKey, RETRY_COOLDOWN_TICKS);
                    ctx.getVec3(targetKey).ifPresent(pos -> Robyn.of(ctx.getMob()).speed(speed).goTo(pos));
                })
                .during(ctx -> {
                    var destOpt = ctx.getVec3(targetKey);
                    if (destOpt.isEmpty()) return JaneStatus.FAILURE;

                    Vec3 dest = destOpt.get();
                    if (ctx.getMobPos().distanceToSqr(dest) <= arrivalSq) {
                        return JaneStatus.SUCCESS;
                    }
                    if (!Robyn.of(ctx.getMob()).isNavigating()) {
                        if (!ctx.tickDown(retryKey)) {
                            return JaneStatus.RUNNING;
                        }
                        ctx.setTimer(retryKey, RETRY_COOLDOWN_TICKS);
                        return Robyn.of(ctx.getMob()).speed(speed).goTo(dest)
                                ? JaneStatus.RUNNING
                                : JaneStatus.FAILURE;
                    }
                    return JaneStatus.RUNNING;
                })
                .onInterrupt(ctx -> Robyn.of(ctx.getMob()).stop())
                .build();
    }

    public static Jane followTarget(String id, double speed, double stopDistance) {
        double stopSq = stopDistance * stopDistance;
        JaneKey<Integer> retryKey = JaneKey.of("jane_retry:" + id, Integer.class);
        return Jane.builder(id)
                .when(JaneContext::hasTarget)
                .onStart(ctx -> {
                    ctx.setTimer(retryKey, RETRY_COOLDOWN_TICKS);
                    ctx.getTarget().ifPresent(t -> Robyn.of(ctx.getMob()).speed(speed).follow(t));
                })
                .during(ctx -> {
                    var targetOpt = ctx.getTarget();
                    if (targetOpt.isEmpty() || !targetOpt.get().isAlive()) {
                        return JaneStatus.FAILURE;
                    }
                    LivingEntity target = targetOpt.get();
                    if (ctx.getMobPos().distanceToSqr(target.position()) <= stopSq) {
                        Robyn.of(ctx.getMob()).stop();
                        return JaneStatus.SUCCESS;
                    }
                    if (!Robyn.of(ctx.getMob()).isNavigating() && ctx.tickDown(retryKey)) {
                        ctx.setTimer(retryKey, RETRY_COOLDOWN_TICKS);
                        Robyn.of(ctx.getMob()).speed(speed).follow(target);
                    }
                    return JaneStatus.RUNNING;
                })
                .onInterrupt(ctx -> Robyn.of(ctx.getMob()).stop())
                .build();
    }

    public static Jane wanderPois(String id, double speed, int maxTicks) {
        JaneKey<Integer> timerKey = JaneKey.of("jane_timer:" + id, Integer.class);
        JaneKey<Boolean> startedKey = JaneKey.of("jane_started:" + id, Boolean.class);
        return Jane.builder(id)
                .onStart(ctx -> {
                    ctx.setTimer(timerKey, maxTicks);
                    boolean started = Robyn.of(ctx.getMob()).speed(speed).explorePois();
                    ctx.set(startedKey, started);
                })
                .during(ctx -> {
                    if (!ctx.get(startedKey).orElse(false)) {
                        return JaneStatus.FAILURE;
                    }
                    if (ctx.tickDown(timerKey) || !Robyn.of(ctx.getMob()).isNavigating()) {
                        return JaneStatus.SUCCESS;
                    }
                    return JaneStatus.RUNNING;
                })
                .onInterrupt(ctx -> Robyn.of(ctx.getMob()).stop())
                .build();
    }

    public static Jane waitTicks(String id, int ticks, Function<JaneContext, Boolean> interruptCheck) {
        JaneKey<Integer> waitKey = JaneKey.of("jane_wait:" + id, Integer.class);
        return Jane.builder(id)
                .onStart(ctx -> ctx.setTimer(waitKey, ticks))
                .during(ctx -> {
                    if (interruptCheck != null && interruptCheck.apply(ctx)) {
                        return JaneStatus.FAILURE;
                    }
                    return ctx.tickDown(waitKey) ? JaneStatus.SUCCESS : JaneStatus.RUNNING;
                })
                .build();
    }

}