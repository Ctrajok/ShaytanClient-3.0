package ctr.Shaytan.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.PanelStyle;
import ctr.Shaytan.util.render.RenderUtil;

@FunctionAnnotation(name = "InventoryHUD", desc = "Показывает твой инвентарь на экране (двигается в чате)", type = Type.Render, keywords = {"инвентарь", "inventory", "inv"})
public class InventoryHUD extends Function {

    private final ModeSetting style = new ModeSetting("Стиль", PanelStyle.GLASS, PanelStyle.GLASS, PanelStyle.DARK, PanelStyle.THEME);
    private final SliderSetting opacity = new SliderSetting("Плотность", 80f, 0f, 100f, 5f);
    private final SliderSetting rounding = new SliderSetting("Закругление", 8f, 0f, 12f, 1f);
    private final BooleanSetting blur = new BooleanSetting("Размытие", true);
    private final BooleanSetting shadow = new BooleanSetting("Тень", true);
    private final BooleanSetting title = new BooleanSetting("Заголовок", true);
    private final BooleanSetting slots = new BooleanSetting("Ячейки слотов", true);
    private final BooleanSetting hideEmpty = new BooleanSetting("Скрывать пустой", false);
    private final BooleanSetting animate = new BooleanSetting("Анимация предметов", true, "Предметы мягко появляются, когда попадают в инвентарь");
    private final BooleanSetting heldCounter = new BooleanSetting("Сколько в руке", true, "Отдельное окно: сколько всего у тебя предмета, который держишь");

    public final Dragging drag = ShaytanClient.getInstance().createDrag(this, "InventoryHUD", 10, 260);
    public final Dragging heldDrag = ShaytanClient.getInstance().createDrag(this, "HeldItemHUD", 10, 330);

    // Анимация ячеек: что лежало в прошлом кадре и прогресс появления
    private final Item[] lastItem = new Item[36];
    private final int[] lastCount = new int[36];
    private final float[] pop = new float[36];
    private long lastNanos = 0L;
    private boolean primed = false;

    // Окно "в руке"
    private float heldAppear = 0f;
    private Item heldItem = null;
    private float heldCountAnim = 0f;

    public InventoryHUD() {
        // вид панели общий для всего HUD (стекло и плотность — в настройках HUD)
        addSettings(title, slots, hideEmpty, animate, heldCounter);
        for (int i = 0; i < 36; i++) pop[i] = 1f;
    }

