package com.fermine.unified.navigation.macro;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Scores a walkable block cell for macro navigation.
 * Positive values attract the entity (lower path cost / higher POI interest);
 * negative values repel the entity (higher traversal cost).
 * Return Double.NEGATIVE_INFINITY to mark a cell completely impassable.
 */
@FunctionalInterface
public interface PoiEvaluator {

    double evaluate(BlockGetter level, LivingEntity entity, BlockPos feetPos, BlockState feetState, BlockState groundState);

    /**
     * Sensible out-of-the-box terrain weights: avoids lava/fire, penalizes water unless aquatic,
     * and treats solid walkable ground as neutral (0.0).
     */
    static PoiEvaluator defaultTerrain() {
        return (level, entity, feetPos, feetState, groundState) -> {
            FluidState fluid = feetState.getFluidState();

            // Never willingly path into lava or fire unless fire-immune
            if (fluid.is(FluidTags.LAVA) || feetState.isFireSource((LevelReader) level, feetPos, net.minecraft.core.Direction.UP)) {
                return entity.fireImmune() ? -2.0D : Double.NEGATIVE_INFINITY;
            }

            // Penalize water unless the entity can breathe underwater
            if (fluid.is(FluidTags.WATER)) {
                return entity.canBreatheUnderwater() ? 1.5D : -4.0D;
            }

            return 0.0D;
        };
    }
}