package ctr.Shaytan.mixin.player;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.util.move.MoveUtil;

@SuppressWarnings("All")
@Mixin(ClientPlayerInteractionManager.class)
public class MixinClientPlayerInteractionManager {
    @Shadow
    @Final
    private MinecraftClient client;

    @Redirect(method = "clickSlot", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayNetworkHandler;sendPacket(Lnet/minecraft/network/packet/Packet;)V"))
    private void redirectSendPacket(ClientPlayNetworkHandler networkHandler, Packet<?> packet) {
        if (packet instanceof ClickSlotC2SPacket clickPacket) {
            if (Manager.FUNCTION_MANAGER != null) {
            }
            
        }
        networkHandler.sendPacket(packet);
    }

    /** Ходьба в инвентаре (AutoSprint): клик по слоту на бегу откладывается до короткой остановки — иначе античит его откатывает. */
    @Inject(method = "clickSlot", at = @At("HEAD"), cancellable = true)
    private void shaytan$deferClickWhileMoving(int syncId, int slotId, int button, net.minecraft.screen.slot.SlotActionType actionType,
                                               net.minecraft.entity.player.PlayerEntity player, CallbackInfo ci) {
        if (ctr.Shaytan.modules.movement.AutoSprint.deferClick(syncId, slotId, button, actionType)) ci.cancel();
    }
}
