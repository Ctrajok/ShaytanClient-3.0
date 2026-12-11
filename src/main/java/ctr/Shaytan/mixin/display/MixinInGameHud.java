package ctr.Shaytan.mixin.display;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.commandManager.impl.GpsCommand;
import ctr.Shaytan.manager.commandManager.impl.WayPointCommand;
import ctr.Shaytan.modules.render.CrossHair;
import ctr.Shaytan.util.render.RenderUtil;

@Mixin(InGameHud.class)
public class MixinInGameHud {
    @Inject(at = @At(value = "HEAD"), method = "render")
    public void renderHook(DrawContext drawContext, RenderTickCounter tickCounter, CallbackInfo ci) {
        RenderSystem.enableDepthTest();
        MatrixStack matrices = drawContext.getMatrices();

        if (!ClientManager.legitMode) {
            GpsCommand.render(matrices);
            WayPointCommand.render(matrices);
        }

        Event.call(new EventRender2D(drawContext,matrices,tickCounter));
        if (Manager.FUNCTION_MANAGER.hud.state && Manager.FUNCTION_MANAGER.hud.setting.get("Notifications")) {
            Manager.NOTIFICATION_MANAGER.draw(drawContext);
        }
        RenderSystem.disableDepthTest();
    }


    // ---- свой хотбар выше ванильного: сердца, опыт и подпись предмета поднимаем, чтобы не перекрывались
    @org.spongepowered.asm.mixin.Unique
    private static boolean shaytan$liftActive() {
        if (ClientManager.legitMode || Manager.FUNCTION_MANAGER == null) return false;
        ctr.Shaytan.modules.render.Hotbar h = Manager.FUNCTION_MANAGER.hotbar;
        return h != null && h.state;
    }

    @org.spongepowered.asm.mixin.Unique
    private boolean shaytan$lifted = false;

    @org.spongepowered.asm.mixin.Unique
    private void shaytan$push(DrawContext ctx) {
        shaytan$lifted = shaytan$liftActive();
        if (shaytan$lifted) {
            ctx.getMatrices().push();
            ctx.getMatrices().translate(0, -ctr.Shaytan.modules.render.Hotbar.LIFT, 0);
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private void shaytan$pop(DrawContext ctx) {
        if (shaytan$lifted) ctx.getMatrices().pop();
        shaytan$lifted = false;
    }

    @Inject(method = "renderStatusBars", at = @At("HEAD"))
    private void shaytan$liftStatus(DrawContext ctx, CallbackInfo ci) { shaytan$push(ctx); }

    @Inject(method = "renderStatusBars", at = @At("RETURN"))
    private void shaytan$unliftStatus(DrawContext ctx, CallbackInfo ci) { shaytan$pop(ctx); }

    @Inject(method = "renderExperienceBar", at = @At("HEAD"))
    private void shaytan$liftXp(DrawContext ctx, int x, CallbackInfo ci) { shaytan$push(ctx); }

    @Inject(method = "renderExperienceBar", at = @At("RETURN"))
    private void shaytan$unliftXp(DrawContext ctx, int x, CallbackInfo ci) { shaytan$pop(ctx); }

    @Inject(method = "renderExperienceLevel", at = @At("HEAD"))
    private void shaytan$liftLevel(DrawContext ctx, RenderTickCounter t, CallbackInfo ci) { shaytan$push(ctx); }

    @Inject(method = "renderExperienceLevel", at = @At("RETURN"))
    private void shaytan$unliftLevel(DrawContext ctx, RenderTickCounter t, CallbackInfo ci) { shaytan$pop(ctx); }

    @Inject(method = "renderMountHealth", at = @At("HEAD"))
    private void shaytan$liftMount(DrawContext ctx, CallbackInfo ci) { shaytan$push(ctx); }

    @Inject(method = "renderMountHealth", at = @At("RETURN"))
    private void shaytan$unliftMount(DrawContext ctx, CallbackInfo ci) { shaytan$pop(ctx); }

    @Inject(method = "renderMountJumpBar", at = @At("HEAD"))
    private void shaytan$liftJump(net.minecraft.entity.JumpingMount mount, DrawContext ctx, int x, CallbackInfo ci) { shaytan$push(ctx); }

    @Inject(method = "renderMountJumpBar", at = @At("RETURN"))
    private void shaytan$unliftJump(net.minecraft.entity.JumpingMount mount, DrawContext ctx, int x, CallbackInfo ci) { shaytan$pop(ctx); }

    @Inject(method = "renderHeldItemTooltip", at = @At("HEAD"))
    private void shaytan$liftTip(DrawContext ctx, CallbackInfo ci) { shaytan$push(ctx); }

    @Inject(method = "renderHeldItemTooltip", at = @At("RETURN"))
    private void shaytan$unliftTip(DrawContext ctx, CallbackInfo ci) { shaytan$pop(ctx); }

    @Inject(method = "renderHotbar", at = @At("HEAD"), cancellable = true)
    private void shaytan$customHotbar(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (ClientManager.legitMode || Manager.FUNCTION_MANAGER == null) return;
        ctr.Shaytan.modules.render.Hotbar hotbar = Manager.FUNCTION_MANAGER.hotbar;
        if (hotbar != null && hotbar.state) {
            hotbar.render(context, tickCounter);
            ci.cancel();
        }
    }

    @Inject(method = "renderVignetteOverlay", at = @At("HEAD"), cancellable = true)
    private void cancelVignette(DrawContext context, Entity entity, CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "renderCrosshair", at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/hud/InGameHud;CROSSHAIR_TEXTURE:Lnet/minecraft/util/Identifier;"), cancellable = true)
    public void renderCrosshairHook(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        CrossHair crossHair = Manager.FUNCTION_MANAGER.crossHair;
        if (crossHair.state) {
            crossHair.render(context);
            ci.cancel();
        }
    }

    @Inject(at = @At("HEAD"), method = "renderStatusEffectOverlay", cancellable = true)
    public void renderStatusEffectOverlay(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
       if (!ClientManager.legitMode) {
           ci.cancel();
       }
    }

    @Inject(method = "renderScoreboardSidebar", at = @At("HEAD"), cancellable = true)
    private void cancelScoreboardSidebar(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (Manager.FUNCTION_MANAGER.noRender.state && Manager.FUNCTION_MANAGER.noRender.mods.get("Скорборд")) {
            ci.cancel();
        }
    }
}