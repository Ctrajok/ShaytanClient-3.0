package ctr.Shaytan.mixin.display;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Фаза свечения чар заканчивается сбросом матрицы текстуры — тут же сбрасываем наш цвет. */
@Mixin(value = RenderSystem.class, remap = false)
public class MixinRenderSystemGlint {
    @Inject(method = "resetTextureMatrix", at = @At("TAIL"), remap = false)
    private static void shaytan$resetGlintColor(CallbackInfo ci) {
        if (ctr.Shaytan.util.render.GlintState.tinted) {
            ctr.Shaytan.util.render.GlintState.tinted = false;
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
    }
}
