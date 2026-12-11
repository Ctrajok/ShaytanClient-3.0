package ctr.Shaytan.util.render;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.*;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;
import net.minecraft.util.shape.VoxelShape;
import org.joml.*;
import org.lwjgl.opengl.GL11;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.render.HUD;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import ctr.Shaytan.util.shader.ShaderManager;

import java.awt.*;

import static org.lwjgl.opengl.GL11C.GL_ONE;
import static ctr.Shaytan.util.math.MathUtil.interpolate;

@SuppressWarnings("All")
public class RenderUtil implements IMinecraft {
    private static final Supplier<SimpleFramebuffer> TEMP_FBO_SUPPLIER = Suppliers.memoize(() -> new SimpleFramebuffer(mc.getWindow().getFramebufferWidth(), mc.getWindow().getFramebufferHeight(), false));
    private static final Supplier<SimpleFramebuffer> GLASS_FBO_SUPPLIER = Suppliers.memoize(() -> new SimpleFramebuffer(mc.getWindow().getFramebufferWidth(), mc.getWindow().getFramebufferHeight(), false));
    private static final Supplier<SimpleFramebuffer> COLORGRADE_FBO_SUPPLIER = Suppliers.memoize(() -> new SimpleFramebuffer(mc.getWindow().getFramebufferWidth(), mc.getWindow().getFramebufferHeight(), false));
    private static final ThreadLocal<Vector4f> TL_VEC4 = ThreadLocal.withInitial(Vector4f::new);
    private static long lastGlassCopyBucket = -1L;
    private static long lastBlurCopyBucket = -1L;
    private static long lastColorGradeCopyBucket = -1L;

    public static void invalidateBlurCache() {
        lastBlurCopyBucket = -1L;
        KawaseBlur.invalidate();
    }
    private static Framebuffer getMainFbo() {
        return mc.getFramebuffer();
    }

    private static int getGlassScreenTexture(Framebuffer screenFbo) {
        final SimpleFramebuffer fbo = GLASS_FBO_SUPPLIER.get();
        if (fbo.textureWidth != screenFbo.textureWidth || fbo.textureHeight != screenFbo.textureHeight) {
            fbo.resize(screenFbo.textureWidth, screenFbo.textureHeight);
        }

        long bucket = ClientManager.LAST_RENDER_TICK_MILLIS;
        if (bucket == 0L) bucket = System.nanoTime() / 16_000_000L;
        if (bucket == lastGlassCopyBucket) {
            return fbo.getColorAttachment();
        }
        lastGlassCopyBucket = bucket;

        fbo.beginWrite(false);
        screenFbo.draw(fbo.textureWidth, fbo.textureHeight);
        screenFbo.beginWrite(false);
        return fbo.getColorAttachment();
    }
    public static boolean isHovered(int mouseX, int mouseY, double x, double y, double width, double height) {
        return mouseX > x && mouseX < x + width && mouseY > y && mouseY < y + height;
    }
    public static boolean isInRegion(double mouseX, double mouseY, double x, double y, double width, double height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }
    public static boolean isInRegion(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }
    public static int injectAlpha(int color, int alpha) {
        alpha = MathHelper.clamp(alpha, 0, 255);
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    public static Vec3d interpolatePos(float prevX, float prevY, float prevZ, float x, float y, float z) {
        final Vec3d camPos = mc.getEntityRenderDispatcher().camera.getPos();
        final double delta = IMinecraft.tickCounter().getTickDelta(true);
        return new Vec3d(interpolate(prevX, x, delta) - camPos.x, interpolate(prevY, y, delta) - camPos.y, interpolate(prevZ, z, delta) - camPos.z);
    }

    public static int applyOpacity(int color, float opacity) {
        opacity = MathHelper.clamp(opacity, 0f, 1f);
        int alpha = (int) (((color >>> 24) & 0xFF) * opacity);
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static void setShaderUniforms(ShaderProgram shader, float width, float height, Vector4f radius, float smoothness) {
        shader.getUniform("Size").set(width, height);
        shader.getUniform("Radius").set(radius.x, radius.y, radius.z, radius.w);
        shader.getUniform("Smoothness").set(smoothness);
    }

    private static void setShaderUniforms(ShaderProgram shader, float width, float height, float radius, float smoothness) {
        Vector4f r = TL_VEC4.get();
        r.set(radius, radius, radius, radius);
        setShaderUniforms(shader, width, height, r, smoothness);
    }

    public static void drawRoundedRect(MatrixStack matrices, float x, float y, float width, float height, float rounding, int color) {
        Vector4f r = TL_VEC4.get();
        r.set(rounding, rounding, rounding, rounding);
        drawRoundedRect(matrices, x, y, width, height, r, color);
    }

    public static void drawRoundedRect(MatrixStack matrices, float x, float y, float width, float height, Vector4f rounding, int color) {
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.RECTANGLE_SHADER_KEY);
        setShaderUniforms(shader, width, height, rounding, 1.0f);
        ShaderManager.vertexShader(matrices, x, y, width, height, color);
        disableRender();
    }

    /**
     * Мягкая тень/свечение вокруг скруглённого прямоугольника.
     * spread — насколько тень выходит за границы фигуры (в GUI-пикселях).
     */
    public static void drawShadow(MatrixStack matrices, float x, float y, float width, float height, float rounding, float spread, int color) {
        if (spread <= 0.5f || ((color >>> 24) & 0xFF) == 0) return;
        float r = rounding + spread;
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.RECTANGLE_SHADER_KEY);
        setShaderUniforms(shader, width + spread * 2f, height + spread * 2f, r, spread * 1.6f);
        ShaderManager.vertexShader(matrices, x - spread, y - spread, width + spread * 2f, height + spread * 2f, color);
        disableRender();
    }

