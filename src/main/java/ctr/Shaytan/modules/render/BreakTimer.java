package ctr.Shaytan.modules.render;

import net.minecraft.block.BlockState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.mixin.iface.ClientPlayerInteractionManagerAccessor;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.util.Locale;

/**
 * Таймер ломания блока: над ломаемым блоком аккуратная плашка с секундами до разрушения.
 *
 * Время считается на лету из игровой формулы calcBlockBreakingDelta — она уже учитывает
 * инструмент, "Эффективность", спешку/усталость, воду и стояние на земле, твёрдость блока.
 * Поэтому смена инструмента или эффекта посреди ломания сразу меняет оставшееся время.
 */
@FunctionAnnotation(name = "BreakTimer", desc = "Сколько секунд осталось до разрушения блока", type = Type.Render,
        keywords = {"ломание", "таймер", "блок", "break", "mining"})
public class BreakTimer extends Function {
    private final ModeSetting mode = new ModeSetting("Отсчёт", "Обратный", "Обратный", "Прямой");
    private final BooleanSetting bar = new BooleanSetting("Полоса прогресса", true);

    private float appear = 0f;
    private long lastNanos = 0L;
    private BlockPos lastPos = null;
    private float shownElapsed = 0f;

    public BreakTimer() {
        addSettings(mode, bar);
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventRender2D e) render(e);
    }

    private void render(EventRender2D e) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        long now = System.nanoTime();
        float dt = lastNanos == 0L ? 0.016f : Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;

        boolean breaking = mc.interactionManager.isBreakingBlock();
        ClientPlayerInteractionManagerAccessor acc = (ClientPlayerInteractionManagerAccessor) mc.interactionManager;
        BlockPos pos = breaking ? acc.shaytan$getBreakingPos() : null;
        BlockState state = pos != null ? mc.world.getBlockState(pos) : null;
        boolean active = pos != null && state != null && !state.isAir();
        appear += ((active ? 1f : 0f) - appear) * Math.min(1f, dt * 14f);
        if (active) lastPos = pos;
        if (appear < 0.02f || lastPos == null) return;

        BlockPos p = lastPos;
        BlockState st = mc.world.getBlockState(p);
        float perTick = st.isAir() ? 1f : st.calcBlockBreakingDelta(mc.player, mc.world, p);
        if (perTick <= 0f) return; // неразрушаемый блок
        float progress = active ? MathHelper.clamp(acc.shaytan$getBreakingProgress(), 0f, 1f) : 1f;
        float totalSec = (float) Math.ceil(1f / perTick) / 20f;
        float leftSec = Math.max(0f, (1f - progress) / perTick / 20f);
        float elapsedTarget = Math.min(totalSec, totalSec - leftSec);
        if (!active) elapsedTarget = totalSec;
        // плавный счётчик между тиками
        shownElapsed += (elapsedTarget - shownElapsed) * Math.min(1f, dt * 18f);
        if (Math.abs(elapsedTarget - shownElapsed) < 0.005f || elapsedTarget < shownElapsed - 0.5f) shownElapsed = elapsedTarget;

        String text;
        if (mode.is("Обратный")) {
            text = fmt(Math.max(0f, totalSec - shownElapsed));
        } else {
            text = fmt(shownElapsed) + " / " + fmt(totalSec);
        }

        Vec3d world = Vec3d.ofCenter(p).add(0, 0.75, 0);
        Vec3d sp = RenderUtil.render3D.worldSpaceToScreenSpace(world);
        if (sp.z <= 0 || sp.z >= 1) return;

        RenderFonts font = FontUtils.sf_medium[14];
        if (font == null) return;
        MatrixStack m = e.getMatrixStack();
        float a = appear;
        float w = Math.max(44f, font.getWidth(text) + 16f);
        float h = bar.get() ? 17f : 13f;
        float x = (float) sp.x - w / 2f;
        float y = (float) sp.y - h - (1f - a) * 6f;
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        int c2 = ColorUtil.getColorStyle(150) | 0xFF000000;

        RenderUtil.drawShadow(m, x, y + 1.5f, w, h, 5f, 5f, ColorUtil.applyAlpha(0xFF000000, 0.35f * a));
        RenderUtil.drawRoundedRect(m, x, y, w, h, 5f, ColorUtil.applyAlpha(0xFF0B0C11, 0.78f * a));
        RenderUtil.drawRoundedBorder(m, x, y, w, h, 5f, 0.25f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f * a));
        font.drawLeftAligned(m, text, x + (w - font.getWidth(text)) / 2f, y + 3f, ColorUtil.applyAlpha(0xFFF2F3F6, a));
        if (bar.get()) {
            float bw = w - 10f;
            float frac = totalSec <= 0 ? 1f : MathHelper.clamp(shownElapsed / totalSec, 0f, 1f);
            RenderUtil.drawRoundedRect(m, x + 5f, y + h - 4.5f, bw, 2f, 1f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f * a));
            if (frac > 0.01f) {
                RenderUtil.rectRGB(m, x + 5f, y + h - 4.5f, bw * frac, 2f, 1f,
                        ColorUtil.applyAlpha(c1, a), ColorUtil.applyAlpha(c1, a), ColorUtil.applyAlpha(c2, a), ColorUtil.applyAlpha(c2, a));
            }
        }
    }

    private static String fmt(float seconds) {
        return String.format(Locale.US, "%.2fс", seconds);
    }
}
