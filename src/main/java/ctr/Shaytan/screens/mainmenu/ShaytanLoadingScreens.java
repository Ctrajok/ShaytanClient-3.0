package ctr.Shaytan.screens.mainmenu;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Drawable;
import net.minecraft.client.gui.screen.DownloadingTerrainScreen;
import net.minecraft.client.gui.screen.MessageScreen;
import net.minecraft.client.gui.screen.ProgressScreen;
import net.minecraft.client.gui.screen.ReconfiguringScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.world.LevelLoadingScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.server.WorldGenerationProgressTracker;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.mixin.iface.ConnectScreenAccessor;
import ctr.Shaytan.mixin.iface.LevelLoadingScreenAccessor;
import ctr.Shaytan.mixin.iface.ProgressScreenAccessor;
import ctr.Shaytan.mixin.iface.ScreenAccessor;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

/**
 * Единый экран ожидания клиента для ванильных "загрузочных" экранов:
 * подключение, загрузка местности, генерация мира, сохранение, переподключение.
 */
public final class ShaytanLoadingScreens {
    private ShaytanLoadingScreens() {
    }

    private static Screen lastScreen;
    private static long shownAt;
    private static float shownProgress;

    /** @return true, если экран нарисован нами и ванильную отрисовку нужно пропустить */
    public static boolean render(Screen screen, DrawContext context, int mouseX, int mouseY, float delta) {
        String title;
        String sub = "";
        float progress = -1f;

        if (screen instanceof ConnectScreen) {
            title = "Подключение";
            Text status = ((ConnectScreenAccessor) screen).shaytan$getStatus();
            sub = status != null ? status.getString() : "";
        } else if (screen instanceof DownloadingTerrainScreen) {
            title = "Загрузка мира";
            sub = "Получаем местность от сервера";
        } else if (screen instanceof LevelLoadingScreen) {
            title = "Генерация мира";
            WorldGenerationProgressTracker tracker = ((LevelLoadingScreenAccessor) screen).shaytan$getProgressProvider();
            if (tracker != null) progress = MathHelper.clamp(tracker.getProgressPercentage(), 0, 100) / 100f;
            sub = "Готовим чанки вокруг спавна";
        } else if (screen instanceof ProgressScreen) {
            ProgressScreenAccessor acc = (ProgressScreenAccessor) screen;
            Text t = acc.shaytan$getTitle();
            Text task = acc.shaytan$getTask();
            title = t != null && !t.getString().isEmpty() ? t.getString() : "Загрузка";
            sub = task != null ? task.getString() : "";
            int p = acc.shaytan$getProgress();
            if (p > 0) progress = MathHelper.clamp(p, 0, 100) / 100f;
        } else if (screen instanceof ReconfiguringScreen || screen instanceof MessageScreen) {
            title = screen.getTitle().getString();
        } else {
            return false;
        }

        if (!MenuStyle.ready() || !MenuStyle.canRender(title)) return false;
        if (!sub.isEmpty() && !MenuStyle.canRender(sub)) sub = "";

        float bottom;
        try {
            bottom = draw(screen, context, title, sub, progress);
        } catch (Throwable t) {
            return false;
        }

        // Кнопки экрана (Отмена / Отключиться) — нашим стилем кнопок, текст-виджеты пропускаем
        for (Drawable d : ((ScreenAccessor) screen).getDrawables()) {
            if (d instanceof ButtonWidget button) {
                // не даём кнопке наехать на наш текст
                int minY = (int) Math.ceil(bottom) + 16;
                if (button.getY() < minY) button.setY(minY);
                d.render(context, mouseX, mouseY, delta);
            }
        }
        return true;
    }

