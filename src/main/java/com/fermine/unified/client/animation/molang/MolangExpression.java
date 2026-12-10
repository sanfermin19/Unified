package com.fermine.unified.client.animation.molang;

public interface MolangExpression {
    float eval(MolangRuntime.Context ctx);

    static MolangExpression compile(String expr) {
        return MolangRuntime.parse(expr);
    }
}