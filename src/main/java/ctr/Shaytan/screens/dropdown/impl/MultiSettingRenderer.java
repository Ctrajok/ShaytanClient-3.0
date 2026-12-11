package ctr.Shaytan.screens.dropdown.impl;

import net.minecraft.client.gui.DrawContext;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.screens.dropdown.SettingRenderer;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.Scissor;

import java.awt.*;
import java.util.HashMap;
import java.util.Map;

public class MultiSettingRenderer implements SettingRenderer<MultiSetting>, IMinecraft {

    private static final int TITLE_HEIGHT = 14;
    private static final int MODS_Y_OFFSET = 1;
    private static final int BOX_HEIGHT = 12;
    private static final int LINE_SPACING = 2;
    private static final int PADDING_HORIZONTAL = 4;
    private static final int START_X_OFFSET = 0;

    private final Map<String, Float> scrollOffsets = new HashMap<>();
    private final Map<String, Float> hoverProgress = new HashMap<>();

    public int getHeight(MultiSetting setting, int width) {
        int lineHeight = BOX_HEIGHT + LINE_SPACING;

        int currentX = START_X_OFFSET;
        int lines = 1;

        for (String mode : setting.getAvailableModes()) {
            int textWidth = (int) Math.ceil(FontUtils.sf_medium[13].getWidth(mode)) + 2;
            int boxWidth = textWidth + PADDING_HORIZONTAL * 2;

            if (currentX + boxWidth > width) {
                currentX = START_X_OFFSET;
                lines++;
            }

            currentX += boxWidth + 4;
        }

        return TITLE_HEIGHT + lines * lineHeight;
    }

    @Override
    public int getHeight() {
        return TITLE_HEIGHT + BOX_HEIGHT + LINE_SPACING;
    }

    @Override
    public void render(DrawContext ctx, MultiSetting setting, int x, int y, int width, int height) {
        double mouseX = mc.mouse.getX() / (mc.getWindow().getScaleFactor() * ctr.Shaytan.screens.dropdown.ClickGUI.fitScale);
        double mouseY = mc.mouse.getY() / (mc.getWindow().getScaleFactor() * ctr.Shaytan.screens.dropdown.ClickGUI.fitScale);

        FontUtils.sf_medium[13].drawLeftAligned(ctx.getMatrices(), setting.getName(), x, y, new Color(255, 255, 255, 200).getRGB());

        String counter = setting.getAllSelected() + "/" + setting.getAvailableModes().size();

        float counterWidth = FontUtils.sf_medium[13].getWidth(counter);
        FontUtils.sf_medium[13].drawLeftAligned(ctx.getMatrices(), counter, x + width - counterWidth - 2, y, new Color(180, 180, 180).getRGB());

        int startX = x + START_X_OFFSET;
        int spacing = 4;
        int lineHeight = BOX_HEIGHT + LINE_SPACING;

        int currentX = startX;
        int currentY = y + TITLE_HEIGHT - MODS_Y_OFFSET;

        for (String mode : setting.getAvailableModes()) {
            String key = setting.getName() + "\u0000" + mode;
            int textWidth = (int) Math.ceil(FontUtils.sf_medium[13].getWidth(mode)) + 2;
            int boxWidth = textWidth + PADDING_HORIZONTAL * 2;

            if (currentX + boxWidth > x + width) {
                currentX = startX;
                currentY += lineHeight;
            }

            boolean selected = setting.get(mode);
            boolean hovered = RenderUtil.isInRegion(mouseX, mouseY, currentX, currentY, boxWidth, BOX_HEIGHT);

            float hoverProg = hoverProgress.getOrDefault(key, 0f);
            if (selected) {
                hoverProg = 1f;
            } else {
                hoverProg += ((hovered ? 1f : 0f) - hoverProg) * 0.18f;
            }
            hoverProgress.put(key, hoverProg);

            int baseBg = new Color(255, 255, 255, 18).getRGB();
            int hoverBg = new Color(255, 255, 255, 40).getRGB();
            int bgColor = selected ? Manager.STYLE_MANAGER.getFirstColor() : ColorUtil.interpolateColor(baseBg, hoverBg, hoverProg);

            Color baseTextColor = new Color(200, 200, 200);
            Color hoverTextColor = Color.WHITE;
            int textColor = ColorUtil.interpolateColor(baseTextColor.getRGB(), hoverTextColor.getRGB(), hoverProg);

            float rr = BOX_HEIGHT / 2f;
            if (selected) {
                int cL = Manager.STYLE_MANAGER.getFirstColor();
                int cR = Manager.STYLE_MANAGER.getSecondColor();
                RenderUtil.rectRGB(ctx.getMatrices(), currentX, currentY, boxWidth, BOX_HEIGHT, rr, cL, cR, cR, cL);
            } else {
                RenderUtil.drawRoundedRect(ctx.getMatrices(), currentX, currentY, boxWidth, BOX_HEIGHT, rr, bgColor);
            }
            RenderUtil.drawRoundedBorder(ctx.getMatrices(), currentX, currentY, boxWidth, BOX_HEIGHT, rr, 0.25f, new Color(255, 255, 255, selected ? 70 : 34).getRGB());

            float maxTextWidth = boxWidth - PADDING_HORIZONTAL * 2;
            float overflow = textWidth - maxTextWidth;

            float offset = scrollOffsets.getOrDefault(key, 0f);
            if (hovered && overflow > 0) {
                offset = Math.min(offset + 0.5f, overflow);
            } else {
                offset = Math.max(offset - 0.5f, 0);
            }
            scrollOffsets.put(key, offset);

            Scissor.push();
            Scissor.setFromComponentCoordinates(currentX + PADDING_HORIZONTAL - 1, currentY, maxTextWidth + 2, BOX_HEIGHT);
            FontUtils.sf_medium[13].drawLeftAligned(
                    ctx.getMatrices(),
                    mode,
                    currentX + PADDING_HORIZONTAL - offset,
                    currentY + (BOX_HEIGHT - FontUtils.sf_medium[13].getHeight()) / 2f,
                    textColor
            );
            Scissor.pop();

            currentX += boxWidth + spacing;
        }
    }

    @Override
    public boolean mouseClicked(MultiSetting setting, double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;

        int startX = x + START_X_OFFSET;
        int spacing = 4;
        int lineHeight = BOX_HEIGHT + LINE_SPACING;

        int currentX = startX;
        int currentY = y + TITLE_HEIGHT - MODS_Y_OFFSET;

        for (String mode : setting.getAvailableModes()) {
            int textWidth = (int) Math.ceil(FontUtils.sf_medium[13].getWidth(mode)) + 2;
            int boxWidth = textWidth + PADDING_HORIZONTAL * 2;

            if (currentX + boxWidth > x + width) {
                currentX = startX;
                currentY += lineHeight;
            }

            if (RenderUtil.isInRegion(mouseX, mouseY, currentX, currentY, boxWidth, BOX_HEIGHT)) {
                setting.toggle(mode);
                return true;
            }

            currentX += boxWidth + spacing;
        }

        return false;
    }
}
