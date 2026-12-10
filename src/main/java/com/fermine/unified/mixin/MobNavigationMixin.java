package com.fermine.unified.mixin;

import com.fermine.unified.navigation.RobynPathNavigation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
public abstract class MobNavigationMixin {

    @Inject(method = "createNavigation", at = @At("HEAD"), cancellable = true)
    private void unified$useRobynNavigation(Level level, CallbackInfoReturnable<PathNavigation> cir) {
        Mob self = (Mob) (Object) this;
        cir.setReturnValue(new RobynPathNavigation(self, level));
    }
}