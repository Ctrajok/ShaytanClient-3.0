package ctr.Shaytan.mixin.menu;

import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.screens.mainmenu.MenuStyle;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.ShaytanLogo;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Меню паузы в стиле клиента: поверх размытого мира — тёмная виньетка с отсветом темы,
 * над кнопками — логотип, "S H A Y T A N" и строка "ПАУЗА · сервер". Кнопки рисуются общим стилем клиента.
 */
@Mixin(GameMenuScreen.class)
public abstract class MixinGameMenuScreen extends Screen {
    protected MixinGameMenuScreen(Text title) {
        super(title);
    }

    @Inject(method = "renderBackground", at = @At("TAIL"))
    private void shaytan$pauseBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!MenuStyle.ready()) return;
        int top = this.height;
        for (Element e : this.children()) {
            if (e instanceof TextWidget t) {
                t.visible = false; // заголовок "Меню игры" заменяем своей шапкой
            } else if (e instanceof ClickableWidget w && w.visible) {
                top = Math.min(top, w.getY());
            }
        }
        if (top >= this.height) return; // меню скрыто (F3+Esc)
        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        int c1 = MenuStyle.accent1(), c2 = MenuStyle.accent2();
        // тёмная виньетка и отсвет темы снизу — кнопки и текст читаются на любом мире
        RenderUtil.rectRGB(m, 0, 0, width, height, 0f, ColorUtil.applyAlpha(0xFF06050B, 0.55f), ColorUtil.applyAlpha(0xFF06050B, 0.30f),
                ColorUtil.applyAlpha(0xFF06050B, 0.30f), ColorUtil.applyAlpha(0xFF06050B, 0.55f));
        RenderUtil.rectRGB(m, 0, height * 0.55f, width, height * 0.45f + 2, 0f, ColorUtil.applyAlpha(c1, 0f), ColorUtil.applyAlpha(c1, 0.12f),
                ColorUtil.applyAlpha(c2, 0.12f), ColorUtil.applyAlpha(c2, 0f));

        // шапка: логотип + S H A Y T A N + "ПАУЗА · сервер"
        RenderFonts tf = FontUtils.sf_medium[22], sf = FontUtils.sf_medium[11];
        if (tf == null || sf == null) return;
        String word = "S H A Y T A N";
        var mc = MinecraftClient.getInstance();
        String where = mc.getCurrentServerEntry() != null ? mc.getCurrentServerEntry().address : "одиночная игра";
        String sub = "П А У З А   ·   " + where.toUpperCase(java.util.Locale.ROOT);
        float logo = 30f;
        float textW = Math.max(tf.getWidth(word), sf.getWidth(sub));
        float total = logo + 14f + textW;
        float x = (width - total) / 2f;
        float y = Math.max(8f, top - logo - 22f);
        ShaytanLogo.draw(m, x, y, logo, 1f, 0.7f);
        RenderUtil.drawRoundedRect(m, x + logo + 7f, y + 3f, 0.7f, logo - 6f, 0f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.18f));
        float tx = x + logo + 14f;
        tf.drawLeftAligned(m, word, tx, y + 3f, ColorUtil.applyAlpha(0xFFF6F7F9, 0.95f));
        sf.drawLeftAligned(m, sub, tx + 1f, y + 3f + tf.getHeight() + 4f, ColorUtil.applyAlpha(0xFFA9AEBB, 0.8f));
    }
}
