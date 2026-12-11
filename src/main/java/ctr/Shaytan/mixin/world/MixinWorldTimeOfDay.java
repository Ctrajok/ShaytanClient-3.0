package ctr.Shaytan.mixin.world;

import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.render.World;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Время суток и погода модуля World — только для клиентского мира
 * (в одиночной игре серверный мир тоже World, его не трогаем: от времени там зависят мобы, сон и т.д.).
 */
@Mixin(net.minecraft.world.World.class)
public class MixinWorldTimeOfDay {

    @Unique
    private World shaytan$module() {
        if (!((Object) this instanceof ClientWorld)) return null;
        if (Manager.FUNCTION_MANAGER == null) return null;
        return Manager.FUNCTION_MANAGER.customWorld;
    }

    @Inject(method = "getTimeOfDay()J", at = @At("HEAD"), cancellable = true)
    private void onGetTimeOfDay(CallbackInfoReturnable<Long> cir) {
        World w = shaytan$module();
        if (w != null && w.isTimeOverrideActive()) cir.setReturnValue(w.getAppliedTimeOfDay());
    }

    /** Угол солнца — плавно между тиками (в режиме "Цикл" время идёт рывками по 20+ тиков). */
    @Inject(method = "getSkyAngleRadians(F)F", at = @At("HEAD"), cancellable = true)
    private void onGetSkyAngleRadians(float tickDelta, CallbackInfoReturnable<Float> cir) {
        World w = shaytan$module();
        if (w == null || !w.isTimeOverrideActive()) return;
        cir.setReturnValue(shaytan$angle(w.skyTime(tickDelta)) * ((float) Math.PI * 2.0F));
    }

    @Unique
    private static float shaytan$angle(double time) {
        // как DimensionType.getSkyAngle, но с дробным временем
        double d = MathHelper.fractionalPart(time / 24000.0 - 0.25);
        double e = 0.5 - Math.cos(d * Math.PI) / 2.0;
        return (float) (d * 2.0 + e) / 3.0F;
    }

    @Inject(method = "getRainGradient(F)F", at = @At("HEAD"), cancellable = true)
    private void onRain(float delta, CallbackInfoReturnable<Float> cir) {
        World w = shaytan$module();
        if (w == null) return;
        float v = w.rainOverride();
        if (!Float.isNaN(v)) cir.setReturnValue(v);
    }

    @Inject(method = "getThunderGradient(F)F", at = @At("HEAD"), cancellable = true)
    private void onThunder(float delta, CallbackInfoReturnable<Float> cir) {
        World w = shaytan$module();
        if (w == null) return;
        float v = w.thunderOverride();
        if (!Float.isNaN(v)) cir.setReturnValue(v);
    }
}