    private static float draw(Screen screen, DrawContext context, String title, String sub, float progress) {
        int width = screen.width;
        int height = screen.height;
        if (screen != lastScreen) {
            // новый экран: фейд содержимого заново, прогресс не откатываем, если он продолжается
            lastScreen = screen;
            shownAt = System.currentTimeMillis();
            if (progress < 0f) shownProgress = 0f;
        }
        long now = System.currentTimeMillis();
        float in = MathHelper.clamp((now - shownAt) / 350f, 0f, 1f);
        in = 1f - (1f - in) * (1f - in);

        MenuStyle.drawBackground(context, width, height, 0.18f);
        context.draw();
        MatrixStack m = context.getMatrices();
        int c1 = MenuStyle.accent1();
        int c2 = MenuStyle.accent2();

        RenderFonts big = font(FontUtils.gilroy_bold, Math.min(64, Math.max(40, height / 7)));
        RenderFonts mid = font(FontUtils.sf_medium, 17);
        RenderFonts small = font(FontUtils.sf_medium, 13);
        if (big == null || mid == null || small == null) return height * 0.5f;

        float cy = height * 0.38f;
        float lift = (1f - in) * 8f;

        // вордмарк с разрядкой
        String wm = "SHAYTAN";
        float spacing = 3f;
        float wmW = 0f;
        for (int i = 0; i < wm.length(); i++) wmW += big.getWidth(String.valueOf(wm.charAt(i))) + (i > 0 ? spacing : 0f);
        float wx = (width - wmW) / 2f;
        float wy = cy - big.getHeight() - 14f + lift;
        RenderUtil.drawGlow(m, wx + wmW * 0.1f, wy + big.getHeight() * 0.3f, wmW * 0.8f, big.getHeight() * 0.4f, big.getHeight() * 0.2f,
                big.getHeight() * 0.8f, ColorUtil.applyAlpha(c1, 0.18f * in), ColorUtil.applyAlpha(c2, 0.18f * in));
        float t = MenuStyle.time();
        for (int i = 0; i < wm.length(); i++) {
            String ch = String.valueOf(wm.charAt(i));
            float pos = i / (float) (wm.length() - 1);
            int col = ColorUtil.interpolateColor(c1, c2, 0.5f + 0.5f * MathHelper.sin(t * 1.1f + pos * 2.4f));
            col = ColorUtil.interpolateColor(col, 0xFFFFFFFF, 0.35f);
            big.drawLeftAligned(m, ch, wx, wy, ColorUtil.applyAlpha(col, in));
            wx += big.getWidth(ch) + spacing;
        }

        // заголовок этапа
        float ty = cy + 6f + lift;
        mid.drawLeftAligned(m, title, (width - mid.getWidth(title)) / 2f, ty, ColorUtil.applyAlpha(0xFFF4F5F8, 0.95f * in));

        // полоса прогресса
        float barW = Math.min(260f, width * 0.5f);
        float barX = (width - barW) / 2f;
        float barY = ty + mid.getHeight() + 12f;
        float barH = 3f;
        RenderUtil.drawRoundedRect(m, barX, barY, barW, barH, 1.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.09f * in));
        if (progress >= 0f) {
            shownProgress += (progress - shownProgress) * 0.12f;
            float fw = Math.max(barH, barW * MathHelper.clamp(shownProgress, 0f, 1f));
            RenderUtil.drawGlow(m, barX, barY, fw, barH, 1.5f, 5f, ColorUtil.applyAlpha(c1, 0.4f * in), ColorUtil.applyAlpha(c2, 0.4f * in));
            RenderUtil.rectRGB(m, barX, barY, fw, barH, 1.5f,
                    ColorUtil.applyAlpha(c1, in), ColorUtil.applyAlpha(c1, in), ColorUtil.applyAlpha(c2, in), ColorUtil.applyAlpha(c2, in));
            String pct = Math.round(MathHelper.clamp(shownProgress, 0f, 1f) * 100f) + "%";
            small.drawLeftAligned(m, pct, barX + barW - small.getWidth(pct), barY + 8f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.8f * in));
        } else {
            // неопределённый прогресс: сегмент "переливается" туда-обратно с ускорением
            float phase = (now % 1600L) / 1600f;
            float e = phase < 0.5f ? phase * 2f : 2f - phase * 2f;
            e = e * e * (3f - 2f * e);
            float segW = barW * 0.28f;
            float sx = barX + (barW - segW) * e;
            RenderUtil.drawGlow(m, sx, barY, segW, barH, 1.5f, 5f, ColorUtil.applyAlpha(c1, 0.45f * in), ColorUtil.applyAlpha(c2, 0.45f * in));
            RenderUtil.rectRGB(m, sx, barY, segW, barH, 1.5f,
                    ColorUtil.applyAlpha(c1, in), ColorUtil.applyAlpha(c1, in), ColorUtil.applyAlpha(c2, in), ColorUtil.applyAlpha(c2, in));
        }

        if (!sub.isEmpty()) {
            String s = sub;
            float maxW = progress >= 0f ? barW - 36f : Math.max(120f, width - 40f);
            while (s.length() > 4 && small.getWidth(s) > maxW) s = s.substring(0, s.length() - 4) + "...";
            float sx = progress >= 0f ? barX : (width - small.getWidth(s)) / 2f;
            small.drawLeftAligned(m, s, sx, barY + 8f, ColorUtil.applyAlpha(0xFFA9AEBB, 0.8f * in));
        }
        return barY + 8f + small.getHeight();
    }

    private static RenderFonts font(RenderFonts[] arr, int size) {
        if (arr == null) return null;
        return arr[MathHelper.clamp(size, 1, arr.length - 1)];
    }
}
