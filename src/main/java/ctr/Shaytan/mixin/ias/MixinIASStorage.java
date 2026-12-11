package ctr.Shaytan.mixin.ias;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.ClientManager;
import ru.vidtu.ias.account.Account;
import ru.vidtu.ias.config.IASStorage;

import java.nio.file.Path;

/**
 * Следит за тем, когда текущий ник больше не присутствует
 * в списке аккаунтов IAS (аккаунт был удалён), и возвращает
 * оригинальную сессию лаунчера.
 */
@Mixin(value = IASStorage.class, remap = false)
public abstract class MixinIASStorage {

    @Inject(method = "save", at = @At("TAIL"))
    private static void shaytanclient$restoreOriginalOnMissingCurrent(Path path, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.getSession() == null) {
            return;
        }

        String currentName = client.getSession().getUsername();
        boolean exists = false;
        for (Account account : IASStorage.ACCOUNTS) {
            if (account != null && currentName.equalsIgnoreCase(account.name())) {
                exists = true;
                break;
            }
        }

        if (!exists) {
            ClientManager.restoreOriginalSession();
        }
    }
}
