package ctr.Shaytan.util.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GlUniform;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;

/**
 * Размытие фона для стекла клиента — многопроходный Dual Kawase (Marius Bjørge, ARM, SIGGRAPH 2015;
 * так же размывает фон KWin в KDE Plasma).
 *
 * Раз за кадр: копия кадра → 4 уменьшения вдвое → обратно 4 увеличения. Каждый проход читает текстуру
 * с линейной фильтрацией, поэтому результат гладкий и "кремовый" — без шума, зерна и случайных выборок,
 * которые давали песок на стекле. Получаются две текстуры: средняя (3 уровня) и сильная (4 уровня);
 * обе — в половину разрешения экрана (размытому фону больше и не нужно).
 */
public final class KawaseBlur {
    private KawaseBlur() {
    }

    private static final int LEVELS = 5; // 0 — копия кадра, 1..4 — уменьшенные
    private static final SimpleFramebuffer[] DOWN = new SimpleFramebuffer[LEVELS];
    private static final SimpleFramebuffer[] UP_STRONG = new SimpleFramebuffer[LEVELS];
    private static final SimpleFramebuffer[] UP_MEDIUM = new SimpleFramebuffer[LEVELS];
    private static long bucket = -1L;
    private static boolean broken = false;

    /** Сбросить кэш: следующий запрос заново снимет кадр (например, после затемнения фона). */
    public static void invalidate() {
        bucket = -1L;
    }

    /** Чёткая копия текущего кадра (для преломления у кромки стекла). */
    public static int sharp() {
        ensure();
        return DOWN[0] == null ? 0 : DOWN[0].getColorAttachment();
    }

    /** Сильно размытый кадр (подложка меню, панели). */
    public static int strong() {
        ensure();
        return UP_STRONG[1] == null ? sharp() : UP_STRONG[1].getColorAttachment();
    }

    /** Средне размытый кадр (кнопки, мелкое стекло). */
    public static int medium() {
        ensure();
        return UP_MEDIUM[1] == null ? sharp() : UP_MEDIUM[1].getColorAttachment();
    }

    public static boolean available() {
        return !broken;
    }

    private static void ensure() {
        long b = ClientManager.LAST_RENDER_TICK_MILLIS;
        if (b == 0L) b = System.nanoTime() / 16_000_000L;
        if (b == bucket && DOWN[0] != null) return;
        bucket = b;
        MinecraftClient mc = MinecraftClient.getInstance();
        Framebuffer main = mc.getFramebuffer();
        int w = main.textureWidth, h = main.textureHeight;
        if (w <= 0 || h <= 0) return;
        resize(w, h);
        ctr.Shaytan.util.debug.DevGpuProf.begin("kawase");
        try {
            ensure0(main, w, h);
        } finally {
            ctr.Shaytan.util.debug.DevGpuProf.end("kawase");
        }
    }

    private static void ensure0(Framebuffer main, int w, int h) {
        // 0) копия кадра
        RenderUtil.enableRender();
        RenderSystem.disableBlend();
        DOWN[0].beginWrite(true);
        main.draw(w, h);
        RenderUtil.disableRender();
        if (broken) {
            main.beginWrite(true);
            return;
        }
        try {
            // 1..4) уменьшение
            for (int i = 1; i < LEVELS; i++) pass(ResourceProvider.KAWASE_DOWN_KEY, DOWN[i - 1], DOWN[i], 1.0f);
            // сильное: 4 -> 3 -> 2 -> 1
            pass(ResourceProvider.KAWASE_UP_KEY, DOWN[4], UP_STRONG[3], 1.0f);
            pass(ResourceProvider.KAWASE_UP_KEY, UP_STRONG[3], UP_STRONG[2], 1.0f);
            pass(ResourceProvider.KAWASE_UP_KEY, UP_STRONG[2], UP_STRONG[1], 1.0f);
            // среднее: 3 -> 2 -> 1
            pass(ResourceProvider.KAWASE_UP_KEY, DOWN[3], UP_MEDIUM[2], 1.0f);
            pass(ResourceProvider.KAWASE_UP_KEY, UP_MEDIUM[2], UP_MEDIUM[1], 1.0f);
        } catch (Throwable t) {
            broken = true;
            System.err.println("[Shaytan] размытие Dual Kawase не собралось: " + t);
        } finally {
            main.beginWrite(true);
            RenderSystem.setShaderTexture(0, 0);
        }
    }

    private static void resize(int w, int h) {
        for (int i = 0; i < LEVELS; i++) {
            int lw = Math.max(1, w >> i), lh = Math.max(1, h >> i);
            DOWN[i] = fit(DOWN[i], lw, lh);
            if (i >= 1) {
                UP_STRONG[i] = fit(UP_STRONG[i], lw, lh);
                UP_MEDIUM[i] = fit(UP_MEDIUM[i], lw, lh);
            }
        }
    }

    private static SimpleFramebuffer fit(SimpleFramebuffer fb, int w, int h) {
        if (fb == null) {
            fb = new SimpleFramebuffer(w, h, false);
            fb.setTexFilter(GlConst.GL_LINEAR);
        } else if (fb.textureWidth != w || fb.textureHeight != h) {
            fb.resize(w, h);
            fb.setTexFilter(GlConst.GL_LINEAR);
        }
        return fb;
    }

    private static void pass(net.minecraft.client.gl.ShaderProgramKey key, SimpleFramebuffer src, SimpleFramebuffer dst, float offset) {
        ShaderProgram shader = RenderSystem.setShader(key);
        if (shader == null) throw new IllegalStateException("kawase shader missing");
        dst.beginWrite(true);
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.setShaderTexture(0, src.getColorAttachment());
        GlUniform hp = shader.getUniform("HalfPixel");
        if (hp != null) hp.set(0.5f / src.textureWidth, 0.5f / src.textureHeight);
        GlUniform of = shader.getUniform("Offset");
        if (of != null) of.set(offset);
        BufferBuilder bb = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION);
        bb.vertex(-1f, -1f, 0f);
        bb.vertex(1f, -1f, 0f);
        bb.vertex(1f, 1f, 0f);
        bb.vertex(-1f, 1f, 0f);
        BufferRenderer.drawWithGlobalProgram(bb.end());
        RenderSystem.enableDepthTest();
    }
}
