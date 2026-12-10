package com.fermine.unified.client.animation.molang;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.*;

public class MolangRuntime {

    // ==========================================
    // 1. RUNTIME CONTEXT
    // ==========================================
    public static class Context {
        private static final ThreadLocal<Context> CURRENT = ThreadLocal.withInitial(Context::new);

        public Entity entity;
        public float animTimeSeconds;
        public float ageInTicks;
        public float limbSwing;
        public float limbSwingAmount;
        public float headYaw;
        public float headPitch;

        public final Map<String, Float> variables = new HashMap<>();

        public static Context get() {
            return CURRENT.get();
        }

        public static void set(Entity entity, float animTimeSeconds, float ageInTicks, float limbSwing, float limbSwingAmount, float headYaw, float headPitch) {
            Context ctx = CURRENT.get();
            ctx.entity = entity;
            ctx.animTimeSeconds = animTimeSeconds;
            ctx.ageInTicks = ageInTicks;
            ctx.limbSwing = limbSwing;
            ctx.limbSwingAmount = limbSwingAmount;
            ctx.headYaw = headYaw;
            ctx.headPitch = headPitch;
        }

        public void clear() {
            this.entity = null;
            this.animTimeSeconds = 0.0F;
            this.ageInTicks = 0.0F;
            this.limbSwing = 0.0F;
            this.limbSwingAmount = 0.0F;
            this.headYaw = 0.0F;
            this.headPitch = 0.0F;
            this.variables.clear();
        }
    }

    // ==========================================
    // 2. PARSER & CACHE
    // ==========================================
    private static final Map<String, MolangExpression> EXPRESSION_CACHE = new HashMap<>();

    public static MolangExpression parse(String expression) {
        if (expression == null || expression.isBlank()) {
            return ctx -> 0.0F;
        }

        return EXPRESSION_CACHE.computeIfAbsent(expression, expr -> {
            String cleanExpr = expr.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
            return parseExpression(cleanExpr);
        });
    }

    private static MolangExpression parseExpression(String expr) {
        if (expr.isEmpty()) return ctx -> 0.0F;

        while (expr.startsWith("(") && expr.endsWith(")") && isFullyEnclosed(expr)) {
            expr = expr.substring(1, expr.length() - 1);
        }

        try {
            float literal = Float.parseFloat(expr);
            return ctx -> literal;
        } catch (NumberFormatException ignored) {}

        // Ternary
        int questionIdx = findTopLevelChar(expr, '?');
        if (questionIdx != -1) {
            int colonIdx = findTopLevelChar(expr.substring(questionIdx + 1), ':');
            if (colonIdx != -1) {
                colonIdx += questionIdx + 1;
                MolangExpression condition = parseExpression(expr.substring(0, questionIdx));
                MolangExpression trueBranch = parseExpression(expr.substring(questionIdx + 1, colonIdx));
                MolangExpression falseBranch = parseExpression(expr.substring(colonIdx + 1));
                return ctx -> condition.eval(ctx) != 0.0F ? trueBranch.eval(ctx) : falseBranch.eval(ctx);
            }
        }

        // Additive
        int addSubIdx = findBinaryAddSub(expr);
        if (addSubIdx > 0) {
            char op = expr.charAt(addSubIdx);
            MolangExpression left = parseExpression(expr.substring(0, addSubIdx));
            MolangExpression right = parseExpression(expr.substring(addSubIdx + 1));
            return op == '+'
                    ? ctx -> left.eval(ctx) + right.eval(ctx)
                    : ctx -> left.eval(ctx) - right.eval(ctx);
        }

        // Multiplicative
        int multDivIdx = findBinaryMultDiv(expr);
        if (multDivIdx > 0) {
            char op = expr.charAt(multDivIdx);
            MolangExpression left = parseExpression(expr.substring(0, multDivIdx));
            MolangExpression right = parseExpression(expr.substring(multDivIdx + 1));
            return switch (op) {
                case '*' -> ctx -> left.eval(ctx) * right.eval(ctx);
                case '/' -> ctx -> {
                    float denom = right.eval(ctx);
                    return denom != 0.0F ? left.eval(ctx) / denom : 0.0F;
                };
                case '%' -> ctx -> left.eval(ctx) % right.eval(ctx);
                default -> ctx -> 0.0F;
            };
        }

        // Unary
        if (expr.startsWith("-")) {
            MolangExpression operand = parseExpression(expr.substring(1));
            return ctx -> -operand.eval(ctx);
        }
        if (expr.startsWith("+")) {
            return parseExpression(expr.substring(1));
        }

        // Math Functions
        int openParen = expr.indexOf('(');
        int closeParen = expr.lastIndexOf(')');
        if (openParen > 0 && closeParen == expr.length() - 1) {
            String funcName = expr.substring(0, openParen);
            if (funcName.startsWith("math.")) funcName = funcName.substring(5);

            String innerArgs = expr.substring(openParen + 1, closeParen);
            List<MolangExpression> argNodes = innerArgs.isEmpty()
                    ? Collections.emptyList()
                    : Arrays.stream(splitArgs(innerArgs)).map(MolangRuntime::parseExpression).toList();

            switch (funcName) {
                case "sin" -> { return ctx -> (float) Math.sin(Math.toRadians(argNodes.getFirst().eval(ctx))); }
                case "cos" -> { return ctx -> (float) Math.cos(Math.toRadians(argNodes.getFirst().eval(ctx))); }
                case "abs" -> { return ctx -> Math.abs(argNodes.getFirst().eval(ctx)); }
                case "min" -> { return ctx -> Math.min(argNodes.getFirst().eval(ctx), argNodes.get(1).eval(ctx)); }
                case "max" -> { return ctx -> Math.max(argNodes.getFirst().eval(ctx), argNodes.get(1).eval(ctx)); }
                case "clamp" -> {
                    return ctx -> {
                        float val = argNodes.get(0).eval(ctx);
                        float min = argNodes.get(1).eval(ctx);
                        float max = argNodes.get(2).eval(ctx);
                        return Math.max(min, Math.min(max, val));
                    };
                }
                case "lerp" -> {
                    return ctx -> {
                        float start = argNodes.get(0).eval(ctx);
                        float end = argNodes.get(1).eval(ctx);
                        float pct = argNodes.get(2).eval(ctx);
                        return start + pct * (end - start);
                    };
                }
                case "pow" -> { return ctx -> (float) Math.pow(argNodes.getFirst().eval(ctx), argNodes.get(1).eval(ctx)); }
                case "sqrt" -> { return ctx -> (float) Math.sqrt(argNodes.getFirst().eval(ctx)); }
                case "floor" -> { return ctx -> (float) Math.floor(argNodes.getFirst().eval(ctx)); }
                case "ceil" -> { return ctx -> (float) Math.ceil(argNodes.getFirst().eval(ctx)); }
                case "round" -> { return ctx -> (float) Math.round(argNodes.getFirst().eval(ctx)); }
            }
        }

        // Variables
        if (expr.startsWith("v.") || expr.startsWith("variable.") || expr.startsWith("temp.")) {
            String varName = expr;
            return ctx -> ctx.variables.getOrDefault(varName, 0.0F);
        }

        // Query lookup
        String query = expr;
        if (query.startsWith("query.")) query = query.substring(6);
        else if (query.startsWith("q.")) query = query.substring(2);

        String finalQuery = query;
        return ctx -> evaluateQuery(finalQuery, ctx);
    }

