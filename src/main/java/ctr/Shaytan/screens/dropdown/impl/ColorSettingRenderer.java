package ctr.Shaytan.screens.dropdown.impl;

import net.minecraft.client.gui.DrawContext;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.screens.dropdown.SettingRenderer;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.providers.ResourceProvider;

import java.awt.*;

public class ColorSettingRenderer implements SettingRenderer<ColorSetting> {

    private static final int TITLE_HEIGHT = 14;
    private static final int BOX_SIZE = 10;
    private static final int PICKER_SIZE = 45;
    private static final int SPACING = 6;

    public int getHeight(ColorSetting setting, int width) {
        return setting.expanded ? TITLE_HEIGHT + SPACING + PICKER_SIZE : TITLE_HEIGHT;
    }

    @Override
    public void render(DrawContext ctx, ColorSetting setting, int x, int y, int width, int height) {
        FontUtils.durman[13].drawLeftAligned(ctx.getMatrices(), setting.getName(), x, y, Color.WHITE.getRGB());

        int boxX = x + width - BOX_SIZE;
        int boxY = y + 2;
        int color = setting.get();
        RenderUtil.drawShadow(ctx.getMatrices(), boxX, boxY, BOX_SIZE, BOX_SIZE, BOX_SIZE / 2f, 3f, (color & 0x00FFFFFF) | 0x59000000);
        RenderUtil.drawRoundedRect(ctx.getMatrices(), boxX, boxY, BOX_SIZE, BOX_SIZE, BOX_SIZE / 2f, color | 0xFF000000);
        RenderUtil.drawRoundedBorder(ctx.getMatrices(), boxX, boxY, BOX_SIZE, BOX_SIZE, BOX_SIZE / 2f, 0.3f, new Color(255, 255, 255, 190).getRGB());

        if (!setting.expanded) {
            return;
        }

        int pickerX = x;
        int pickerY = y + TITLE_HEIGHT + SPACING;
        RenderUtil.drawTexture(ctx.getMatrices(), "images/gui/pick.png", pickerX, pickerY, PICKER_SIZE, PICKER_SIZE, 10, Color.WHITE.getRGB());
        RenderUtil.drawRoundedBorder(ctx.getMatrices(), pickerX, pickerY, PICKER_SIZE, PICKER_SIZE, 10, 0.25f, new Color(255, 255, 255, 110).getRGB());

        int dotX = (int) (pickerX + setting.getCursorX() * PICKER_SIZE);
        int dotY = (int) (pickerY + setting.getCursorY() * PICKER_SIZE);
        RenderUtil.drawCircle(ctx.getMatrices(), dotX, dotY, 7f, Color.WHITE.getRGB());
        RenderUtil.drawCircle(ctx.getMatrices(), dotX, dotY, 4.5f, color | 0xFF000000);
    }

    @Override
    public boolean mouseClicked(ColorSetting setting, double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;

        int boxX = x + width - BOX_SIZE;
        int boxY = y + 2;
        if (RenderUtil.isInRegion(mouseX, mouseY, boxX - 2, y, BOX_SIZE + 4, TITLE_HEIGHT)) {
            setting.expanded = !setting.expanded;
            setting.setDragging(false);
            return true;
        }

        if (!setting.expanded) {
            return false;
        }

        int pickerX = x;
        int pickerY = y + TITLE_HEIGHT + SPACING;
        if (RenderUtil.isInRegion(mouseX, mouseY, pickerX, pickerY, PICKER_SIZE, PICKER_SIZE)) {
            float nx = (float) ((mouseX - pickerX) / PICKER_SIZE);
            float ny = (float) ((mouseY - pickerY) / PICKER_SIZE);
            nx = Math.max(0f, Math.min(1f, nx));
            ny = Math.max(0f, Math.min(1f, ny));

            setting.setCursorX(nx);
            setting.setCursorY(ny);
            setting.set(ColorUtil.getPixelColor(ResourceProvider.color_image, nx, ny));
            setting.setDragging(true);
            return true;
        }

        return false;
    }

    public boolean mouseDragged(ColorSetting setting, double mouseX, double mouseY, int x, int y, int width, int height) {
        if (!setting.isDragging() || !setting.expanded) return false;

        int pickerX = x;
        int pickerY = y + TITLE_HEIGHT + SPACING;

        float nx = (float) ((mouseX - pickerX) / PICKER_SIZE);
        float ny = (float) ((mouseY - pickerY) / PICKER_SIZE);
        nx = Math.max(0f, Math.min(1f, nx));
        ny = Math.max(0f, Math.min(1f, ny));

        setting.setCursorX(nx);
        setting.setCursorY(ny);
        setting.set(ColorUtil.getPixelColor(ResourceProvider.color_image, nx, ny));
        return true;
    }

    public void mouseReleased(ColorSetting setting) {
        setting.setDragging(false);
    }

    @Override
    public int getHeight() {
        return TITLE_HEIGHT;
    }
}
