package ctr.Shaytan.mixin.player;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.movement.freelook.CameraOverriddenEntity;
import ctr.Shaytan.modules.movement.freelook.FreeLookState;
import ctr.Shaytan.modules.render.Trails;
import ctr.Shaytan.util.IEntity;

import java.util.ArrayList;
import java.util.List;

@SuppressWarnings("All")
@Mixin(Entity.class)
public abstract class MixinEntity implements IEntity, CameraOverriddenEntity, IMinecraft {

    @Unique
    private float cameraYaw;
    @Unique
    private float cameraPitch;

    @Unique
    private List<Trails.Trail> trails = new ArrayList<>();
    @Unique
    private Vec3d lastTrailPos;

    @Shadow
    private Box boundingBox;

    @Shadow
    protected static Vec3d movementInputToVelocity(Vec3d movementInput, float speed, float yaw) {
        return null;
    }

    @Inject(method = "changeLookDirection", at = @At("HEAD"), cancellable = true)
    private void onChangeLookDirection(double deltaX, double deltaY, CallbackInfo ci) {
        Entity self = (Entity)(Object)this;
        if (ctr.Shaytan.modules.movement.Freecam.active && self instanceof ClientPlayerEntity && Manager.FUNCTION_MANAGER != null) {
            Manager.FUNCTION_MANAGER.freecam.look(deltaX, deltaY);
            ci.cancel();
            return;
        }
        if (FreeLookState.active && self instanceof ClientPlayerEntity) {
            cameraYaw += (float) deltaX * 0.15F;
            cameraPitch = MathHelper.clamp(cameraPitch + (float) deltaY * 0.15F, -90.0F, 90.0F);
            ci.cancel();
        }
    }

    @Override
    public float getCameraPitch() {
        return cameraPitch;
    }

    @Override
    public float getCameraYaw() {
        return cameraYaw;
    }

    @Override
    public void setCameraPitch(float pitch) {
        cameraPitch = pitch;
    }

    @Override
    public void setCameraYaw(float yaw) {
        cameraYaw = yaw;
    }

    @Override
    public List<Trails.Trail> shaytanClientFabric1_21_4$getTrails() {
        return trails;
    }

    @Override
    public Vec3d shaytanClientFabric1_21_4$getLastTrailPos() {
        return lastTrailPos;
    }

    @Override
    public void shaytanClientFabric1_21_4$setLastTrailPos(Vec3d pos) {
        this.lastTrailPos = pos;
    }

    @ModifyExpressionValue(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;isControlledByPlayer()Z"))
    private boolean fixFallDistanceCalculation(boolean original) {
        Entity self = (Entity)(Object)this;
        return self != mc.player && original;
    }

    /** ESP "Свечение": цвет контура. */
    @org.spongepowered.asm.mixin.injection.Inject(method = "getTeamColorValue", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void shaytan$espGlowColor(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
        int c = ctr.Shaytan.modules.render.ESP.glowColor((Entity) (Object) this);
        if (c != -1) cir.setReturnValue(c);
    }
}
