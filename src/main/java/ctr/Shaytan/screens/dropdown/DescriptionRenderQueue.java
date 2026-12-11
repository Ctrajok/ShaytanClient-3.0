package ctr.Shaytan.screens.dropdown;

import net.minecraft.client.gui.DrawContext;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.render.RenderUtil;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

public class DescriptionRenderQueue {

    private static final List<QueuedDescription> DESCRIPTIONS = new ArrayList<>();

    public static void add(String text, float x, float y) {
        if (text == null || text.isEmpty()) return;
        DESCRIPTIONS.add(new QueuedDescription(text, x, y));
    }

    public static void renderAll(DrawContext context) {
        for (QueuedDescription desc : DESCRIPTIONS) {
            String[] lines = desc.text.split("\\R");
            float maxWidth = 0;
            for (String line : lines) {
                maxWidth = Math.max(maxWidth, FontUtils.durman[14].getWidth(line));
            }

            final float paddingX = 7;
            final float paddingY = 5;
            final float lineHeight = FontUtils.durman[14].getHeight() + 2;

            final float width = maxWidth + paddingX * 2;
            final float height = lines.length * lineHeight + paddingY * 2 - 2;

            // Не даём подсказке вылезти за экран
            float dx = Math.max(4f, Math.min(desc.x, context.getScaledWindowWidth() / ctr.Shaytan.screens.dropdown.ClickGUI.fitScale - width - 4f));
            float dy = Math.max(4f, Math.min(desc.y, context.getScaledWindowHeight() / ctr.Shaytan.screens.dropdown.ClickGUI.fitScale - height - 4f));

            RenderUtil.drawShadow(context.getMatrices(), dx, dy + 2f, width, height, 7f, 7f, new Color(0, 0, 0, 110).getRGB());
            RenderUtil.drawRoundedRect(context.getMatrices(), dx, dy, width, height, 7f, new Color(16, 15, 22, 242).getRGB());
            RenderUtil.drawRoundedBorder(context.getMatrices(), dx, dy, width, height, 7f, 0.25f, new Color(255, 255, 255, 46).getRGB());

            float textY = dy + paddingY;
            for (String line : lines) {
                FontUtils.durman[14].drawLeftAligned(context.getMatrices(), line, dx + paddingX, textY, new Color(255, 255, 255, 235).getRGB());
                textY += lineHeight;
            }
        }
        DESCRIPTIONS.clear();
    }

    private static class QueuedDescription {
        final String text;
        final float x, y;

        QueuedDescription(String text, float x, float y) {
            this.text = text;
            this.x = x;
            this.y = y;
        }
    }
}
