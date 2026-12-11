package ctr.Shaytan.modules.render;

import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.Render3DUtil;

import java.awt.Color;

@FunctionAnnotation(name = "BlockHighLight", desc = "Подсвечивает текущий блок, на который ты навёлся", type = Type.Render)
public class BlockHighLight extends Function {

    private final ModeSetting colorMode = new ModeSetting("Цвет", "Тема", "Тема", "Свой", "Радуга");
    private final ColorSetting color = new ColorSetting("Свой цвет", 0xFF5CC8FF, () -> colorMode.is("Свой"));
    private final BooleanSetting onlyOutline = new BooleanSetting("Только контур", false);
    private final SliderSetting fillAlpha = new SliderSetting("Заливка", 0.3, 0.05, 1.0, 0.05, () -> !onlyOutline.get());
    private final SliderSetting width = new SliderSetting("Толщина линии", 2.0, 1.0, 4.0, 0.5);

    public BlockHighLight() {
        addSettings(colorMode, color, onlyOutline, fillAlpha, width);
    }

    private int currentColor() {
        if (colorMode.is("Свой")) return color.get() | 0xFF000000;
        if (colorMode.is("Радуга")) return Color.HSBtoRGB((System.currentTimeMillis() % 5000L) / 5000f, 0.65f, 1f) | 0xFF000000;
        return ColorUtil.getColorStyle(360) | 0xFF000000;
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventRender3D e)) return;
        if (!(mc.crosshairTarget instanceof BlockHitResult result)) return;
        if (result.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = result.getBlockPos();
        if (pos == null) return;
        VoxelShape shape = mc.world.getBlockState(pos).getOutlineShape(mc.world, pos);
        if (shape.isEmpty()) return;
        int c = currentColor();
        float w = width.get().floatValue();
        if (!onlyOutline.get()) {
            Render3DUtil.drawShapeAlternative(pos, shape, ColorUtil.applyAlpha(c, fillAlpha.get().floatValue()), w, true, true);
        }
        Render3DUtil.drawShapeAlternative(pos, shape, c, w, false, true);
    }
}
