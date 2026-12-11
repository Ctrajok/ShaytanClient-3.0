package ctr.Shaytan.mixin.perf;

import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.modules.misc.Optimizer;

/** Не рисуем сущности дальше заданной дистанции (игроков — всегда). */
@Mixin(EntityRenderDispatcher.class)
public class MixinEntityRenderCull {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void shaytan$cullFar(E entity, Frustum frustum, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (Optimizer.cullEntity(entity, x, y, z)) cir.setReturnValue(false);
    }
}
