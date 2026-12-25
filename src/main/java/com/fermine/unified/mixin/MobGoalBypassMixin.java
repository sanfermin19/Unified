package com.fermine.unified.mixin;

import com.fermine.unified.entity.JaneEntity;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
public abstract class MobGoalBypassMixin {

    @Inject(method = "serverAiStep", at = @At("HEAD"))
    private void unified$handleJaneWaterFloat(CallbackInfo ci) {
        if ((Object) this instanceof JaneEntity jane && jane.shouldFloatInWater()) {
            Mob self = (Mob) (Object) this;
            if ((self.isInWater() && self.getFluidHeight(FluidTags.WATER) > self.getFluidJumpThreshold())
                    || self.isInLava()) {
                if (self.getRandom().nextFloat() < 0.8F) {
                    self.getJumpControl().jump();
                }
            }
        }
    }

    @Redirect(
            method = "serverAiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/goal/GoalSelector;tick()V"
            )
    )
    private void unified$skipGoalSelectorTick(GoalSelector selector) {
        if ((Object) this instanceof JaneEntity) {
            return;
        }
        selector.tick();
    }

    @Redirect(
            method = "serverAiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/goal/GoalSelector;tickRunningGoals(Z)V"
            )
    )
    private void unified$skipRunningGoalsTick(GoalSelector selector, boolean tickAllRunning) {
        if ((Object) this instanceof JaneEntity) {
            return;
        }
        selector.tickRunningGoals(tickAllRunning);
    }
}