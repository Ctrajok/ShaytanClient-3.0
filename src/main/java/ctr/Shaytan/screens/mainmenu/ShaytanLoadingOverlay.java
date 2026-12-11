package ctr.Shaytan.screens.mainmenu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.providers.ResourceProvider;

/**
 * Экран загрузки ShaytanClient (старт игры, перезагрузка ресурсов, серверные ресурспаки).
 *
 * ВАЖНО: пока resource reload не завершён, нельзя трогать лениво
 * загружаемые шейдеры (наши core-шейдеры, ванильный rendertype_text):
 * неудачная загрузка кэшируется как Optional.empty() навсегда и
 * ломает всю сессию. Поэтому основа экрана собрана только из безопасных
 * примитивов (context.fill и текстуры — так же рисует и ванильный оверлей),
 * а шейдерный фон, свечение и текст лишь плавно "проявляются" поверх, когда
 * шейдеры доступны. Вёрстка на обеих стадиях одинаковая — экран не прыгает.
 */
public final class ShaytanLoadingOverlay {

    private ShaytanLoadingOverlay() {
    }

    private static final Identifier WORDMARK = Identifier.of("shaytanclient", "textures/gui/wordmark.png");
    private static final int WORDMARK_W = 1076, WORDMARK_H = 176;
    private static final Identifier WORDMARK_SUB = Identifier.of("shaytanclient", "textures/gui/wordmark_sub.png");
    private static final int SUB_W = 560, SUB_H = 64;

    private static final int BG = 0xFF0B0C11;

    // Сглаженный прогресс (ванильный дёргается на старте)
    private static float smoothProgress = 0f;
    private static long lastFrameNanos = 0L;
    // Проявление "богатого" слоя (шейдеры/текст), 0..1
    private static float richFade = 0f;
    // Кастомные шейдеры доступны (latch: один раз true — навсегда)
    private static boolean shadersReady = false;

    /**
     * Проверка доступности кастомных core-шейдеров.
     * Вызывать ТОЛЬКО когда reload завершён — иначе возможен "poison"
     * кэша шейдеров (Optional.empty) на всю сессию.
     */
    public static boolean shadersReadyForLegacyUse() {
        return shadersReady;
    }

    public static void onReloadFinished() {
        if (shadersReady) return;
        try {
            shadersReady = RenderSystem.setShader(ResourceProvider.RECTANGLE_SHADER_KEY) != null;
        } catch (Throwable t) {
            shadersReady = false;
        }
    }

    /**
     * @param alphaMul  общая прозрачность оверлея (фейды ванильного SplashOverlay)
     * @param fadingOut true — экран уже уходит и под ним виден следующий экран: фон гасим линейно
     */
    public static void render(DrawContext context, float rawProgress, float alphaMul, boolean reloadDone, boolean fadingOut) {
        float alpha = MathHelper.clamp(alphaMul, 0f, 1f);
        if (alpha <= 0.003f) return;

        if (reloadDone) {
            onReloadFinished();
        }

        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();
        long now = System.currentTimeMillis();
        float dt = frameDelta();

        smoothProgress += (rawProgress - smoothProgress) * Math.min(1f, dt * 9f);
        if (Math.abs(rawProgress - smoothProgress) < 0.001f) smoothProgress = rawProgress;
        richFade = shadersReady ? Math.min(1f, richFade + dt * 2.2f) : 0f;

        // Фон становится непрозрачным быстрее, чем появляется содержимое (на проявлении),
        // а на уходе гаснет линейно, открывая следующий экран
        float bgAlpha = fadingOut ? alpha : Math.min(1f, alpha * 1.6f);
        context.fill(0, 0, width, height, ColorUtil.applyAlpha(BG, bgAlpha));

        float rich = richFade;
        if (rich > 0.01f) {
            context.draw();
            MatrixStack m = context.getMatrices();
            float t = (now % 3_600_000L) / 1000f;
            boolean flow = RenderUtil.drawFlow(m, 0, 0, width, height, t,
                    MenuStyle.accent1(), MenuStyle.accent2(), ColorUtil.getColorStyle(260) | 0xFF000000,
                    0.5f, 0.5f, 0.75f, bgAlpha * rich);
            if (flow) {
                RenderUtil.drawVignette(m, -width * 0.04f, -height * 0.04f, width * 1.08f, height * 1.08f, 0.7f, 0.5f, 0.55f * bgAlpha * rich);
                RenderUtil.drawGrain(m, 0, 0, width, height, 0, 0.05f, 0.07f * bgAlpha * rich);
            }
        }

        drawCenter(context, width, height, now, alpha, rich);
    }

