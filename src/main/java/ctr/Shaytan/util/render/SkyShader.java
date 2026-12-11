package ctr.Shaytan.util.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.render.World;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GlUniform;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Fog;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Свои небеса (модуль World: небо, северное сияние, звёзды). Вместо ванильного купола неба рисуем один квадрат
 * на весь экран, а шейдер по обратной матрице камеры находит, куда смотрит каждый пиксель.
 * Солнце, луна, звёзды и зарево заката рисуются поверх ванилью.
 */
public final class SkyShader {
    private static boolean broken = false;
    private static final long START = System.currentTimeMillis();
    private static float animTime = 0f;
    private static long lastFrame = 0L;

    private SkyShader() {
    }

    /** @return true — небо нарисовано целиком, ванильное не нужно */
    public static boolean render(float r, float g, float b) {
        World w = module();
        if (w == null || !w.isSkyShaderActive()) return false;
        return draw(w, r, g, b, false, false);
    }

    /** Небо Энда: вместо тёмной текстуры — наш шейдер (всегда "ночь", сияние и звёзды). */
    public static boolean renderEnd() {
        World w = module();
        if (w == null || !w.isEndSkyActive()) return false;
        return draw(w, 0.035f, 0.02f, 0.07f, false, true);
    }

    /** Ванильное небо уже нарисовано — добавляем сверху сияние и свои звёзды. */
    public static void renderOverlay(float r, float g, float b) {
        World w = module();
        if (w == null || !w.isSkyOverlayActive()) return;
        draw(w, r, g, b, true, false);
    }

    /** Свои звёзды (или "Скрыть") — ванильные не рисуем. */
    public static boolean hideVanillaStars() {
        World w = module();
        return w != null && !broken && w.customStars() && MinecraftClient.getInstance().world != null;
    }

    private static boolean errorLogged = false;
    private static boolean drawnLogged = false;

    /** Ошибка отрисовки неба — один раз в лог (раньше молча глоталась, и небо просто не появлялось). */
    public static void reportError(Throwable t) {
        if (errorLogged) return;
        errorLogged = true;
        System.err.println("[Shaytan] небо: ошибка отрисовки шейдера");
        t.printStackTrace();
    }

    private static World module() {
        if (broken || Manager.FUNCTION_MANAGER == null) return null;
        return Manager.FUNCTION_MANAGER.customWorld;
    }

