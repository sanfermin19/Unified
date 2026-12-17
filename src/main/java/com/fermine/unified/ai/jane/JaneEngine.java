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

    public JaneEngine(Mob mob) {
        this.context = new JaneContext(mob);
    }

    public JaneContext getContext() {
        return context;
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
        // Pick the highest-priority group (first registered) that can enter
        for (JaneGroup group : groups.values()) {
            if (group.canEnter(context)) {
                if (group != activeGroup) {
                    switchGroup(group.getName());
                }
                break;
            }
        }

        if (activeGroup == null) return;

        if (activeNode != null) {
            JaneStatus status = activeNode.tick(context);
            if (status != JaneStatus.RUNNING) {
                activeNode = null;
            } else {
                return;
            }
        }

        // Select and immediately tick the first runnable node (no 1-tick dead gap)
        for (Jane node : activeGroup.getNodes()) {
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

    public JaneGroup getActiveGroup() {
        return activeGroup;
    }

    public Jane getActiveNode() {
        return activeNode;
    }
}