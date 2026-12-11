package ctr.Shaytan.mixin.player;

import net.minecraft.client.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;

@Mixin(Keyboard.class)
public class MixinKeyBoard implements IMinecraft {
    @Inject(method = "onKey", at = @At("HEAD"))
    private void onKey(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        if (action != 1) return;

        if (mc.currentScreen != null) {
            return;
        }

        ShaytanClient main = ShaytanClient.getInstance();
        if (main != null) {
            main.keyPress(key);
        }
    }
}