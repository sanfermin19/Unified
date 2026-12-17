package com.fermine.unified.ai.jane;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Single executable leaf behavior node inside a JaneGroup.
 */
public class Jane {

    private final String id;
    private final Predicate<JaneContext> condition;
    private final Consumer<JaneContext> onStart;
    private final Function<JaneContext, JaneStatus> during;
    private final Consumer<JaneContext> onSuccess;
    private final Consumer<JaneContext> onInterrupt;

    private boolean initialized = false;

    private Jane(
            String id,
            Predicate<JaneContext> condition,
            Consumer<JaneContext> onStart,
            Function<JaneContext, JaneStatus> during,
            Consumer<JaneContext> onSuccess,
            Consumer<JaneContext> onInterrupt
    ) {
        this.id = id;
        this.condition = condition != null ? condition : ctx -> true;
        this.onStart = onStart != null ? onStart : ctx -> {};
        this.during = during != null ? during : ctx -> JaneStatus.SUCCESS;
        this.onSuccess = onSuccess != null ? onSuccess : ctx -> {};
        this.onInterrupt = onInterrupt != null ? onInterrupt : ctx -> {};
    }

    public String getId() {
        return id;
    }

    public boolean canExecute(JaneContext ctx) {
        return condition.test(ctx);
    }

    public JaneStatus tick(JaneContext ctx) {
        if (!initialized) {
            onStart.accept(ctx);
            initialized = true;
        }

        JaneStatus status = during.apply(ctx);

        if (status == JaneStatus.SUCCESS) {
            onSuccess.accept(ctx);
            reset();
        } else if (status == JaneStatus.FAILURE || status == JaneStatus.INTERRUPTED) {
            reset();
        }

        return status;
    }

    public void interrupt(JaneContext ctx) {
        if (initialized) {
            onInterrupt.accept(ctx);
            reset();
        }
    }

    public void reset() {
        this.initialized = false;
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public static class Builder {
        private final String id;
        private Predicate<JaneContext> condition;
        private Consumer<JaneContext> onStart;
        private Function<JaneContext, JaneStatus> during;
        private Consumer<JaneContext> onSuccess;
        private Consumer<JaneContext> onInterrupt;

        public Builder(String id) {
            this.id = id;
        }

        public Builder when(Predicate<JaneContext> condition) {
            this.condition = condition;
            return this;
        }

        public Builder onStart(Consumer<JaneContext> onStart) {
            this.onStart = onStart;
            return this;
        }

        public Builder during(Function<JaneContext, JaneStatus> during) {
            this.during = during;
            return this;
        }

        public Builder onSuccess(Consumer<JaneContext> onSuccess) {
            this.onSuccess = onSuccess;
            return this;
        }

        public Builder onInterrupt(Consumer<JaneContext> onInterrupt) {
            this.onInterrupt = onInterrupt;
            return this;
        }

        public Jane build() {
            return new Jane(id, condition, onStart, during, onSuccess, onInterrupt);
        }
    }
}