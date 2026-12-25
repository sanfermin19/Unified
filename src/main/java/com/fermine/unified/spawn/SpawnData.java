package com.fermine.unified.spawn;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.List;
import java.util.Locale;
import java.util.Map;

public record SpawnData(
        ResourceLocation biome,
        Map<SizeTier, Integer> regionCaps,
        Map<String, Integer> tierThresholds,
        List<SpawnEntry> entries
) {
    public static final Codec<SpawnData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            ResourceLocation.CODEC.fieldOf("biome").forGetter(SpawnData::biome),
            Codec.unboundedMap(SizeTier.CODEC, Codec.INT)
                    .optionalFieldOf("region_caps", Map.of())
                    .forGetter(SpawnData::regionCaps),
            Codec.unboundedMap(Codec.STRING, Codec.INT)
                    .optionalFieldOf("tier_thresholds", Map.of())
                    .forGetter(SpawnData::tierThresholds),
            SpawnEntry.CODEC.listOf()
                    .optionalFieldOf("entries", List.of())
                    .forGetter(SpawnData::entries)
    ).apply(inst, SpawnData::new));

    public int capFor(SizeTier tier) {
        return regionCaps.getOrDefault(tier, 0);
    }

    public int threshold(String key, int fallback) {
        return tierThresholds.getOrDefault(key, fallback);
    }

    public record SpawnEntry(
            ResourceLocation entity,
            double weight,
            SizeTier size,
            String diet,
            int minY,
            int maxY,
            int minGroup,
            int maxGroup,
            int maxPerRegion,
            TimeWindow time,
            List<String> biasedBy
    ) {
        public static final Codec<SpawnEntry> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                ResourceLocation.CODEC.fieldOf("entity").forGetter(SpawnEntry::entity),
                Codec.DOUBLE.fieldOf("weight").forGetter(SpawnEntry::weight),
                SizeTier.CODEC.fieldOf("size").forGetter(SpawnEntry::size),
                Codec.STRING.fieldOf("diet").forGetter(SpawnEntry::diet),
                Codec.INT.optionalFieldOf("min_y", -64).forGetter(SpawnEntry::minY),
                Codec.INT.optionalFieldOf("max_y", 320).forGetter(SpawnEntry::maxY),
                Codec.INT.optionalFieldOf("min_group", 1).forGetter(SpawnEntry::minGroup),
                Codec.INT.optionalFieldOf("max_group", 1).forGetter(SpawnEntry::maxGroup),
                Codec.INT.optionalFieldOf("max_per_region", 16).forGetter(SpawnEntry::maxPerRegion),
                TimeWindow.CODEC.optionalFieldOf("time", TimeWindow.ANY).forGetter(SpawnEntry::time),
                Codec.STRING.listOf().optionalFieldOf("biased_by", List.of()).forGetter(SpawnEntry::biasedBy)
        ).apply(inst, SpawnEntry::new));
    }

    public enum SizeTier implements StringRepresentable {
        SMALL, MEDIUM, LARGE, APEX;

        public static final Codec<SizeTier> CODEC = StringRepresentable.fromEnum(SizeTier::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum TimeWindow implements StringRepresentable {
        DAY, NIGHT, ANY;

        public static final Codec<TimeWindow> CODEC = StringRepresentable.fromEnum(TimeWindow::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        public boolean matches(long dayTime) {
            long t = dayTime % 24000L;
            return switch (this) {
                case DAY -> t < 13000L || t >= 23000L;
                case NIGHT -> t >= 13000L && t < 23000L;
                case ANY -> true;
            };
        }
    }
}