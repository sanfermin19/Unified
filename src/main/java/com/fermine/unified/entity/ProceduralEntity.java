package com.fermine.unified.entity;

import com.fermine.unified.client.animation.procedural.ProceduralSolver;
import javax.annotation.Nullable;

/**
 * Implemented by any entity that uses Unified's client-side terrain IK leg solver
 * or spring-mass tail chain physics.
 */
public interface ProceduralEntity {

    @Nullable
    ProceduralSolver getProceduralSolver();
}