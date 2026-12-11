package ctr.Shaytan.mixin.display;

import net.minecraft.entity.Entity;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.render.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.movement.freelook.CameraOverriddenEntity;
import ctr.Shaytan.modules.movement.freelook.FreeLookState;

@Mixin(Camera.class)
public abstract class MixinCamera implements IMinecraft {
    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPos(double x, double y, double z);

    @Unique
    private boolean initialized = false;
    @Shadow
    private boolean thirdPerson;
    @Inject(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/Camera;setRotation(FF)V", shift = At.Shift.AFTER))
    private void onUpdate(CallbackInfo ci) {
        if (!FreeLookState.active || !(mc.player instanceof CameraOverriddenEntity entity))
            return;

        if (!initialized) {
            entity.setCameraPitch(mc.player.getPitch());
            entity.setCameraYaw(mc.player.getYaw());
            initialized = true;
        }

        setRotation(entity.getCameraYaw(), entity.getCameraPitch());
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void updateHook(BlockView area, Entity focusedEntity, boolean thirdPerson, boolean inverseView, float tickDelta, CallbackInfo ci) {
        if (ctr.Shaytan.modules.movement.Freecam.active && mc.player != null && ctr.Shaytan.manager.Manager.FUNCTION_MANAGER != null) {
            ctr.Shaytan.modules.movement.Freecam freecam = ctr.Shaytan.manager.Manager.FUNCTION_MANAGER.freecam;
            // "третье лицо" — чтобы модель игрока рисовалась, пока камера летает отдельно
            this.thirdPerson = true;
            setRotation(freecam.getYaw(), freecam.getPitch());
            setPos(freecam.getX(tickDelta), freecam.getY(tickDelta), freecam.getZ(tickDelta));
        }
        
    }
}