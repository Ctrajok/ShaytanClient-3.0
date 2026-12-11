package ctr.Shaytan.mixin.world;

import ctr.Shaytan.manager.Manager;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Время суток модуля World подменяется при ЧТЕНИИ. Раньше оно только записывалось в мир раз в тик,
 * а в одиночной игре пакеты времени не перехватываются (раз в секунду сервер присылал своё время) —
 * при высоком FPS несколько кадров до следующего тика рисовались по настоящему времени: мигала луна.
 * Отсюда берут время и цвет неба, и звёзды, и фаза луны.
 */
@Mixin(ClientWorld.Properties.class)
public class MixinClientWorldProperties {

    @Inject(method = "getTimeOfDay", at = @At("HEAD"), cancellable = true)
    private void onGetTimeOfDay(CallbackInfoReturnable<Long> cir) {
        if (Manager.FUNCTION_MANAGER == null) return;
        var w = Manager.FUNCTION_MANAGER.customWorld;
        if (w != null && w.isTimeOverrideActive()) cir.setReturnValue(w.getAppliedTimeOfDay());
    }
}
