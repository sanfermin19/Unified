package com.fermine.unified.ai.jane;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Hybrid HFSM + Behavior Tree AI runner with distance-based LOD throttling
 * and integrated AwarenessTracker updates.
 * Groups act as priority-ordered states (first registered = highest priority)
 * while Jane nodes execute ordered actions inside the active group.
 */
public class JaneEngine {

    public enum LodTier {
        NEAR(1, 1),   // 0–32 blocks: every tick, 1x awareness interval
        MID(3, 2),    // 32–64 blocks: every 3 ticks, 2x awareness interval
        FAR(8, 3);    // 64+ blocks: every 8 ticks, 3x awareness interval

        public final int tickInterval;
        public final int awarenessMultiplier;

        LodTier(int tickInterval, int awarenessMultiplier) {
            this.tickInterval = tickInterval;
            this.awarenessMultiplier = awarenessMultiplier;
        }
    }

    private static final double NEAR_DIST_SQ = 32.0D * 32.0D;
    private static final double MID_DIST_SQ = 64.0D * 64.0D;
    private static final int LOD_RECHECK_INTERVAL = 20;

    private final JaneContext context;
    private final Map<String, JaneGroup> groups = new LinkedHashMap<>();

    private JaneGroup activeGroup = null;
    private Jane activeNode = null;
    private boolean debugTransitions = false;

    // LOD state
    private boolean lodEnabled = true;
    private boolean bypassLodInCombat = true;
    private LodTier currentLod = LodTier.NEAR;
    private int nextLodCheckTick = -1;
    private int lastExecutedTick = -1;

    public JaneEngine(Mob mob) {
        this.context = new JaneContext(mob);
    }

    public JaneEngine(Mob mob, AwarenessTracker customAwareness) {
        this.context = new JaneContext(mob, customAwareness);
    }

    public JaneContext getContext() {
        return context;
    }

    public JaneEngine withAwareness(double horizontalRadius, double verticalRadius, int scanIntervalTicks) {
        this.context.setAwareness(new AwarenessTracker(
                context.getMob(), horizontalRadius, verticalRadius, scanIntervalTicks
        ));
        return this;
    }

    public JaneEngine lodEnabled(boolean enabled) {
        this.lodEnabled = enabled;
        return this;
    }

    public JaneEngine bypassLodInCombat(boolean enabled) {
        this.bypassLodInCombat = enabled;
        return this;
    }

    public JaneEngine debugTransitions(boolean enabled) {
        this.debugTransitions = enabled;
        return this;
    }

    public LodTier getCurrentLod() {
        return currentLod;
    }

    public JaneEngine registerGroup(JaneGroup group) {
        groups.put(group.getName(), group);
        if (activeGroup == null) {
            activeGroup = group;
        }
        return this;
    }

    public boolean switchGroup(String targetGroupName) {
        JaneGroup targetGroup = groups.get(targetGroupName);
        if (targetGroup == null || targetGroup == activeGroup) {
            return false;
        }

        if (debugTransitions) {
            String from = activeGroup != null ? activeGroup.getName() : "NONE";
            System.out.println("[Jane] " + context.getMob().getName().getString()
                    + "#" + context.getMob().getId() + " t=" + context.getMob().tickCount
                    + " [" + currentLod + "]: " + from + " -> " + targetGroupName);
        }

        if (activeNode != null) {
            activeNode.interrupt(context);
            activeNode = null;
        }

        this.activeGroup = targetGroup;
        return true;
    }

    public void interruptAndSwitch(String targetGroupName) {
        switchGroup(targetGroupName);
    }

    public void tick() {
        Mob mob = context.getMob();
        int tick = mob.tickCount;

        // 1. Evaluate LOD tier & throttle check
        if (lodEnabled) {
            updateLodTier(mob, tick);

            boolean inCombat = bypassLodInCombat && (context.hasTarget() || mob.hurtTime > 0);
            int interval = inCombat ? 1 : currentLod.tickInterval;

            if (interval > 1 && Math.floorMod(tick + mob.getId(), interval) != 0) {
                return;
            }
        }

        // 2. Compute elapsed ticks since last execution so JaneContext timers stay accurate
        int delta = (lastExecutedTick < 0) ? 1 : Math.max(1, tick - lastExecutedTick);
        lastExecutedTick = tick;
        context.setDeltaTicks(delta);

        // 3. Tick shared neighborhood census before evaluating groups/nodes
        int awarenessMult = lodEnabled ? currentLod.awarenessMultiplier : 1;
        context.getAwareness().tick(awarenessMult);

        // 4. Run HFSM + Behavior Tree
        selectHighestPriorityGroup();
        if (activeGroup == null) return;

        Jane justFinished = null;
        if (activeNode != null) {
            JaneStatus status = activeNode.tick(context);
            if (status == JaneStatus.RUNNING) {
                return;
            }
            justFinished = activeNode;
            activeNode = null;

            // Don't fall through on FAILURE; let next tick re-evaluate cleanly
            if (status == JaneStatus.FAILURE || status == JaneStatus.INTERRUPTED) {
                return;
            }

            // Re-check group priority on SUCCESS (e.g., leader flips HERD_GRAZING = true)
            selectHighestPriorityGroup();
            if (activeGroup == null) return;
        }

        for (Jane node : activeGroup.getNodes()) {
            if (node == justFinished) continue;
            if (node.canExecute(context)) {
                activeNode = node;
                JaneStatus status = activeNode.tick(context);
                if (status != JaneStatus.RUNNING) {
                    activeNode = null;
                }
                break;
            }
        }
    }

    private void updateLodTier(Mob mob, int tick) {
        if (nextLodCheckTick < 0) {
            nextLodCheckTick = tick + Math.floorMod(mob.getId(), LOD_RECHECK_INTERVAL);
        }
        if (tick < nextLodCheckTick) {
            return;
        }
        nextLodCheckTick = tick + LOD_RECHECK_INTERVAL;

        Player nearest = mob.level().getNearestPlayer(mob, 64.0D);
        if (nearest == null) {
            currentLod = LodTier.FAR;
            return;
        }

        double distSq = mob.distanceToSqr(nearest);
        if (distSq <= NEAR_DIST_SQ) {
            currentLod = LodTier.NEAR;
        } else if (distSq <= MID_DIST_SQ) {
            currentLod = LodTier.MID;
        } else {
            currentLod = LodTier.FAR;
        }
    }

    private void selectHighestPriorityGroup() {
        for (JaneGroup group : groups.values()) {
            if (group.canEnter(context)) {
                if (group != activeGroup) {
                    switchGroup(group.getName());
                }
                break;
            }
        }
    }

    public JaneGroup getActiveGroup() {
        return activeGroup;
    }

    public Jane getActiveNode() {
        return activeNode;
    }
}