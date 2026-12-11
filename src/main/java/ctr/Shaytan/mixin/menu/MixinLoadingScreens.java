package ctr.Shaytan.mixin.menu;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.screens.mainmenu.ShaytanLoadingScreens;

/**
 * Подключение к серверу, загрузка местности, генерация мира, сохранение и т.п. —
 * вместо ванильного текста и сетки чанков рисуется экран загрузки клиента.
 */
@Mixin(Screen.class)
public abstract class MixinLoadingScreens {
    @Inject(method = "renderWithTooltip", at = @At("HEAD"), cancellable = true)
    private void shaytan$loadingScreen(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (ShaytanLoadingScreens.render((Screen) (Object) this, context, mouseX, mouseY, delta)) {
            ci.cancel();
        }
    }
}
