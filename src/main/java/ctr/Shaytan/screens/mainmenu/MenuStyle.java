package ctr.Shaytan.screens.mainmenu;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

/**
 * Единый стиль меню клиента: анимированный фон и кнопки.
 * Используется главным экраном и подменяет оформление ванильных экранов
 * (сетевая игра, одиночная игра, настройки и т.д.) через миксины.
 */
public final class MenuStyle {
    private MenuStyle() {
    }

    private static final long START = System.currentTimeMillis();

    /** Можно ли рисовать нашими шейдерами (после завершения загрузки ресурсов). */
    public static boolean ready() {
        return !ClientManager.legitMode && ShaytanLoadingOverlay.shadersReadyForLegacyUse();
    }

    public static float time() {
        return ((System.currentTimeMillis() - START) % 3_600_000L) / 1000f;
    }

    public static int accent1() {
        return ColorUtil.getColorStyle(30) | 0xFF000000;
    }

    public static int accent2() {
        return ColorUtil.getColorStyle(150) | 0xFF000000;
    }

    /**
     * Фирменный фон: тёмная база, дрейфующие цветные облака темы, частицы, виньетка и зерно.
     *
     * @param dim дополнительное затемнение 0..1 (для экранов со списками и текстом)
     */
    public static void drawBackground(DrawContext ctx, int width, int height, float dim) {
        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        float t = time();
        updateMouse();

        RenderUtil.drawRoundedRect(m, -2, -2, width + 4, height + 4, 0, 0xFF0B0C11);
        // фон — картинка клиента, перекрашенная под тему; если вдруг недоступна — запасные волны
        boolean menuBg = RenderUtil.drawMenuImage(m, -2, -2, width + 4, height + 4, t, accent1(), accent2(), mouseX, mouseY, 1f);
        boolean flow = menuBg || RenderUtil.drawFlow(m, -2, -2, width + 4, height + 4, t,
                accent1(), accent2(), ColorUtil.getColorStyle(260) | 0xFF000000, mouseX, mouseY, 1.3f, 1f);
        if (!flow) {
            // Шейдер фона недоступен — старые мягкие облака
            ShaytanLoadingOverlay.drawAuroraBackground(m, width, height, t, 1f);
        }

        drawCursorLight(m, width, height);

        // у нового фона своя виньетка и дизеринг — зерно сверху делало его "грязным"
        if (!menuBg) {
            RenderUtil.drawVignette(m, -width * 0.04f, -height * 0.04f, width * 1.08f, height * 1.08f, 0.75f, 0.5f, 0.50f);
        }

        if (dim > 0.005f) {
            RenderUtil.drawRoundedRect(m, -2, -2, width + 4, height + 4, 0, ColorUtil.applyAlpha(0xFF07080C, MathHelper.clamp(dim, 0f, 1f)));
        }
    }

    // Сглаженная позиция мыши 0..1 — лёгкий параллакс фона
    private static float mouseX = 0.5f, mouseY = 0.5f;
    private static float mousePxX = -1000f, mousePxY = -1000f;
    private static boolean mouseWasDown = false;
    private static final java.util.List<float[]> ripples = new java.util.ArrayList<>();
    private static long lastMouseNanos = 0L;

    private static void updateMouse() {
        MinecraftClient mc = MinecraftClient.getInstance();
        float tx = 0.5f, ty = 0.5f;
        try {
            int ww = mc.getWindow().getWidth(), wh = mc.getWindow().getHeight();
            if (ww > 0 && wh > 0) {
                tx = MathHelper.clamp((float) (mc.mouse.getX() / ww), 0f, 1f);
                ty = MathHelper.clamp((float) (mc.mouse.getY() / wh), 0f, 1f);
            }
        } catch (Throwable ignored) {
        }
        try {
            double sf = mc.getWindow().getScaleFactor();
            mousePxX = (float) (mc.mouse.getX() / sf);
            mousePxY = (float) (mc.mouse.getY() / sf);
            boolean down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
            if (down && !mouseWasDown) {
                ripples.add(new float[]{mousePxX, mousePxY, time()});
                if (ripples.size() > 8) ripples.remove(0);
            }
            mouseWasDown = down;
        } catch (Throwable ignored) {
        }
        long now = System.nanoTime();
        float dt = lastMouseNanos == 0L ? 1f : Math.min(0.1f, (now - lastMouseNanos) / 1_000_000_000f);
        lastMouseNanos = now;
        float k = 1f - (float) Math.exp(-2.5f * dt);
        mouseX += (tx - mouseX) * k;
        mouseY += (ty - mouseY) * k;
    }

