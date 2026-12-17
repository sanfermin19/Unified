package com.fermine.unified.mixin;

import com.fermine.unified.entity.JaneEntity;
import com.fermine.unified.navigation.RobynNavigable;
import com.fermine.unified.navigation.RobynNavigator;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin implements RobynNavigable {

    @Unique
    private RobynNavigator unified$robynNavigator;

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