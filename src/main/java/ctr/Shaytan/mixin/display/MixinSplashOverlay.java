package ctr.Shaytan.mixin.display;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.SplashOverlay;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.mixin.iface.SplashOverlayAccessor;
import ctr.Shaytan.screens.mainmenu.ShaytanLoadingOverlay;

@Mixin(SplashOverlay.class)
public class MixinSplashOverlay {

    @Inject(method = "render", at = @At("TAIL"))
    private void renderShaytanSplash(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (ClientManager.legitMode || noSplash) {
            return;
        }

        SplashOverlayAccessor self = (SplashOverlayAccessor) (Object) this;
        long now = Util.getMeasuringTimeMs();

        // Повторяем тайминги ванильного фейда. Пока ресурсы грузятся и первую секунду после —
        // наш экран полностью непрозрачен, затем вместе с ванильным затуханием плавно
        // открывает следующий экран (главное меню / мир)
        float fadeIn = self.shaytan$isReloading() && self.shaytan$getReloadStartTime() != -1L
                ? MathHelper.clamp((now - self.shaytan$getReloadStartTime()) / (float) SplashOverlay.RELOAD_START_FADE_DURATION, 0f, 1f)
                : 1f;
        long complete = self.shaytan$getReloadCompleteTime();
        float sinceComplete = complete > -1L ? (now - complete) / (float) SplashOverlay.RELOAD_COMPLETE_FADE_DURATION : -1f;
        boolean fadingOut = sinceComplete >= 1f;
        float fadeOut = fadingOut ? 1f - MathHelper.clamp(sinceComplete - 1f, 0f, 1f) : 1f;

        float alpha = fadeIn * fadeOut;
        if (alpha <= 0.003f) {
            return;
        }

        // Пока reload не завершён — никаких ленивых шейдеров/текста (иначе кэш
        // шейдеров ломается на всю сессию), только безопасные fill/текстуры
        boolean reloadDone = self.shaytan$getReload().isComplete();

        try {
            ShaytanLoadingOverlay.render(context, self.shaytan$getProgress(), alpha, reloadDone, fadingOut);
        } catch (Throwable t) {
            // При любой ошибке остаётся ванильный экран загрузки; логируем один раз
            if (!errorLogged) {
                errorLogged = true;
                System.err.println("[ShaytanSplash] Custom loading screen failed, falling back to vanilla:");
                t.printStackTrace();
            }
        }
    }

    // Ванильный красный фон -> наш тёмный, чтобы на проявлении/затухании не просвечивал Mojang-экран
    @org.spongepowered.asm.mixin.injection.Redirect(method = "render", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
    private int shaytan$brandColor(java.util.function.IntSupplier supplier) {
        if (ClientManager.legitMode || noSplash) return supplier.getAsInt();
        return 0xFF0B0C11;
    }

    // Логотип Mojang не рисуем
    @org.spongepowered.asm.mixin.injection.Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/DrawContext;drawTexture(Ljava/util/function/Function;Lnet/minecraft/util/Identifier;IIFFIIIIIII)V"))
    private void shaytan$hideMojangLogo(DrawContext context, java.util.function.Function<net.minecraft.util.Identifier, net.minecraft.client.render.RenderLayer> layers, net.minecraft.util.Identifier texture,
                                        int x, int y, float u, float v, int width, int height, int regionWidth, int regionHeight, int textureWidth, int textureHeight, int color) {
        if (ClientManager.legitMode || noSplash) {
            context.drawTexture(layers, texture, x, y, u, v, width, height, regionWidth, regionHeight, textureWidth, textureHeight, color);
        }
    }

    // Ванильную полоску загрузки тоже убираем — рисуется только наша
    @Inject(method = "renderProgressBar", at = @At("HEAD"), cancellable = true)
    private void shaytan$hideVanillaBar(DrawContext context, int minX, int minY, int maxX, int maxY, float opacity, CallbackInfo ci) {
        if (!ClientManager.legitMode && !noSplash) ci.cancel();
    }

    private static boolean errorLogged = false;
    // Диагностический флаг: -Dshaytan.nosplash=true отключает кастомный экран загрузки
    private static final boolean noSplash = Boolean.getBoolean("shaytan.nosplash");
}
