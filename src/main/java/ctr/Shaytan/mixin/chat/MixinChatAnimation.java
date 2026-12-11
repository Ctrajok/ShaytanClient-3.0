package ctr.Shaytan.mixin.chat;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.render.Animations;
import ctr.Shaytan.mixin.iface.TextFieldWidgetAccessor;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * Анимации чата:
 * - открытие: строка ввода и история выезжают снизу с проявлением;
 * - печать: новая буква "выпрыгивает" (вспышка цвета темы + искры), удалённая — падает и тает;
 * - курсор: плавно скользит к позиции, светится цветом темы.
 */
@Mixin(ChatScreen.class)
public abstract class MixinChatAnimation {
    @Shadow
    protected TextFieldWidget chatField;

    @Unique
    private long shaytan$openedAt = 0L;
    @Unique
    private String shaytan$lastText = "";
    @Unique
    private float shaytan$caretX = -1f;
    @Unique
    private long shaytan$lastFrame = 0L;
    @Unique
    private boolean shaytan$pushed = false;
    /** Летящие буквы: {x, y, время, тип (1 — набрана, -1 — удалена)} + сам символ. */
    @Unique
    private final List<Object[]> shaytan$fx = new ArrayList<>();

    @Inject(method = "init", at = @At("TAIL"))
    private void shaytan$onInit(CallbackInfo ci) {
        shaytan$openedAt = System.currentTimeMillis();
        shaytan$lastText = chatField != null ? chatField.getText() : "";
        shaytan$caretX = -1f;
        shaytan$fx.clear();
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void shaytan$animHead(DrawContext ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        shaytan$pushed = false;
        String mode = Animations.mode(Animations.INSTANCE == null ? null : Animations.INSTANCE.chatOpen);
        if ("Нет".equals(mode)) return;
        float e = shaytan$open();
        if (e >= 0.999f) return;
        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        m.push();
        int h = MinecraftClient.getInstance().getWindow().getScaledHeight();
        switch (mode) {
            case "Масштаб" -> {
                float sc = 0.85f + 0.15f * Animations.easeOutBack(Math.min(1f, (System.currentTimeMillis() - shaytan$openedAt) / Animations.dur(260f)));
                m.translate(2, h, 0);
                m.scale(sc, sc, 1f);
                m.translate(-2, -h, 0);
            }
            case "Проявление" -> {
            }
            default -> m.translate(0, (1f - e) * 16f, 0);
        }
        RenderSystem.setShaderColor(1f, 1f, 1f, Math.max(0.05f, e));
        shaytan$pushed = true;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void shaytan$animTail(DrawContext ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!ClientManager.legitMode && chatField != null) shaytan$typing(ctx);
        if (shaytan$pushed) {
            ctx.draw();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            ctx.getMatrices().pop();
            shaytan$pushed = false;
        }
    }

    @Unique
    private float shaytan$open() {
        float t = MathHelper.clamp((System.currentTimeMillis() - shaytan$openedAt) / Animations.dur(230f), 0f, 1f);
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    @Unique
    private void shaytan$typing(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        var tr = mc.textRenderer;
        String text = chatField.getText();
        int first = ((TextFieldWidgetAccessor) chatField).shaytan$getFirstCharacterIndex();
        first = MathHelper.clamp(first, 0, text.length());
        int cursor = MathHelper.clamp(chatField.getCursor(), first, text.length());
        float baseX = chatField.getX(), baseY = chatField.getY();
        float targetX = baseX + tr.getWidth(text.substring(first, cursor));
        long now = System.currentTimeMillis();

        // что изменилось с прошлого кадра: добавили букву в конец/середину или удалили
        String last = shaytan$lastText;
        if (!text.equals(last)) {
            if (text.length() == last.length() + 1 && cursor > 0 && cursor - 1 >= first) {
                String ch = text.substring(cursor - 1, cursor);
                float x = baseX + tr.getWidth(text.substring(first, cursor - 1));
                shaytan$fx.add(new Object[]{x, baseY, now, 1, ch});
            } else if (text.length() + 1 == last.length()) {
                int at = Math.min(cursor, last.length() - 1);
                if (at >= first && at < last.length()) {
                    String ch = last.substring(at, at + 1);
                    float x = baseX + tr.getWidth(last.substring(first, Math.min(at, last.length())));
                    shaytan$fx.add(new Object[]{x, baseY, now, -1, ch});
                }
            }
            if (shaytan$fx.size() > 40) shaytan$fx.remove(0);
            shaytan$lastText = text;
        }

        // плавный курсор
        float dt = shaytan$lastFrame == 0L ? 0.016f : Math.min(0.1f, (now - shaytan$lastFrame) / 1000f);
        shaytan$lastFrame = now;
        if (shaytan$caretX < 0) shaytan$caretX = targetX;
        shaytan$caretX += (targetX - shaytan$caretX) * (1f - (float) Math.exp(-dt * 22f));

        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        int c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
        Animations an = Animations.INSTANCE;
        boolean animsOn = an != null && an.state && !ClientManager.legitMode;
        if (animsOn && an.caret.get()) {
            float blink = 0.55f + 0.45f * (float) Math.abs(Math.sin(now / 260.0));
            RenderUtil.drawShadow(m, shaytan$caretX, baseY - 1, 1.2f, 10, 0.6f, 4f, ColorUtil.applyAlpha(c1, 0.5f * blink));
            RenderUtil.rectRGB(m, shaytan$caretX, baseY - 1, 1.2f, 10, 0.6f,
                    ColorUtil.applyAlpha(c1, blink), ColorUtil.applyAlpha(c1, blink), ColorUtil.applyAlpha(c2, blink), ColorUtil.applyAlpha(c2, blink));
        }
        String typeMode = Animations.mode(an == null ? null : an.typing);
        String delMode = Animations.mode(an == null ? null : an.deleting);
        float life = Animations.dur(420f);

        // буквы: варианты печати (Прыжок/Волна/Неон) и удаления (Падение/Растворение/Взрыв)
        shaytan$fx.removeIf(f -> now - (long) f[2] > (long) life);
        for (Object[] f : shaytan$fx) {
            float x = (float) f[0], y = (float) f[1];
            float p = Math.min(1f, (now - (long) f[2]) / life);
            int type = (int) f[3];
            String ch = (String) f[4];
            float w = tr.getWidth(ch);
            if (type > 0) {
                switch (typeMode) {
                    case "Волна" -> {
                        // буква всплывает снизу с пружинкой, цвет темы гаснет в белый
                        float up = (1f - Animations.easeOutBack(p)) * 7f;
                        m.push();
                        m.translate(x, y + up, 300);
                        ctx.drawText(tr, ch, 0, 0, ColorUtil.applyAlpha(ColorUtil.interpolateColor(c2, 0xFFFFFFFF, p) | 0xFF000000, (1f - p) * 0.9f), false);
                        ctx.draw();
                        m.pop();
                    }
                    case "Неон" -> {
                        // неоновое свечение за буквой, пульсирует и гаснет
                        float g = (1f - p);
                        RenderUtil.drawShadow(m, x, y, w, 8, 2f, 6f * g + 1f, ColorUtil.applyAlpha(c1, 0.75f * g));
                        m.push();
                        m.translate(0, 0, 300);
                        ctx.drawText(tr, ch, (int) x, (int) y, ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.4f) | 0xFF000000, g), false);
                        ctx.draw();
                        m.pop();
                    }
                    case "Нет" -> {
                    }
                    default -> {
                        float pop = 1f + 0.9f * (1f - p) * (1f - p);
                        m.push();
                        m.translate(x + w / 2f, y + 4, 300);
                        m.scale(pop, pop, 1f);
                        m.translate(-w / 2f, -4 - (1f - p) * 2f, 0);
                        ctx.drawText(tr, ch, 0, 0, ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, 0xFFFFFFFF, p) | 0xFF000000, (1f - p) * 0.9f), false);
                        ctx.draw();
                        m.pop();
                        for (int k = 0; k < 3; k++) {
                            double ang = -Math.PI / 2 + (k - 1) * 0.7;
                            float sx = x + w / 2f + (float) Math.cos(ang) * p * 9f, sy = y + 3 + (float) Math.sin(ang) * p * 9f;
                            RenderUtil.drawCircle(m, sx, sy, 1.6f * (1f - p), ColorUtil.applyAlpha(k == 1 ? c1 : c2, 1f - p));
                        }
                    }
                }
            } else {
                switch (delMode) {
                    case "Растворение" -> {
                        float sc = 1f - 0.5f * p;
                        m.push();
                        m.translate(x + w / 2f, y + 4, 300);
                        m.scale(sc, sc, 1f);
                        m.translate(-w / 2f, -4, 0);
                        ctx.drawText(tr, ch, 0, 0, ColorUtil.applyAlpha(0xFFB9BEC9, (1f - p) * 0.8f), false);
                        ctx.draw();
                        m.pop();
                    }
                    case "Взрыв" -> {
                        // буква разлетается на осколки
                        for (int k = 0; k < 6; k++) {
                            double ang = Math.PI * 2 * k / 6 + k * 0.4;
                            float d = p * 12f;
                            RenderUtil.drawCircle(m, x + w / 2f + (float) Math.cos(ang) * d, y + 4 + (float) Math.sin(ang) * d + p * p * 6f,
                                    1.8f * (1f - p), ColorUtil.applyAlpha(k % 2 == 0 ? 0xFFFF7A7A : c1, 1f - p));
                        }
                    }
                    case "Нет" -> {
                    }
                    default -> {
                        m.push();
                        m.translate(x + w / 2f, y + 4 + p * p * 14f, 300);
                        m.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Z.rotationDegrees(p * 40f));
                        m.translate(-w / 2f, -4, 0);
                        ctx.drawText(tr, ch, 0, 0, ColorUtil.applyAlpha(0xFFFF7A7A, (1f - p) * 0.85f), false);
                        ctx.draw();
                        m.pop();
                    }
                }
            }
        }
    }
}
