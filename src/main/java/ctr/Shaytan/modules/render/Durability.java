package ctr.Shaytan.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.PanelStyle;
import ctr.Shaytan.util.render.RenderUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@FunctionAnnotation(name = "Durability", desc = "Показывает прочность брони и предметов в руках (двигается в чате)", type = Type.Render, keywords = {"прочность", "durability", "броня", "armor"})
public class Durability extends Function {

    private final MultiSetting items = new MultiSetting("Показывать",
            Arrays.asList("Броня", "Основная рука", "Вторая рука"),
            new String[]{"Броня", "Основная рука", "Вторая рука"});
    private final ModeSetting layout = new ModeSetting("Расположение", "Вертикально", "Вертикально", "Горизонтально");
    private final ModeSetting text = new ModeSetting("Текст", "Проценты", "Проценты", "Остаток", "Остаток / Макс");
    private final ModeSetting style = new ModeSetting("Стиль", PanelStyle.GLASS, PanelStyle.GLASS, PanelStyle.DARK, PanelStyle.THEME);
    private final SliderSetting opacity = new SliderSetting("Плотность", 80f, 0f, 100f, 5f);
    private final SliderSetting rounding = new SliderSetting("Закругление", 8f, 0f, 12f, 1f);
    private final BooleanSetting blur = new BooleanSetting("Размытие", true);
    private final BooleanSetting shadow = new BooleanSetting("Тень", true);
    private final BooleanSetting bars = new BooleanSetting("Полоски прочности", true);
    private final BooleanSetting onlyDamageable = new BooleanSetting("Только ломающиеся", true);
    private final BooleanSetting warn = new BooleanSetting("Предупреждать о поломке", true);
    private final SliderSetting warnPercent = new SliderSetting("Порог предупреждения %", 10f, 1f, 50f, 1f, warn::get);

    public final Dragging drag = ShaytanClient.getInstance().createDrag(this, "DurabilityHUD", 10, 330);

    /** Отпечаток предмета -> стадия предупреждения (1 — порог, 2 — критично). Не сбрасывается от переключения слотов. */
    private final java.util.Map<String, Integer> warned = new java.util.HashMap<>();

    public Durability() {
        addSettings(items, layout, text, style, opacity, rounding, blur, shadow, bars, onlyDamageable, warn, warnPercent);
    }

    private List<ItemStack> collect() {
        List<ItemStack> list = new ArrayList<>(6);
        if (items.get("Броня")) {
            // шлем -> ботинки
            for (int i = 3; i >= 0; i--) add(list, mc.player.getInventory().armor.get(i));
        }
        if (items.get("Основная рука")) add(list, mc.player.getMainHandStack());
        if (items.get("Вторая рука")) add(list, mc.player.getOffHandStack());
        return list;
    }

    private void add(List<ItemStack> list, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        if (onlyDamageable.get() && !stack.isDamageable()) return;
        list.add(stack);
    }

    private static float percent(ItemStack stack) {
        if (!stack.isDamageable() || stack.getMaxDamage() <= 0) return 1f;
        return Math.max(0f, (stack.getMaxDamage() - stack.getDamage()) / (float) stack.getMaxDamage());
    }

    private static int colorFor(float p) {
        // зелёный -> жёлтый -> красный
        int green = 0xFF5CFF7A, yellow = 0xFFFFE066, red = 0xFFFF5C5C;
        return p > 0.5f ? ColorUtil.interpolateColor(yellow, green, (p - 0.5f) * 2f) : ColorUtil.interpolateColor(red, yellow, p * 2f);
    }

    private String label(ItemStack stack) {
        if (!stack.isDamageable()) return stack.getCount() > 1 ? "x" + stack.getCount() : "";
        int max = stack.getMaxDamage();
        int left = max - stack.getDamage();
        return switch (text.get()) {
            case "Остаток" -> String.valueOf(left);
            case "Остаток / Макс" -> left + "/" + max;
            default -> Math.round(percent(stack) * 100f) + "%";
        };
    }

    /** Когда по этому отпечатку последний раз было уведомление — чтобы не спамить. */
    private final java.util.Map<String, Long> lastWarnAt = new java.util.HashMap<>();

