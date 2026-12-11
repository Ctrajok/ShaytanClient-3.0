package ctr.Shaytan.mixin.player;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.render.SwingAnimations;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntity implements IMinecraft {
    @Inject(method = "getHandSwingDuration", at = {@At("HEAD")}, cancellable = true)
    private void getArmSwingAnimationEnd(final CallbackInfoReturnable<Integer> info) {
        SwingAnimations swingAnimations = Manager.FUNCTION_MANAGER.swingAnimations;
        if (swingAnimations != null && swingAnimations.state && swingAnimations.slowAnimation.get()) {
            info.setReturnValue(swingAnimations.slowAnimationSpeed.get().intValue());
        }
    }

    /** ElytraFlight: подменяем физику планирования своей скоростью (только для нашего игрока). */
    @Inject(method = "calcGlidingVelocity", at = @At("RETURN"), cancellable = true)
    private void shaytan$elytraFlight(net.minecraft.util.math.Vec3d oldVelocity, CallbackInfoReturnable<net.minecraft.util.math.Vec3d> cir) {
        if (mc == null || (Object) this != mc.player) return;
        net.minecraft.util.math.Vec3d v = ctr.Shaytan.modules.movement.ElytraFlight.overrideGliding(oldVelocity, cir.getReturnValue());
        if (v != null) cir.setReturnValue(v);
    }
}