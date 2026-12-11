package ctr.Shaytan.screens.dropdown.impl;

import net.minecraft.client.gui.DrawContext;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.modules.setting.InfoSetting;
import ctr.Shaytan.screens.dropdown.DescriptionRenderQueue;
import ctr.Shaytan.screens.dropdown.SettingRenderer;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.awt.*;

public class InfoSettingRenderer implements SettingRenderer<InfoSetting>, IMinecraft {

    private static final int HEIGHT = 16;
    private static final int ICON_SIZE = 10;

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public void render(DrawContext ctx, InfoSetting setting, int x, int y, int width, int height) {
        double scale = (mc.getWindow().getScaleFactor() * ctr.Shaytan.screens.dropdown.ClickGUI.fitScale);
        double mX = mc.mouse.getX() / scale;
        double mY = mc.mouse.getY() / scale;

        var font = FontUtils.durman[13];
        int textY = (int) (y + (height - font.getHeight()) / 2f) - 1;
        font.drawLeftAligned(ctx.getMatrices(), setting.getName(), x, textY, Color.WHITE.getRGB());

        int iconX = x + width - ICON_SIZE - 2;
        int iconY = y + (height - ICON_SIZE) / 2;
        boolean hovered = RenderUtil.isInRegion(mX, mY, iconX, iconY, ICON_SIZE, ICON_SIZE);

        int baseColor = new Color(30, 30, 30, 200).getRGB();
        int accentColor = Manager.STYLE_MANAGER.getFirstColor();
        int bgColor = hovered ? ColorUtil.interpolateColor(baseColor, accentColor, 0.25f) : baseColor;

        int borderBase = new Color(80, 80, 80, 220).getRGB();
        int borderColor = hovered ? ColorUtil.interpolateColor(borderBase, accentColor, 0.35f) : borderBase;

        float centerX = iconX + ICON_SIZE / 2f;
        float centerY = iconY + ICON_SIZE / 2f;

        RenderUtil.drawCircle(ctx.getMatrices(), centerX, centerY, ICON_SIZE, bgColor);
        RenderUtil.drawCircleBorder(ctx.getMatrices(), centerX, centerY, ICON_SIZE, 0.6f, borderColor);

        float questionY = centerY - FontUtils.durman[12].getHeight() / 2f + 0.5f;
        FontUtils.durman[12].centeredDraw(ctx.getMatrices(), "?", centerX, questionY, Color.WHITE.getRGB());

        String desc = setting.getDesc();
        if (hovered && desc != null && !desc.isEmpty()) {
            DescriptionRenderQueue.add(desc, (float) mX + 6, (float) mY + 6);
        }
    }

    @Override
    public boolean mouseClicked(InfoSetting setting, double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        return false;
    }
}
