package ctr.Shaytan.mixin.player;

import net.minecraft.client.Keyboard;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.modules.misc.ChestSearch;

/** Ввод букв (в т.ч. кириллицы) в поле поиска сундука, пока оно активно. */
@Mixin(Keyboard.class)
public class MixinKeyboardChar {
    @Inject(method = "onChar", at = @At("HEAD"), cancellable = true)
    private void shaytan$chestSearchChar(long window, int codePoint, int modifiers, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!ChestSearch.focused || !(mc.currentScreen instanceof HandledScreen<?>)) return;
        if (window != mc.getWindow().getHandle()) return;
        ci.cancel();
        if (Character.isISOControl(codePoint) || ChestSearch.query.length() >= 32) return;
        ChestSearch.query += new String(Character.toChars(codePoint));
    }
}
