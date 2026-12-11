package ctr.Shaytan.screens.dropdown.impl;

import net.minecraft.client.gui.DrawContext;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.screens.dropdown.DescriptionRenderQueue;
import ctr.Shaytan.screens.dropdown.SettingRenderer;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.Scissor;

import java.awt.*;
import java.util.HashMap;
import java.util.Map;

public class BooleanSettingRenderer implements SettingRenderer<BooleanSetting>, IMinecraft {

    private static final int HEIGHT = 16, WIDTH = 22, SWITCH_HEIGHT = 12, KNOB_RADIUS = 8;
    private final Map<BooleanSetting, Float> toggleMap = new HashMap<>(), scrollMap = new HashMap<>();

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public void render(DrawContext ctx, BooleanSetting setting, int x, int y, int width, int height) {
        float progress = toggleMap.getOrDefault(setting, setting.get() ? 1f : 0f);
        progress += ((setting.get() ? 1f : 0f) - progress) * 0.18f;
        if (Math.abs((setting.get() ? 1f : 0f) - progress) < 0.002f) progress = setting.get() ? 1f : 0f;
        toggleMap.put(setting, progress);

        int switchX = x + width - WIDTH + 4;
        int switchY = y + (HEIGHT - SWITCH_HEIGHT) / 2 - 2;

        float swR = SWITCH_HEIGHT / 2f;
        int accL = Manager.STYLE_MANAGER.getFirstColor() | 0xFF000000;
        int accR = Manager.STYLE_MANAGER.getSecondColor() | 0xFF000000;
        RenderUtil.drawRoundedRect(ctx.getMatrices(), switchX, switchY, WIDTH, SWITCH_HEIGHT, swR, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
        if (progress > 0.01f) {
            int onL = ColorUtil.applyAlpha(accL, progress);
            int onR = ColorUtil.applyAlpha(accR, progress);
            RenderUtil.rectRGB(ctx.getMatrices(), switchX, switchY, WIDTH, SWITCH_HEIGHT, swR, onL, onL, onR, onR);
        }
        RenderUtil.drawRoundedBorder(ctx.getMatrices(), switchX, switchY, WIDTH, SWITCH_HEIGHT, swR, 0.25f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.20f));
        float knobD = 8f;
        float knobCx = switchX + 2f + knobD / 2f + (WIDTH - knobD - 4f) * progress;
        float knobCy = switchY + SWITCH_HEIGHT / 2f;
        RenderUtil.drawShadow(ctx.getMatrices(), knobCx - knobD / 2f, knobCy - knobD / 2f + 0.5f, knobD, knobD, knobD / 2f, 2f, ColorUtil.applyAlpha(0xFF000000, 0.30f));
        RenderUtil.drawCircle(ctx.getMatrices(), knobCx, knobCy, knobD, Color.WHITE.getRGB());

        var font = FontUtils.durman[13];
        String text = setting.getName();
        int textY = (int) (y + (HEIGHT - font.getHeight()) / 2) - 2;
        float maxTextWidth = switchX - x - 4;
        float textWidth = font.getWidth(text);

        double scale = (mc.getWindow().getScaleFactor() * ctr.Shaytan.screens.dropdown.ClickGUI.fitScale);
        double mX = mc.mouse.getX() / scale;
        double mY = mc.mouse.getY() / scale;

        float overflow = textWidth - maxTextWidth;
        float offset = scrollMap.getOrDefault(setting, 0f);

        boolean textHovered = RenderUtil.isHovered((int) mX, (int) mY, x, textY - 1, maxTextWidth, font.getHeight() + 2);

        if (textHovered && overflow > 0) {
            offset = Math.min(offset + 0.5f, overflow);
        } else {
            offset = Math.max(offset - 0.5f, 0);
        }
        scrollMap.put(setting, offset);

        Scissor.push();
        Scissor.setFromComponentCoordinates(x, textY - 1, maxTextWidth, font.getHeight() + 2);
        font.drawLeftAligned(ctx.getMatrices(), text, x - offset, textY, ColorUtil.applyAlpha(0xFFFFFFFF, 0.72f + 0.28f * progress));
        Scissor.pop();


        boolean isHovered = mX >= switchX && mX <= switchX + WIDTH && mY >= switchY && mY <= switchY + SWITCH_HEIGHT;
        if (isHovered && setting.getDesc() != null && !setting.getDesc().isEmpty()) {
            DescriptionRenderQueue.add(setting.getDesc(), (float) mX + 6, (float) mY + 6);
        }
    }

    @Override
    public boolean mouseClicked(BooleanSetting setting, double mouseX, double mouseY, int button, int x, int y, int width, int height) {
        if (button != 0) return false;
        int switchX = x + width - WIDTH + 4;
        int switchY = y + (HEIGHT - SWITCH_HEIGHT) / 2 - 2;
        if (mouseX >= switchX && mouseX <= switchX + WIDTH && mouseY >= switchY && mouseY <= switchY + SWITCH_HEIGHT) {
            setting.set(!setting.get());
            return true;
        }
        return false;
    }
}