    /** Мягкое пятно света за курсором. */
    private static void drawCursorLight(MatrixStack m, int width, int height) {
        if (mousePxX < -100) return;
        float r = Math.min(width, height) * 0.22f;
        RenderUtil.drawShadow(m, mousePxX - 2, mousePxY - 2, 4, 4, 2, r, ColorUtil.applyAlpha(accent1(), 0.10f));
    }

    /** Расходящиеся кольца в месте клика. */
    private static void drawRipples(MatrixStack m) {
        float now = time();
        ripples.removeIf(r -> now - r[2] > 0.9f || now < r[2]);
        for (float[] r : ripples) {
            float p = (now - r[2]) / 0.9f;
            float e = 1f - (1f - p) * (1f - p) * (1f - p);
            float d = 8f + e * 70f;
            float a = (1f - p) * 0.7f;
            RenderUtil.drawCircleBorder(m, r[0], r[1], d, 1.2f, ColorUtil.applyAlpha(ColorUtil.interpolateColor(accent1(), accent2(), p), a));
            if (p < 0.4f) RenderUtil.drawShadow(m, r[0] - 2, r[1] - 2, 4, 4, 2, 14f * (1 - p), ColorUtil.applyAlpha(accent1(), 0.3f * (1 - p / 0.4f)));
        }
    }

    /** Тонкая линия любой толщины (четырёхугольник). */
    public static void line(MatrixStack m, float x1, float y1, float x2, float y2, float w, int color) {
        float dx = x2 - x1, dy = y2 - y1;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < 0.01f) return;
        float nx = -dy / l * w / 2f, ny = dx / l * w / 2f;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        com.mojang.blaze3d.systems.RenderSystem.setShader(net.minecraft.client.gl.ShaderProgramKeys.POSITION_COLOR);
        org.joml.Matrix4f mat = m.peek().getPositionMatrix();
        net.minecraft.client.render.BufferBuilder b = ctr.Shaytan.manager.IMinecraft.tessellator().begin(
                net.minecraft.client.render.VertexFormat.DrawMode.QUADS, net.minecraft.client.render.VertexFormats.POSITION_COLOR);
        b.vertex(mat, x1 + nx, y1 + ny, 0).color(color);
        b.vertex(mat, x2 + nx, y2 + ny, 0).color(color);
        b.vertex(mat, x2 - nx, y2 - ny, 0).color(color);
        b.vertex(mat, x1 - nx, y1 - ny, 0).color(color);
        RenderUtil.render3D.endBuilding(b);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    private static float frac(float v) {
        return v - MathHelper.floor(v);
    }

    /**
     * Кнопка в стиле клиента.
     *
     * @param hover 0..1 плавный прогресс наведения
     */
    public static void drawButton(DrawContext ctx, float x, float y, float w, float h, float hover, boolean active, boolean focused, float alpha) {
        drawButton(ctx, x, y, w, h, hover, 0f, active, focused, alpha);
    }

