package ctr.Shaytan.mixin.display;

import net.minecraft.client.gui.hud.PlayerListHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerListHud.class)
public class MixinPlayerListHud {
    @Inject(method = "collectPlayerEntries", at = @At("HEAD"), cancellable = false)
    private void collectPlayerEntriesHook(CallbackInfoReturnable<?> cir) {
        return;
    }
}