    @Override
    protected void onEnable() {
        primed = false;
        super.onEnable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventRender2D e)) return;
        if (mc.player == null || mc.world == null) return;

        long now = System.nanoTime();
        float dt = lastNanos == 0L ? 0.016f : Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;
        trackSlots(dt);

        MatrixStack m = e.getDrawContext().getMatrices();
        drag.begin(m);
        try {
            renderInventory(e);
        } finally {
            drag.end(m);
        }
        if (heldCounter.get()) {
            heldDrag.begin(m);
            try {
                renderHeld(e, dt);
            } finally {
                heldDrag.end(m);
            }
        }
    }

    /** Запоминаем содержимое слотов: новое или пополнившееся — запускает анимацию появления. */
    private void trackSlots(float dt) {
        for (int i = 9; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().main.get(i);
            Item item = stack.isEmpty() ? null : stack.getItem();
            int count = stack.isEmpty() ? 0 : stack.getCount();
            if (primed && item != null && (item != lastItem[i] || count > lastCount[i])) {
                pop[i] = item != lastItem[i] ? 0f : Math.min(pop[i], 0.55f);
            }
            lastItem[i] = item;
            lastCount[i] = count;
            pop[i] = Math.min(1f, pop[i] + dt * 3.2f);
        }
        primed = true;
    }

    private void renderInventory(EventRender2D e) {
        int cell = 18;
        int pad = 6;
        int head = title.get() ? (int) ctr.Shaytan.util.render.HudStyle.HEADER_H + 1 : 0;
        int w = 9 * cell + pad * 2;
        int h = 3 * cell + pad * 2 + head;
        drag.setWidth(w);
        drag.setHeight(h);

        boolean empty = true;
        int used = 0;
        for (int i = 9; i < 36; i++) {
            if (!mc.player.getInventory().main.get(i).isEmpty()) {
                empty = false;
                used++;
            }
        }
        boolean editing = mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen;
        if (empty && hideEmpty.get() && !editing) return;

        float x = drag.getX();
        float y = drag.getY();
        DrawContext ctx = e.getDrawContext();
        MatrixStack m = ctx.getMatrices();
        float r = ctr.Shaytan.util.render.HudStyle.RADIUS;

        ctx.draw();
        ctr.Shaytan.util.render.HudStyle.panel(m, x, y, w, h, 1f);
        if (title.get()) {
            ctr.Shaytan.util.render.HudStyle.header(m, x, y, w, "Inventory", "inventory", used + "/27");
        }

        int baseX = Math.round(x) + pad;
        int baseY = Math.round(y) + pad + head;
        boolean anim = animate.get();
        int accent = ColorUtil.getColorStyle(30) | 0xFF000000;
        for (int i = 9; i < 36; i++) {
            int col = (i - 9) % 9;
            int row = (i - 9) / 9;
            int sx = baseX + col * cell;
            int sy = baseY + row * cell;
            float p = anim ? pop[i] : 1f;
            if (slots.get()) {
                ctr.Shaytan.util.render.HudStyle.slot(m, sx + 0.5f, sy + 0.5f, cell - 1);
                if (p < 1f) {
                    // вспышка ячейки цветом темы
                    RenderUtil.drawRoundedRect(m, sx + 0.5f, sy + 0.5f, cell - 1, cell - 1, Math.max(1f, r - 4f),
                            ColorUtil.applyAlpha(accent, 0.35f * (1f - p)));
                }
            }
            ItemStack stack = mc.player.getInventory().main.get(i);
            if (stack.isEmpty()) continue;
            if (p < 1f) {
                float s = easeOutBack(p);
                m.push();
                m.translate(sx + 9f, sy + 9f, 0f);
                m.scale(s, s, 1f);
                m.translate(-(sx + 9f), -(sy + 9f), 0f);
                ctx.drawItem(stack, sx + 1, sy + 1, i);
                ctx.drawStackOverlay(mc.textRenderer, stack, sx + 1, sy + 1);
                m.pop();
            } else {
                ctx.drawItem(stack, sx + 1, sy + 1, i);
                ctx.drawStackOverlay(mc.textRenderer, stack, sx + 1, sy + 1);
            }
        }
    }

    /** Окно: иконка предмета в руке, название и сколько его всего в инвентаре. */
    private void renderHeld(EventRender2D e, float dt) {
        DrawContext ctx = e.getDrawContext();
        MatrixStack m = ctx.getMatrices();
        ItemStack held = mc.player.getMainHandStack();
        boolean editing = mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen;
        boolean show = !held.isEmpty() || editing;

        if (!held.isEmpty()) {
            if (held.getItem() != heldItem) {
                heldItem = held.getItem();
                heldCountAnim = 0f;
            }
        }
        heldAppear += ((show ? 1f : 0f) - heldAppear) * Math.min(1f, dt * 10f);
        if (heldAppear < 0.02f) return;

        RenderFonts name = FontUtils.sf_medium[13];
        RenderFonts big = FontUtils.sf_bold[16];
        RenderFonts small = FontUtils.sf_medium[11];
        if (name == null || big == null || small == null) return;

        int total = 0;
        if (heldItem != null) {
            for (int i = 0; i < mc.player.getInventory().size(); i++) {
                ItemStack s = mc.player.getInventory().getStack(i);
                if (!s.isEmpty() && s.getItem() == heldItem) total += s.getCount();
            }
        }
        heldCountAnim += (total - heldCountAnim) * Math.min(1f, dt * 12f);
        if (Math.abs(total - heldCountAnim) < 0.5f) heldCountAnim = total;

        String title = held.isEmpty() ? "Пустая рука" : held.getName().getString();
        if (title.length() > 22) title = title.substring(0, 22) + "...";
        String countStr = String.valueOf(Math.round(heldCountAnim));
        int maxStack = held.isEmpty() ? 64 : Math.max(1, held.getMaxCount());
        String sub = held.isEmpty() ? "возьми предмет в руку"
                : (maxStack > 1 && total >= maxStack ? (total / maxStack) + " ст. + " + (total % maxStack) : "всего в инвентаре");

        float w = Math.max(110f, 30f + Math.max(name.getWidth(title), small.getWidth(sub)) + 8f + big.getWidth(countStr) + 8f);
        float h = 26f;
        heldDrag.setWidth(w);
        heldDrag.setHeight(h);

        float x = heldDrag.getX();
        float y = heldDrag.getY() + (1f - heldAppear) * 6f;
        float a = heldAppear;

        ctx.draw();
        ctr.Shaytan.util.render.HudStyle.panel(m, x, y, w, h, a);

        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        int c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
        ctr.Shaytan.util.render.HudStyle.slot(m, x + 4f, y + 4f, 18f);
        if (!held.isEmpty()) {
            ctx.drawItem(held, Math.round(x + 5f), Math.round(y + 5f));
            ctx.draw();
        }

        name.drawLeftAligned(m, title, x + 27f, y + 5f, ColorUtil.applyAlpha(0xFFF2F3F6, 0.95f * a));
        small.drawLeftAligned(m, sub, x + 27f, y + 15f, ColorUtil.applyAlpha(ctr.Shaytan.util.render.HudStyle.MUTED, a));
        if (!held.isEmpty()) {
            float cw = big.getWidth(countStr);
            big.renderGradientText(m, countStr, x + w - 7f - cw, y + (h - big.getHeight()) / 2f,
                    ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.3f), a), ColorUtil.applyAlpha(ColorUtil.interpolateColor(c2, 0xFFFFFFFF, 0.3f), a));
        }
    }

    private static float easeOutBack(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }
}
