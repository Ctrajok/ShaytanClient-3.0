package ctr.Shaytan.mixin.display;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.util.Util;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.render.EnchantGlint;

/** EnchantGlint: свой цвет, скорость, масштаб и "характер" свечения чар (через ColorModulator шейдера). */
@Mixin(RenderPhase.class)
public class MixinGlint {
    @Unique
    private static EnchantGlint shaytan$module() {
        if (ClientManager.legitMode || Manager.FUNCTION_MANAGER == null) return null;
        for (ctr.Shaytan.modules.Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
            if (f instanceof EnchantGlint g) return g.state ? g : null;
        }
        return null;
    }

    @Inject(method = "setupGlintTexturing", at = @At("HEAD"), cancellable = true)
    private static void shaytan$glint(float scale, CallbackInfo ci) {
        EnchantGlint g = shaytan$module();
        if (g == null) return;
        double speed = MinecraftClient.getInstance().options.getGlintSpeed().getValue() * g.speed.get().doubleValue();
        long l = (long) (Util.getMeasuringTimeMs() * speed * 8.0);
        float f = (float) (l % 110000L) / 110000.0F;
        float h = (float) (l % 30000L) / 30000.0F;
        Matrix4f m = new Matrix4f().translation(-f, h, 0.0F);
        m.rotateZ((float) (Math.PI / 18)).scale(scale * g.scale.get().floatValue());
        RenderSystem.setTextureMatrix(m);

        // scale < 1 — свечение на броне/сущностях, иначе — на предметах
        boolean armor = scale < 1f;
        int gray = g.grayTexture(armor);
        if (gray != 0) RenderSystem.setShaderTexture(0, gray);
        int c = g.glintColor();
        float k = g.glintIntensity(armor);
        RenderSystem.setShaderColor(((c >> 16) & 0xFF) / 255f * k, ((c >> 8) & 0xFF) / 255f * k, (c & 0xFF) / 255f * k, 1f);
        ctr.Shaytan.util.render.GlintState.tinted = true;
        ci.cancel();
    }

}
