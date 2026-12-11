package ctr.Shaytan.mixin.menu;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.screens.mainmenu.MenuStyle;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

/** Ползунки настроек в стиле клиента. */
@Mixin(SliderWidget.class)
public abstract class MixinSliderWidget extends ClickableWidget {
    protected MixinSliderWidget(int x, int y, int width, int height, Text message) {
        super(x, y, width, height, message);
    }

    @Shadow
    protected double value;

    @Unique
    private float shaytanHover = 0f;
    @Unique
    private long shaytanLastFrame = 0L;

    @Inject(method = "renderWidget", at = @At("HEAD"), cancellable = true)
    private void shaytanRender(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!MenuStyle.ready()) return;

        long now = System.nanoTime();
        float dt = shaytanLastFrame == 0L ? 0.016f : Math.min(0.1f, (now - shaytanLastFrame) / 1_000_000_000f);
        shaytanLastFrame = now;
        float target = this.active && (this.isHovered() || this.isFocused()) ? 1f : 0f;
        shaytanHover += (target - shaytanHover) * (1f - (float) Math.exp(-11f * dt));
        shaytanHover = MathHelper.clamp(shaytanHover, 0f, 1f);

        float x = getX(), y = getY(), w = getWidth(), h = getHeight();
        MenuStyle.drawButton(context, x, y, w, h, shaytanHover * 0.5f, this.active, this.isFocused(), this.alpha);

        MatrixStack m = context.getMatrices();
        float a = MathHelper.clamp(this.alpha, 0f, 1f) * (this.active ? 1f : 0.55f);
        float r = Math.min(9f, h * 0.45f);
        float v = (float) MathHelper.clamp(this.value, 0.0, 1.0);
        int c1 = MenuStyle.accent1();
        int c2 = MenuStyle.accent2();

        // Заполненная часть
        float fillW = Math.max(r * 2f, 8f + (w - 8f) * v);
        RenderUtil.rectRGB(m, x, y, Math.min(w, fillW), h, r,
                ColorUtil.applyAlpha(c1, 0.42f * a), ColorUtil.applyAlpha(c1, 0.30f * a),
                ColorUtil.applyAlpha(c2, 0.30f * a), ColorUtil.applyAlpha(c2, 0.42f * a));

        // Ручка
        float knobW = 5f + 1.5f * shaytanHover;
        float knobH = h - 6f;
        float kx = x + 4f + (w - 8f - knobW) * v;
        RenderUtil.drawShadow(m, kx, y + 3f, knobW, knobH, knobW / 2f, 3f + 3f * shaytanHover, ColorUtil.applyAlpha(c1, (0.25f + 0.35f * shaytanHover) * a));
        RenderUtil.drawRoundedRect(m, kx, y + 3f, knobW, knobH, knobW / 2f, ColorUtil.applyAlpha(0xFFFFFFFF, (0.85f + 0.15f * shaytanHover) * a));

        if (!MenuStyle.drawButtonText(context, getMessage(), x, y, w, h, this.active, this.alpha)) {
            int color = this.active ? 0xFFFFFF : 0xA0A0A0;
            this.drawScrollableText(context, MinecraftClient.getInstance().textRenderer, 2, color | MathHelper.ceil(this.alpha * 255.0F) << 24);
        }
        ci.cancel();
    }
}
