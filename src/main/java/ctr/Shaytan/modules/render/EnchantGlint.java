package ctr.Shaytan.modules.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.awt.Color;
import java.io.InputStream;

/**
 * Свечение чар: свой цвет, скорость, масштаб и характер.
 *
 * Почему раньше было плохо видно предмет и узоры брони: свечение чар в игре — аддитивное (цвет^2 + фон), а
 * ванильная текстура фиолетовая. Мы умножали её на цвет и яркость 1.2 — получался плотный пересвеченный слой,
 * который съедал материал брони и её отделку (узоры). Теперь:
 *  - текстура свечения подменяется её серой копией (яркость пикселей та же), и только потом красится в цвет —
 *    оттенок чистый, без грязи от смешивания фиолетового с цветом;
 *  - сила по умолчанию — как у ванили, на броне отдельно слабее (узоры и материал остаются читаемыми).
 */
@FunctionAnnotation(name = "EnchantGlint", desc = "Цвет и характер свечения зачарованных предметов", type = Type.Render,
        keywords = {"чары", "зачарование", "glint", "свечение"})
public class EnchantGlint extends Function {
    public final ModeSetting colorMode = new ModeSetting("Цвет", "Тема", "Тема", "Радуга", "Свой", "Ванильный");
    public final ColorSetting color = new ColorSetting("Свой цвет", 0xFFB45CFF, () -> colorMode.is("Свой"));
    public final SliderSetting speed = new SliderSetting("Скорость", 1.0f, 0.1f, 5.0f, 0.1f);
    public final SliderSetting scale = new SliderSetting("Масштаб узора", 1.0f, 0.3f, 3.0f, 0.1f);
    // новые имена настроек: старые конфиги хранили пересвеченную яркость 1.2 — она не подтянется
    public final SliderSetting brightness = new SliderSetting("Сила свечения", 0.75f, 0.2f, 1.5f, 0.05f);
    public final SliderSetting armorFactor = new SliderSetting("На броне", 0.6f, 0.1f, 1.0f, 0.05f);
    public final ModeSetting pulse = new ModeSetting("Характер", "Ровный", "Ровный", "Пульс", "Мерцание");

    public EnchantGlint() {
        addSettings(colorMode, color, speed, scale, brightness, armorFactor, pulse);
    }

    /** Текущий цвет свечения (ARGB). */
    public int glintColor() {
        int c;
        if (colorMode.is("Ванильный")) {
            c = 0xFFFFFFFF;
        } else if (colorMode.is("Радуга")) {
            float hue = (System.currentTimeMillis() % 4000L) / 4000f;
            c = Color.HSBtoRGB(hue, 0.75f, 1f);
        } else if (colorMode.is("Свой")) {
            c = color.get();
        } else {
            c = ColorUtil.getColorStyle((System.currentTimeMillis() % 3600L) / 10f);
        }
        return c | 0xFF000000;
    }

    /** Множитель силы с учётом "характера" и того, броня это или предмет. */
    public float glintIntensity(boolean armor) {
        float b = brightness.get().floatValue();
        if (armor) b *= armorFactor.get().floatValue();
        double t = System.currentTimeMillis() / 1000.0 * speed.get().floatValue();
        if (pulse.is("Пульс")) b *= 0.65f + 0.35f * (float) (0.5 + 0.5 * Math.sin(t * 3.0));
        else if (pulse.is("Мерцание")) b *= 0.75f + 0.25f * (float) (0.5 + 0.5 * Math.sin(t * 11.0) * Math.sin(t * 4.3));
        return b;
    }

    /** Серая копия ванильной текстуры свечения (0 — не вышло, остаётся ванильная). */
    public int grayTexture(boolean entity) {
        if (colorMode.is("Ванильный") || grayFailed) return 0;
        try {
            if (entity) {
                if (grayEntity == null) grayEntity = makeGray(Identifier.ofVanilla("textures/misc/enchanted_glint_entity.png"));
                return grayEntity.getGlId();
            }
            if (grayItem == null) grayItem = makeGray(Identifier.ofVanilla("textures/misc/enchanted_glint_item.png"));
            return grayItem.getGlId();
        } catch (Throwable t) {
            grayFailed = true;
            System.err.println("[Shaytan] EnchantGlint: не удалось сделать серую текстуру свечения: " + t);
            return 0;
        }
    }

    private NativeImageBackedTexture grayItem, grayEntity;
    private boolean grayFailed;

    private static NativeImageBackedTexture makeGray(Identifier id) throws Exception {
        var res = mc.getResourceManager().getResource(id).orElseThrow();
        try (InputStream in = res.getInputStream(); NativeImage src = NativeImage.read(in)) {
            int w = src.getWidth(), h = src.getHeight();
            // яркость пикселей, нормированная на самый яркий: цвет потом задаёт ColorModulator
            float max = 1e-3f;
            float[] lum = new float[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = src.getColorArgb(x, y);
                    float l = (0.3f * (c >> 16 & 255) + 0.59f * (c >> 8 & 255) + 0.11f * (c & 255)) / 255f;
                    lum[y * w + x] = l;
                    max = Math.max(max, l);
                }
            }
            NativeImage out = new NativeImage(w, h, true);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = src.getColorArgb(x, y);
                    int g = Math.min(255, Math.round(lum[y * w + x] / max * 255f));
                    out.setColorArgb(x, y, (c & 0xFF000000) | (g << 16) | (g << 8) | g);
                }
            }
            NativeImageBackedTexture tex = new NativeImageBackedTexture(out);
            tex.setFilter(true, false);
            // свечение скользит по текстуре бесконечно — нужен повтор, а не обрезка по краю
            RenderSystem.bindTexture(tex.getGlId());
            GlStateManager._texParameter(GlConst.GL_TEXTURE_2D, GlConst.GL_TEXTURE_WRAP_S, GlConst.GL_REPEAT);
            GlStateManager._texParameter(GlConst.GL_TEXTURE_2D, GlConst.GL_TEXTURE_WRAP_T, GlConst.GL_REPEAT);
            return tex;
        }
    }

    @Override
    public void onEvent(Event event) {
    }
}
