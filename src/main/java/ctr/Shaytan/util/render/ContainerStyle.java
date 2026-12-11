package ctr.Shaytan.util.render;

import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.util.color.ColorUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.*;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.resource.Resource;
import net.minecraft.screen.AbstractFurnaceScreenHandler;
import net.minecraft.screen.BrewingStandScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Единый стиль игровых контейнеров ShaytanClient (инвентарь, креатив, сундуки, печи, зельеварки,
 * верстак, наковальня и т.д.):
 *  - окно — глубокое тёмное стекло на гладком Dual Kawase, тонкая стеклянная кромка цвета темы;
 *  - из ванильных текстур окон "вырезается" серая подложка (палитра C6C6C6/8B8B8B/FFFFFF/555555/373737/000000),
 *    остаются только цветные детали (молот наковальни, книга стола зачарований...);
 *  - слоты — тёмные углублённые ячейки с тонкой обводкой, подсказки пустых слотов — свои векторные иконки;
 *  - стрелки, огонь печей, шкалы и пузырьки зельеварки — свои SVG->PNG иконки с плавной анимацией;
 *  - вкладки и скроллбар креатива, плашки эффектов и подсказки (тултипы) — в том же стекле.
 */
public final class ContainerStyle implements IMinecraft {
    private ContainerStyle() {
    }

    private static final String ICONS = "images/container/";

    // ===================================================================== вырезанные текстуры

    private static final Map<Identifier, Identifier> KEYED = new HashMap<>();

    /** Ванильная текстура окна без серой подложки (для текстур textures/gui/container/*). */
    public static Identifier keyed(Identifier id) {
        if (id == null || !"minecraft".equals(id.getNamespace()) || !id.getPath().startsWith("textures/gui/container/")) return id;
        Identifier cached = KEYED.get(id);
        if (cached != null) return cached;
        Identifier out = id;
        try {
            Optional<Resource> res = MinecraftClient.getInstance().getResourceManager().getResource(id);
            if (res.isPresent()) {
                NativeImage img;
                try (InputStream in = res.get().getInputStream()) {
                    img = NativeImage.read(in);
                }
                for (int y = 0; y < img.getHeight(); y++) {
                    for (int x = 0; x < img.getWidth(); x++) {
                        int c = img.getColorArgb(x, y);
                        if (((c >>> 24) & 0xFF) == 0) continue;
                        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                        // у креатива — все серые (там и пиксельный крестик удаления), у остальных — только палитра подложки
                        boolean creative = id.getPath().contains("creative_inventory");
                        if (r == g && g == b && (creative || r == 0xC6 || r == 0x8B || r == 0xFF || r == 0x55 || r == 0x37 || r == 0x00)) {
                            img.setColorArgb(x, y, 0);
                        }
                    }
                }
                out = Identifier.of("shaytanclient", "keyed/" + id.getPath().replace('/', '_'));
                MinecraftClient.getInstance().getTextureManager().registerTexture(out, new NativeImageBackedTexture(img));
            }
        } catch (Throwable t) {
            out = id;
        }
        KEYED.put(id, out);
        return out;
    }

    // ===================================================================== окно и слоты

    public static int accent() {
        return ColorUtil.getColorStyle(30) | 0xFF000000;
    }

    public static int accent2() {
        return ColorUtil.getColorStyle(150) | 0xFF000000;
    }

    public static int light(int c) {
        return ColorUtil.interpolateColor(c, 0xFFFFFFFF, 0.35f) | 0xFF000000;
    }

    /** Окно контейнера: глубокое тёмное стекло и тонкая кромка цвета темы. */
    public static void panel(MatrixStack m, float x, float y, float w, float h, float r, boolean glass) {
        if (glass) GlassUI.panel(m, x, y, w, h, r, 1f, 1f);
        else RenderUtil.drawShadow(m, x, y + 3f, w, h, r, 14f, ColorUtil.applyAlpha(0xFF000000, 0.4f));
        RenderUtil.drawRoundedRect(m, x, y, w, h, r, ColorUtil.applyAlpha(0xFF06070C, glass ? 0.55f : 0.92f));
        // мягкий свет темы сверху-слева
        RenderUtil.rectRGB(m, x, y, w, h, r,
                ColorUtil.applyAlpha(accent(), 0.07f), ColorUtil.applyAlpha(accent(), 0.0f),
                ColorUtil.applyAlpha(accent2(), 0.0f), ColorUtil.applyAlpha(accent2(), 0.04f));
        RenderUtil.drawRoundedBorder(m, x, y, w, h, r, 0.22f, ColorUtil.applyAlpha(light(accent()), 0.38f));
    }

