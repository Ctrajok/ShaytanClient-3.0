package ctr.Shaytan.util.render;

import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.util.color.ColorUtil;

/**
 * Общий стиль панелей для HUD-элементов (хотбар, инвентарь, прочность и т.п.),
 * чтобы всё выглядело в одном ключе и красилось под тему клиента.
 */
public final class PanelStyle {
    public static final String GLASS = "Стекло";
    public static final String DARK = "Тёмный";
    public static final String THEME = "Цвет темы";

    private PanelStyle() {
    }

    /**
     * @param alpha01 общая плотность панели 0..1
     */
    public static void draw(MatrixStack m, float x, float y, float w, float h, float r, String style, float alpha01, boolean blur, boolean shadow) {
        // все панели HUD — одно стекло (как KeyBinds/Effects), стиль и плотность берутся из HUD
        HudStyle.panel(m, x, y, w, h, MathHelper.clamp(alpha01 <= 0.01f ? 0f : 1f, 0f, 1f));
    }

    /** Ячейка слота. */
    public static void slot(MatrixStack m, float x, float y, float size, float r, float alpha01) {
        RenderUtil.drawRoundedRect(m, x, y, size, size, 4f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.055f * alpha01));
    }
}
