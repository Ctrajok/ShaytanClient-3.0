package ctr.Shaytan.util.render;

import net.minecraft.client.util.math.MatrixStack;

/**
 * Единый язык всех HUD-элементов клиента: одно стекло (Liquid Glass панелей — шейдер frosted),
 * одни радиусы и одна палитра текста. HUD, NeuroAura, ItemChecker, AutoSchematica и счётчики рисуют
 * панели только через этот класс, поэтому выглядят как одно семейство.
 */
public final class HudStyle {
    private HudStyle() {
    }

    /** Основной текст, вторичный (подписи), приглушённый. */
    public static final int TEXT = 0xFFF2F3F6, MUTED = 0xFFA1A4AE, DIM = 0xFF6E717B;
    public static final int GOOD = 0xFF86EFAC, WARN = 0xFFFFC078, BAD = 0xFFFF8A8A;
    public static final float RADIUS = 9f;
    /** Высота шапки панели (как у KeyBinds, Effects, Cooldowns...). */
    public static final float HEADER_H = 18f;

    /** Плотность стекла (из настройки HUD "Плотность панелей"). */
    public static float density = 0.78f;

    public static void panel(MatrixStack m, float x, float y, float w, float h, float alpha) {
        GlassUI.panel(m, x, y, w, h, RADIUS, density, alpha);
    }

    public static void pill(MatrixStack m, float x, float y, float w, float h, float alpha) {
        GlassUI.panel(m, x, y, w, h, h / 2f, density, alpha);
    }

    /**
     * Шапка панели — один в один как у KeyBinds/Effects: заголовок слева, иконка справа,
     * тонкий разделитель снизу. right — дополнительный приглушённый текст слева от иконки (можно null).
     */
    public static void header(MatrixStack m, float x, float y, float w, String title, String icon, String right) {
        ctr.Shaytan.manager.fontManager.RenderFonts tf = ctr.Shaytan.manager.fontManager.FontUtils.sf_bold[15];
        if (tf != null) tf.drawLeftAligned(m, title, x + 9, y + 5f, 0xFFF5F5F7);
        float iconX = x + w - 17;
        if (icon != null) HudIcons.draw(m, icon, iconX, y + 4.5f, 11, 1f);
        if (right != null) {
            ctr.Shaytan.manager.fontManager.RenderFonts sf = ctr.Shaytan.manager.fontManager.FontUtils.sf_medium[12];
            if (sf != null) sf.drawLeftAligned(m, right, (icon != null ? iconX - 5 : x + w - 9) - sf.getWidth(right), y + 6f, MUTED);
        }
        RenderUtil.drawRoundedRect(m, x + 9f, y + HEADER_H - 0.5f, w - 18f, 0.5f, 0f, ctr.Shaytan.util.color.ColorUtil.applyAlpha(0xFFFFFFFF, 0.07f));
    }

    /** Ячейка слота в HUD (инвентарь, хотбар): мягкая светлая плитка. */
    public static void slot(MatrixStack m, float x, float y, float size) {
        RenderUtil.drawRoundedRect(m, x, y, size, size, 4f, ctr.Shaytan.util.color.ColorUtil.applyAlpha(0xFFFFFFFF, 0.055f));
    }

    /** Тонкий разделитель под заголовком панели. */
    public static void divider(MatrixStack m, float x, float y, float w) {
        RenderUtil.drawRoundedRect(m, x, y, w, 0.5f, 0f, ctr.Shaytan.util.color.ColorUtil.applyAlpha(0xFFFFFFFF, 0.08f));
    }
}
