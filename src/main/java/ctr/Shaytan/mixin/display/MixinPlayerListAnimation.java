package ctr.Shaytan.mixin.display;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.modules.render.Animations;
import ctr.Shaytan.util.render.TabAnimState;

/**
 * Анимация таба: появление при нажатии Tab и уход при отпускании (уход дорисовывает
 * MixinInGameHudTab, вызывая render ещё несколько кадров после отпускания клавиши).
 * Варианты — в модуле Animations: Выезд, Масштаб, Шторка, Проявление.
 */
@Mixin(PlayerListHud.class)
public class MixinPlayerListAnimation {
    @Unique
    private boolean shaytan$pushed = false;

    @Inject(method = "render", at = @At("HEAD"))
    private void shaytan$tabHead(DrawContext ctx, int scaledWindowWidth, Scoreboard scoreboard, ScoreboardObjective objective, CallbackInfo ci) {
        shaytan$pushed = false;
        boolean opening = !TabAnimState.closingCall;
        if (opening) TabAnimState.renderedThisFrame = true;
        String mode = Animations.mode(Animations.INSTANCE == null ? null : Animations.INSTANCE.tab);
        if ("Нет".equals(mode)) {
            TabAnimState.progress = 1f;
            return;
        }
        TabAnimState.advance(opening);
        float p = TabAnimState.progress;
        if (p >= 0.999f && opening) return;
        // появление — с "пружинкой", уход — плавно
        float e = opening ? Animations.easeOutBack(p) : Animations.easeOutCubic(p);
        float fade = Animations.easeOutCubic(p);

        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        m.push();
        float cx = scaledWindowWidth / 2f;
        switch (mode) {
            case "Масштаб" -> {
                float s = 0.6f + 0.4f * e;
                m.translate(cx, 40, 0);
                m.scale(s, s, 1f);
                m.translate(-cx, -40, 0);
            }
            case "Шторка" -> {
                // раскрывается сверху вниз, как штора
                float s = Math.max(0.02f, e);
                m.translate(0, 10, 0);
                m.scale(1f, s, 1f);
                m.translate(0, -10, 0);
            }
            case "Проявление" -> {
            }
            default -> {
                float s = 0.86f + 0.14f * e;
                m.translate(cx, 10, 0);
                m.scale(s, s, 1f);
                m.translate(-cx, -10 - (1f - e) * 22f, 0);
            }
        }
        RenderSystem.setShaderColor(1f, 1f, 1f, Math.max(0.03f, fade));
        shaytan$pushed = true;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void shaytan$tabTail(DrawContext ctx, int scaledWindowWidth, Scoreboard scoreboard, ScoreboardObjective objective, CallbackInfo ci) {
        if (!shaytan$pushed) return;
        ctx.draw();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        ctx.getMatrices().pop();
        shaytan$pushed = false;
    }
}
