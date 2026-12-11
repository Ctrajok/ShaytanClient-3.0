package ctr.Shaytan.mixin.menu;

import ctr.Shaytan.modules.render.CustomInventory;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Название вкладки креатива — светлым на тёмном стекле. */
@Mixin(CreativeInventoryScreen.class)
public class MixinCreativeTitle {
    @ModifyArg(method = "drawForeground", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawText(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;IIIZ)I"), index = 4)
    private int shaytan$titleColor(int color) {
        return CustomInventory.styleActive() && (color & 0xFFFFFF) == 0x404040 ? 0xFFE6E8EE : color;
    }
}