    /** Двухцветное свечение (градиент слева направо) — для акцентных элементов. */
    public static void drawGlow(MatrixStack matrices, float x, float y, float width, float height, float rounding, float spread, int colorLeft, int colorRight) {
        if (spread <= 0.5f) return;
        float r = rounding + spread;
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.RECTANGLE_SHADER_KEY);
        setShaderUniforms(shader, width + spread * 2f, height + spread * 2f, r, spread * 1.6f);
        ShaderManager.vertexShader(matrices, x - spread, y - spread, width + spread * 2f, height + spread * 2f, colorLeft, colorLeft, colorRight, colorRight);
        disableRender();
    }

    public static void rectRGB(MatrixStack matrices, float x, float y, float width, float height, float rounding, int color1, int color2, int color3, int color4) {
        Vector4f r = TL_VEC4.get();
        r.set(rounding, rounding, rounding, rounding);
        rectRGB(matrices, x, y, width, height, r, color1, color2, color3, color4);
    }

    public static void rectRGB(MatrixStack matrices, float x, float y, float width, float height, Vector4f rounding, int color1, int color2, int color3, int color4) {
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.RECTANGLE_SHADER_KEY);
        setShaderUniforms(shader, width, height, rounding, 1.0f);
        ShaderManager.vertexShader(matrices, x, y, width, height, color1, color2, color3, color4);
        disableRender();
    }

    public static void drawRoundedBorder(MatrixStack matrices, float x, float y, float width, float height, float rounding, float thickness, int color) {
        Vector4f r = TL_VEC4.get();
        r.set(rounding, rounding, rounding, rounding);
        drawRoundedBorder(matrices, x, y, width, height, r, thickness, color);
    }

    public static void drawRoundedBorder(MatrixStack matrices, float x, float y, float width, float height, Vector4f rounding, float thickness, int color) {
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.RECTANGLE_BORDER_SHADER_KEY);
        shader.getUniform("Size").set(width, height);
        shader.getUniform("Radius").set(rounding.x, rounding.y, rounding.z, rounding.w);
        shader.getUniform("Thickness").set(thickness);
        shader.getUniform("Smoothness").set(1.0f);
        ShaderManager.vertexShader(matrices, x, y, width, height, color);
        disableRender();
    }
    public static void drawBlur(MatrixStack matrices, float x, float y, float width, float height, float rounding, float blurRadius, int color) {
        Vector4f r = TL_VEC4.get();
        r.set(rounding, rounding, rounding, rounding);
        drawBlur(matrices, x, y, width, height, r, blurRadius, color);
    }

    public static void drawBlur(MatrixStack matrices, float x, float y, float width, float height, Vector4f rounding, float blurRadius, int color) {
        // фон размыт заранее многопроходным Dual Kawase (один раз за кадр) — здесь только наложение
        int medium = KawaseBlur.medium(), strong = KawaseBlur.strong();
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.BLUR_SHADER_KEY);
        RenderSystem.setShaderTexture(0, medium);
        RenderSystem.setShaderTexture(1, strong);
        setUniform(shader, "Size", width, height);
        shader.getUniform("Radius").set(rounding.x, rounding.y, rounding.z, rounding.w);
        setUniform(shader, "Smoothness", 1f);
        setUniform(shader, "BlurRadius", blurRadius);
        ShaderManager.vertexShader(matrices, x, y, width, height, color);
        RenderSystem.setShaderTexture(0, 0);
        RenderSystem.setShaderTexture(1, 0);
        disableRender();
    }

    /**
     * Сколько пикселей экрана в одной единице, в которой рисуется фигура: масштаб GUI, умноженный на масштаб матрицы
     * (меню RShift рисуется увеличенным на fitScale, элементы HUD на маленьком экране — уменьшенными).
     * Без этого в меню кромка, блик и фаска стекла выходили толще и мутнее, чем на HUD.
     */
    private static float pxScale(MatrixStack matrices) {
        float gui = (float) net.minecraft.client.MinecraftClient.getInstance().getWindow().getScaleFactor();
        org.joml.Matrix4f mat = matrices.peek().getPositionMatrix();
        float s = (float) java.lang.Math.sqrt(mat.m00() * mat.m00() + mat.m01() * mat.m01());
        if (!(s > 0.05f && s < 20f)) s = 1f;
        return gui * s;
    }

    private static boolean frostedBroken = false, frostedLogged = false;

    /**
     * Стекло (шейдер frosted): размытие подложки + линза у края + тонировка + блик + зеркальная кромка + зерно.
     * @return false — шейдер недоступен, вызывающий рисует запасной вариант
     */
    public static boolean drawFrosted(MatrixStack matrices, float x, float y, float width, float height, float rounding, float blurRadius,
                                      int tint, float tintAmount, float saturation, float refraction, float chroma, float rim,
                                      float sheen, float grain, float opacity) {
        return drawFrosted(matrices, x, y, width, height, rounding, blurRadius, tint, tintAmount, saturation, refraction, chroma, rim,
                sheen, 0.36f, 0.85f, opacity);
    }

    /**
     * Liquid Glass панели (шейдер frosted).
     * @param lumaCap предельная яркость тела стекла (меньше — темнее над светлым фоном, текст читаемее)
     * @param lens    насколько чётко видно преломлённый фон у кромки (0..1)
     */
    public static boolean drawFrosted(MatrixStack matrices, float x, float y, float width, float height, float rounding, float blurRadius,
                                      int tint, float tintAmount, float saturation, float refraction, float chroma, float rim,
                                      float sheen, float lumaCap, float lens, float opacity) {
        if (frostedBroken) return false;
        int medium = KawaseBlur.medium(), strong = KawaseBlur.strong(), sharp = KawaseBlur.sharp();
        ShaderProgram shader;
        try {
            enableRender();
            shader = RenderSystem.setShader(ResourceProvider.FROSTED_SHADER_KEY);
        } catch (Throwable t) {
            shader = null;
        }
        if (shader == null) {
            frostedBroken = true;
            System.err.println("[Shaytan] шейдер стекла (frosted) не собрался — рисую запасное стекло");
            disableRender();
            return false;
        }
        if (!frostedLogged) {
            frostedLogged = true;
            System.out.println("[Shaytan] шейдер стекла (frosted) готов");
        }
        RenderSystem.setShaderTexture(0, medium);
        RenderSystem.setShaderTexture(1, strong);
        RenderSystem.setShaderTexture(2, sharp);
        float r = java.lang.Math.min(rounding, java.lang.Math.min(width, height) / 2f);
        setUniform(shader, "Size", width, height);
        shader.getUniform("Radius").set(r, r, r, r);
        setUniform(shader, "Smoothness", 1f);
        setUniform(shader, "BlurRadius", blurRadius);
        setUniform(shader, "LumaCap", lumaCap);
        setUniform(shader, "Lens", lens);
        setUniform(shader, "PxScale", pxScale(matrices));
        if (shader.getUniform("Tint") != null) shader.getUniform("Tint").set(ColorUtil.getRed(tint) / 255f, ColorUtil.getGreen(tint) / 255f, ColorUtil.getBlue(tint) / 255f, tintAmount);
        setUniform(shader, "Saturation", saturation);
        setUniform(shader, "Refraction", refraction);
        setUniform(shader, "Chroma", chroma);
        setUniform(shader, "Rim", rim);
        setUniform(shader, "Sheen", sheen);
        setUniform(shader, "Opacity", opacity);
        ShaderManager.vertexShader(matrices, x, y, width, height, 0xFFFFFFFF);
        RenderSystem.setShaderTexture(0, 0);
        RenderSystem.setShaderTexture(1, 0);
        RenderSystem.setShaderTexture(2, 0);
        disableRender();
        return true;
    }

    /**
     * Общая прозрачность всего, что рисуется нашими примитивами и шрифтами (0..1). Нужна анимациям
     * появления: можно плавно проявить целую панель, не передавая альфу в каждый вызов.
     * Ставить только на время отрисовки и обязательно возвращать 1 (см. {@link #withAlpha}).
     */
    public static float globalAlpha = 1f;

    /** Выполнить отрисовку с общей прозрачностью (вложенные вызовы перемножаются). */
    public static void withAlpha(float alpha, Runnable draw) {
        float prev = globalAlpha;
        globalAlpha = prev * MathHelper.clamp(alpha, 0f, 1f);
        try {
            draw.run();
        } finally {
            globalAlpha = prev;
        }
    }

    private static boolean liquidBroken = false;

    /**
     * Liquid Glass для кнопок (шейдер liquidglass): вся кнопка — одна линза. Преломление и тонкая
     * дисперсия только на фаске вдоль кромки, центр почти прозрачный, острый блик 1-1.5 px ловит сторона
     * к курсору и противоположная грань.
     *
     * @param mouseX,mouseY курсор относительно левого верхнего угла кнопки (единицы GUI)
     * @param hover         0..1 — наведение (сильнее преломление и блик)
     * @param press         0..1 — нажатие
     * @return false — шейдер недоступен, вызывающий рисует запасной вариант
     */
    public static boolean drawLiquidGlass(MatrixStack matrices, float x, float y, float width, float height, float rounding,
                                          float mouseX, float mouseY, float hover, float press,
                                          int tint, float tintAmount, int accent, float opacity) {
        if (liquidBroken || width < 1 || height < 1) return false;
        int sharp = KawaseBlur.sharp(), medium = KawaseBlur.medium();
        ShaderProgram shader;
        try {
            enableRender();
            shader = RenderSystem.setShader(ResourceProvider.LIQUIDGLASS_SHADER_KEY);
        } catch (Throwable t) {
            shader = null;
        }
        if (shader == null) {
            liquidBroken = true;
            System.err.println("[Shaytan] шейдер жидкого стекла (liquidglass) не собрался — рисую обычное стекло");
            disableRender();
            return false;
        }
        RenderSystem.setShaderTexture(0, sharp);
        RenderSystem.setShaderTexture(1, medium);
        float r = java.lang.Math.min(rounding, java.lang.Math.min(width, height) / 2f);
        setUniform(shader, "Size", width, height);
        shader.getUniform("Radius").set(r, r, r, r);
        setUniform(shader, "Smoothness", 1f);
        setUniform(shader, "PxScale", pxScale(matrices));
        setUniform(shader, "Mouse", mouseX, mouseY);
        setUniform(shader, "Hover", MathHelper.clamp(hover, 0f, 1f));
        setUniform(shader, "Press", MathHelper.clamp(press, 0f, 1f));
        if (shader.getUniform("Tint") != null) shader.getUniform("Tint").set(ColorUtil.getRed(tint) / 255f, ColorUtil.getGreen(tint) / 255f, ColorUtil.getBlue(tint) / 255f, tintAmount);
        setUniform(shader, "Accent", ColorUtil.getRed(accent) / 255f, ColorUtil.getGreen(accent) / 255f, ColorUtil.getBlue(accent) / 255f);
        setUniform(shader, "Opacity", MathHelper.clamp(opacity, 0f, 1f));
        ShaderManager.vertexShader(matrices, x, y, width, height, 0xFFFFFFFF);
        RenderSystem.setShaderTexture(0, 0);
        RenderSystem.setShaderTexture(1, 0);
        disableRender();
        return true;
    }

    private static boolean glowBorderBroken = false, ringBroken = false;

    private static ShaderProgram tryShader(net.minecraft.client.gl.ShaderProgramKey key) {
        try {
            enableRender();
            return RenderSystem.setShader(key);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void setColor4(ShaderProgram shader, String name, int c) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(ColorUtil.getRed(c) / 255f, ColorUtil.getGreen(c) / 255f, ColorUtil.getBlue(c) / 255f, ColorUtil.getAlpha(c) / 255f);
        }
    }

    /**
     * Живая кромка (шейдер glowborder): тонкая линия, цвет которой перетекает по кругу от c1 к c2, и мягкое
     * свечение наружу. @return false — шейдер недоступен.
     */
    public static boolean drawGlowBorder(MatrixStack matrices, float x, float y, float w, float h, float r, float thickness, float glow,
                                         float glowStrength, int c1, int c2, float speed) {
        if (glowBorderBroken) return false;
        ShaderProgram shader = tryShader(ResourceProvider.GLOWBORDER_SHADER_KEY);
        if (shader == null) {
            glowBorderBroken = true;
            disableRender();
            return false;
        }
        float pad = glow * 3f + 1f;
        r = java.lang.Math.min(r, java.lang.Math.min(w, h) / 2f);
        setUniform(shader, "Size", w + pad * 2, h + pad * 2);
        setUniform(shader, "Inner", w, h);
        shader.getUniform("Radius").set(r, r, r, r);
        setUniform(shader, "Thickness", thickness);
        setUniform(shader, "Glow", glow);
        setUniform(shader, "GlowStrength", glowStrength);
        setColor4(shader, "Color1", c1);
        setColor4(shader, "Color2", c2);
        setUniform(shader, "Time", (System.currentTimeMillis() % 3_600_000L) / 1000f);
        setUniform(shader, "Speed", speed);
        ShaderManager.vertexShader(matrices, x - pad, y - pad, w + pad * 2, h + pad * 2, 0xFFFFFFFF);
        disableRender();
        return true;
    }

    /** Кольцо-прогресс (шейдер ring) с центром (cx, cy). @return false — шейдер недоступен. */
    public static boolean drawRing(MatrixStack matrices, float cx, float cy, float size, float thickness, float progress, int c1, int c2, int track) {
        if (ringBroken) return false;
        ShaderProgram shader = tryShader(ResourceProvider.RING_SHADER_KEY);
        if (shader == null) {
            ringBroken = true;
            disableRender();
            return false;
        }
        setUniform(shader, "Size", size, size);
        setUniform(shader, "Thickness", thickness);
        setUniform(shader, "Progress", MathHelper.clamp(progress, 0f, 1f));
        setColor4(shader, "Color1", c1);
        setColor4(shader, "Color2", c2);
        setColor4(shader, "Track", track);
        ShaderManager.vertexShader(matrices, cx - size / 2f, cy - size / 2f, size, size, 0xFFFFFFFF);
        disableRender();
        return true;
    }

    private static boolean menuImageBroken = false;
    private static final net.minecraft.util.Identifier MENU_BG = net.minecraft.util.Identifier.of("shaytanclient", "images/menu/bg.png");
    /** Карта "гирлянды" по контурам логотипа (путь вдоль линий + маска свечения). */
    private static final net.minecraft.util.Identifier MENU_GLOW = net.minecraft.util.Identifier.of("shaytanclient", "images/menu/bg_glow.png");

    /**
     * Фон-картинка главного меню, перекрашенная под тему (шейдер menuimage).
     * @return false — шейдер или картинка недоступны
     */
    public static boolean drawMenuImage(MatrixStack matrices, float x, float y, float width, float height, float time,
                                        int color1, int color2, float mouseX, float mouseY, float alpha) {
        if (menuImageBroken) return false;
        int gl;
        try {
            gl = mc.getTextureManager().getTexture(MENU_BG).getGlId();
        } catch (Throwable t) {
            menuImageBroken = true;
            return false;
        }
        ShaderProgram shader = tryShader(ResourceProvider.MENUIMAGE_SHADER_KEY);
        if (shader == null) {
            menuImageBroken = true;
            System.err.println("[Shaytan] шейдер фона-картинки (menuimage) не собрался");
            disableRender();
            return false;
        }
        RenderSystem.setShaderTexture(0, gl);
        int glowGl = 0;
        try {
            glowGl = mc.getTextureManager().getTexture(MENU_GLOW).getGlId();
        } catch (Throwable ignored) {
        }
        RenderSystem.setShaderTexture(1, glowGl);
        double sf = mc.getWindow().getScaleFactor();
        setUniform(shader, "Size", (float) (width * sf), (float) (height * sf));
        setUniform(shader, "Time", time);
        setUniform(shader, "Mouse", mouseX, mouseY);
        setUniform(shader, "Color1", ColorUtil.getRed(color1) / 255f, ColorUtil.getGreen(color1) / 255f, ColorUtil.getBlue(color1) / 255f);
        setUniform(shader, "Color2", ColorUtil.getRed(color2) / 255f, ColorUtil.getGreen(color2) / 255f, ColorUtil.getBlue(color2) / 255f);
        setUniform(shader, "SourceHue", 257.16f / 360f);
        setUniform(shader, "Recolor", 1f);
        ShaderManager.vertexShader(matrices, x, y, width, height, ColorUtil.applyAlpha(0xFFFFFFFF, MathHelper.clamp(alpha, 0f, 1f)));
        RenderSystem.setShaderTexture(0, 0);
        RenderSystem.setShaderTexture(1, 0);
        disableRender();
        return true;
    }

    /** Шейдер фона мог не собраться (драйвер/ресурспак) — тогда один раз отключаемся и рисуем запасной фон. */
    private static boolean flowBroken = false;

    /**
     * Анимированный "шёлковый" фон в цветах темы.
     * @return false, если шейдер недоступен — вызывающий рисует запасной вариант
     */
    public static boolean drawFlow(MatrixStack matrices, float x, float y, float width, float height, float time,
                                   int color1, int color2, int color3, float mouseX, float mouseY, float intensity, float alpha) {
        if (flowBroken) return false;
        ShaderProgram shader;
        try {
            enableRender();
            shader = RenderSystem.setShader(ResourceProvider.FLOW_SHADER_KEY);
        } catch (Throwable t) {
            shader = null;
        }
        if (shader == null) {
            flowBroken = true;
            disableRender();
            return false;
        }
        setUniform(shader, "Size", width, height);
        setUniform(shader, "Time", time);
        setUniform(shader, "Color1", ColorUtil.getRed(color1) / 255f, ColorUtil.getGreen(color1) / 255f, ColorUtil.getBlue(color1) / 255f);
        setUniform(shader, "Color2", ColorUtil.getRed(color2) / 255f, ColorUtil.getGreen(color2) / 255f, ColorUtil.getBlue(color2) / 255f);
        setUniform(shader, "Color3", ColorUtil.getRed(color3) / 255f, ColorUtil.getGreen(color3) / 255f, ColorUtil.getBlue(color3) / 255f);
        setUniform(shader, "Mouse", mouseX, mouseY);
        setUniform(shader, "Intensity", intensity);
        ShaderManager.vertexShader(matrices, x, y, width, height, ColorUtil.applyAlpha(0xFFFFFFFF, MathHelper.clamp(alpha, 0f, 1f)));
        disableRender();
        return true;
    }

    private static void setUniform(ShaderProgram shader, String name, float... values) {
        GlUniform u = shader.getUniform(name);
        if (u == null) return;
        switch (values.length) {
            case 1 -> u.set(values[0]);
            case 2 -> u.set(values[0], values[1]);
            case 3 -> u.set(values[0], values[1], values[2]);
            default -> u.set(values[0], values[1], values[2], values[3]);
        }
    }

    public static void drawGrain(MatrixStack matrices, float x, float y, float width, float height, float rounding, float strength, float opacity) {
        Vector4f r = TL_VEC4.get();
        r.set(rounding, rounding, rounding, rounding);
        drawGrain(matrices, x, y, width, height, r, strength, opacity);
    }

    public static void drawGrain(MatrixStack matrices, float x, float y, float width, float height, Vector4f rounding, float strength, float opacity) {
        // Зерно отключено: стекло и размытый фон должны быть гладкими, без "песка".
        if (true) return;
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.GRAIN_SHADER_KEY);
        setShaderUniforms(shader, width, height, rounding, 1.0f);
        shader.getUniform("Time").set((float) (System.nanoTime() / 1_000_000_000.0));
        shader.getUniform("Strength").set(strength);
        ShaderManager.vertexShader(matrices, x, y, width, height, ColorUtil.applyAlpha(0xFFFFFFFF, opacity));
        disableRender();
    }

    public static void drawVignette(MatrixStack matrices, float x, float y, float width, float height, float strength, float softness, float opacity) {
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.VIGNETTE_SHADER_KEY);
        setShaderUniforms(shader, width, height, 0f, 1.0f);
        shader.getUniform("Strength").set(strength);
        shader.getUniform("Softness").set(softness);
        ShaderManager.vertexShader(matrices, x, y, width, height, ColorUtil.applyAlpha(0xFFFFFFFF, opacity));
        disableRender();
    }

    public static void drawColorGrade(MatrixStack matrices, float x, float y, float width, float height, float strength, float exposure, float contrast, float saturation, float gamma) {
        final SimpleFramebuffer fbo = COLORGRADE_FBO_SUPPLIER.get();
        final Framebuffer mainFbo = getMainFbo();

        if (fbo.textureWidth != mainFbo.textureWidth || fbo.textureHeight != mainFbo.textureHeight) {
            fbo.resize(mainFbo.textureWidth, mainFbo.textureHeight);
        }

        long bucket = ClientManager.LAST_RENDER_TICK_MILLIS;
        if (bucket == 0L) bucket = System.nanoTime() / 16_000_000L;
        if (bucket != lastColorGradeCopyBucket) {
            lastColorGradeCopyBucket = bucket;
            enableRender();
            fbo.beginWrite(false);
            mainFbo.draw(fbo.textureWidth, fbo.textureHeight);
            mainFbo.beginWrite(false);
            disableRender();
        }

        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.COLORGRADE_SHADER_KEY);
        RenderSystem.setShaderTexture(0, fbo.getColorAttachment());

        shader.getUniform("Strength").set(strength);
        shader.getUniform("Exposure").set(exposure);
        shader.getUniform("Contrast").set(contrast);
        shader.getUniform("Saturation").set(saturation);
        shader.getUniform("Gamma").set(gamma);
        shader.getUniform("Tint").set(1f, 1f, 1f);

        ShaderManager.vertexShader(matrices, x, y, width, height, 0xFFFFFFFF);

        RenderSystem.setShaderTexture(0, 0);
        disableRender();
    }
    public static void drawLiquidRect(MatrixStack matrices, float x, float y, float width, float height, Vector4f rounding, float cornerSmoothness, float fresnelPower, float fresnelAlpha, float baseAlpha, boolean fresnelInvert, float fresnelMix, float distortStrength, ColorRGBA color) {
        matrices.push();
        Matrix4f matrix4f = matrices.peek().getPositionMatrix();
        Framebuffer screenFBO = mc.getFramebuffer();
        int screenTexture = getGlassScreenTexture(screenFBO);
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.GLASS_SHADER_KEY);
        BufferBuilder builder = RenderSystem.renderThreadTesselator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        shader.getUniform("ModelViewMat").set(matrix4f);
        shader.getUniform("ProjMat").set(RenderSystem.getProjectionMatrix());
        shader.getUniform("Size").set(width, height);
        shader.getUniform("Radius").set(rounding.x, rounding.y, rounding.z, rounding.w);
        shader.getUniform("Smoothness").set(1.0f);
        shader.getUniform("CornerSmoothness").set(cornerSmoothness);
        shader.getUniform("GlobalAlpha").set(color.getAlpha() / 255f);
        shader.getUniform("FresnelPower").set(fresnelPower);
        shader.getUniform("FresnelColor").set(1f, 1f, 1f);
        shader.getUniform("FresnelAlpha").set(fresnelAlpha);
        shader.getUniform("BaseAlpha").set(baseAlpha);
        shader.getUniform("FresnelInvert").set(fresnelInvert ? 1 : 0);
        shader.getUniform("FresnelMix").set(fresnelMix);
        shader.getUniform("DistortStrength").set(distortStrength);
        RenderSystem.setShaderTexture(0, screenTexture);
        enableRender();

        float scaleX = (float) screenFBO.textureWidth / mc.getWindow().getScaledWidth();
        float scaleY = (float) screenFBO.textureHeight / mc.getWindow().getScaledHeight();

        Vector4f p0 = new Vector4f(x, y, 0f, 1f).mul(matrix4f);
        Vector4f p1 = new Vector4f(x + width, y + height, 0f, 1f).mul(matrix4f);
        float fx = java.lang.Math.min(p0.x, p1.x) * scaleX;
        float fy = java.lang.Math.min(p0.y, p1.y) * scaleY;
        float fwidth = java.lang.Math.abs(p1.x - p0.x) * scaleX;
        float fheight = java.lang.Math.abs(p1.y - p0.y) * scaleY;
        fy = screenFBO.textureHeight - fy - fheight;

        float u0 = fx / screenFBO.textureWidth;
        float v0 = fy / screenFBO.textureHeight;
        float u1 = (fx + fwidth) / screenFBO.textureWidth;
        float v1 = (fy + fheight) / screenFBO.textureHeight;
        int r = color.getRed();
        int g = color.getGreen();
        int b = color.getBlue();
        int a = color.getAlpha();
        builder.vertex(matrix4f, x, y, 0f).texture(u0, v1).color(r, g, b, a);
        builder.vertex(matrix4f, x, y + height, 0f).texture(u0, v0).color(r, g, b, a);
        builder.vertex(matrix4f, x + width, y + height, 0f).texture(u1, v0).color(r, g, b, a);
        builder.vertex(matrix4f, x + width, y, 0f).texture(u1, v1).color(r, g, b, a);
        RenderUtil.render3D.endBuilding(builder);
        RenderSystem.setShaderTexture(0, 0);
        RenderUtil.disableRender();
        RenderSystem.enableDepthTest();
        matrices.pop();
    }

    public static void drawTexture(MatrixStack matrices, Object texture, float x, float y, float width, float height, float rounding, int color) {
        enableRender();
        Identifier textureId;
        if (texture instanceof String path) {
            textureId = Identifier.of("shaytanclient", path);
        } else if (texture instanceof Identifier id) {
            textureId = id;
        } else {
            throw new IllegalArgumentException("Texture must be Identifier or String");
        }

        int glTextureId = mc.getTextureManager().getTexture(textureId).getGlId();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.TEXTURE_SHADER_KEY);
        RenderSystem.setShaderTexture(0, glTextureId);
        shader.getUniform("Size").set(width, height);
        shader.getUniform("Radius").set(rounding, rounding, rounding, rounding);
        shader.getUniform("Smoothness").set(1f);

        Matrix4f mat = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        if (globalAlpha < 0.999f) color = ColorUtil.applyAlpha(color, ColorUtil.getAlpha(color) / 255f * globalAlpha);

        buffer.vertex(mat, x, y, 0).texture(0f, 0f).color(color);
        buffer.vertex(mat, x + width, y, 0).texture(1f, 0f).color(color);
        buffer.vertex(mat, x + width, y + height, 0).texture(1f, 1f).color(color);
        buffer.vertex(mat, x, y + height, 0).texture(0f, 1f).color(color);

        RenderUtil.render3D.endBuilding(buffer);
        disableRender();
    }

    public static void drawCircleBorder(MatrixStack matrices, float centerX, float centerY, float diameter, float thickness, int color) {
        enableRender();
        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.RECTANGLE_BORDER_SHADER_KEY);

        float radius = diameter / 2f;

        shader.getUniform("Size").set(diameter, diameter);
        shader.getUniform("Radius").set(radius, radius, radius, radius);
        shader.getUniform("Thickness").set(thickness);
        shader.getUniform("Smoothness").set(1.0f);

        ShaderManager.vertexShader(matrices, centerX - radius, centerY - radius, diameter, diameter, color);
        disableRender();
    }

    public static void drawLine(float x1, float y1, float x2, float y2, int color) {
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.DEBUG_LINE_STRIP, VertexFormats.POSITION_COLOR);
        buffer.vertex(x1, y1, 0f).color(color);
        buffer.vertex(x2, y2, 0f).color(color);
        RenderUtil.render3D.endBuilding(buffer);
    }
    public static void drawCircle(MatrixStack matrix, float x, float y, float radius, int color) {
        // radius здесь — диаметр; скругление ровно в половину даёт идеальный круг без "квадратности"
        drawRoundedRect(matrix, x - radius / 2f, y - radius / 2f, radius, radius, radius / 2f, color);
    }
    public static void enableRender(GlStateManager.SrcFactor srcFactor, GlStateManager.DstFactor dstFactor) {
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(srcFactor, dstFactor);
    }
    public static void enableRender() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
    }
    public static void disableRender() {
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /**
     * 3D Рендеринг
     */
    public class render3D {
        public static final Matrix4f lastProjMat = new Matrix4f();
        public static final Matrix4f lastModMat = new Matrix4f();
        public static final Matrix4f lastWorldSpaceMatrix = new Matrix4f();

        public static void setTranslation(MatrixStack matrixStack) {
            RenderUtil.render3D.lastProjMat.set(RenderSystem.getProjectionMatrix());
            RenderUtil.render3D.lastModMat.set(RenderSystem.getModelViewMatrix());
            RenderUtil.render3D.lastWorldSpaceMatrix.set(matrixStack.peek().getPositionMatrix());
        }

        public static Vec3d worldSpaceToScreenSpace(Vec3d pos) {
            Camera camera = mc.getEntityRenderDispatcher().camera;
            int displayHeight = mc.getWindow().getHeight();
            int[] viewport = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            Vector3f target = new Vector3f();

            double deltaX = pos.x - camera.getPos().x;
            double deltaY = pos.y - camera.getPos().y;
            double deltaZ = pos.z - camera.getPos().z;

            Vector4f transformedCoordinates = new Vector4f((float) deltaX, (float) deltaY, (float) deltaZ, 1.f).mul(lastWorldSpaceMatrix);
            Matrix4f matrixProj = new Matrix4f(lastProjMat);
            Matrix4f matrixModel = new Matrix4f(lastModMat);
            matrixProj.mul(matrixModel).project(transformedCoordinates.x(), transformedCoordinates.y(), transformedCoordinates.z(), viewport, target);

            return new Vec3d(target.x / mc.getWindow().getScaleFactor(), (displayHeight - target.y) / mc.getWindow().getScaleFactor(), target.z);
        }


        public static MatrixStack matrixFrom(double x, double y, double z) {
            MatrixStack matrices = new MatrixStack();

            Camera camera = mc.gameRenderer.getCamera();
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180.0F));

            matrices.translate(x - camera.getPos().x, y - camera.getPos().y, z - camera.getPos().z);

            return matrices;
        }
        public static void drawShape(BlockPos blockPos, VoxelShape shape, boolean depth, int color1, int color2, int color3, int color4) {
            Vec3d offset = Vec3d.of(blockPos);
            shape.forEachBox((minX, minY, minZ, maxX, maxY, maxZ) -> {
                Box box = new Box(minX, minY, minZ, maxX, maxY, maxZ).offset(offset);
                MatrixStack matrices = matrixFrom(box.minX, box.minY, box.minZ);
                Box shiftedBox = box.offset(new Vec3d(-box.minX, -box.minY, -box.minZ));
                renderFillBox(matrices, shiftedBox ,depth, color1, color2, color3, color4);
            });
        }


        public static void drawHoleOutline(Box box, int color, float lineWidth) {
            GL11.glEnable(GL11.GL_POLYGON_SMOOTH);
            RenderUtil.enableRender();
            MatrixStack matrices = matrixFrom(box.minX, box.minY, box.minZ);

            BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES);
            RenderSystem.setShader(ShaderProgramKeys.RENDERTYPE_LINES);
            RenderSystem.lineWidth(lineWidth);

            box = box.offset(new Vec3d(box.minX, box.minY, box.minZ).negate());

            float x1 = (float) box.minX;
            float y1 = (float) box.minY;
            float y2 = (float) box.maxY;
            float z1 = (float) box.minZ;
            float x2 = (float) box.maxX;
            float z2 = (float) box.maxZ;

            ShaderManager.vertexLine(matrices, buffer, x1, y2, z1, x2, y2, z1, color);
            ShaderManager.vertexLine(matrices, buffer, x2, y2, z1, x2, y2, z2, color);
            ShaderManager.vertexLine(matrices, buffer, x2, y2, z2, x1, y2, z2, color);
            ShaderManager.vertexLine(matrices, buffer, x1, y2, z2, x1, y2, z1, color);

            ShaderManager.vertexLine(matrices, buffer, x1, y1, z1, x2, y1, z1, color);
            ShaderManager.vertexLine(matrices, buffer, x2, y1, z1, x2, y1, z2, color);
            ShaderManager.vertexLine(matrices, buffer, x2, y1, z2, x1, y1, z2, color);
            ShaderManager.vertexLine(matrices, buffer, x1, y1, z2, x1, y1, z1, color);

            ShaderManager.vertexLine(matrices, buffer, x1, y1, z1, x1, y2, z1, color);
            ShaderManager.vertexLine(matrices, buffer, x2, y1, z2, x2, y2, z2, color);
            ShaderManager.vertexLine(matrices, buffer, x1, y1, z2, x1, y2, z2, color);
            ShaderManager.vertexLine(matrices, buffer, x2, y1, z1, x2, y2, z1, color);

            endBuilding(buffer);
            RenderUtil.disableRender();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            GL11.glDisable(GL11.GL_POLYGON_SMOOTH);
        }
        private static void renderFillBox(MatrixStack stack, Box box, boolean depth, int color1, int color2, int color3, int color4) {
            BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            Matrix4f matrix = stack.peek().getPositionMatrix();

            float minX = (float) box.minX;
            float minY = (float) box.minY;
            float minZ = (float) box.minZ;
            float maxX = (float) box.maxX;
            float maxY = (float) box.maxY;
            float maxZ = (float) box.maxZ;
            if (depth) {
                RenderSystem.disableDepthTest();
                RenderUtil.enableRender();
                RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
            }
            RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
            buffer.vertex(matrix, minX, minY, minZ).color(ColorUtil.getRed(color1) / 255F, ColorUtil.getGreen(color1) / 255F, ColorUtil.getBlue(color1) / 255F, ColorUtil.getAlpha(color1) / 255F);
            buffer.vertex(matrix, minX, minY, maxZ).color(ColorUtil.getRed(color2) / 255F, ColorUtil.getGreen(color2) / 255F, ColorUtil.getBlue(color2) / 255F, ColorUtil.getAlpha(color2) / 255F);
            buffer.vertex(matrix, maxX, minY, maxZ).color(ColorUtil.getRed(color3) / 255F, ColorUtil.getGreen(color3) / 255F, ColorUtil.getBlue(color3) / 255F, ColorUtil.getAlpha(color3) / 255F);
            buffer.vertex(matrix, maxX, minY, minZ).color(ColorUtil.getRed(color4) / 255F, ColorUtil.getGreen(color4) / 255F, ColorUtil.getBlue(color4) / 255F, ColorUtil.getAlpha(color4) / 255F);

            buffer.vertex(matrix, minX, maxY, minZ).color(ColorUtil.getRed(color1) / 255F, ColorUtil.getGreen(color1) / 255F, ColorUtil.getBlue(color1) / 255F, ColorUtil.getAlpha(color1) / 255F);
            buffer.vertex(matrix, maxX, maxY, minZ).color(ColorUtil.getRed(color2) / 255F, ColorUtil.getGreen(color2) / 255F, ColorUtil.getBlue(color2) / 255F, ColorUtil.getAlpha(color2) / 255F);
            buffer.vertex(matrix, maxX, maxY, maxZ).color(ColorUtil.getRed(color3) / 255F, ColorUtil.getGreen(color3) / 255F, ColorUtil.getBlue(color3) / 255F, ColorUtil.getAlpha(color3) / 255F);
            buffer.vertex(matrix, minX, maxY, maxZ).color(ColorUtil.getRed(color4) / 255F, ColorUtil.getGreen(color4) / 255F, ColorUtil.getBlue(color4) / 255F, ColorUtil.getAlpha(color4) / 255F);

            buffer.vertex(matrix, minX, minY, minZ).color(ColorUtil.getRed(color1) / 255F, ColorUtil.getGreen(color1) / 255F, ColorUtil.getBlue(color1) / 255F, ColorUtil.getAlpha(color1) / 255F);
            buffer.vertex(matrix, minX, maxY, minZ).color(ColorUtil.getRed(color2) / 255F, ColorUtil.getGreen(color2) / 255F, ColorUtil.getBlue(color2) / 255F, ColorUtil.getAlpha(color2) / 255F);
            buffer.vertex(matrix, maxX, maxY, minZ).color(ColorUtil.getRed(color3) / 255F, ColorUtil.getGreen(color3) / 255F, ColorUtil.getBlue(color3) / 255F, ColorUtil.getAlpha(color3) / 255F);
            buffer.vertex(matrix, maxX, minY, minZ).color(ColorUtil.getRed(color4) / 255F, ColorUtil.getGreen(color4) / 255F, ColorUtil.getBlue(color4) / 255F, ColorUtil.getAlpha(color4) / 255F);

            buffer.vertex(matrix, minX, minY, maxZ).color(ColorUtil.getRed(color1) / 255F, ColorUtil.getGreen(color1) / 255F, ColorUtil.getBlue(color1) / 255F, ColorUtil.getAlpha(color1) / 255F);
            buffer.vertex(matrix, maxX, minY, maxZ).color(ColorUtil.getRed(color2) / 255F, ColorUtil.getGreen(color2) / 255F, ColorUtil.getBlue(color2) / 255F, ColorUtil.getAlpha(color2) / 255F);
            buffer.vertex(matrix, maxX, maxY, maxZ).color(ColorUtil.getRed(color3) / 255F, ColorUtil.getGreen(color3) / 255F, ColorUtil.getBlue(color3) / 255F, ColorUtil.getAlpha(color3) / 255F);
            buffer.vertex(matrix, minX, maxY, maxZ).color(ColorUtil.getRed(color4) / 255F, ColorUtil.getGreen(color4) / 255F, ColorUtil.getBlue(color4) / 255F, ColorUtil.getAlpha(color4) / 255F);

            buffer.vertex(matrix, minX, minY, minZ).color(ColorUtil.getRed(color1) / 255F, ColorUtil.getGreen(color1) / 255F, ColorUtil.getBlue(color1) / 255F, ColorUtil.getAlpha(color1) / 255F);
            buffer.vertex(matrix, minX, minY, maxZ).color(ColorUtil.getRed(color2) / 255F, ColorUtil.getGreen(color2) / 255F, ColorUtil.getBlue(color2) / 255F, ColorUtil.getAlpha(color2) / 255F);
            buffer.vertex(matrix, minX, maxY, maxZ).color(ColorUtil.getRed(color3) / 255F, ColorUtil.getGreen(color3) / 255F, ColorUtil.getBlue(color3) / 255F, ColorUtil.getAlpha(color3) / 255F);
            buffer.vertex(matrix, minX, maxY, minZ).color(ColorUtil.getRed(color4) / 255F, ColorUtil.getGreen(color4) / 255F, ColorUtil.getBlue(color4) / 255F, ColorUtil.getAlpha(color4) / 255F);

            buffer.vertex(matrix, maxX, minY, minZ).color(ColorUtil.getRed(color1) / 255F, ColorUtil.getGreen(color1) / 255F, ColorUtil.getBlue(color1) / 255F, ColorUtil.getAlpha(color1) / 255F);
            buffer.vertex(matrix, maxX, minY, maxZ).color(ColorUtil.getRed(color2) / 255F, ColorUtil.getGreen(color2) / 255F, ColorUtil.getBlue(color2) / 255F, ColorUtil.getAlpha(color2) / 255F);
            buffer.vertex(matrix, maxX, maxY, maxZ).color(ColorUtil.getRed(color3) / 255F, ColorUtil.getGreen(color3) / 255F, ColorUtil.getBlue(color3) / 255F, ColorUtil.getAlpha(color3) / 255F);
            buffer.vertex(matrix, maxX, maxY, minZ).color(ColorUtil.getRed(color4) / 255F, ColorUtil.getGreen(color4) / 255F, ColorUtil.getBlue(color4) / 255F, ColorUtil.getAlpha(color4) / 255F);
            endBuilding(buffer);
            if (depth) {
                RenderUtil.disableRender();
                RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            }
        }
        public static void setFilledBoxVertexes(BufferBuilder bufferBuilder, Matrix4f m, Box box, Color c) {
            float minX = (float) (box.minX - mc.getEntityRenderDispatcher().camera.getPos().getX());
            float minY = (float) (box.minY - mc.getEntityRenderDispatcher().camera.getPos().getY());
            float minZ = (float) (box.minZ - mc.getEntityRenderDispatcher().camera.getPos().getZ());
            float maxX = (float) (box.maxX - mc.getEntityRenderDispatcher().camera.getPos().getX());
            float maxY = (float) (box.maxY - mc.getEntityRenderDispatcher().camera.getPos().getY());
            float maxZ = (float) (box.maxZ - mc.getEntityRenderDispatcher().camera.getPos().getZ());

            bufferBuilder.vertex(m, minX, minY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, minY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, minY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, minX, minY, maxZ).color(c.getRGB());

            bufferBuilder.vertex(m, minX, minY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, minX, maxY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, maxY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, minY, minZ).color(c.getRGB());

            bufferBuilder.vertex(m, maxX, minY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, maxY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, maxY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, minY, maxZ).color(c.getRGB());

            bufferBuilder.vertex(m, minX, minY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, minY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, maxY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, minX, maxY, maxZ).color(c.getRGB());

            bufferBuilder.vertex(m, minX, minY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, minX, minY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, minX, maxY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, minX, maxY, minZ).color(c.getRGB());

            bufferBuilder.vertex(m, minX, maxY, minZ).color(c.getRGB());
            bufferBuilder.vertex(m, minX, maxY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, maxY, maxZ).color(c.getRGB());
            bufferBuilder.vertex(m, maxX, maxY, minZ).color(c.getRGB());
        }

        public static void endBuilding(BufferBuilder bb) {
            BuiltBuffer builtBuffer = bb.endNullable();
            if (builtBuffer != null) {
                BufferRenderer.drawWithGlobalProgram(builtBuffer);
            }
        }
    }
}
