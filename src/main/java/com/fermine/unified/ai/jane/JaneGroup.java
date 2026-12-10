package com.fermine.unified.ai.jane;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public class JaneGroup {

    private final String name;
    private final List<Jane> nodes = new ArrayList<>();
    private final Predicate<JaneContext> enterCondition;

    public JaneGroup(String name, Predicate<JaneContext> enterCondition) {
        this.name = name;
        this.enterCondition = enterCondition != null ? enterCondition : ctx -> true;
    }

    public String getName() {
        return name;
    }

    public JaneGroup addNode(Jane node) {
        this.nodes.add(node);
        return this;
    }

    public boolean canEnter(JaneContext ctx) {
        return enterCondition.test(ctx);
    }

    public List<Jane> getNodes() {
        return nodes;
    }
}