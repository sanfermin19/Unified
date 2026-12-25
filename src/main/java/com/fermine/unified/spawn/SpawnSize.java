package com.fermine.unified.spawn;

import net.minecraft.util.StringRepresentable;

import java.util.Locale;

public enum SpawnSize implements StringRepresentable {
    SMALL("small"),
    MEDIUM("medium"),
    LARGE("large"),
    APEX("apex");

    public static final EnumCodec<SpawnSize> CODEC = StringRepresentable.fromEnum(SpawnSize::values);

    private final String serializedName;

    SpawnSize(String serializedName) {
        this.serializedName = serializedName;
    }

    @Override
    public String getSerializedName() {
        return this.serializedName;
    }

    public String key() {
        return this.serializedName.toLowerCase(Locale.ROOT);
    }
}