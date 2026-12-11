package ctr.Shaytan.mixin.player;

import ctr.Shaytan.modules.movement.BoatFly;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * BoatFly: лодка посчитала трение, гравитацию и вёсла (updatePaddles идёт прямо перед move) —
 * подменяем скорость своей, пока модуль включён и мы рулим этой лодкой.
 */
@Mixin(AbstractBoatEntity.class)
public abstract class MixinBoatFly {

    @Inject(method = "updatePaddles", at = @At("TAIL"), require = 0)
    private void shaytan$boatFly(CallbackInfo ci) {
        BoatFly fly = BoatFly.INSTANCE;
        if (fly == null || !fly.state) return;
        try {
            fly.applyToBoat((AbstractBoatEntity) (Object) this);
        } catch (Throwable t) {
            // ошибка полёта не должна ронять игру
        }
    }
}
