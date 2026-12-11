package ctr.Shaytan.mixin.menu;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.client.gui.widget.TextIconButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.screens.mainmenu.MenuStyle;

/** Все обычные кнопки игры рисуются в стиле клиента. */
@Mixin(PressableWidget.class)
public abstract class MixinPressableWidget extends ClickableWidget {
    protected MixinPressableWidget(int x, int y, int width, int height, Text message) {
        super(x, y, width, height, message);
    }

    @Shadow
    public abstract void drawMessage(DrawContext context, TextRenderer textRenderer, int color);

    @Unique
    private float shaytanHover = 0f;
    @Unique
    private long shaytanLastFrame = 0L;
    @Unique
    private float shaytanPress = 0f;

    @Inject(method = "renderWidget", at = @At("HEAD"), cancellable = true)
    private void shaytanRender(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!MenuStyle.ready()) return;

        long now = System.nanoTime();
        float dt = shaytanLastFrame == 0L ? 0.016f : Math.min(0.1f, (now - shaytanLastFrame) / 1_000_000_000f);
        shaytanLastFrame = now;
        float target = this.active && (this.isHovered() || this.isFocused()) ? 1f : 0f;
        shaytanHover += (target - shaytanHover) * (1f - (float) Math.exp(-11f * dt));
        shaytanHover = MathHelper.clamp(shaytanHover, 0f, 1f);
        float pressTarget = this.active && this.isHovered() && MenuStyle.mouseDown() ? 1f : 0f;
        shaytanPress += (pressTarget - shaytanPress) * (1f - (float) Math.exp(-(pressTarget > shaytanPress ? 30f : 12f) * dt));

        MenuStyle.drawButton(context, getX(), getY(), getWidth(), getHeight(), shaytanHover, shaytanPress, this.active, this.isFocused(), this.alpha);
        float hs = shaytanHover * shaytanHover * (3f - 2f * shaytanHover);
        float textShift = -hs * 1.0f + shaytanPress * 0.6f;
        context.getMatrices().push();
        context.getMatrices().translate(0f, textShift, 0f);

        // Кнопки с иконкой сами знают, где рисовать подпись — им оставляем ванильный текст
        boolean custom = !(((Object) this) instanceof TextIconButtonWidget);
        if (!custom || !MenuStyle.drawButtonText(context, getMessage(), getX(), getY(), getWidth(), getHeight(), this.active, this.alpha)) {
            int color = this.active ? 0xFFFFFF : 0xA0A0A0;
            this.drawMessage(context, MinecraftClient.getInstance().textRenderer, color | MathHelper.ceil(this.alpha * 255.0F) << 24);
        }
        context.getMatrices().pop();
        ci.cancel();
    }
}