    private static boolean draw(World w, float r, float g, float b, boolean overlay, boolean end) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) return false;

        ShaderProgram shader;
        try {
            shader = RenderSystem.setShader(ResourceProvider.SKY_SHADER_KEY);
        } catch (Throwable t) {
            shader = null;
        }
        if (shader == null) {
            broken = true;
            System.err.println("[Shaytan] шейдер неба (sky) не собрался — оставляю ванильное небо");
            return false;
        }

        long now = System.currentTimeMillis();
        float dt = lastFrame == 0L ? 0f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        animTime += dt;

        Matrix4f inv = new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).invert();
        float tickDelta = mc.getRenderTickCounter().getTickDelta(true);
        float a = mc.world.getSkyAngleRadians(tickDelta);
        // как в renderCelestialBodies: поворот Y(-90°), затем X(угол) — солнце на (−sin a, cos a, 0)
        float sx = (float) -Math.sin(a), sy = (float) Math.cos(a);
        if (end) {
            sx = 0f;
            sy = -1f;
        }

        int c1 = Manager.STYLE_MANAGER.getFirstColor(), c2 = Manager.STYLE_MANAGER.getSecondColor();
        int custom = w.skyColor.get();
        int[] au = w.auroraColors();
        float rain = mc.world.getRainGradient(tickDelta);
        Fog fog = RenderSystem.getShaderFog();

        mat(shader, "InvViewProj", inv);
        set(shader, "SunDir", sx, sy, 0f);
        set(shader, "Time", animTime);
        set(shader, "SkyColor", r, g, b);
        if (fog != null && fog != Fog.DUMMY) set(shader, "SkyFog", fog.red(), fog.green(), fog.blue());
        else set(shader, "SkyFog", r, g, b);
        set(shader, "Color1", red(c1), green(c1), blue(c1));
        set(shader, "Color2", red(c2), green(c2), blue(c2));
        set(shader, "CustomSky", red(custom), green(custom), blue(custom));
        set(shader, "Rain", rain);
        set(shader, "SkyMode", w.skyMode());
        set(shader, "Overlay", overlay ? 1f : 0f);
        set(shader, "Aurora", w.auroraStrength());
        set(shader, "AuroraDay", w.auroraDayValue());
        set(shader, "EndSky", end ? 1f : 0f);
        set(shader, "AuroraC1", red(au[0]), green(au[0]), blue(au[0]));
        set(shader, "AuroraC2", red(au[1]), green(au[1]), blue(au[1]));
        set(shader, "StarMode", w.starMode());
        set(shader, "StarDensity", w.starDensity.get().floatValue());
        set(shader, "StarBrightness", end ? 0.75f : mc.world.getStarBrightness(tickDelta) * (1f - rain));
        set(shader, "FogFill", w.fog.get() && !overlay ? 1f : 0f);
        set(shader, "Quality", w.skyQualityLevel());
        set(shader, "AuroraSteps", w.auroraSteps());
        boolean live = w.liveStars.get();
        set(shader, "LiveStars", live ? 1f : 0f);
        set(shader, "Comets", w.comets.get() ? 1f : 0f);
        float[] lag = live ? starLag(mc, dt) : new float[3];
        set(shader, "StarLag", lag[0], lag[1], lag[2]);

        Framebuffer main = mc.getFramebuffer();
        float scale = w.skyScale();
        // плавное небо (сияние, туманности) — в уменьшенную текстуру, звёзды — поверх в полном разрешении
        boolean split = !overlay && !lowBroken && scale < 0.99f && main.textureWidth > 0 && main.textureHeight > 0;

        // состояние GL возвращаем в finally: раньше при ошибке посреди отрисовки глубина и отсечение граней
        // оставались выключенными до конца кадра — блоки (листва и т.п.) мерцали полосами
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        boolean switched = false;
        try {
        if (overlay) {
            // добавляем свет поверх ванильного неба
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SrcFactor.ONE, com.mojang.blaze3d.platform.GlStateManager.DstFactor.ONE);
        } else {
            RenderSystem.disableBlend();
        }
        if (split) {
            SimpleFramebuffer low = lowTarget(Math.max(16, Math.round(main.textureWidth * scale)), Math.max(16, Math.round(main.textureHeight * scale)));
            set(shader, "Pass", 1f);
            low.beginWrite(true);
            switched = true;
            quad();
            main.beginWrite(true);
            switched = false;
            set(shader, "Pass", 2f);
            set(shader, "ScreenSize", main.textureWidth, main.textureHeight);
            RenderSystem.setShaderTexture(0, low.getColorAttachment());
            quad();
            RenderSystem.setShaderTexture(0, 0);
        } else {
            set(shader, "Pass", 0f);
            quad();
        }
        if (!drawnLogged) {
            drawnLogged = true;
            System.out.println("[Shaytan] небо: шейдер рисует (режим " + w.skyMode() + (end ? ", Энд" : "") + ", сияние " + w.auroraStrength()
                    + ", качество " + w.skyQualityLevel() + (split ? ", 2 прохода x" + scale : ", 1 проход") + ")");
        }
        } catch (Throwable t) {
            if (split) {
                // не вышло с уменьшенной текстурой — дальше рисуем в один проход
                lowBroken = true;
                System.err.println("[Shaytan] небо: уменьшенная текстура не работает, рисую в один проход: " + t);
            }
            throw t;
        } finally {
            if (switched) main.beginWrite(true);
            if (overlay) {
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
            }
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
        }
        return true;
    }

    private static SimpleFramebuffer low;
    private static boolean lowBroken = false;

    private static SimpleFramebuffer lowTarget(int w, int h) {
        if (low == null) {
            low = new SimpleFramebuffer(w, h, false);
            low.setTexFilter(GlConst.GL_LINEAR);
        } else if (low.textureWidth != w || low.textureHeight != h) {
            low.resize(w, h);
            low.setTexFilter(GlConst.GL_LINEAR);
        }
        return low;
    }

    private static void quad() {
        BufferBuilder bb = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION);
        bb.vertex(-1f, -1f, 0f);
        bb.vertex(1f, -1f, 0f);
        bb.vertex(1f, 1f, 0f);
        bb.vertex(-1f, 1f, 0f);
        BufferRenderer.drawWithGlobalProgram(bb.end());
    }

    // ---------------------------------------------------------------- инерция звёзд
    private static final Quaternionf lagRot = new Quaternionf();
    private static boolean lagInit = false;
    private static final float LAG_MAX = (float) Math.toRadians(4.0);

    /**
     * "Отстающая" камера догоняет настоящую (экспоненциально, ~0.25 с); разница между ними — поворот, на который
     * шейдер сдвигает ближние слои звёзд. Повернул камеру — звёзды чуть "тянутся" и мягко догоняют.
     * @return вектор поворота (ось * угол, радианы) от текущей камеры к отстающей.
     */
    private static float[] starLag(MinecraftClient mc, float dt) {
        Quaternionf cur = new Quaternionf(mc.gameRenderer.getCamera().getRotation());
        if (!lagInit || !Float.isFinite(lagRot.w)) {
            lagRot.set(cur);
            lagInit = true;
        }
        lagRot.slerp(cur, 1f - (float) Math.exp(-dt * 4.5f));
        Quaternionf diff = new Quaternionf(lagRot).mul(new Quaternionf(cur).conjugate());
        if (diff.w < 0f) diff.set(-diff.x, -diff.y, -diff.z, -diff.w);
        float ang = 2f * (float) Math.acos(Math.min(1f, diff.w));
        if (ang > LAG_MAX) {
            // резкий разворот (телепорт, респавн) — не даём звёздам "улететь": держим отставание в пределах 4°
            Quaternionf clamped = new Quaternionf(cur).slerp(lagRot, LAG_MAX / ang);
            lagRot.set(clamped);
            diff = new Quaternionf(lagRot).mul(new Quaternionf(cur).conjugate());
            if (diff.w < 0f) diff.set(-diff.x, -diff.y, -diff.z, -diff.w);
            ang = 2f * (float) Math.acos(Math.min(1f, diff.w));
        }
        float s = (float) Math.sqrt(Math.max(0f, 1f - diff.w * diff.w));
        if (s < 1e-5f || !Float.isFinite(ang)) return new float[3];
        return new float[]{diff.x / s * ang, diff.y / s * ang, diff.z / s * ang};
    }

    private static float red(int c) {
        return ((c >> 16) & 255) / 255f;
    }

    private static float green(int c) {
        return ((c >> 8) & 255) / 255f;
    }

    private static float blue(int c) {
        return (c & 255) / 255f;
    }

    private static void set(ShaderProgram s, String name, float... v) {
        GlUniform u = s.getUniform(name);
        if (u == null) return;
        switch (v.length) {
            case 1 -> u.set(v[0]);
            case 2 -> u.set(v[0], v[1]);
            default -> u.set(v[0], v[1], v[2]);
        }
    }

    private static void mat(ShaderProgram s, String name, Matrix4f m) {
        GlUniform u = s.getUniform(name);
        if (u != null) u.set(m);
    }
}
