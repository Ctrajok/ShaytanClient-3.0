package ctr.Shaytan.mixin.player;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.input.Input;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.Vec3d;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.move.EventMotion;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.move.EventNoSlow;
import ctr.Shaytan.events.impl.player.EventSprint;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;

@Mixin(ClientPlayerEntity.class)
public abstract class MixinClientPlayerEntity implements IMinecraft {

    @Shadow
    public abstract void move(MovementType type, Vec3d movement);

    @Unique
    private float preYaw;
    @Unique
    private float prePitch;
    @Unique
    private float packetYaw;
    @Unique
    private float packetPitch;

    @Inject(method = "tick", at = @At("HEAD"))
    private void onTickHead(CallbackInfo ci) {
        Event.call(new EventUpdate());
        preYaw = mc.player.getYaw();
        prePitch = mc.player.getPitch();

    }

    @Inject(method = "sendMovementPackets", at = @At("HEAD"), cancellable = true)
    private void onSendMovementPacketsHead(CallbackInfo ci) {
        EventMotion event = new EventMotion( mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround());
        Event.call(event);

        if (event.isCancel()) {
            ci.cancel();
            return;
        }
        mc.player.setYaw(event.getYaw());
        mc.player.setPitch(event.getPitch());
    }

    /** NoFall: при падении сервер получает onGround = true, и высота падения у него не копится. */
    @ModifyExpressionValue(method = "sendMovementPackets", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;isOnGround()Z"))
    private boolean shaytan$noFall(boolean original) {
        return ctr.Shaytan.modules.player.NoFall.spoofOnGround(original);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;sendMovementPackets()V", shift = At.Shift.AFTER))
    private void afterSendMovementPackets(CallbackInfo ci) {
        packetYaw = mc.player.getYaw();
        packetPitch = mc.player.getPitch();
        mc.player.setYaw(preYaw);
        mc.player.setPitch(prePitch);
    }

    /** Q с топором выделения схем: убираем его у себя, пакет выброса на сервер не уходит. */
    @Inject(method = "dropSelectedItem", at = @At("HEAD"), cancellable = true)
    private void shaytan$wandDrop(boolean entireStack, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (ctr.Shaytan.modules.player.schematica.SelectionWand.onDrop()) cir.setReturnValue(false);
    }

    @Inject(method = "pushOutOfBlocks", at = @At("HEAD"), cancellable = true)
    private void onPushOutOfBlocksHook(double x, double d, CallbackInfo ci) {
        if ((false)
                || (false)) {
            ci.cancel();
        }
    }

    private boolean checkNoSlowCancel() {
        EventNoSlow eventNoSlow = new EventNoSlow();
        Event.call(eventNoSlow);
        return eventNoSlow.isCancel();
    }

    @Redirect(method = "tickMovement", at = @At(value = "FIELD", target = "Lnet/minecraft/client/input/Input;movementSideways:F", opcode = Opcodes.PUTFIELD, ordinal = 0))
    private void redirectMovementSideways(Input input, float value) {
        if (mc.player == null || !mc.player.isUsingItem() || !checkNoSlowCancel()) {
            input.movementSideways = value;
        }
    }

    @Redirect(method = "tickMovement", at = @At(value = "FIELD", target = "Lnet/minecraft/client/input/Input;movementForward:F", opcode = Opcodes.PUTFIELD, ordinal = 0))
    private void redirectMovementForward(Input input, float value) {
        if (mc.player == null || !mc.player.isUsingItem() || !checkNoSlowCancel()) {
            input.movementForward = value;
        }
    }

    @Redirect(method = "tickMovement", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;setSprinting(Z)V", ordinal = 0))
    private void redirectSetSprinting(ClientPlayerEntity player, boolean sprinting) {
        if (mc.player == null || !mc.player.isUsingItem() || !checkNoSlowCancel()) {
            player.setSprinting(sprinting);
        }
    }
    @ModifyExpressionValue(method = "tickMovement", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/KeyBinding;isPressed()Z"))
    private boolean hookSprintStart(boolean original) {
        var event = new EventSprint(original);
        return event.isSprinting();
    }

    @ModifyExpressionValue(method = "tickMovement", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;canSprint()Z"))
    private boolean hookSprintStop(boolean original) {
        var event = new EventSprint(original);
        Event.call(event);
        return event.isSprinting();
    }
}