    // ==========================================
    // 3. OPTIMIZED DIRECT QUERY EVALUATION
    // ==========================================
    private static float evaluateQuery(String query, Context ctx) {
        if (ctx == null || ctx.entity == null) return 0.0F;

        return switch (query) {
            case "anim_time" -> ctx.animTimeSeconds % 1000.0F;
            case "life_time" -> (ctx.ageInTicks / 20.0F) % 1000.0F;
            case "modified_distance_moved" -> ctx.limbSwing;
            case "modified_move_speed" -> ctx.limbSwingAmount;
            case "is_moving" -> ctx.limbSwingAmount > 0.01F ? 1.0F : 0.0F;
            case "yaw_speed", "head_y_rotation" -> ctx.headYaw;
            case "head_x_rotation" -> ctx.headPitch;
            case "health" -> (ctx.entity instanceof LivingEntity living) ? living.getHealth() : 0.0F;
            case "max_health" -> (ctx.entity instanceof LivingEntity living) ? living.getMaxHealth() : 0.0F;
            case "is_on_ground" -> ctx.entity.onGround() ? 1.0F : 0.0F;
            case "is_in_water" -> ctx.entity.isInWater() ? 1.0F : 0.0F;
            default -> 0.0F;
        };
    }

    private static int findBinaryAddSub(String expr) {
        int depth = 0;
        for (int i = expr.length() - 1; i >= 0; i--) {
            char c = expr.charAt(i);
            if (c == ')') depth++;
            else if (c == '(') depth--;
            else if (depth == 0 && (c == '+' || c == '-')) {
                if (i == 0) continue;
                if (i > 1 && expr.charAt(i - 1) == 'e') {
                    char prePrev = expr.charAt(i - 2);
                    if (Character.isDigit(prePrev) || prePrev == '.') continue;
                }
                if (isOperandEnd(expr.charAt(i - 1))) return i;
            }
        }
        return -1;
    }

    private static int findBinaryMultDiv(String expr) {
        int depth = 0;
        for (int i = expr.length() - 1; i >= 0; i--) {
            char c = expr.charAt(i);
            if (c == ')') depth++;
            else if (c == '(') depth--;
            else if (depth == 0 && (c == '*' || c == '/' || c == '%')) {
                if (i > 0 && isOperandEnd(expr.charAt(i - 1))) return i;
            }
        }
        return -1;
    }

    private static boolean isOperandEnd(char c) {
        return c != '+' && c != '-' && c != '*' && c != '/' && c != '%' && c != '(' && c != '^' && c != '?';
    }

    private static boolean isFullyEnclosed(String expr) {
        int depth = 0;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            if (depth == 0 && i < expr.length() - 1) return false;
        }
        return depth == 0;
    }

    private static int findTopLevelChar(String expr, char target) {
        int depth = 0;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (depth == 0 && c == target) return i;
        }
        return -1;
    }

    private static String[] splitArgs(String argsStr) {
        List<String> args = new ArrayList<>();
        int depth = 0;
        StringBuilder current = new StringBuilder();
        for (char c : argsStr.toCharArray()) {
            if (c == '(') depth++;
            else if (c == ')') depth--;
            if (c == ',' && depth == 0) {
                args.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        args.add(current.toString());
        return args.toArray(new String[0]);
    }
}