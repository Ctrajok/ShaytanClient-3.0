package ctr.Shaytan.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.hit.EntityHitResult;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.math.MathUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.awt.*;

@FunctionAnnotation(name = "CrossHair", desc = "Кастомный прицел", type = Type.Render)
public class CrossHair extends Function {

    private final SliderSetting attackSetting = new SliderSetting("Размер при ударе",6,0,20,1);
    private final SliderSetting indentSetting = new SliderSetting("Сближенность",2,0,5,1);
    private final SliderSetting size1Setting = new SliderSetting("Высота линий",6,2,10,1);
    private final SliderSetting size2Setting = new SliderSetting("Толщина линий",2,2,4,1);
    private final BooleanSetting roundedSetting = new BooleanSetting("Скруглённые линии", true);
    private final BooleanSetting dotSetting = new BooleanSetting("Точка в центре", false);
    private final BooleanSetting themeColorSetting = new BooleanSetting("Цвет темы", false);
    private final BooleanSetting outlineSetting = new BooleanSetting("Обводка", true);

    public CrossHair() {
        addSettings(attackSetting,indentSetting,size1Setting,size2Setting,roundedSetting,dotSetting,themeColorSetting,outlineSetting);
    }
    @Override
    public void onEvent(Event event) {

    }


    private float red = 0;
    public void render(DrawContext drawContext) {
        red = MathUtil.interpolateSmooth(2, red, mc.crosshairTarget instanceof EntityHitResult ? 5 : 1);
        int baseColor = themeColorSetting.get() ? (ColorUtil.getColorStyle(90) | 0xFF000000) : Color.WHITE.getRGB();
        int firstColor = ColorUtil.multRed(baseColor, red), secondColor = new Color(0, 0, 0, 200).getRGB();
        float x = mc.getWindow().getScaledWidth() / 2F, y = mc.getWindow().getScaledHeight() / 2F;
        float cooldown = attackSetting.get().intValue() - (attackSetting.get().intValue() * mc.player.getAttackCooldownProgress(mc.getRenderTickCounter().getTickDelta(true)));
        float size = size1Setting.get().floatValue(), size2 = size2Setting.get().floatValue(), offset = size2 / 2, indent = indentSetting.get().intValue() + cooldown;

        if (outlineSetting.get()) renderMain(drawContext,x, y, size, size2, 1, indent, offset, secondColor);
        renderMain(drawContext,x, y, size, size2, 0, indent, offset, firstColor);

        if (dotSetting.get()) {
            float dot = size2;
            float r = roundedSetting.get() ? dot / 2f : 0f;
            if (outlineSetting.get()) RenderUtil.drawRoundedRect(drawContext.getMatrices(), x - dot / 2f - 0.5f, y - dot / 2f - 0.5f, dot + 1f, dot + 1f, roundedSetting.get() ? (dot + 1f) / 2f : 0f, secondColor);
            RenderUtil.drawRoundedRect(drawContext.getMatrices(), x - dot / 2f, y - dot / 2f, dot, dot, r, firstColor);
        }
    }

    private void renderMain(DrawContext drawContext, float x, float y, float size, float size2, float padding, float indent, float offset, int color) {
        float round = roundedSetting.get() ? (size2 + padding) / 2f : 0f;
        RenderUtil.drawRoundedRect(drawContext.getMatrices(),x - offset - padding / 2, y - size - indent - padding / 2, size2 + padding, size + padding, round, color);
        RenderUtil.drawRoundedRect(drawContext.getMatrices(),x - offset - padding / 2, y + indent - padding / 2, size2 + padding, size + padding, round, color);
        RenderUtil.drawRoundedRect(drawContext.getMatrices(),x - size - indent - padding / 2, y - offset - padding / 2, size + padding, size2 + padding, round, color);
        RenderUtil.drawRoundedRect(drawContext.getMatrices(),x + indent - padding / 2, y - offset - padding / 2, size + padding, size2 + padding, round, color);
    }
}