package com.fermine.unified.ai.jane;

import net.minecraft.world.entity.Mob;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Hybrid HFSM + Behavior Tree AI runner.
 * Groups act as priority-ordered states (first registered = highest priority)
 * while Jane nodes execute ordered actions inside the active group.
 */
public class JaneEngine {

    private final JaneContext context;
    private final Map<String, JaneGroup> groups = new LinkedHashMap<>();

    private JaneGroup activeGroup = null;
    private Jane activeNode = null;
    private boolean debugTransitions = false;

    public JaneEngine(Mob mob) {
        this.context = new JaneContext(mob);
    }

    public JaneContext getContext() {
        return context;
    }

    public JaneEngine debugTransitions(boolean enabled) {
        this.debugTransitions = enabled;
        return this;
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
                    + ": " + from + " -> " + targetGroupName);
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