package ctr.Shaytan.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.manager.*;

@Environment(EnvType.CLIENT)
@Mixin(MinecraftClient.class)
public abstract class MixinMinecraftClient implements IMinecraft {
    @Inject(method = "isMultiplayerEnabled", at = @At("HEAD"), cancellable = true)
    private void isMultiplayerEnabled(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(true);
    }

    @Inject(method = "getWindowTitle", at = @At("HEAD"), cancellable = true)
    private void getWindowTitle(CallbackInfoReturnable<String> cir) {
        if (!ClientManager.legitMode) {
            cir.setReturnValue("ShaytanClient 3.0 Fabric | " + Manager.USER_PROFILE.getName());
        }
    }
    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void shaytan$freecamNoAttack(CallbackInfoReturnable<Boolean> cir) {
        if (Manager.FUNCTION_MANAGER != null && Manager.FUNCTION_MANAGER.freecam != null && Manager.FUNCTION_MANAGER.freecam.shouldBlockActions()) {
            cir.setReturnValue(false);
        }
    }

    /** Топор выделения схем (только у нас): ЛКМ — точка 1. Атака на сервер не уходит. */
    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void shaytan$wandAttack(CallbackInfoReturnable<Boolean> cir) {
        try {
            if (ctr.Shaytan.modules.player.schematica.SelectionWand.onAttack()) cir.setReturnValue(false);
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    /** С топором выделения зажатая ЛКМ не начинает ломать блок. */
    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void shaytan$wandNoBreak(boolean breaking, CallbackInfo ci) {
        if (ctr.Shaytan.modules.player.schematica.SelectionWand.holding()) ci.cancel();
    }

    /** AutoSchematica, режим "ПКМ": ПКМ по проекции ставит нужный блок с правильным поворотом. */
    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void shaytan$schematicaUse(CallbackInfo ci) {
        try {
            // топор выделения: ПКМ — точка 2, на сервер ничего не уходит
            if (ctr.Shaytan.modules.player.schematica.SelectionWand.onUse()) {
                ci.cancel();
                return;
            }
            if (ctr.Shaytan.manager.Manager.FUNCTION_MANAGER != null && ctr.Shaytan.manager.Manager.FUNCTION_MANAGER.autoSchematica != null
                    && ctr.Shaytan.manager.Manager.FUNCTION_MANAGER.autoSchematica.onUseKey()) {
                ci.cancel();
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void shaytan$freecamNoUse(CallbackInfo ci) {
        if (Manager.FUNCTION_MANAGER != null && Manager.FUNCTION_MANAGER.freecam != null && Manager.FUNCTION_MANAGER.freecam.shouldBlockActions()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void shaytan$freecamNoBreak(boolean breaking, CallbackInfo ci) {
        if (breaking && Manager.FUNCTION_MANAGER != null && Manager.FUNCTION_MANAGER.freecam != null && Manager.FUNCTION_MANAGER.freecam.shouldBlockActions()) {
            ci.cancel();
        }
    }

    /** KeepFocus: потерю фокуса окна игнорируем — меню паузы не откроется, игра работает свёрнутой. */
    @ModifyVariable(method = "onWindowFocusChanged", at = @At("HEAD"), argsOnly = true)
    private boolean shaytan$keepFocus(boolean focused) {
        if (!focused && ctr.Shaytan.modules.misc.KeepFocus.active()) return true;
        return focused;
    }

    /** Только для проверок в dev: -Dshaytan.autoquit=N — закрыть клиент через N секунд после запуска (меню или мир). */
    @org.spongepowered.asm.mixin.Unique
    private static long shaytan$quitAt = -1L;

    @Inject(method = "tick", at = @At("HEAD"))
    private void shaytan$devAutoQuit(CallbackInfo ci) {
        net.minecraft.client.MinecraftClient self = (net.minecraft.client.MinecraftClient) (Object) this;
        ctr.Shaytan.util.debug.DevBoatTest.tick(self);
        ctr.Shaytan.util.debug.DevVisualTest.tick(self);
        ctr.Shaytan.util.debug.DevPerfTest.tick(self);
        ctr.Shaytan.util.debug.DevUiTest.tick(self);
        String q = System.getProperty("shaytan.autoquit");
        if (q == null) return;
        if (shaytan$quitAt < 0) {
            try {
                shaytan$quitAt = System.currentTimeMillis() + Long.parseLong(q.trim()) * 1000L;
            } catch (NumberFormatException e) {
                shaytan$quitAt = Long.MAX_VALUE;
            }
        } else if (System.currentTimeMillis() >= shaytan$quitAt) {
            shaytan$quitAt = Long.MAX_VALUE;
            System.out.println("[Shaytan] dev autoquit: закрываю клиент");
            self.scheduleStop();
        }
    }

    @Inject(at = @At("HEAD"), method = "stop")
    private void stop(CallbackInfo ci) {
        ShaytanClient.getInstance().shutDown();
    }
    @Inject(method = "<init>", at = @At("TAIL"))
    private void init(CallbackInfo callbackInfo) {
        ShaytanClient.getInstance().init();
    }

    /** ESP "Свечение": ванильный контур для подсвечиваемых игроков. */
    @Inject(method = "hasOutline", at = @At("HEAD"), cancellable = true)
    private void shaytan$espOutline(net.minecraft.entity.Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (ctr.Shaytan.modules.render.ESP.glowColor(entity) != -1) cir.setReturnValue(true);
    }
}
