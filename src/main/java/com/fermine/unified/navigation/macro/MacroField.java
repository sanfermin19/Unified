package com.fermine.unified.navigation.macro;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of an entity's local macro spatial awareness (bounded by detection_radius).
 * Holds scored walkable cells and coarse block-center anchors for Robyn* to smooth.
 */
public class MacroField {

    private final BlockPos origin;
    private final int radius;
    private final Map<BlockPos, Double> cellWeights;
    private final List<Vec3> macroAnchors;
    @Nullable
    private final BlockPos bestPoi;

    public MacroField(
            BlockPos origin,
            int radius,
            Map<BlockPos, Double> cellWeights,
            List<Vec3> macroAnchors,
            @Nullable BlockPos bestPoi
    ) {
        this.origin = origin;
        this.radius = radius;
        this.cellWeights = Collections.unmodifiableMap(cellWeights);
        this.macroAnchors = Collections.unmodifiableList(macroAnchors);
        this.bestPoi = bestPoi;
    }

    public BlockPos getOrigin() {
        return origin;
    }

    public int getRadius() {
        return radius;
    }

    public Map<BlockPos, Double> getCellWeights() {
        return cellWeights;
    }

    /**
     * Coarse world-space surface anchors leading toward the target or highest-weight POI.
     * Robyn* consumes the next 2–3 anchors from this list to generate smooth Bézier splines.
     */
    public List<Vec3> getMacroAnchors() {
        return macroAnchors;
    }

    @Nullable
    public BlockPos getBestPoi() {
        return bestPoi;
    }

    public boolean isEmpty() {
        return macroAnchors.isEmpty();
    }
}