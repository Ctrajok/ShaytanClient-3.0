package ctr.Shaytan.mixin.attack;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.player.EventAttack;
import ctr.Shaytan.util.math.RayTraceUtil;

@Mixin(ClientPlayerInteractionManager.class)
public class MixinAttackPlayer {
    @Inject(method = "attackEntity", at = @At("HEAD"), cancellable = true)
    public void attackEntity(PlayerEntity player, Entity target, CallbackInfo ci) {
        EventAttack event = new EventAttack(player, target);
        Event.call(event);
        // отменённый удар (например, по клиентскому манекену) на сервер не уходит
        if (event.isCancel()) ci.cancel();
    }

    @Inject(method = "attackEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayNetworkHandler;sendPacket(Lnet/minecraft/network/packet/Packet;)V", shift = At.Shift.AFTER, ordinal = 0))
    private void afterSendPacket(PlayerEntity player, Entity target, CallbackInfo ci) {
        RayTraceUtil.markHit(target);
    }
}