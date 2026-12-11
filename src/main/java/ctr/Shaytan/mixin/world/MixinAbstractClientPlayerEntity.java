package ctr.Shaytan.mixin.world;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.util.SkinTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.util.render.providers.ResourceProvider;

@Mixin(AbstractClientPlayerEntity.class)
public class MixinAbstractClientPlayerEntity implements IMinecraft {
    private String cachedPlayerName;

    @Inject(method = "getSkinTextures", at = @At("RETURN"), cancellable = true)
    private void injectGetSkinTextures(CallbackInfoReturnable<SkinTextures> cir) {
        if (ClientManager.legitMode) {
            return;
        }
        if (Manager.FUNCTION_MANAGER == null || Manager.FUNCTION_MANAGER.hud == null) {
            return;
        }
        // Модуль Cape управляет тем, кому выдаётся клиентский плащ
        ctr.Shaytan.modules.render.Cape capeModule = Manager.FUNCTION_MANAGER.getFunctions().stream()
                .filter(f -> f instanceof ctr.Shaytan.modules.render.Cape)
                .map(f -> (ctr.Shaytan.modules.render.Cape) f)
                .findFirst()
                .orElse(null);

        if (capeModule == null || !capeModule.state) {
            return;
        }

        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) (Object) this;
        String playerName = player.getName().getString();
        if (cachedPlayerName == null && mc.player != null) {
            cachedPlayerName = mc.player.getName().getString();
        }

        boolean isSelf = cachedPlayerName != null && playerName.equalsIgnoreCase(cachedPlayerName);
        boolean isFriend = Manager.FRIEND_MANAGER.isFriend(playerName);

        boolean apply;
        switch (capeModule.mode.get()) {
            case "Только я" -> apply = isSelf;
            case "Только друзья" -> apply = isFriend;
            case "Я+друзья" -> apply = isSelf || isFriend;
            default -> apply = false;
        }

        if (!apply) {
            return;
        }

        SkinTextures original = cir.getReturnValue();
        SkinTextures newTextures = new SkinTextures(original.texture(),
                original.textureUrl(),
                ResourceProvider.CUSTOM_CAPE,
                ResourceProvider.CUSTOM_ELYTRA,
                original.model(),
                original.secure()
        );
        cir.setReturnValue(newTextures);
    }
}