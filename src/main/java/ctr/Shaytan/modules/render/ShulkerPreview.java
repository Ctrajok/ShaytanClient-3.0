package ctr.Shaytan.modules.render;

import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BindSetting;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * Содержимое шалкера прямо в инвентаре, сундуке и любом другом окне:
 * при наведении на шалкер (или пока зажата кнопка) вместо подсказки показывается сетка 9×3.
 * Рисуется из MixinHandledScreen#drawMouseoverTooltip.
 */
@FunctionAnnotation(name = "ShulkerPreview", desc = "Содержимое шалкера при наведении в инвентаре и сундуках", type = Type.Render,
        keywords = {"шалкер", "шулкер", "shulker", "содержимое", "превью", "инвентарь", "сундук"})
public class ShulkerPreview extends Function {
    private final ModeSetting show = new ModeSetting("Показывать", "При наведении", "При наведении", "Зажать кнопку");
    private final BindSetting key = new BindSetting("Кнопка", GLFW.GLFW_KEY_LEFT_SHIFT, () -> show.is("Зажать кнопку"));
    private final BooleanSetting colored = new BooleanSetting("Цвет шалкера", true, "Подкрашивать окно в цвет шалкера");

    private static ShulkerPreview instance;

    public ShulkerPreview() {
        instance = this;
        addSettings(show, key, colored);
    }

    @Override
    public void onEvent(Event event) {
    }

    /**
     * Нарисовать превью для предмета под курсором.
     * @return true — нарисовали, обычную подсказку показывать не нужно
     */
    public static boolean tryRender(DrawContext ctx, ItemStack stack, int mouseX, int mouseY) {
        ShulkerPreview p = instance;
        if (p == null || !p.state || ClientManager.legitMode || stack == null || stack.isEmpty()) return false;
        if (!(stack.getItem() instanceof BlockItem bi) || !(bi.getBlock() instanceof ShulkerBoxBlock box)) return false;
        if (p.show.is("Зажать кнопку") && !p.keyHeld()) return false;
        p.render(ctx, stack, box.getColor(), mouseX, mouseY);
        return true;
    }

    private boolean keyHeld() {
        int k = key.getKey();
        if (k == 0 || k == -1) return true;
        long h = mc.getWindow().getHandle();
        if (k < -1) return GLFW.glfwGetMouseButton(h, -k - 2) == GLFW.GLFW_PRESS;
        return InputUtil.isKeyPressed(h, k);
    }

    private ItemStack lastStack = ItemStack.EMPTY;
    private long shownAt, lastFrame;

