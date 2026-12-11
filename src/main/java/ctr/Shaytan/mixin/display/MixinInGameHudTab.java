package ctr.Shaytan.mixin.display;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.modules.render.Animations;
import ctr.Shaytan.util.render.TabAnimState;

/**
 * Уход таба: ваниль перестаёт рисовать список, как только Tab отпущен. Мы продолжаем
 * рисовать его, пока анимация ухода не доиграет (прогресс в MixinPlayerListAnimation).
 */
@Mixin(InGameHud.class)
public class MixinInGameHudTab {
    @Shadow
    @Final
    private PlayerListHud playerListHud;
    @Shadow
    @Final
    private MinecraftClient client;

    @Inject(method = "renderPlayerList", at = @At("HEAD"))
    private void shaytan$tabFrameStart(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        TabAnimState.renderedThisFrame = false;
    }

    @Inject(method = "renderPlayerList", at = @At("TAIL"))
    private void shaytan$tabClosing(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (TabAnimState.renderedThisFrame) return;
        if (!Animations.on(Animations.INSTANCE == null ? null : Animations.INSTANCE.tab) || client.world == null) {
            TabAnimState.idle();
            return;
        }
        if (TabAnimState.progress <= 0.001f) {
            TabAnimState.idle();
            return;
        }
        Scoreboard sb = client.world.getScoreboard();
        TabAnimState.closingCall = true;
        try {
            playerListHud.render(context, context.getScaledWindowWidth(), sb, sb.getObjectiveForSlot(ScoreboardDisplaySlot.LIST));
        } finally {
            TabAnimState.closingCall = false;
        }
    }
}
