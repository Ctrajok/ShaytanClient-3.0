package ctr.Shaytan.util.render;

import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.util.color.ColorUtil;
import net.minecraft.client.util.math.MatrixStack;

/**
 * Иконки HUD (images/hud/icons/{line,duo,bold}/имя.png, исходники — tools/icons/make_hud_icons.py).
 * Стиль, цвет и подложка общие для всех панелей и задаются в модуле HUD.
 *
 * Имена: potion cooldown staff keybinds arraylist inventory checker pin compass pulse signal speed
 * durability neuro target armor eye bell clock monitor cube heart sword user lock star bolt layers
 */
public final class HudIcons {
    private HudIcons() {
    }

    /** "Линии", "Дуотон", "Жирные" */
    public static String style = "Линии";
    /** "Белый", "Тема" */
    public static String color = "Белый";
    /** мягкая плитка цвета темы под иконкой */
    public static boolean tile = false;

    public static String path(String name) {
        String dir = switch (style) {
            case "Дуотон" -> "duo";
            case "Жирные" -> "bold";
            default -> "line";
        };
        return "images/hud/icons/" + dir + "/" + name + ".png";
    }

    public static int tint(float alpha) {
        if ("Тема".equals(color)) {
            int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
            return ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.35f) | 0xFF000000, alpha);
        }
        return ColorUtil.applyAlpha(0xFFFFFFFF, 0.92f * alpha);
    }

    /** Иконка размером size в точке (x, y) — левый верхний угол; с подложкой, если она включена. */
    public static void draw(MatrixStack m, String name, float x, float y, float size, float alpha) {
        sync();
        draw(m, name, x, y, size, alpha, tile);
    }

    public static void draw(MatrixStack m, String name, float x, float y, float size, float alpha, boolean withTile) {
        if (withTile) {
            float pad = size * 0.32f;
            int c1 = ColorUtil.getColorStyle(30) | 0xFF000000, c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
            float r = (size + pad * 2) * 0.32f;
            RenderUtil.rectRGB(m, x - pad, y - pad, size + pad * 2, size + pad * 2, r,
                    ColorUtil.applyAlpha(c1, 0.34f * alpha), ColorUtil.applyAlpha(c1, 0.22f * alpha),
                    ColorUtil.applyAlpha(c2, 0.22f * alpha), ColorUtil.applyAlpha(c2, 0.34f * alpha));
            RenderUtil.drawRoundedBorder(m, x - pad, y - pad, size + pad * 2, size + pad * 2, r, 0.4f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f * alpha));
        }
        RenderUtil.drawTexture(m, path(name), x, y, size, size, 0, tint(alpha));
    }

    /** Подтянуть настройки из модуля HUD (зовётся каждый кадр — дёшево). */
    public static void sync() {
        if (Manager.FUNCTION_MANAGER == null || Manager.FUNCTION_MANAGER.hud == null) return;
        var h = Manager.FUNCTION_MANAGER.hud;
        style = h.iconStyle.get();
        color = h.iconColor.get();
        tile = h.iconTile.get();
    }
}