    /** Ячейка слота: тёмное углубление, внутренняя тень сверху, тонкая обводка. */
    public static void slot(MatrixStack m, float x, float y) {
        RenderUtil.drawRoundedRect(m, x, y, 18, 18, 3.5f, ColorUtil.applyAlpha(0xFF020306, 0.78f));
        RenderUtil.rectRGB(m, x, y, 18, 6, 3.5f, ColorUtil.applyAlpha(0xFF000000, 0.35f), ColorUtil.applyAlpha(0xFF000000, 0f),
                ColorUtil.applyAlpha(0xFF000000, 0f), ColorUtil.applyAlpha(0xFF000000, 0.35f));
        RenderUtil.drawRoundedBorder(m, x, y, 18, 18, 3.5f, 0.2f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
    }

    /** Ниша под модельку игрока в инвентаре. */
    public static void niche(MatrixStack m, float x, float y, float w, float h) {
        RenderUtil.drawRoundedRect(m, x, y, w, h, 6, ColorUtil.applyAlpha(0xFF020306, 0.82f));
        RenderUtil.rectRGB(m, x, y, w, h, 6, ColorUtil.applyAlpha(accent(), 0.0f), ColorUtil.applyAlpha(accent(), 0.10f),
                ColorUtil.applyAlpha(accent2(), 0.10f), ColorUtil.applyAlpha(accent2(), 0.0f));
        RenderUtil.drawRoundedBorder(m, x, y, w, h, 6, 0.2f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
    }

    // ===================================================================== отрисовка иконок

    /** Кусок текстуры (u0..u1, v0..v1) с цветом слева/справа (градиент) — для заполнения шкал. */
    public static void tex(MatrixStack m, String icon, float x, float y, float w, float h, float u0, float v0, float u1, float v1, int cl, int cr) {
        if (w <= 0.01f || h <= 0.01f) return;
        try {
            RenderUtil.enableRender();
            int gl = MinecraftClient.getInstance().getTextureManager().getTexture(Identifier.of("shaytanclient", ICONS + icon + ".png")).getGlId();
            // ванильный шейдер текстуры: без масок по краю (наш texture.fsh срезал бы 1 px у мелких иконок)
            RenderSystem.setShader(net.minecraft.client.gl.ShaderProgramKeys.POSITION_TEX_COLOR);
            RenderSystem.setShaderTexture(0, gl);
            float ga = RenderUtil.globalAlpha;
            if (ga < 0.999f) {
                cl = ColorUtil.applyAlpha(cl, ColorUtil.getAlpha(cl) / 255f * ga);
                cr = ColorUtil.applyAlpha(cr, ColorUtil.getAlpha(cr) / 255f * ga);
            }
            Matrix4f mat = m.peek().getPositionMatrix();
            BufferBuilder b = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
            b.vertex(mat, x, y, 0).texture(u0, v0).color(cl);
            b.vertex(mat, x + w, y, 0).texture(u1, v0).color(cr);
            b.vertex(mat, x + w, y + h, 0).texture(u1, v1).color(cr);
            b.vertex(mat, x, y + h, 0).texture(u0, v1).color(cl);
            RenderUtil.render3D.endBuilding(b);
        } catch (Throwable ignored) {
        } finally {
            RenderUtil.disableRender();
        }
    }

    public static void icon(MatrixStack m, String icon, float x, float y, float w, float h, int color) {
        tex(m, icon, x, y, w, h, 0f, 0f, 1f, 1f, color, color);
    }

    private static float time() {
        return (System.currentTimeMillis() % 1_000_000L) / 1000f;
    }

    // ===================================================================== замена ванильных спрайтов

    /**
     * Вызывается вместо DrawContext.drawGuiTexture. @return true — нарисовали своё, ванильный спрайт не нужен.
     */
    public static boolean replaceSprite(DrawContext ctx, Identifier sprite, int x, int y, int w, int h) {
        String p = sprite.getPath();
        MatrixStack m = ctx.getMatrices();
        // прогресс печей и зельеварки — рисуем свои анимированные
        if (p.equals("container/furnace/lit_progress") || p.equals("container/furnace/burn_progress")
                || p.equals("container/blast_furnace/lit_progress") || p.equals("container/blast_furnace/burn_progress")
                || p.equals("container/smoker/lit_progress") || p.equals("container/smoker/burn_progress")
                || p.equals("container/brewing_stand/fuel_length") || p.equals("container/brewing_stand/brew_progress")
                || p.equals("container/brewing_stand/bubbles")) {
            return true;
        }
        if (p.startsWith("container/creative_inventory/tab_")) {
            ctx.draw();
            boolean selected = p.contains("_selected_");
            boolean top = p.contains("tab_top");
            float ty = top ? y : y + 4, th = 28;
            RenderUtil.drawRoundedRect(m, x + 1, ty, w - 2, th, 6, ColorUtil.applyAlpha(0xFF06070C, selected ? 0.92f : 0.80f));
            if (selected) {
                RenderUtil.rectRGB(m, x + 1, ty, w - 2, th, 6, ColorUtil.applyAlpha(accent(), 0.40f), ColorUtil.applyAlpha(accent(), 0.20f),
                        ColorUtil.applyAlpha(accent2(), 0.20f), ColorUtil.applyAlpha(accent2(), 0.40f));
                RenderUtil.drawRoundedBorder(m, x + 1, ty, w - 2, th, 6, 0.22f, ColorUtil.applyAlpha(light(accent()), 0.75f));
            } else {
                RenderUtil.drawRoundedBorder(m, x + 1, ty, w - 2, th, 6, 0.2f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
            }
            return true;
        }
        if (p.equals("container/creative_inventory/scroller") || p.equals("container/creative_inventory/scroller_disabled")) {
            ctx.draw();
            boolean on = !p.endsWith("disabled");
            int c = on ? light(accent()) : 0xFF6E717B;
            RenderUtil.drawRoundedRect(m, x + 3, y + 1, w - 6, h - 2, (w - 6) / 2f, ColorUtil.applyAlpha(c, on ? 0.9f : 0.5f));
            return true;
        }
        if (p.equals("container/inventory/effect_background_large") || p.equals("container/inventory/effect_background_small")
                || p.equals("container/inventory/effect_background_ambient")) {
            ctx.draw();
            RenderUtil.drawRoundedRect(m, x + 1, y + 1, w - 2, h - 2, 7, ColorUtil.applyAlpha(0xFF06070C, 0.86f));
            RenderUtil.drawRoundedBorder(m, x + 1, y + 1, w - 2, h - 2, 7, 0.2f, ColorUtil.applyAlpha(light(accent()), 0.30f));
            RenderUtil.drawRoundedRect(m, x + 3, y + 7, 2, h - 14, 1, ColorUtil.applyAlpha(light(accent()), 0.8f));
            return true;
        }
        if (p.equals("container/slot_highlight_back")) {
            ctx.draw();
            // спрайт 24x24 начинается на 4 px левее слота; ячейка — 18x18 от слота-1
            RenderUtil.drawRoundedRect(m, x + 3, y + 3, 18, 18, 3.5f, ColorUtil.applyAlpha(accent(), 0.22f));
            return true;
        }
        if (p.equals("container/slot_highlight_front")) {
            ctx.draw();
            RenderUtil.drawRoundedBorder(m, x + 3, y + 3, 18, 18, 3.5f, 0.22f, ColorUtil.applyAlpha(light(accent()), 0.85f));
            return true;
        }
        if (p.startsWith("container/slot/")) {
            String hint = switch (p.substring("container/slot/".length())) {
                case "helmet" -> "hint_helmet";
                case "chestplate" -> "hint_chestplate";
                case "leggings" -> "hint_leggings";
                case "boots" -> "hint_boots";
                case "shield" -> "hint_shield";
                case "potion" -> "hint_potion";
                case "brewing_fuel" -> "hint_blaze";
                default -> null;
            };
            if (hint == null) return false;
            ctx.draw();
            icon(m, hint, x + 2, y + 2, w - 4, h - 4, ColorUtil.applyAlpha(0xFFFFFFFF, 0.42f));
            return true;
        }
        if (p.equals("tooltip/background") || p.endsWith("_background") && p.startsWith("tooltip/")) {
            ctx.draw();
            // спрайт подсказки с полями 9 px; само окно — внутри
            RenderUtil.drawRoundedRect(m, x + 9, y + 9, w - 18, h - 18, 5, ColorUtil.applyAlpha(0xFF07080D, 0.95f));
            return true;
        }
        if (p.equals("tooltip/frame") || p.endsWith("_frame") && p.startsWith("tooltip/")) {
            ctx.draw();
            RenderUtil.drawRoundedBorder(m, x + 9, y + 9, w - 18, h - 18, 5, 0.2f, ColorUtil.applyAlpha(light(accent()), 0.45f));
            return true;
        }
        return false;
    }

    // ===================================================================== индикаторы по типу окна

    private static float cookShown = 0f, fuelShown = 0f, brewShown = 0f, brewFuelShown = 0f;

    /** Стрелки, огонь, шкалы — после фона, до предметов. x, y — угол окна. */
    public static void overlays(DrawContext ctx, Screen screen, ScreenHandler handler, int x, int y) {
        MatrixStack m = ctx.getMatrices();
        int a1 = accent(), a2 = accent2();
        if (screen instanceof AbstractFurnaceScreen<?> && handler instanceof AbstractFurnaceScreenHandler fh) {
            furnace(m, fh, x, y);
        } else if (screen instanceof BrewingStandScreen && handler instanceof BrewingStandScreenHandler bh) {
            brewing(m, bh, x, y);
        } else if (screen instanceof CraftingScreen) {
            icon(m, "arrow_empty", x + 90, y + 35, 22, 15, 0xFFFFFFFF);
        } else if (screen instanceof InventoryScreen) {
            icon(m, "arrow_small_empty", x + 135, y + 29, 16, 13, 0xFFFFFFFF);
        } else if (screen instanceof SmithingScreen) {
            icon(m, "arrow_empty", x + 68, y + 49, 22, 15, 0xFFFFFFFF);
        } else if (screen instanceof GrindstoneScreen) {
            icon(m, "arrow_empty", x + 95, y + 34, 22, 15, 0xFFFFFFFF);
        } else if (screen instanceof CartographyTableScreen) {
            icon(m, "arrow_empty", x + 38, y + 34, 22, 15, 0xFFFFFFFF);
        } else if (screen instanceof CreativeInventoryScreen && handler != null) {
            // слот удаления предметов — векторный крестик вместо пиксельного
            for (Slot sl : handler.slots) {
                if (sl != null && sl.x == 173 && sl.y == 112) {
                    icon(m, "hint_delete", x + 173, y + 112, 16, 16, ColorUtil.applyAlpha(0xFFFF8A8A, 0.85f));
                    break;
                }
            }
        } else if (screen instanceof AnvilScreen) {
            icon(m, "hint_plus", x + 53, y + 49, 13, 13, 0xFFFFFFFF);
            icon(m, "arrow_empty", x + 102, y + 48, 22, 15, 0xFFFFFFFF);
        }
    }

    private static float ease(float cur, float target, float speed) {
        float k = 1f - (float) Math.exp(-speed * 0.016f);
        float v = cur + (target - cur) * k;
        return Math.abs(v - target) < 0.002f ? target : v;
    }

    /** Печь: огонь наполняется снизу и мягко пульсирует, стрелка плавно заполняется градиентом темы. */
    private static void furnace(MatrixStack m, AbstractFurnaceScreenHandler fh, int x, int y) {
        float fuel = fh.isBurning() ? MathHelper.clamp(fh.getFuelProgress(), 0f, 1f) : 0f;
        float cook = MathHelper.clamp(fh.getCookProgress(), 0f, 1f);
        fuelShown = ease(fuelShown, fuel, 10f);
        cookShown = cook < cookShown - 0.3f ? cook : ease(cookShown, cook, 14f); // новый предмет — без "отката" назад
        float fx = x + 56, fy = y + 36;
        icon(m, "flame_empty", fx, fy, 14, 14, 0xFFFFFFFF);
        if (fuelShown > 0.005f) {
            float pulse = 0.85f + 0.15f * MathHelper.sin(time() * 6f);
            RenderUtil.drawShadow(m, fx + 3, fy + 4, 8, 9, 4, 6f * pulse, ColorUtil.applyAlpha(0xFFFF8A2A, 0.35f * fuelShown));
            float h = 14 * fuelShown;
            tex(m, "flame_fill", fx, fy + 14 - h, 14, h, 0f, 1f - fuelShown, 1f, 1f,
                    ColorUtil.applyAlpha(0xFFFFFFFF, pulse), ColorUtil.applyAlpha(0xFFFFFFFF, pulse));
        }
        float ax = x + 80, ay = y + 35;
        icon(m, "arrow_empty", ax, ay, 22, 15, 0xFFFFFFFF);
        if (cookShown > 0.005f) {
            float w = 22 * cookShown;
            int a = light(accent()), b = light(accent2());
            int mid = ColorUtil.interpolateColor(a, b, cookShown);
            RenderUtil.drawShadow(m, ax + 2, ay + 4, w - 2, 7, 3, 5f, ColorUtil.applyAlpha(a, 0.30f));
            tex(m, "arrow_mask", ax, ay, w, 15, 0f, 0f, cookShown, 1f, a, mid);
        }
    }

    /** Зельеварка: шкала огненного порошка, стрелка варки сверху вниз, поднимающиеся пузырьки. */
    private static void brewing(MatrixStack m, BrewingStandScreenHandler bh, int x, int y) {
        int fuel = bh.getFuel();
        int brewTime = bh.getBrewTime();
        brewFuelShown = ease(brewFuelShown, MathHelper.clamp(fuel / 20f, 0f, 1f), 10f);
        float brew = brewTime > 0 ? MathHelper.clamp(1f - brewTime / 400f, 0f, 1f) : 0f;
        brewShown = brew < brewShown - 0.3f ? brew : ease(brewShown, brew, 12f);

        // топливо: тонкая шкала с огненным градиентом
        float bx = x + 60, by = y + 44, bw = 18, bh2 = 4;
        RenderUtil.drawRoundedRect(m, bx, by, bw, bh2, 2, ColorUtil.applyAlpha(0xFF020306, 0.85f));
        RenderUtil.drawRoundedBorder(m, bx, by, bw, bh2, 2, 0.2f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f));
        if (brewFuelShown > 0.01f) {
            RenderUtil.drawShadow(m, bx, by, bw * brewFuelShown, bh2, 2, 4f, ColorUtil.applyAlpha(0xFFFF8A2A, 0.35f));
            RenderUtil.rectRGB(m, bx, by, Math.max(2f, bw * brewFuelShown), bh2, 2, 0xFFFF4D12, 0xFFFF4D12, 0xFFFFC23A, 0xFFFFC23A);
        }

        // стрелка варки
        float ax = x + 97, ay = y + 16;
        icon(m, "brew_empty", ax, ay, 9, 28, 0xFFFFFFFF);
        if (brewShown > 0.005f) {
            float h = 28 * brewShown;
            int a = light(accent()), b = light(accent2());
            RenderUtil.drawShadow(m, ax + 2, ay, 5, h, 2, 4f, ColorUtil.applyAlpha(a, 0.30f));
            tex(m, "brew_mask", ax, ay, 9, h, 0f, 0f, 1f, brewShown, a, b);
        }

        // пузырьки: поднимаются, пока идёт варка
        if (brewTime > 0) {
            float t = time();
            for (int i = 0; i < 5; i++) {
                float ph = (t * 0.55f + i * 0.2f) % 1f;
                float yy = y + 14 + 29 - ph * 29 - 4;
                float xx = x + 63 + 2 + i * 1.6f + MathHelper.sin(t * 3f + i * 1.7f) * 1.6f;
                float s = 3f + (i % 3) * 1.2f;
                float al = MathHelper.clamp(Math.min(ph * 4f, (1f - ph) * 3f), 0f, 1f);
                icon(m, "bubble", xx, yy, s, s, ColorUtil.applyAlpha(0xFFFFFFFF, al));
            }
        }
    }

    /** Подложки слотов для всех слотов окна. */
    public static void slots(MatrixStack m, ScreenHandler handler, int x, int y) {
        if (handler == null) return;
        for (Slot slot : handler.slots) {
            if (slot == null || !slot.isEnabled()) continue;
            slot(m, x + slot.x - 1, y + slot.y - 1);
        }
    }
}
