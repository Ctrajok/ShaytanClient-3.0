package ctr.Shaytan.mixin.player;

import net.minecraft.client.Mouse;
import net.minecraft.client.gui.screen.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.input.EventMouse;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;

@Mixin(Mouse.class)
public class MixinMouse implements IMinecraft {
    @Inject(method = "onMouseButton", at = @At(value = "FIELD", target = "Lnet/minecraft/client/MinecraftClient;player:Lnet/minecraft/client/network/ClientPlayerEntity;", ordinal = 0), cancellable = true)
    private void beforeSpectatorCheck(long window, int button, int action, int mods, CallbackInfo ci) {
        boolean bl = action == 1;
        if (!bl) return;

        int rawKey = -100 + button;
        int processedKey = rawKey >= 0 ? rawKey : -(100 + rawKey + 2);

        if (mc.currentScreen != null) {
            return;
        }

        ShaytanClient main = ShaytanClient.getInstance();
        if (main != null) {
            main.keyPress(rawKey);
        }

        EventMouse event = new EventMouse(button);
        Event.call(event);
        if (event.isCancel()) {
            ci.cancel();
        }
    }
    @Inject(method = "onMouseButton", at = @At("HEAD"))
    private void onMouseButton(long window, int button, int action, int mods, CallbackInfo ci) {
        if (mc.currentScreen instanceof ChatScreen) {
            Manager.DRAG_MANAGER.draggables.values().forEach(dragging -> {
                if (dragging.getModule() != null && dragging.getModule().state) {
                    dragging.onRelease(button);
                }
            });
        }

    }
}