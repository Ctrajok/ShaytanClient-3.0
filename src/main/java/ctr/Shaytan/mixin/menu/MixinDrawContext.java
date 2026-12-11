package ctr.Shaytan.mixin.menu;

import ctr.Shaytan.modules.render.CustomInventory;
import ctr.Shaytan.util.render.ContainerStyle;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Function;

/**
 * Стиль контейнеров:
 *  - пока рисуется фон окна, ванильная текстура окна подменяется копией без серой подложки;
 *  - спрайты (вкладки креатива, скроллбар, прогресс печей/зельеварки, подсказки слотов, эффекты,
 *    подсказки предметов) рисуются в стиле клиента.
 */
@Mixin(DrawContext.class)
public abstract class MixinDrawContext {

    @ModifyVariable(method = "drawTexturedQuad(Ljava/util/function/Function;Lnet/minecraft/util/Identifier;IIIIFFFFI)V", at = @At("HEAD"), argsOnly = true)
    private Identifier shaytan$keyedTexture(Identifier id) {
        return CustomInventory.tinting ? ContainerStyle.keyed(id) : id;
    }

    @Inject(method = "drawGuiTexture(Ljava/util/function/Function;Lnet/minecraft/util/Identifier;IIII)V", at = @At("HEAD"), cancellable = true)
    private void shaytan$sprite(Function<Identifier, RenderLayer> layers, Identifier sprite, int x, int y, int w, int h, CallbackInfo ci) {
        if (shaytan$replace(sprite, x, y, w, h)) ci.cancel();
    }

    @Inject(method = "drawGuiTexture(Ljava/util/function/Function;Lnet/minecraft/util/Identifier;IIIII)V", at = @At("HEAD"), cancellable = true)
    private void shaytan$spriteColor(Function<Identifier, RenderLayer> layers, Identifier sprite, int x, int y, int w, int h, int color, CallbackInfo ci) {
        if (shaytan$replace(sprite, x, y, w, h)) ci.cancel();
    }

    @Inject(method = "drawGuiTexture(Ljava/util/function/Function;Lnet/minecraft/util/Identifier;IIIIIIII)V", at = @At("HEAD"), cancellable = true)
    private void shaytan$spriteRegion(Function<Identifier, RenderLayer> layers, Identifier sprite, int texW, int texH, int u, int v, int x, int y, int w, int h, CallbackInfo ci) {
        if (shaytan$replace(sprite, x, y, w, h)) ci.cancel();
    }

    private boolean shaytan$replace(Identifier sprite, int x, int y, int w, int h) {
        if (sprite == null || !CustomInventory.styleActive()) return false;
        String p = sprite.getPath();
        boolean tip = p.startsWith("tooltip/") || p.startsWith("container/inventory/effect_background");
        if (tip && !CustomInventory.tooltipsActive()) return false;
        try {
            return ContainerStyle.replaceSprite((DrawContext) (Object) this, sprite, x, y, w, h);
        } catch (Throwable t) {
            return false;
        }
    }
}
