package ctr.Shaytan.modules.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.render.SilhouetteFx;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.ShaderProgramKey;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;

import java.awt.Color;

/**
 * Неоновое свечение вокруг предмета в руке (от первого лица).
 *
 * Как устроено (3 дешёвых прохода, только когда в руке что-то есть):
 *  1) предмет рисуется ещё раз силуэтом в отдельную маску ({@link SilhouetteFx}). Сам предмет второй раз
 *     в кадр не идёт;
 *  2) маска размывается в уменьшенном разрешении (1/4 или 1/2 экрана), по X и по Y;
 *  3) поверх кадра — свечение только СНАРУЖИ силуэта + тонкий яркий контур. Предмет остаётся читаемым.
 */
@FunctionAnnotation(name = "ItemGlow", desc = "Неоновое свечение вокруг предмета в руке", type = Type.Render,
        keywords = {"glow", "свечение", "неон", "обводка", "меч", "hand"})
public class ItemGlow extends Function {
    public static ItemGlow INSTANCE;

    /** Только для dev-проверки (-Dshaytan.devvisual=true): сколько пикселей попало в маску в первом кадре. */
    public static volatile int devMaskPixels = -1;
    private static int devFrames;

    private final ModeSetting colorMode = new ModeSetting("Цвет", "Свой", "Свой", "Тема", "Радуга");
    private final ColorSetting color1 = new ColorSetting("Цвет 1", 0xFF3FE6FF, () -> colorMode.is("Свой"));
    private final ColorSetting color2 = new ColorSetting("Цвет 2", 0xFF3D8BFF, () -> colorMode.is("Свой"));
    private final ModeSetting hands = new ModeSetting("Руки", "Обе", "Обе", "Основная", "Вторая");
    private final SliderSetting radius = new SliderSetting("Радиус", 22f, 4f, 40f, 1f);
    private final SliderSetting strength = new SliderSetting("Яркость", 1.6f, 0.3f, 3f, 0.05f);
    private final SliderSetting outline = new SliderSetting("Контур", 1.5f, 0f, 4f, 0.5f);
    private final SliderSetting inner = new SliderSetting("Подсветка внутри", 0.25f, 0f, 1f, 0.05f);
    private final BooleanSetting breathe = new BooleanSetting("Дыхание", true);
    private final ModeSetting quality = new ModeSetting("Качество", "Быстро", "Быстро", "Красиво");

    private static final ShaderProgramKey COMPOSE = ResourceProvider.HANDGLOW_KEY;

    private boolean broken;

    public ItemGlow() {
        INSTANCE = this;
        addSettings(colorMode, color1, color2, hands, radius, strength, outline, inner, breathe, quality);
    }

    @Override
    public void onEvent(Event event) {
    }

    /** Будем ли светить в этом кадре (чтобы не трогать GL, когда руки пустые). */
    public boolean wantsFrame(ClientPlayerEntity player) {
        if (!state || broken || player == null || player.isInvisible()) return false;
        return glows(Hand.MAIN_HAND, player.getMainHandStack()) || glows(Hand.OFF_HAND, player.getOffHandStack());
    }

    /** Светится ли эта рука (для прохода маски). */
    public boolean glows(Hand hand, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (hands.is("Основная") && hand != Hand.MAIN_HAND) return false;
        if (hands.is("Вторая") && hand != Hand.OFF_HAND) return false;
        Cosmetics cos = Cosmetics.INSTANCE;
        return cos == null || !cos.replacesFirstPerson(stack, hand == Hand.MAIN_HAND);
    }

