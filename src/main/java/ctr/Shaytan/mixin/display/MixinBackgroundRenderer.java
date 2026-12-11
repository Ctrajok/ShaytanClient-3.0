package ctr.Shaytan.mixin.display;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Fog;
import net.minecraft.client.render.FogShape;
import net.minecraft.entity.Entity;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.world.EventFog;
import ctr.Shaytan.manager.Manager;


@SuppressWarnings("All")
@Mixin(BackgroundRenderer.class)
public class MixinBackgroundRenderer {

    private static final ThreadLocal<EventFog> LAST_FOG_EVENT = new ThreadLocal<>();

    @Inject(method = "getFogModifier(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/client/render/BackgroundRenderer$StatusEffectFogModifier;", at = @At("HEAD"), cancellable = true)
    private static void onGetFogModifier(Entity entity, float tickDelta, CallbackInfoReturnable<Object> info) {
        if (Manager.FUNCTION_MANAGER.noRender.state && Manager.FUNCTION_MANAGER.noRender.mods.get("Плохие эффекты"))
            info.setReturnValue(null);
    }

    @Inject(method = "applyFog", at = @At("HEAD"))
    private static void onApplyFogHead(Camera camera, BackgroundRenderer.FogType fogType, Vector4f color, float viewDistance, boolean thickenFog, float tickDelta, CallbackInfoReturnable<Fog> cir) {
        EventFog fogEvent = new EventFog();
        Event.call(fogEvent);
        LAST_FOG_EVENT.set(fogEvent);

        if (fogEvent.modified) {
            color.set(fogEvent.r, fogEvent.g, fogEvent.b, fogEvent.alpha);
        }
    }

    @ModifyReturnValue(method = "applyFog", at = @At("RETURN"))
    private static Fog modifyFog(Fog original, Camera camera, BackgroundRenderer.FogType fogType, Vector4f color, float viewDistance, boolean thickenFog, float tickDelta) {
        EventFog fogEvent = LAST_FOG_EVENT.get();
        LAST_FOG_EVENT.remove();
        if (fogEvent == null) return original;

        if (fogEvent.modified) {
            return new Fog(fogEvent.start, fogEvent.end, fogEvent.shape, fogEvent.r, fogEvent.g, fogEvent.b, fogEvent.alpha);
        }
        return original;
    }
}