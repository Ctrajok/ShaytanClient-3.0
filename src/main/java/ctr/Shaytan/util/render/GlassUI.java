package ctr.Shaytan.util.render;

import ctr.Shaytan.util.color.ColorUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

/**
 * Единое стекло клиента — одна "материя" для HUD, панелей, меню и подписей.
 *
 * Рецепт (как Liquid Glass в iOS 26):
 *  - углы "непрерывные" (суперэллипс), тень широкая и лёгкая;
 *  - тело — матовое размытие с живыми цветами; над светлым фоном само притемняется, сохраняя оттенок;
 *  - фаска-линза: у кромки фон заметно изгибается и виден почти чётко, с тонкой дисперсией;
 *  - острый блик 1 px сверху-слева и отражение снизу-справа, мягкое свечение вдоль освещённой кромки.
 * Если шейдер недоступен (или размытие выключено), рисуется аккуратный запасной вариант из примитивов.
 */
public final class GlassUI {
    private GlassUI() {
    }

    /** Тон стекла: тёплый графит, чуть в синеву. */
    public static final int TINT = 0xFF121318;

    /** Размытие включено (берётся из HUD; без HUD — включено). */
    public static boolean blurEnabled = true;

    /**
     * Панель-стекло.
     *
     * @param density 0..1 — насколько стекло "плотное" (0 — почти прозрачное, 1 — почти непрозрачное)
     * @param alpha   общая прозрачность (для анимаций появления)
     */
    public static void panel(MatrixStack m, float x, float y, float w, float h, float r, float density, float alpha) {
        panel(m, x, y, w, h, r, density, alpha, TINT, 0f);
    }

    /**
     * То же стекло, но со своим тоном (например, "Фон окна" меню): цвет уходит в тонировку тела стекла в шейдере,
     * а не плоской заливкой сверху — блик, кромка и линза остаются такими же чистыми, как у HUD.
     *
     * @param extraTint добавка к тонировке (0 — как у HUD)
     */
    public static void panel(MatrixStack m, float x, float y, float w, float h, float r, float density, float alpha, int tint, float extraTint) {
        if (w < 1 || h < 1 || alpha <= 0.01f) return;
        float a = MathHelper.clamp(alpha, 0f, 1f);
        float dens = MathHelper.clamp(density, 0f, 1f);
        r = Math.min(r, Math.min(w, h) / 2f);
        // тени как у iOS: широкая и очень мягкая + едва заметная контактная — стекло "парит", а не лежит грязным пятном
        RenderUtil.drawShadow(m, x, y + 3f, w, h, r, 14f, ColorUtil.applyAlpha(0xFF000000, 0.17f * a));
        RenderUtil.drawShadow(m, x, y + 0.5f, w, h, r, 2.5f, ColorUtil.applyAlpha(0xFF000000, 0.12f * a));

        // плотность панели меняет не "серость", а то, насколько стекло притемняет светлый фон и насколько оно матовое
        boolean ok = blurEnabled && RenderUtil.drawFrosted(m, x, y, w, h, r,
                7f + 6f * dens,                 // матовость: от почти прозрачного к густому
                tint, MathHelper.clamp(0.10f + 0.28f * dens + extraTint, 0f, 0.9f), // лёгкая тонировка в графит (раньше 0.65 — серая плашка)
                1.75f,                          // живость цвета под стеклом
                1.0f,                           // изгиб фона на фаске
                0.9f,                           // дисперсия у самого края
                1.0f,                           // блик кромки
                0.035f,                         // мягкий свет сверху
                0.62f - 0.34f * dens,           // предел яркости тела: белый текст читается на любом фоне
                0.85f,                          // чёткость преломления у кромки
                a);
        if (!ok) fallback(m, x, y, w, h, r, dens, a, tint);
    }

    /** Капсула (кнопки, таблетки значений, подписи над миром). */
    public static void pill(MatrixStack m, float x, float y, float w, float h, float density, float alpha) {
        panel(m, x, y, w, h, h / 2f, density, alpha);
    }

    /** Запасное стекло без шейдера: тонировка, блик сверху, кромка светлее сверху. */
    private static void fallback(MatrixStack m, float x, float y, float w, float h, float r, float dens, float a, int tint) {
        RenderUtil.drawRoundedRect(m, x, y, w, h, r, ColorUtil.applyAlpha(tint | 0xFF000000, (0.62f + 0.32f * dens) * a));
        RenderUtil.rectRGB(m, x, y, w, h, r,
                ColorUtil.applyAlpha(0xFFFFFFFF, 0.08f * a), ColorUtil.applyAlpha(0xFFFFFFFF, 0.0f),
                ColorUtil.applyAlpha(0xFFFFFFFF, 0.0f), ColorUtil.applyAlpha(0xFFFFFFFF, 0.08f * a));
        RenderUtil.drawRoundedBorder(m, x, y, w, h, r, 0.3f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f * a));
    }

    /** Мягкая подсветка "выбранного" поверх стекла (наведение, активный элемент). */
    public static void highlight(MatrixStack m, float x, float y, float w, float h, float r, int accent, float k) {
        if (k <= 0.01f) return;
        RenderUtil.drawRoundedRect(m, x, y, w, h, r, ColorUtil.applyAlpha(0xFFFFFFFF, 0.07f * k));
        RenderUtil.rectRGB(m, x, y, w, h, r,
                ColorUtil.applyAlpha(accent, 0.18f * k), ColorUtil.applyAlpha(accent, 0.06f * k),
                ColorUtil.applyAlpha(accent, 0.02f * k), ColorUtil.applyAlpha(accent, 0.10f * k));
    }

    /** Цвета текста на стекле (как "vibrancy" в iOS). */
    public static final int TEXT = 0xFFF5F5F7, TEXT_SECONDARY = 0xFF9A9AA3, TEXT_TERTIARY = 0xFF6B6B74;
}
