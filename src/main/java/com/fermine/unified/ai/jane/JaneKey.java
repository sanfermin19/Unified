package com.fermine.unified.ai.jane;

public record JaneKey<T>(String name, Class<T> type) {
    public static <T> JaneKey<T> of(String name, Class<T> type) {
        return new JaneKey<>(name, type);
    }
}