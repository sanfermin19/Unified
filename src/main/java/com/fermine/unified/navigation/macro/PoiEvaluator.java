package com.fermine.unified.navigation.macro;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Scores a walkable block cell for macro navigation.
 * Positive values attract the entity (POI interest);
 * negative values repel the entity (additive traversal penalty).
 * Return Double.NEGATIVE_INFINITY to mark a cell completely impassable.
 *
 * Note: feetPos may be a shared MutableBlockPos during scanning;
 * call feetPos.immutable() if retaining it beyond this invocation.
 */
@FunctionalInterface
public interface PoiEvaluator {

    PoiEvaluator DEFAULT_TERRAIN = (level, entity, feetPos, feetState, groundState) -> {
        FluidState fluid = feetState.getFluidState();

        // Lava and fire hazards
        if (fluid.is(FluidTags.LAVA)
                || feetState.is(BlockTags.FIRE)
                || feetState.is(BlockTags.CAMPFIRES)
                || groundState.is(Blocks.MAGMA_BLOCK)) {
            return entity.fireImmune() ? -2.0D : Double.NEGATIVE_INFINITY;
        }

        // Damaging / trapping foliage & blocks
        if (feetState.is(Blocks.SWEET_BERRY_BUSH)
                || feetState.is(Blocks.CACTUS)
                || feetState.is(Blocks.WITHER_ROSE)
                || feetState.is(Blocks.POWDER_SNOW)) {
            return -8.0D;
        }

        // Water preference
        if (fluid.is(FluidTags.WATER)) {
            return entity.canBreatheUnderwater() ? 1.5D : -4.0D;
        }

        return 0.0D;
    };

    double evaluate(BlockGetter level, LivingEntity entity, BlockPos feetPos, BlockState feetState, BlockState groundState);

    static PoiEvaluator defaultTerrain() {
        return DEFAULT_TERRAIN;
    }
}