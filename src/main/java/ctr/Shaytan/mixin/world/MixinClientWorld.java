package ctr.Shaytan.mixin.world;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.move.EventEntitySpawn;

@Mixin(ClientWorld.class)
public class MixinClientWorld {
    @Inject(method = "addEntity", at = @At("TAIL"))
    private void onAddEntity(Entity entity, CallbackInfo ci) {
        Event.call(new EventEntitySpawn(entity));
    }

    /** Облака в тон небу (модуль World → "Цвет облаков"). */
    @Inject(method = "getCloudsColor", at = @At("RETURN"), cancellable = true, require = 0)
    private void shaytan$cloudsColor(float tickDelta, CallbackInfoReturnable<Integer> cir) {
        try {
            var fm = ctr.Shaytan.manager.Manager.FUNCTION_MANAGER;
            if (fm == null || fm.customWorld == null) return;
            int c = fm.customWorld.tintClouds(cir.getReturnValueI());
            if (c != cir.getReturnValueI()) cir.setReturnValue(c);
        } catch (Throwable ignored) {
        }
    }

}
