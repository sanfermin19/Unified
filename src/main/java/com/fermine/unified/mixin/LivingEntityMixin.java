package com.fermine.unified.mixin;

import com.fermine.unified.entity.JaneEntity;
import com.fermine.unified.navigation.RobynNavigable;
import com.fermine.unified.navigation.RobynNavigator;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin implements RobynNavigable {

    @Unique
    private int unified$pushInterval = 1;

    @Unique
    private RobynNavigator unified$robynNavigator;

    @Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
    private void unified$throttlePushEntities(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self instanceof Player || self.level().isClientSide()) {
            return;
        }

        int staggered = self.tickCount + self.getId();

        // Refresh LOD tier every 20 ticks (matching JaneEngine's 32 / 64 block bands)
        if (staggered % 20 == 0) {
            Player nearest = self.level().getNearestPlayer(self, 64.0);
            if (nearest == null) {
                this.unified$pushInterval = 8; // FAR (64+ blocks)
            } else if (nearest.distanceToSqr(self) > 1024.0) {
                this.unified$pushInterval = 3; // MID (32–64 blocks)
            } else {
                this.unified$pushInterval = 1; // NEAR (0–32 blocks)
            }
        }

        if (this.unified$pushInterval > 1 && staggered % this.unified$pushInterval != 0) {
            ci.cancel();
        }
    }

    @Override
    public RobynNavigator unified$getRobynNavigator() {
        if (this.unified$robynNavigator == null) {
            this.unified$robynNavigator = new RobynNavigator((LivingEntity) (Object) this);
        }
        return this.unified$robynNavigator;
    }

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void unified$tickRobynNavigator(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;

        if (this.unified$robynNavigator != null) {
            this.unified$robynNavigator.tick();
        }

        if (!self.level().isClientSide() && self instanceof JaneEntity janeEntity) {
            var engine = janeEntity.getJaneEngine();
            if (engine != null) {
                engine.tick();
            }
        }
    }
}