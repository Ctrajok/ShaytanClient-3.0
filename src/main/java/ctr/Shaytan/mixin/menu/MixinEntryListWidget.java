package ctr.Shaytan.mixin.menu;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.EntryListWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.screens.mainmenu.MenuStyle;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

/** Списки (серверы, миры, настройки): свой фон, разделители и выделение выбранной строки. */
@Mixin(EntryListWidget.class)
public abstract class MixinEntryListWidget extends ClickableWidget {
    protected MixinEntryListWidget(int x, int y, int width, int height, Text message) {
        super(x, y, width, height, message);
    }

    @Inject(method = "drawMenuListBackground", at = @At("HEAD"), cancellable = true)
    private void shaytanListBackground(DrawContext context, CallbackInfo ci) {
        if (!MenuStyle.ready()) return;
        context.draw();
        RenderUtil.drawRoundedRect(context.getMatrices(), getX(), getY(), getWidth(), getHeight(), 0f, ColorUtil.applyAlpha(0xFF07080C, 0.38f));
        ci.cancel();
    }

    @Inject(method = "drawHeaderAndFooterSeparators", at = @At("HEAD"), cancellable = true)
    private void shaytanSeparators(DrawContext context, CallbackInfo ci) {
        if (!MenuStyle.ready()) return;
        context.draw();
        MatrixStack m = context.getMatrices();
        int c1 = ColorUtil.applyAlpha(MenuStyle.accent1(), 0.55f);
        int c2 = ColorUtil.applyAlpha(MenuStyle.accent2(), 0.55f);
        RenderUtil.rectRGB(m, getX(), getY() - 1f, getWidth(), 1f, 0f, c1, c1, c2, c2);
        RenderUtil.rectRGB(m, getX(), getY() + getHeight(), getWidth(), 1f, 0f, c2, c2, c1, c1);
        ci.cancel();
    }

    @Inject(method = "drawSelectionHighlight", at = @At("HEAD"), cancellable = true)
    private void shaytanSelection(DrawContext context, int y, int entryWidth, int entryHeight, int borderColor, int fillColor, CallbackInfo ci) {
        if (!MenuStyle.ready()) return;
        context.draw();
        MatrixStack m = context.getMatrices();
        float x = getX() + (getWidth() - entryWidth) / 2f;
        float top = y - 2f;
        float h = entryHeight + 4f;
        int c1 = MenuStyle.accent1();
        int c2 = MenuStyle.accent2();
        RenderUtil.rectRGB(m, x, top, entryWidth, h, 6f,
                ColorUtil.applyAlpha(c1, 0.22f), ColorUtil.applyAlpha(c1, 0.14f),
                ColorUtil.applyAlpha(c2, 0.14f), ColorUtil.applyAlpha(c2, 0.22f));
        RenderUtil.drawRoundedBorder(m, x, top, entryWidth, h, 6f, 0.4f, ColorUtil.applyAlpha(ColorUtil.blendColorsInt(c1, c2, 0.5f), 0.9f));
        ci.cancel();
    }
}
