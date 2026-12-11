package ctr.Shaytan.util.render;

import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;

/**
 * Логотип ShaytanClient (рогатая "S"). Рисуется белой маской, окрашенной градиентом темы клиента —
 * поэтому знак всегда в одной гамме с остальным интерфейсом. Фон прозрачный, края сглажены
 * (файлы .mcmeta включают сглаживание), обводка не нужна: на тёмном фоне знак поднимает мягкое свечение.
 * Под маленькие размеры берётся заранее уменьшенная маска — без "лесенки".
 */
public final class ShaytanLogo {
    private ShaytanLogo() {
    }

    private static final Identifier[] MIPS = {
            Identifier.of("shaytanclient", "images/logo/logo_white_32.png"),
            Identifier.of("shaytanclient", "images/logo/logo_white_64.png"),
            Identifier.of("shaytanclient", "images/logo/logo_white_128.png"),
            Identifier.of("shaytanclient", "images/logo/logo_white.png"),
            Identifier.of("shaytanclient", "images/logo/logo_white_512.png"),
            Identifier.of("shaytanclient", "images/logo/logo_white_1024.png"),
    };
    private static final int[] MIP_SIZES = {32, 64, 128, 256, 512, 1024};

    /**
     * Ближайшая копия НЕ меньше нужного размера в пикселях экрана: знак только уменьшается (билинейно
     * не более чем вдвое), поэтому на 1920x1080 и выше не "мылится". Раньше на большом логотипе брали
     * 128px и растягивали — отсюда вид "как в 144p".
     */
    private static Identifier pick(float pixels) {
        for (int i = 0; i < MIP_SIZES.length; i++) {
            if (MIP_SIZES[i] >= pixels) return MIPS[i];
        }
        return MIPS[MIPS.length - 1];
    }

    /** Маска для экрана загрузки (рисуется ванильной отрисовкой GUI). */
    public static final Identifier MASK_128 = Identifier.of("shaytanclient", "images/logo/logo_white_128.png");
    /** Крупная маска (экран загрузки на больших мониторах). */
    public static final Identifier MASK_512 = Identifier.of("shaytanclient", "images/logo/logo_white_512.png");

    /**
     * @param size  размер в GUI-единицах
     * @param alpha прозрачность 0..1
     * @param glow  сила свечения за знаком 0..1 (0 — без свечения)
     */
    public static void draw(MatrixStack m, float x, float y, float size, float alpha, float glow) {
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000, c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
        draw(m, x, y, size, alpha, glow, c1, c2);
    }

    /** Знак с диагональным градиентом c1 (сверху-слева) → c2 (снизу-справа). */
    public static void draw(MatrixStack m, float x, float y, float size, float alpha, float glow, int c1, int c2) {
        if (alpha <= 0.01f) return;
        float a = MathHelper.clamp(alpha, 0f, 1f);
        if (glow > 0.01f) {
            RenderUtil.drawGlow(m, x + size * 0.2f, y + size * 0.2f, size * 0.6f, size * 0.6f, size * 0.3f, size * 0.4f,
                    ColorUtil.applyAlpha(c1, 0.30f * glow * a), ColorUtil.applyAlpha(c2, 0.30f * glow * a));
        }
        double scale = MinecraftClient.getInstance().getWindow().getScaleFactor();
        Identifier id = pick((float) (size * scale));
        // чуть светлее концы градиента, чтобы знак читался на тёмном фоне
        int tl = ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.18f) | 0xFF000000, a);
        int br = ColorUtil.applyAlpha(ColorUtil.interpolateColor(c2, 0xFFFFFFFF, 0.10f) | 0xFF000000, a);
        int mid = ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, c2, 0.5f) | 0xFF000000, a);
        try {
            RenderUtil.enableRender();
            int gl = MinecraftClient.getInstance().getTextureManager().getTexture(id).getGlId();
            ShaderProgram shader = RenderSystem.setShader(ResourceProvider.TEXTURE_SHADER_KEY);
            RenderSystem.setShaderTexture(0, gl);
            shader.getUniform("Size").set(size, size);
            shader.getUniform("Radius").set(0f, 0f, 0f, 0f);
            shader.getUniform("Smoothness").set(1f);
            Matrix4f mat = m.peek().getPositionMatrix();
            BufferBuilder b = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
            b.vertex(mat, x, y, 0).texture(0f, 0f).color(tl);
            b.vertex(mat, x + size, y, 0).texture(1f, 0f).color(mid);
            b.vertex(mat, x + size, y + size, 0).texture(1f, 1f).color(br);
            b.vertex(mat, x, y + size, 0).texture(0f, 1f).color(mid);
            RenderUtil.render3D.endBuilding(b);
        } catch (Throwable ignored) {
        } finally {
            RenderUtil.disableRender();
        }
    }
}