    private void render(DrawContext ctx, ItemStack stack, DyeColor color, int mx, int my) {
        ContainerComponent container = stack.get(DataComponentTypes.CONTAINER);
        // в компоненте пустые слоты в конце отброшены — дополняем до 27
        List<ItemStack> slots = new ArrayList<>(27);
        if (container != null) {
            var all = net.minecraft.util.collection.DefaultedList.ofSize(27, ItemStack.EMPTY);
            container.copyTo(all);
            slots.addAll(all);
        }
        while (slots.size() < 27) slots.add(ItemStack.EMPTY);
        int filled = (int) slots.stream().filter(st -> !st.isEmpty()).count();
        boolean empty = filled == 0;

        // плавное появление при наведении на новый шалкер
        long now = System.currentTimeMillis();
        if (stack != lastStack || now - lastFrame > 150) shownAt = now;
        lastStack = stack;
        lastFrame = now;
        float t = MathHelper.clamp((now - shownAt) / 160f, 0f, 1f);
        float ease = 1f - (1f - t) * (1f - t) * (1f - t);

        RenderFonts title = FontUtils.sf_medium[14], small = FontUtils.sf_medium[12];
        final float cell = 18f, pad = 6f, head = 17f;
        float w = 9 * cell + pad * 2;
        float h = head + (empty ? 18f : 3 * cell) + pad + 3f;
        float x = mx + 12, y = my - 14;
        int sw = ctx.getScaledWindowWidth(), sh = ctx.getScaledWindowHeight();
        if (x + w > sw - 3) x = Math.max(3, mx - 12 - w);
        if (y + h > sh - 3) y = Math.max(3, sh - 3 - h);
        if (y < 3) y = 3;

        int accent1 = ColorUtil.getColorStyle(30) | 0xFF000000, accent2 = ColorUtil.getColorStyle(150) | 0xFF000000;
        if (colored.get() && color != null) {
            int c = 0xFF000000 | (color.getEntityColor() & 0xFFFFFF);
            accent1 = c;
            accent2 = 0xFF000000 | mix(c & 0xFFFFFF, 0xFFFFFF, 0.35f);
        }

        MatrixStack m = ctx.getMatrices();
        ctx.draw();
        m.push();
        m.translate(0, 0, 400);
        // лёгкий "вылет" из-под курсора
        float sc = 0.94f + 0.06f * ease;
        m.translate(x + w / 2f, y + h / 2f, 0);
        m.scale(sc, sc, 1f);
        m.translate(-(x + w / 2f), -(y + h / 2f), 0);
        float a = ease;

        ctr.Shaytan.util.render.GlassUI.panel(m, x, y, w, h, 10f, 0.8f, a);
        // лёгкий отлив цвета шалкера поверх стекла
        RenderUtil.rectRGB(m, x, y, w, h, 10f,
                ColorUtil.applyAlpha(accent1, 0.14f * a), ColorUtil.applyAlpha(accent1, 0.0f),
                ColorUtil.applyAlpha(accent2, 0.0f), ColorUtil.applyAlpha(accent2, 0.08f * a));

        // заголовок: акцентная палочка + имя + заполненность
        RenderUtil.rectRGB(m, x + pad, y + 5f, 2f, 8f, 1f, accent1, accent2, accent2, accent1);
        String cnt = filled + "/27";
        float cntW = small != null ? small.getWidth(cnt) : mc.textRenderer.getWidth(cnt);
        if (title != null && small != null) {
            String name = stack.getName().getString();
            float maxW = w - pad * 2 - 10 - cntW - 6;
            while (name.length() > 3 && title.getWidth(name) > maxW) name = name.substring(0, name.length() - 2);
            if (!name.equals(stack.getName().getString())) name = name + "…";
            title.drawLeftAligned(m, name, x + pad + 6f, y + 4.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.95f * a));
            small.drawLeftAligned(m, cnt, x + w - pad - cntW, y + 5.5f,
                    ColorUtil.applyAlpha(filled >= 27 ? 0xFFFF6B6B : 0xFFB8BCC8, 0.9f * a));
        }
        // полоска заполненности
        float lw = w - pad * 2;
        RenderUtil.drawRoundedRect(m, x + pad, y + head - 1.5f, lw, 1f, 0.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.07f * a));
        if (filled > 0) {
            RenderUtil.rectRGB(m, x + pad, y + head - 1.5f, lw * filled / 27f, 1f, 0.5f,
                    ColorUtil.applyAlpha(accent1, 0.9f * a), ColorUtil.applyAlpha(accent1, 0.9f * a),
                    ColorUtil.applyAlpha(accent2, 0.9f * a), ColorUtil.applyAlpha(accent2, 0.9f * a));
        }

        float gx = x + pad, gy = y + head + 2f;
        if (empty) {
            String e = "Пусто";
            if (small != null) small.drawLeftAligned(m, e, x + (w - small.getWidth(e)) / 2f, gy + 4f, ColorUtil.applyAlpha(0xFF8A8E9C, a));
        } else {
            for (int i = 0; i < 27; i++) {
                float sx = gx + (i % 9) * cell, sy = gy + (i / 9) * cell;
                boolean has = !slots.get(i).isEmpty();
                RenderUtil.drawRoundedRect(m, sx + 0.5f, sy + 0.5f, cell - 1, cell - 1, 3f,
                        ColorUtil.applyAlpha(0xFFFFFFFF, (has ? 0.07f : 0.03f) * a));
                RenderUtil.drawRoundedBorder(m, sx + 0.5f, sy + 0.5f, cell - 1, cell - 1, 3f, 0.25f,
                        ColorUtil.applyAlpha(has ? accent1 : 0xFFFFFFFF, (has ? 0.22f : 0.06f) * a));
            }
            for (int i = 0; i < 27; i++) {
                ItemStack st = slots.get(i);
                if (st.isEmpty()) continue;
                int sx = Math.round(gx + (i % 9) * cell) + 1, sy = Math.round(gy + (i / 9) * cell) + 1;
                ctx.drawItem(st, sx, sy);
                ctx.drawStackOverlay(mc.textRenderer, st, sx, sy);
            }
        }
        ctx.draw();
        m.pop();
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
