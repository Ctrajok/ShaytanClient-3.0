package ctr.Shaytan.manager.notificationManager;

import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.Direction;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.util.animations.Animation;
import ctr.Shaytan.util.animations.impl.DecelerateAnimation;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.render.RenderUtil;

import java.awt.*;

public class Notification implements IMinecraft {
    @Getter
    @Setter
    private float x, y;

    @Getter
    private String name;

    @Getter
    private String desc;

    @Getter
    private NotificationType type;

    @Getter
    private long time = System.currentTimeMillis();

    public Animation animation = new DecelerateAnimation(500, 1, Direction.AxisDirection.POSITIVE);
    public Animation animationy = new DecelerateAnimation(500, 1, Direction.AxisDirection.POSITIVE);

    float alpha;
    int times;

    private float width;

    public Notification(NotificationType type, String name, String desc, int time) {
        this.type = type;
        this.name = name;
        this.desc = desc;
        this.times = time;
    }

    public float draw(DrawContext context) {
        float widthName = FontUtils.durman[13].getWidth(name);
        float widthDesc = FontUtils.durman[12].getWidth(desc);
        width = Math.max(widthName, widthDesc) + 40;

        float a = Math.max(0f, Math.min(1f, alpha));
        RenderUtil.drawShadow(context.getMatrices(), x, y + 2, width, 24, 9, 7, ColorUtil.rgba(0, 0, 0, (int) (90 * a)));
        RenderUtil.drawRoundedRect(context.getMatrices(), x, y, width, 24, 9, ColorUtil.rgba(17, 15, 28, (int) (205 * a)));
        RenderUtil.drawRoundedBorder(context.getMatrices(), x, y, width, 24, 9, 0.25f, ColorUtil.rgba(255, 255, 255, (int) (46 * a)));

        // Акцентная «пилюля»-разделитель и полоска оставшегося времени
        int accTop = ColorUtil.reAlphaInt(ColorUtil.getColorStyle(30), (int) (235 * a));
        int accBottom = ColorUtil.reAlphaInt(ColorUtil.getColorStyle(120), (int) (235 * a));
        RenderUtil.rectRGB(context.getMatrices(), x + 22, y + 5, 2, 14, 1, accTop, accBottom, accBottom, accTop);

        float life = times <= 0 ? 0f : 1f - Math.max(0f, Math.min(1f, (System.currentTimeMillis() - time) / (times * 1000f)));
        if (life > 0.01f) {
            RenderUtil.rectRGB(context.getMatrices(), x + 9, y + 21.5f, (width - 18) * life, 1.2f, 0.6f,
                    ColorUtil.reAlphaInt(ColorUtil.getColorStyle(30), (int) (150 * a)), ColorUtil.reAlphaInt(ColorUtil.getColorStyle(30), (int) (150 * a)),
                    ColorUtil.reAlphaInt(ColorUtil.getColorStyle(120), (int) (150 * a)), ColorUtil.reAlphaInt(ColorUtil.getColorStyle(120), (int) (150 * a)));
        }

        type.renderIcon(context.getMatrices(), x + 3.5f, y + 4, ColorUtil.rgba(255, 255, 255, (int) (240 * alpha)));

        FontUtils.durman[13].drawLeftAligned(context.getMatrices(), name, x + 28, y + 3, ColorUtil.rgba(255, 255, 255, (int) (240 * alpha)));
        FontUtils.durman[12].drawLeftAligned(context.getMatrices(), desc, x + 28, y + 13, ColorUtil.rgba(210, 210, 210, (int) (240 * alpha)));

        return 24;
    }


    public float getWidth() {
        return width;
    }
}
