package ctr.Shaytan.mixin.chat;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.OrderedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ctr.Shaytan.modules.render.Animations;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Появление новых сообщений в чате. Каждая строка чата — свой объект OrderedText; момент, когда
 * строка рисуется впервые, и есть её появление. От него считаем анимацию:
 * Слева — выезжает слева, Снизу — поднимается, Печать — проявляется по буквам, Проявление — только прозрачность.
 */
@Mixin(ChatHud.class)
public class MixinChatHudAnimation {
    @Unique
    private static final Map<OrderedText, Long> shaytan$firstSeen = new WeakHashMap<>();
    @Unique
    private static final Map<OrderedText, Integer> shaytan$length = new WeakHashMap<>();

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/OrderedText;III)I",
            ordinal = 0))
    private int shaytan$animateLine(DrawContext ctx, TextRenderer tr, OrderedText text, int x, int y, int color) {
        String mode = Animations.mode(Animations.INSTANCE == null ? null : Animations.INSTANCE.messages);
        long now = System.currentTimeMillis();
        Long seen = shaytan$firstSeen.get(text);
        if (seen == null) {
            seen = now;
            shaytan$firstSeen.put(text, now);
        }
        if ("Нет".equals(mode)) return ctx.drawTextWithShadow(tr, text, x, y, color);
        float dur = Animations.dur("Печать".equals(mode) ? 650f : 320f);
        float p = Math.min(1f, (now - seen) / dur);
        if (p >= 1f) return ctx.drawTextWithShadow(tr, text, x, y, color);
        float e = Animations.easeOutCubic(p);

        // прозрачность: в цвете уже есть альфа затухания чата — умножаем её
        int a = (color >>> 24) & 0xFF;
        int na = Math.max(5, (int) (a * ("Печать".equals(mode) ? 1f : e)));
        int col = (na << 24) | (color & 0xFFFFFF);

        MatrixStack m = ctx.getMatrices();
        m.push();
        int r;
        switch (mode) {
            case "Снизу" -> {
                m.translate(0, (1f - e) * 9f, 0);
                r = ctx.drawTextWithShadow(tr, text, x, y, col);
            }
            case "Печать" -> {
                Integer total = shaytan$length.get(text);
                if (total == null) {
                    int[] c = {0};
                    text.accept((idx, style, cp) -> {
                        c[0]++;
                        return true;
                    });
                    total = c[0];
                    shaytan$length.put(text, total);
                }
                int shown = Math.max(1, (int) Math.ceil(total * p));
                OrderedText cut = visitor -> {
                    int[] n = {0};
                    return text.accept((idx, style, cp) -> n[0]++ < shown && visitor.accept(idx, style, cp));
                };
                r = ctx.drawTextWithShadow(tr, cut, x, y, col);
            }
            case "Проявление" -> r = ctx.drawTextWithShadow(tr, text, x, y, col);
            default -> {
                m.translate(-(1f - e) * 28f, 0, 0);
                r = ctx.drawTextWithShadow(tr, text, x, y, col);
            }
        }
        m.pop();
        return r;
    }
}