    /**
     * Весь эффект за кадр. drawMask рисует руки ещё раз в {@link SilhouetteFx#consumers()} (вызывающий сам делает push/pop
     * матриц). Вызывается из GameRenderer.renderHand сразу после обычной отрисовки рук.
     */
    public void render(Runnable drawMask) {
        net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
        Framebuffer main = client.getFramebuffer();
        int w = main.textureWidth, h = main.textureHeight;
        if (w <= 0 || h <= 0) return;
        ctr.Shaytan.util.debug.DevGpuProf.begin("glow");
        try {
            int div = quality.is("Красиво") ? 2 : 4;
            SilhouetteFx.fit(w, h, div);

            // 1) маска
            ctr.Shaytan.util.debug.DevGpuProf.begin("glow.mask");
            SilhouetteFx.drawMask(main, () -> {
                SilhouetteFx.color(255, 255, 255);
                drawMask.run();
            }, this::glows, false);
            ctr.Shaytan.util.debug.DevGpuProf.end("glow.mask");

            if (devMaskPixels < 0 && Boolean.getBoolean("shaytan.devvisual") && ++devFrames > 90) {
                try (net.minecraft.client.texture.NativeImage img = net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(SilhouetteFx.mask())) {
                    int n = 0;
                    for (int yy = 0; yy < img.getHeight(); yy += 2)
                        for (int xx = 0; xx < img.getWidth(); xx += 2) if ((img.getColorArgb(xx, yy) >> 16 & 255) > 127) n++;
                    devMaskPixels = n * 4;
                }
                main.beginWrite(false);
            }

            // 2) размытие: радиус задан в пикселях 1080p, переводим в тексели уменьшенной текстуры
            ctr.Shaytan.util.debug.DevGpuProf.begin("glow.blur");
            SilhouetteFx.blur(radius.get().floatValue() * (h / 1080f) / div);
            ctr.Shaytan.util.debug.DevGpuProf.end("glow.blur");

            // 3) сборка поверх кадра
            main.beginWrite(true);
            ShaderProgram sh = RenderSystem.setShader(COMPOSE);
            if (sh == null) throw new IllegalStateException("handglow shader missing");
            RenderSystem.setShaderTexture(0, SilhouetteFx.blurred().getColorAttachment());
            RenderSystem.setShaderTexture(1, SilhouetteFx.mask().getColorAttachment());
            float[] c1 = new float[3], c2 = new float[3];
            colors(c1, c2);
            float t = (System.currentTimeMillis() % 1_000_000L) / 1000f;
            float s = strength.get().floatValue();
            if (breathe.get()) s *= 0.82f + 0.18f * (float) Math.sin(t * 2.1);
            SilhouetteFx.set(sh, "Color1", c1[0], c1[1], c1[2]);
            SilhouetteFx.set(sh, "Color2", c2[0], c2[1], c2[2]);
            SilhouetteFx.set(sh, "Strength", s);
            SilhouetteFx.set(sh, "Time", t);
            SilhouetteFx.set(sh, "Inner", inner.get().floatValue());
            SilhouetteFx.set(sh, "Outline", outline.get().floatValue() * Math.max(1f, h / 1080f));
            SilhouetteFx.set(sh, "Px", 1f / w, 1f / h);
            RenderSystem.enableBlend();
            // предумноженная альфа; альфу кадра не трогаем
            RenderSystem.blendFuncSeparate(GlConst.GL_ONE, GlConst.GL_ONE_MINUS_SRC_ALPHA, GlConst.GL_ZERO, GlConst.GL_ONE);
            ctr.Shaytan.util.debug.DevGpuProf.begin("glow.comp");
            SilhouetteFx.quad();
            ctr.Shaytan.util.debug.DevGpuProf.end("glow.comp");
        } catch (Throwable e) {
            broken = true;
            System.err.println("[Shaytan] ItemGlow выключен из-за ошибки: " + e);
        } finally {
            SilhouetteFx.restore(main);
            ctr.Shaytan.util.debug.DevGpuProf.end("glow");
        }
    }

    private void colors(float[] c1, float[] c2) {
        int a, b;
        if (colorMode.is("Тема")) {
            a = Manager.STYLE_MANAGER.getFirstColor();
            b = Manager.STYLE_MANAGER.getSecondColor();
        } else if (colorMode.is("Радуга")) {
            float hue = (System.currentTimeMillis() % 6000L) / 6000f;
            a = Color.HSBtoRGB(hue, 0.7f, 1f);
            b = Color.HSBtoRGB(hue + 0.14f, 0.7f, 1f);
        } else {
            a = color1.get();
            b = color2.get();
        }
        c1[0] = (a >> 16 & 255) / 255f;
        c1[1] = (a >> 8 & 255) / 255f;
        c1[2] = (a & 255) / 255f;
        c2[0] = (b >> 16 & 255) / 255f;
        c2[1] = (b >> 8 & 255) / 255f;
        c2[2] = (b & 255) / 255f;
    }
}