    /**
     * Кнопка в стиле клиента — Liquid Glass: вся кнопка одна стеклянная линза (преломление и тонкая
     * дисперсия только на фаске вдоль кромки, центр почти прозрачный), острый блик 1-1.5 px по контуру
     * ловит сторона к курсору и противоположная грань. При наведении кнопка плавно приподнимается и
     * увеличивается до 1.03, преломление и блик становятся сильнее; при нажатии — чуть проседает.
     * Никаких свечений-рамок и пятен.
     *
     * @param hover 0..1 плавный прогресс наведения
     * @param press 0..1 плавный прогресс нажатия
     */
    public static void drawButton(DrawContext ctx, float x, float y, float w, float h, float hover, float press, boolean active, boolean focused, float alpha) {
        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        float a = MathHelper.clamp(alpha, 0f, 1f) * (active ? 1f : 0.55f);
        if (a <= 0.01f) return;
        hover = active ? MathHelper.clamp(hover, 0f, 1f) : 0f;
        press = active ? MathHelper.clamp(press, 0f, 1f) : 0f;
        float ease = hover * hover * (3f - 2f * hover); // smoothstep — без рывка в начале и в конце
        float[] light = lens(x, y, w, h, ease > 0.01f);

        // подъём и масштаб 1.00 -> 1.03 при наведении, лёгкое проседание при нажатии
        float sc = 1f + 0.03f * ease - 0.02f * press;
        float cx = x + w / 2f, cy = y + h / 2f - ease * 1.0f + press * 0.6f;
        float nw = w * sc, nh = h * sc;
        float nx = cx - nw / 2f, ny = cy - nh / 2f;
        float r = Math.min(10f, nh * 0.5f);

        // глубина: мягкая тёмная тень, без цветного свечения
        RenderUtil.drawShadow(m, nx, ny + 2f + ease * 1.5f, nw, nh, r, 7f + 4f * ease, ColorUtil.applyAlpha(0xFF000000, (0.22f + 0.10f * ease) * a));
        // курсор относительно угла увеличенной плашки
        boolean liquid = liquid(m, nx, ny, nw, nh, r, light[0] + (x - nx), light[1] + (y - ny), ease, press, 0.38f, a);
        if (!liquid) {
            ctr.Shaytan.util.render.GlassUI.panel(m, nx, ny, nw, nh, r, 1f, a);
        }
        if (focused) {
            RenderUtil.drawRoundedBorder(m, nx - 1.5f, ny - 1.5f, nw + 3f, nh + 3f, r + 1.5f, 0.3f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.55f * a));
        }
    }

    /**
     * Liquid Glass одной плашкой (пункты меню, карточки, кнопки).
     *
     * @param lightX,lightY курсор относительно угла плашки (единицы GUI) — откуда падает блик
     * @param tint          плотность тёмной тонировки 0..1 (больше — читаемее текст поверх)
     * @return false — шейдер недоступен
     */
    public static boolean liquid(MatrixStack m, float x, float y, float w, float h, float r, float lightX, float lightY,
                                 float hover, float press, float tint, float alpha) {
        return RenderUtil.drawLiquidGlass(m, x, y, w, h, r, lightX, lightY, hover, press,
                ctr.Shaytan.util.render.GlassUI.TINT, tint, accent1(), alpha);
    }

    // Сглаженное положение курсора для каждой кнопки: блик на кромке плавно "переливается" за курсором
    private static final class LensState {
        float x, y;
        long last;
    }

    private static final java.util.Map<Long, LensState> LENSES = new java.util.HashMap<>();
    private static long lensSweep = 0L;

    /**
     * Сглаженное положение курсора относительно угла плашки x,y,w,h — по нему стекло решает, какая
     * сторона кромки ловит блик. Без наведения точка остаётся на месте и блик гаснет вместе с hover.
     */
    public static float[] lens(float x, float y, float w, float h, boolean hovered) {
        long key = (((long) Math.round(x)) << 42) ^ (((long) Math.round(y)) << 21) ^ ((long) Math.round(w) * 31L + Math.round(h));
        long now = System.nanoTime();
        float mx = cursorX() - x;
        float my = cursorY() - y;
        LensState st = LENSES.computeIfAbsent(key, k -> {
            LensState n = new LensState();
            n.x = mx;
            n.y = my;
            return n;
        });
        float dt = st.last == 0L ? 1f : Math.min(1f, (now - st.last) / 1_000_000_000f);
        st.last = now;
        if (hovered) {
            if (dt > 0.09f) { // плашку не рисовали — капля появляется сразу под курсором
                st.x = mx;
                st.y = my;
            } else {
                float k = 1f - (float) Math.exp(-16f * dt);
                st.x += (mx - st.x) * k;
                st.y += (my - st.y) * k;
            }
        }
        // чистим давно не рисованные плашки (экран сменился)
        if (now - lensSweep > 5_000_000_000L) {
            lensSweep = now;
            LENSES.values().removeIf(v -> now - v.last > 3_000_000_000L);
        }
        return new float[]{st.x, st.y};
    }

    /** Курсор в координатах GUI (scaled). */
    public static float cursorX() {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            return (float) (mc.mouse.getX() / mc.getWindow().getScaleFactor());
        } catch (Throwable t) {
            return -1000f;
        }
    }

    /** Курсор в координатах GUI (scaled), по вертикали. */
    public static float cursorY() {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            return (float) (mc.mouse.getY() / mc.getWindow().getScaleFactor());
        } catch (Throwable t) {
            return -1000f;
        }
    }

    /** Зажата ли сейчас левая кнопка мыши. */
    public static boolean mouseDown() {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            return org.lwjgl.glfw.GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Диагональный блик, пробегающий по прямоугольнику раз в ~1.6 сек. */
    public static void shimmer(MatrixStack m, float x, float y, float w, float h, float r, float alpha) {
        float p = (time() % 1.6f) / 1.6f;
        float bw = Math.max(18f, w * 0.18f);
        float bx = x - bw + (w + bw * 2) * p;
        float l = Math.max(x, bx), rr = Math.min(x + w, bx + bw);
        if (rr - l < 1f) return;
        float mid = bx + bw / 2f;
        int c = ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f * alpha), clear = 0x00FFFFFF;
        if (mid > l) RenderUtil.rectRGB(m, l, y + 1, Math.min(mid, rr) - l, h - 2, 0f, clear, clear, c, c);
        if (rr > mid) RenderUtil.rectRGB(m, Math.max(mid, l), y + 1, rr - Math.max(mid, l), h - 2, 0f, c, c, clear, clear);
    }

    /** Умеет ли наш шрифт отрисовать эту строку (латиница, кириллица, базовая пунктуация). */
    public static boolean canRender(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x20) return false;
            if (c <= 0x7E) continue;
            if (c >= 0x00A0 && c <= 0x00FF) continue;
            if (c >= 0x0400 && c <= 0x04FF) continue;
            if (c == 0x2026 || c == 0x2014 || c == 0x2013 || c == 0x2192 || c == 0x2190 || c == 0x2116 || c == 0x00D7) continue;
            return false;
        }
        return true;
    }

    public static RenderFonts font(int size) {
        RenderFonts[] arr = FontUtils.sf_medium;
        if (arr == null) return null;
        return arr[MathHelper.clamp(size, 1, arr.length - 1)];
    }

    /**
     * Подпись кнопки нашим шрифтом по центру. Возвращает false, если строку
     * нашим шрифтом нарисовать нельзя — тогда вызывающий рисует ванильным.
     */
    public static boolean drawButtonText(DrawContext ctx, Text message, float x, float y, float w, float h, boolean active, float alpha) {
        if (message == null) return true;
        String text = message.getString();
        if (text.isEmpty()) return true;
        RenderFonts font = font(h <= 16 ? 13 : 15);
        if (font == null || !canRender(text)) return false;

        MatrixStack m = ctx.getMatrices();
        float maxW = w - 8f;
        float tw = font.getWidth(text);
        if (tw > maxW) {
            // не помещается — обрезаем с многоточием
            String cut = text;
            while (cut.length() > 1 && font.getWidth(cut + "...") > maxW) cut = cut.substring(0, cut.length() - 1);
            text = cut + "...";
            tw = font.getWidth(text);
        }
        int color = ColorUtil.applyAlpha(active ? 0xFFF4F5F7 : 0xFFA0A4AE, MathHelper.clamp(alpha, 0f, 1f));
        font.drawLeftAligned(m, text, x + (w - tw) / 2f, y + (h - font.getHeight()) / 2f + 0.5f, color);
        return true;
    }

    public static MinecraftClient mc() {
        return MinecraftClient.getInstance();
    }
}