    private void checkWarnings(List<ItemStack> list) {
        if (!warn.get()) {
            warned.clear();
            lastWarnAt.clear();
            return;
        }
        float threshold = warnPercent.get().floatValue() / 100f;

        // Одинаковые предметы (например, надетый шлем 10% и целый шлем в руке) дают один отпечаток.
        // Раньше каждый из них по очереди ставил и сбрасывал отметку — и уведомление летело каждый кадр.
        // Теперь по каждому отпечатку смотрим только самый изношенный экземпляр.
        java.util.Map<String, ItemStack> worst = new java.util.LinkedHashMap<>();
        for (ItemStack stack : list) {
            if (!stack.isDamageable()) continue;
            String key = fingerprint(stack);
            ItemStack prev = worst.get(key);
            if (prev == null || percent(stack) < percent(prev)) worst.put(key, stack);
        }

        long now = System.currentTimeMillis();
        for (var entry : worst.entrySet()) {
            String key = entry.getKey();
            ItemStack stack = entry.getValue();
            float p = percent(stack);
            int stage = p <= threshold * 0.4f ? 2 : p <= threshold ? 1 : 0;
            int done = warned.getOrDefault(key, 0);
            if (stage > done) {
                warned.put(key, stage);
                // защита от повторов: тот же предмет — не чаще раза в 30 секунд
                if (now - lastWarnAt.getOrDefault(key, 0L) < 30_000L) continue;
                lastWarnAt.put(key, now);
                Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, stage == 2 ? "Прочность — критично!" : "Прочность",
                        stack.getName().getString() + " — осталось " + Math.round(p * 100f) + "%", 4);
            } else if (stage == 0 && done > 0 && p > threshold + 0.05f) {
                // самый изношенный экземпляр теперь целый (починили) — снова можно предупредить
                warned.remove(key);
            }
        }
        if (warned.size() > 256) warned.clear();
        if (lastWarnAt.size() > 256) lastWarnAt.clear();
    }

    /** Отпечаток предмета без учёта прочности: тип + имя + чары. Одинаков, где бы предмет ни лежал. */
    private static String fingerprint(ItemStack stack) {
        Object ench = stack.get(net.minecraft.component.DataComponentTypes.ENCHANTMENTS);
        return net.minecraft.registry.Registries.ITEM.getId(stack.getItem()) + "|" + stack.getName().getString() + "|" + (ench == null ? 0 : ench.hashCode()) + "|" + stack.getMaxDamage();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventRender2D e)) return;
        drag.begin(e.getDrawContext().getMatrices());
        try {
            renderHud(e);
        } finally {
            drag.end(e.getDrawContext().getMatrices());
        }
    }

    private void renderHud(EventRender2D e) {
        if (mc.player == null || mc.world == null) return;

        List<ItemStack> list = collect();
        checkWarnings(list);

        boolean editing = mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen;
        boolean vertical = layout.is("Вертикально");
        var font = FontUtils.sf_medium[13];
        if (font == null) return;

        int pad = 4;
        float w, h;
        float rowH = 19f;
        float colW = 0f;
        float maxText = 0f;
        for (ItemStack s : list) maxText = Math.max(maxText, font.getWidth(label(s)));

        if (list.isEmpty()) {
            if (!editing) {
                drag.setWidth(60);
                drag.setHeight(20);
                return;
            }
            w = 74;
            h = 20;
        } else if (vertical) {
            w = pad * 2 + 16 + 5 + Math.max(24f, maxText) + 2;
            h = pad * 2 + list.size() * rowH - 2;
        } else {
            colW = Math.max(26f, maxText + 6f);
            w = pad * 2 + list.size() * colW;
            h = pad * 2 + 16 + 11 + (bars.get() ? 3 : 0);
        }
        drag.setWidth(w);
        drag.setHeight(h);

        float x = drag.getX();
        float y = drag.getY();
        DrawContext ctx = e.getDrawContext();
        MatrixStack m = ctx.getMatrices();

        ctx.draw();
        PanelStyle.draw(m, x, y, w, h, rounding.get().floatValue(), style.get(), opacity.get().floatValue() / 100f, blur.get(), shadow.get());

        if (list.isEmpty()) {
            ctr.Shaytan.util.render.HudIcons.draw(m, "durability", x + 7, y + 5f, 8f, 0.7f);
            FontUtils.sf_medium[12].drawLeftAligned(m, "Прочность", x + 18, y + 6f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.6f));
            return;
        }

        int bx = Math.round(x) + pad;
        int by = Math.round(y) + pad;
        for (int i = 0; i < list.size(); i++) {
            ItemStack stack = list.get(i);
            float p = percent(stack);
            int col = stack.isDamageable() ? colorFor(p) : 0xFFFFFFFF;
            String lbl = label(stack);

            if (vertical) {
                int iy = by + Math.round(i * rowH);
                ctx.drawItem(stack, bx, iy, i + 1);
                float tx = bx + 16 + 5;
                font.drawLeftAligned(m, lbl, tx, iy + (bars.get() && stack.isDamageable() ? 1.5f : 4f), ColorUtil.applyAlpha(col, 0.98f));
                if (bars.get() && stack.isDamageable()) {
                    float bw = w - pad * 2 - 16 - 5 - 2;
                    RenderUtil.drawRoundedRect(m, tx, iy + 12.5f, bw, 2.5f, 1.25f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f));
                    RenderUtil.drawRoundedRect(m, tx, iy + 12.5f, Math.max(2.5f, bw * p), 2.5f, 1.25f, col);
                }
            } else {
                int cx = bx + Math.round(i * colW);
                ctx.drawItem(stack, cx + Math.round((colW - 16) / 2f), by, i + 1);
                float tw = font.getWidth(lbl);
                font.drawLeftAligned(m, lbl, cx + (colW - tw) / 2f, by + 17.5f, ColorUtil.applyAlpha(col, 0.98f));
                if (bars.get() && stack.isDamageable()) {
                    float bw = colW - 6f;
                    RenderUtil.drawRoundedRect(m, cx + 3, by + 28f, bw, 2.5f, 1.25f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f));
                    RenderUtil.drawRoundedRect(m, cx + 3, by + 28f, Math.max(2.5f, bw * p), 2.5f, 1.25f, col);
                }
            }
        }
    }

    @Override
    protected void onDisable() {
        warned.clear();
        super.onDisable();
    }
}