    private static float frameDelta() {
        long nowNanos = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016f : Math.min(0.25f, (nowNanos - lastFrameNanos) / 1_000_000_000f);
        lastFrameNanos = nowNanos;
        return dt;
    }

    private static void drawCenter(DrawContext context, int width, int height, long now, float alpha, float rich) {
        float progress = MathHelper.clamp(smoothProgress, 0f, 1f);
        int c1 = MenuStyle.accent1();
        int c2 = MenuStyle.accent2();

        float wmW = Math.min(width * 0.46f, 290f);
        float wmH = wmW * WORDMARK_H / WORDMARK_W;
        float wmX = (width - wmW) / 2f;
        float logoSize = Math.min(height * 0.22f, wmW * 0.42f);
        float wmY = height * 0.47f - wmH / 2f + logoSize * 0.35f;

        // мягкое дыхание вордмарка
        float breathe = 0.86f + 0.14f * MathHelper.sin((now % 100_000L) / 1000f * 1.6f);

        if (rich > 0.01f) {
            context.draw();
            RenderUtil.drawGlow(context.getMatrices(), wmX + wmW * 0.08f, wmY + wmH * 0.3f, wmW * 0.84f, wmH * 0.4f, wmH * 0.2f,
                    wmH * 0.9f, ColorUtil.applyAlpha(c1, 0.20f * rich * alpha), ColorUtil.applyAlpha(c2, 0.20f * rich * alpha));
        }
        // логотип над надписью — в цветах темы, со свечением (когда доступны шейдеры) и лёгким "дыханием"
        float ls = logoSize * (0.97f + 0.03f * breathe);
        float lx = (width - ls) / 2f, ly = wmY - logoSize - 12f + (logoSize - ls) / 2f;
        if (rich > 0.01f) {
            context.draw();
            ctr.Shaytan.util.render.ShaytanLogo.draw(context.getMatrices(), lx, ly, ls, alpha, 0.8f * breathe * rich, c1, c2);
        } else {
            drawTex(context, ctr.Shaytan.util.render.ShaytanLogo.MASK_512, lx, ly, ls, ls, 512, 512,
                    ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.15f) | 0xFF000000, alpha));
        }
        drawTex(context, WORDMARK, wmX, wmY, wmW, wmH, WORDMARK_W, WORDMARK_H, ColorUtil.applyAlpha(0xFFFFFFFF, alpha * breathe));

        float subW = wmW * 0.34f;
        float subH = subW * SUB_H / SUB_W;
        drawTex(context, WORDMARK_SUB, (width - subW) / 2f, wmY + wmH + 9f, subW, subH, SUB_W, SUB_H, ColorUtil.applyAlpha(0xFFFFFFFF, 0.5f * alpha));

        // ---------- Прогресс: тонкая линия с градиентом, бегущим бликом и "головой"
        float barW = wmW;
        float barX = (width - barW) / 2f;
        float barY = wmY + wmH + subH + 30f;
        int bx = Math.round(barX), by = Math.round(barY), bw = Math.round(barW);
        int barH = 2;

        context.fill(bx, by, bx + bw, by + barH, ColorUtil.applyAlpha(0xFFFFFFFF, 0.09f * alpha));

        int fillW = Math.round(bw * progress);
        if (fillW > 0) {
            int slices = Math.max(1, Math.min(48, fillW / 3));
            for (int i = 0; i < slices; i++) {
                int sx = bx + fillW * i / slices;
                int ex = bx + fillW * (i + 1) / slices;
                if (ex <= sx) continue;
                float pos = (sx - bx) / (float) Math.max(1, bw);
                context.fill(sx, by, ex, by + barH, ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, c2, pos), alpha));
            }
            // голова прогресса
            context.fill(bx + fillW - 2, by - 2, bx + fillW, by + barH + 2, ColorUtil.applyAlpha(0xFFFFFFFF, 0.9f * alpha));
            if (rich > 0.01f) {
                context.draw();
                RenderUtil.drawGlow(context.getMatrices(), bx, by, fillW, barH, 1f, 5f,
                        ColorUtil.applyAlpha(c1, 0.45f * rich * alpha), ColorUtil.applyAlpha(c2, 0.45f * rich * alpha));
            }
        }

        // бегущий блик по всей дорожке — видно, что загрузка идёт, даже если прогресс стоит
        float sweep = (now % 1800L) / 1800f;
        int shineW = Math.max(12, bw / 6);
        int shineX = bx + Math.round((bw + shineW) * sweep) - shineW;
        int s0 = Math.max(bx, shineX), s1 = Math.min(bx + bw, shineX + shineW);
        if (s1 > s0) {
            for (int i = s0; i < s1; i += 2) {
                float k = 1f - Math.abs(((i - shineX) / (float) shineW) * 2f - 1f);
                context.fill(i, by, Math.min(s1, i + 2), by + barH, ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f * k * alpha));
            }
        }

        // ---------- Текст — только когда шейдеры шрифтов доступны
        if (rich > 0.01f) {
            context.draw();
            MatrixStack m = context.getMatrices();
            RenderFonts f = font(FontUtils.sf_medium, 13);
            if (f != null) {
                float ta = rich * alpha;
                String status = statusText(progress) + dots(now);
                f.drawLeftAligned(m, status, barX, barY + 9f, ColorUtil.applyAlpha(0xFFE6E7EE, 0.65f * ta));
                String percent = Math.round(progress * 100f) + "%";
                f.drawLeftAligned(m, percent, barX + barW - f.getWidth(percent), barY + 9f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.85f * ta));

                RenderFonts small = font(FontUtils.sf_medium, 11);
                if (small != null && height > 200) {
                    String foot = "Minecraft 1.21.4  ·  Fabric";
                    small.drawLeftAligned(m, foot, (width - small.getWidth(foot)) / 2f, height - 20f, ColorUtil.applyAlpha(0xFFA9AEBB, 0.5f * ta));
                }
            }
        }
    }

    /** Текстура с дробными координатами и размером — через матрицу. Безопасно во время релоада. */
    private static void drawTex(DrawContext context, Identifier id, float x, float y, float w, float h, int texW, int texH, int color) {
        try {
            MatrixStack m = context.getMatrices();
            m.push();
            m.translate(x, y, 0f);
            m.scale(w / texW, h / texH, 1f);
            context.drawTexture(RenderLayer::getGuiTextured, id, 0, 0, 0f, 0f, texW, texH, texW, texH, color);
            m.pop();
        } catch (Throwable ignored) {
            // нет текстуры — просто пропускаем
        }
    }

    /** Запасной фон без нашего шейдера: несколько размытых цветных облаков. */
    public static void drawAuroraBackground(MatrixStack matrices, int width, int height, float time, float alpha) {
        float minDim = Math.min(width, height);
        drawBlob(matrices, width, height, minDim * 0.95f,
                width * (0.5f + 0.34f * MathHelper.sin(time * 0.19f)),
                height * (0.30f + 0.15f * MathHelper.cos(time * 0.16f)),
                ColorUtil.getColorStyle(20), 0.42f * alpha);
        drawBlob(matrices, width, height, minDim * 1.05f,
                width * (0.5f - 0.36f * MathHelper.sin(time * 0.13f + 2.1f)),
                height * (0.72f + 0.14f * MathHelper.sin(time * 0.17f + 1.2f)),
                ColorUtil.getColorStyle(150), 0.34f * alpha);
        drawBlob(matrices, width, height, minDim * 0.75f,
                width * (0.5f + 0.28f * MathHelper.cos(time * 0.11f + 4.0f)),
                height * (0.5f + 0.24f * MathHelper.sin(time * 0.14f + 3.1f)),
                ColorUtil.getColorStyle(260), 0.30f * alpha);
        RenderUtil.invalidateBlurCache();
        RenderUtil.drawBlur(matrices, 0, 0, width, height, 0, 26f, -1);
    }

    private static void drawBlob(MatrixStack matrices, int width, int height, float size, float cx, float cy, int color, float alpha) {
        float x = cx - size / 2f;
        float y = cy - size / 2f;
        x = MathHelper.clamp(x, -size * 0.25f, width - size * 0.75f);
        y = MathHelper.clamp(y, -size * 0.25f, height - size * 0.75f);
        RenderUtil.drawRoundedRect(matrices, x, y, size, size, size / 2f, ColorUtil.applyAlpha(color, alpha));
    }

    private static String statusText(float progress) {
        if (progress < 0.3f) return "Инициализация клиента";
        if (progress < 0.6f) return "Загрузка ресурсов";
        if (progress < 0.9f) return "Подготовка интерфейса";
        return "Почти готово";
    }

    private static String dots(long now) {
        int count = (int) ((now / 400L) % 4);
        return ".".repeat(count);
    }

    private static RenderFonts font(RenderFonts[] array, int size) {
        if (array == null) return null;
        int clamped = MathHelper.clamp(size, 1, array.length - 1);
        return array[clamped];
    }
}
