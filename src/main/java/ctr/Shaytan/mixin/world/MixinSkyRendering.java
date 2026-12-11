package ctr.Shaytan.mixin.world;

import ctr.Shaytan.util.render.SkyShader;
import net.minecraft.client.render.Fog;
import net.minecraft.client.render.SkyRendering;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Небо модуля World:
 *  - своё небо целиком вместо ванильного купола;
 *  - или ванильное небо + сияние/свои звёзды поверх;
 *  - ванильные звёзды выключаются, когда выбраны свои (или "Скрыть").
 */
@Mixin(SkyRendering.class)
public class MixinSkyRendering {

    @Inject(method = "renderSky(FFF)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderSky(float r, float g, float b, CallbackInfo ci) {
        try {
            if (SkyShader.render(r, g, b)) ci.cancel();
        } catch (Throwable t) {
            SkyShader.reportError(t);
        }
    }

    @Inject(method = "renderSky(FFF)V", at = @At("TAIL"), require = 0)
    private void onRenderSkyTail(float r, float g, float b, CallbackInfo ci) {
        try {
            SkyShader.renderOverlay(r, g, b);
        } catch (Throwable ignored) {
        }
    }

    /** Энд: своё небо (модуль World → "Небо в Энде") вместо тёмной текстуры. */
    @Inject(method = "renderEndSky", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderEndSky(CallbackInfo ci) {
        try {
            if (SkyShader.renderEnd()) ci.cancel();
        } catch (Throwable t) {
            SkyShader.reportError(t);
        }
    }

    @Inject(method = "renderStars", at = @At("HEAD"), cancellable = true, require = 0)
    private void onRenderStars(Fog fog, float brightness, MatrixStack matrices, CallbackInfo ci) {
        try {
            if (SkyShader.hideVanillaStars()) ci.cancel();
        } catch (Throwable ignored) {
        }
    }
}
