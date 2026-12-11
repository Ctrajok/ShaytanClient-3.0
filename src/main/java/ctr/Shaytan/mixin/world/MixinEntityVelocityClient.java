package ctr.Shaytan.mixin.world;

import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Скорость предмета, присланная сервером. Spigot/Paper шлют лежащим предметам накопленную "мусорную"
 * скорость вниз (SPIGOT-7934) — клиент из-за неё подбрасывает предмет на десятки блоков. Если предмет
 * лежит, вертикальную часть такой скорости не принимаем.
 */
@Mixin(Entity.class)
public abstract class MixinEntityVelocityClient {

    @Inject(method = "setVelocityClient", at = @At("TAIL"))
    private void shaytan$itemVelocity(double x, double y, double z, CallbackInfo ci) {
        if (!((Object) this instanceof ItemEntity item)) return;
        var w = item.getWorld();
        if (w == null || !w.isClient()) return;
        boolean onFloor = item.isOnGround() || !w.isSpaceEmpty(item, item.getBoundingBox().offset(0, -0.2, 0));
        if (onFloor && (y < -0.16 || (y > 0.25 && x * x + z * z < 0.01))) {
            item.setVelocity(x, 0, z);
        } else if (y < -3.0) {
            item.setVelocity(x, -2.0, z);
        }
    }
}
