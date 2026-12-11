package ctr.Shaytan.mixin.perf;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.modules.misc.Optimizer;

/** Лимит новых частиц за тик: взрывы и фермы больше не роняют FPS. */
@Mixin(ParticleManager.class)
public class MixinParticleLimit {
    @Inject(method = "addParticle(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
    private void shaytan$limit(Particle particle, CallbackInfo ci) {
        if (Optimizer.dropParticle(particle)) ci.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void shaytan$tick(CallbackInfo ci) {
        Optimizer.particleTick();
    }
}
