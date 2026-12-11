package ctr.Shaytan.mixin.menu;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.screens.mainmenu.MenuStyle;

/**
 * Фон всех ванильных экранов вне мира (сетевая игра, одиночная игра, настройки и т.д.)
 * заменяется на фирменный анимированный фон клиента.
 */
@Mixin(Screen.class)
public abstract class MixinMenuScreen {
    @Shadow
    public int width;
    @Shadow
    public int height;

    @Inject(method = "renderPanoramaBackground", at = @At("HEAD"), cancellable = true)
    private void shaytan$background(DrawContext context, float delta, CallbackInfo ci) {
        if (!MenuStyle.ready()) return;
        MenuStyle.drawBackground(context, this.width, this.height, 0.28f);
        ci.cancel();
    }

    @Inject(method = "applyBlur", at = @At("HEAD"), cancellable = true)
    private void shaytan$noMenuBlur(CallbackInfo ci) {
        if (MenuStyle.ready() && MinecraftClient.getInstance().world == null) ci.cancel();
    }

    @Inject(method = "renderDarkening(Lnet/minecraft/client/gui/DrawContext;)V", at = @At("HEAD"), cancellable = true)
    private void shaytan$noMenuDarkening(DrawContext context, CallbackInfo ci) {
        if (MenuStyle.ready() && MinecraftClient.getInstance().world == null) ci.cancel();
    }
}
