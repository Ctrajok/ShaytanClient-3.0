package ctr.Shaytan.mixin.chat;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.commandManager.CommandManager;

@Mixin(ClientPlayNetworkHandler.class)
public class MixinClientPlayNetworkHandler {
    @Inject(method = "sendChatMessage", at = @At("HEAD"), cancellable = true)
    private void sendChatMessageHook(@NotNull String message, CallbackInfo ci) {
        CommandManager commandManager = Manager.COMMAND_MANAGER;
        if (message.startsWith(commandManager.getPrefix())) {

            if (!ClientManager.legitMode) {
                try {
                    commandManager.getDispatcher().execute(message.substring(commandManager.getPrefix().length()), commandManager.getSource());
                } catch (CommandSyntaxException ignored) {
                }
                ci.cancel();
                return;
            }
        }
    }

    /** Статусы сущностей (тотем = 35) — работает и в одиночной игре, где пакеты не перехватываются. */
    @Inject(method = "onEntityStatus", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/NetworkThreadUtils;forceMainThread(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/listener/PacketListener;Lnet/minecraft/util/thread/ThreadExecutor;)V", shift = At.Shift.AFTER), require = 0)
    private void onEntityStatusHook(net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket packet, CallbackInfo ci) {
        try {
            var mc = net.minecraft.client.MinecraftClient.getInstance();
            if (mc.world == null) return;
            ctr.Shaytan.modules.misc.ClientSounds.onEntityStatus(packet.getEntity(mc.world), packet.getStatus());
        } catch (Throwable ignored) {
        }
    }
}
