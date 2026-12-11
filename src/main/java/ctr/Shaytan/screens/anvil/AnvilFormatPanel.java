package ctr.Shaytan.screens.anvil;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.util.Formatting;
import ctr.Shaytan.mixin.iface.AnvilScreenAccessor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Кнопка "Aa" рядом с наковальней: панель цветов, форматов и градиентов для названия предмета.
 * Пишет коды "&" (и "&#RRGGBB" для HEX) прямо в поле названия — их понимают серверы с цветными
 * наковальнями (Essentials, CMI и т.п.). В креативе можно сразу надеть настоящее цветное имя
 * на предмет в руке, без ограничения в 50 символов.
 */
public final class AnvilFormatPanel {
    private static final int BG_W = 176, BG_H = 166;
    private static final int PANEL_W = 136, PAD = 4, BTN = 20;
    private static final int LIMIT = 50; // столько символов сервер принимает в названии

    private static final char[] COLOR_CODES = "0123456789abcdef".toCharArray();
    private static final String[] COLOR_NAMES = {"Чёрный", "Тёмно-синий", "Тёмно-зелёный", "Бирюзовый", "Тёмно-красный", "Фиолетовый",
            "Золотой", "Серый", "Тёмно-серый", "Синий", "Зелёный", "Голубой", "Красный", "Розовый", "Жёлтый", "Белый"};

    private record Fmt(char code, String label, String name) {}
    private static final Fmt[] FORMATS = {
            new Fmt('l', "B", "Жирный"), new Fmt('o', "I", "Курсив"), new Fmt('n', "U", "Подчёркнутый"),
            new Fmt('m', "S", "Зачёркнутый"), new Fmt('k', "✦", "Магия (анимированные символы)"), new Fmt('r', "R", "Сбросить стиль")};

    private record Preset(String name, int... stops) {}
    private static final Preset[] PRESETS = {
            new Preset("Золото", 0xFFAA00, 0xFFF4A3, 0xFFD700, 0xFFAA00),
            new Preset("Огонь", 0xFF2A00, 0xFF8C00, 0xFFE14D),
            new Preset("Лёд", 0xE0FFFF, 0x7FDBFF, 0x3A7BFF),
            new Preset("Радуга", 0xFF3B3B, 0xFF9F1C, 0xFFF04D, 0x4DFF6A, 0x3BC9FF, 0xA35CFF),
            new Preset("Закат", 0xFF5F6D, 0xFFC371),
            new Preset("Токсик", 0x39FF14, 0x00C9A7)};

    private static boolean registered = false;
    private static boolean open = false;
    private static boolean hex = true;
    private static boolean boldGradient = false;
    private static String info = null;
    private static int infoColor = 0xFFBFC3D0;
    private static long infoUntil = 0;

    private AnvilFormatPanel() {}

    /** Подписаться на открытие экранов (один раз). enabled — включён ли модуль. */
    public static void register(BooleanSupplier enabled) {
        if (registered) return;
        registered = true;
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof AnvilScreen anvil)) return;
            ScreenEvents.afterRender(screen).register((s, ctx, mx, my, delta) -> {
                if (enabled.getAsBoolean()) render(anvil, ctx, mx, my);
            });
            ScreenMouseEvents.allowMouseClick(screen).register((s, mx, my, button) ->
                    !enabled.getAsBoolean() || !click(anvil, mx, my, button));
        });
    }

    // ------------------------------------------------------------------ раскладка

    private static int bgX(Screen s) { return (s.width - BG_W) / 2; }
    private static int bgY(Screen s) { return (s.height - BG_H) / 2; }

    /** Справа от наковальни, а если не влезает — слева. */
    private static int panelX(Screen s) {
        int right = bgX(s) + BG_W + 4;
        return right + PANEL_W <= s.width - 2 ? right : Math.max(2, bgX(s) - 4 - PANEL_W);
    }

    private static int buttonX(Screen s) {
        int px = panelX(s);
        return px > bgX(s) ? px : px + PANEL_W - BTN;
    }

    /** Верх панели; кнопка "Aa" сидит в её шапке. На маленьком экране панель поднимается, чтобы влезть. */
    private static int panelY(Screen s) { return Math.max(2, Math.min(bgY(s), s.height - panelH() - 2)); }

    /** Все кликабельные зоны панели — одним списком, чтобы рисовать и кликать одинаково. */
    private record Zone(int x, int y, int w, int h, Runnable action, Text tooltip) {
        boolean hit(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private static List<Zone> zones(AnvilScreen s, TextFieldWidget f) {
        List<Zone> out = new ArrayList<>();
        int x = panelX(s) + PAD, y = panelY(s) + 24;
        for (int i = 0; i < 16; i++) {
            char code = COLOR_CODES[i];
            out.add(new Zone(x + (i % 8) * 16, y + (i / 8) * 16, 14, 14, () -> insert(f, "&" + code),
                    Text.literal(COLOR_NAMES[i] + "  &" + code).formatted(Formatting.byCode(code))));
        }
        y += 34;
        for (int i = 0; i < FORMATS.length; i++) {
            Fmt fm = FORMATS[i];
            out.add(new Zone(x + i * 22, y, 20, 14, () -> insert(f, "&" + fm.code), Text.literal(fm.name + "  &" + fm.code)));
        }
        y += 28;
        for (int i = 0; i < PRESETS.length; i++) {
            Preset p = PRESETS[i];
            out.add(new Zone(x + (i % 2) * 65, y + (i / 2) * 16, 63, 14, () -> applyGradient(f, p),
                    Text.literal("Градиент на " + (f.getSelectedText().isEmpty() ? "весь текст" : "выделение"))));
        }
        y += 50;
        out.add(new Zone(x, y, 63, 14, () -> hex = !hex, Text.literal("HEX-цвета &#RRGGBB. Выключи, если сервер их не понимает")));
        out.add(new Zone(x + 65, y, 63, 14, () -> boldGradient = !boldGradient, Text.literal("Делать градиент жирным")));
        y += 16;
        out.add(new Zone(x, y, 63, 14, () -> {
            f.setText(strip(f.getText()));
            say("Коды убраны", 0xFFBFC3D0);
        }, Text.literal("Убрать все цвета и стили")));
        out.add(new Zone(x + 65, y, 63, 14, () -> applyCreative(f), Text.literal("Креатив: настоящее цветное имя на предмет в руке")));
        return out;
    }

    // ------------------------------------------------------------------ ввод

    private static boolean click(AnvilScreen s, double mx, double my, int button) {
        if (button != 0) return false;
        int bx = buttonX(s), by = panelY(s);
        if (mx >= bx && mx < bx + BTN && my >= by && my < by + BTN) {
            open = !open;
            return true;
        }
        if (!open) return false;
        TextFieldWidget f = field(s);
        if (f == null) return false;
        int px = panelX(s), py = panelY(s);
        if (mx < px || mx >= px + PANEL_W || my < py || my >= py + panelH()) return false;
        for (Zone z : zones(s, f)) {
            if (z.hit(mx, my)) {
                z.action.run();
                if (f.isActive()) {
                    s.setFocused(f);
                    f.setFocused(true);
                }
                break;
            }
        }
        return true; // клик по панели не уходит в наковальню
    }

    private static TextFieldWidget field(AnvilScreen s) {
        try {
            return ((AnvilScreenAccessor) s).getNameField();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Код в позицию курсора; если что-то выделено — красим выделение. */
    private static void insert(TextFieldWidget f, String code) {
        if (!f.isActive()) {
            say("Сначала положи предмет", 0xFFFF6B6B);
            return;
        }
        String sel = f.getSelectedText();
        String add = code + sel;
        if (f.getText().length() - sel.length() + add.length() > LIMIT) {
            say("Не влезает: максимум " + LIMIT + " символов", 0xFFFF6B6B);
            return;
        }
        f.write(add);
    }

    private static void applyGradient(TextFieldWidget f, Preset p) {
        if (!f.isActive()) {
            say("Сначала положи предмет", 0xFFFF6B6B);
            return;
        }
        String text = f.getText();
        String sel = f.getSelectedText();
        String target = strip(sel.isEmpty() ? text : sel);
        if (target.isBlank()) {
            say("Напиши название, потом жми градиент", 0xFFFF6B6B);
            return;
        }
        int budget = LIMIT - (sel.isEmpty() ? 0 : text.length() - sel.length());
        String g = gradient(target, p.stops, hex, boldGradient ? "&l" : "", budget);
        if (g == null) {
            say("Слишком длинно для градиента" + (hex ? " — выключи HEX" : ""), 0xFFFF6B6B);
            return;
        }
        if (sel.isEmpty()) f.setText(g);
        else f.write(g);
        say("Градиент «" + p.name + "»: " + f.getText().length() + "/" + LIMIT, 0xFF7FE0A0);
    }

    private static void applyCreative(TextFieldWidget f) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.interactionManager == null || !mc.player.getAbilities().creativeMode) {
            say("Только в креативе", 0xFFFF6B6B);
            return;
        }
        ItemStack held = mc.player.getMainHandStack();
        if (held.isEmpty()) {
            say("Возьми предмет в руку", 0xFFFF6B6B);
            return;
        }
        if (f.getText().isBlank()) {
            say("Название пустое", 0xFFFF6B6B);
            return;
        }
        ItemStack copy = held.copy();
        copy.set(DataComponentTypes.CUSTOM_NAME, parse(f.getText()));
        int slot = mc.player.getInventory().selectedSlot;
        mc.player.getInventory().setStack(slot, copy);
        mc.interactionManager.clickCreativeStack(copy, 36 + slot);
        say("Имя надето на предмет в руке", 0xFF7FE0A0);
    }

    private static void say(String text, int color) {
        info = text;
        infoColor = color;
        infoUntil = System.currentTimeMillis() + 3000;
    }

    // ------------------------------------------------------------------ отрисовка

    private static int panelH() { return 24 + 34 + 28 + 50 + 32 + 40; }

    private static void render(AnvilScreen s, DrawContext ctx, int mx, int my) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        var m = ctx.getMatrices();
        m.push();
        m.translate(0, 0, 400);

        int bx = buttonX(s), by = panelY(s);
        boolean hb = mx >= bx && mx < bx + BTN && my >= by && my < by + BTN;
        TextFieldWidget f = open ? field(s) : null;
        int px = panelX(s), py = panelY(s), ph = panelH();

        if (f != null) {
            ctx.fill(px, py, px + PANEL_W, py + ph, 0xE6101018);
            border(ctx, px, py, PANEL_W, ph, 0x40FFFFFF);
            int titleX = bx == px ? px + BTN + 4 : px + PAD;
            ctx.drawText(tr, gradientText("Оформление", PRESETS[0].stops), titleX, py + 6, 0xFFFFFFFF, true);
        }

        ctx.fill(bx, by, bx + BTN, by + BTN, open ? 0xE0303046 : hb ? 0xE0262636 : 0xD01A1A24);
        border(ctx, bx, by, BTN, BTN, open ? 0xFFFFAA00 : 0x60FFFFFF);
        Text aa = gradientText("Aa", PRESETS[0].stops);
        ctx.drawText(tr, aa, bx + (BTN - tr.getWidth(aa)) / 2, by + 6, 0xFFFFFFFF, true);

        if (f == null) {
            if (hb) ctx.drawTooltip(tr, Text.literal("Цвета и стиль названия"), mx, my);
            m.pop();
            return;
        }

        List<Zone> zones = zones(s, f);
        Text tooltip = null;
        for (int i = 0; i < zones.size(); i++) {
            Zone z = zones.get(i);
            boolean hover = z.hit(mx, my);
            if (hover) tooltip = z.tooltip;
            if (i < 16) {
                int rgb = Formatting.byCode(COLOR_CODES[i]).getColorValue();
                ctx.fill(z.x, z.y, z.x + z.w, z.y + z.h, 0xFF000000 | rgb);
                border(ctx, z.x, z.y, z.w, z.h, hover ? 0xFFFFFFFF : 0x50FFFFFF);
                continue;
            }
            ctx.fill(z.x, z.y, z.x + z.w, z.y + z.h, hover ? 0xFF34344A : 0xFF22222E);
            Text label = labelFor(i - 16);
            ctx.drawText(tr, label, z.x + (z.w - tr.getWidth(label)) / 2, z.y + 3, 0xFFE6E6EE, true);
        }

        int x = px + PAD;
        ctx.drawText(tr, "Градиенты", x, py + 24 + 34 + 16, 0xFF8A8A99, false);

        int ty = py + ph - 36;
        ctx.drawText(tr, "Предпросмотр:", x, ty, 0xFF8A8A99, false);
        String cnt = f.getText().length() + "/" + LIMIT;
        ctx.drawText(tr, cnt, px + PANEL_W - PAD - tr.getWidth(cnt), ty, f.getText().length() >= LIMIT ? 0xFFFF6B6B : 0xFF8A8A99, false);
        Text preview = parse(f.getText().isEmpty() ? "&7(пусто)" : f.getText());
        ctx.enableScissor(px + 1, ty + 9, px + PANEL_W - 1, ty + 22);
        ctx.drawText(tr, preview, x, ty + 11, 0xFFFFFFFF, true);
        ctx.disableScissor();
        if (info != null && System.currentTimeMillis() < infoUntil) {
            ctx.drawText(tr, tr.trimToWidth(info, PANEL_W - PAD * 2), x, ty + 24, infoColor, false);
        }

        if (tooltip != null) ctx.drawTooltip(tr, tooltip, mx, my);
        m.pop();
    }

    /** Надпись на кнопке по её номеру после 16 цветов. */
    private static Text labelFor(int i) {
        if (i < FORMATS.length) {
            Fmt fm = FORMATS[i];
            Formatting f = Formatting.byCode(fm.code);
            return fm.code == 'k' || fm.code == 'r' ? Text.literal(fm.label) : Text.literal(fm.label).formatted(f);
        }
        i -= FORMATS.length;
        if (i < PRESETS.length) return gradientText(PRESETS[i].name, PRESETS[i].stops);
        i -= PRESETS.length;
        return switch (i) {
            case 0 -> Text.literal("HEX: " + (hex ? "вкл" : "выкл")).formatted(hex ? Formatting.GREEN : Formatting.GRAY);
            case 1 -> Text.literal("Жирный: " + (boldGradient ? "да" : "нет")).formatted(boldGradient ? Formatting.GREEN : Formatting.GRAY);
            case 2 -> Text.literal("Очистить");
            default -> Text.literal("В креатив");
        };
    }

    private static void border(DrawContext ctx, int x, int y, int w, int h, int c) {
        ctx.fill(x, y, x + w, y + 1, c);
        ctx.fill(x, y + h - 1, x + w, y + h, c);
        ctx.fill(x, y, x + 1, y + h, c);
        ctx.fill(x + w - 1, y, x + w, y + h, c);
    }

    // ------------------------------------------------------------------ текст

    /** Убрать коды &x и &#RRGGBB. */
    public static String strip(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length()) {
                char n = Character.toLowerCase(s.charAt(i + 1));
                if (n == '#' && i + 8 <= s.length() && isHex(s.substring(i + 2, i + 8))) {
                    i += 7;
                    continue;
                }
                if (Formatting.byCode(n) != null) {
                    i++;
                    continue;
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    /** Строка с &-кодами → настоящий цветной текст (для предпросмотра и креатива). */
    public static MutableText parse(String s) {
        MutableText out = Text.empty();
        Style style = Style.EMPTY.withItalic(false);
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length()) {
                char n = Character.toLowerCase(s.charAt(i + 1));
                if (n == '#' && i + 8 <= s.length() && isHex(s.substring(i + 2, i + 8))) {
                    flush(out, buf, style);
                    style = Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(Integer.parseInt(s.substring(i + 2, i + 8), 16)));
                    i += 7;
                    continue;
                }
                Formatting f = Formatting.byCode(n);
                if (f != null) {
                    flush(out, buf, style);
                    if (f.isColor()) style = Style.EMPTY.withItalic(false).withColor(f);
                    else if (f == Formatting.RESET) style = Style.EMPTY.withItalic(false);
                    else style = style.withFormatting(f);
                    i++;
                    continue;
                }
            }
            buf.append(c);
        }
        flush(out, buf, style);
        return out;
    }

    private static void flush(MutableText out, StringBuilder buf, Style style) {
        if (buf.isEmpty()) return;
        out.append(Text.literal(buf.toString()).setStyle(style));
        buf.setLength(0);
    }

    private static boolean isHex(String s) {
        if (s.length() != 6) return false;
        for (char c : s.toCharArray()) if (Character.digit(c, 16) < 0) return false;
        return true;
    }

    /**
     * Градиент кодами, уложенный в бюджет символов. Буквы делятся на столько цветных отрезков,
     * сколько влезает: HEX-код занимает 8 символов, обычный — 2. null — не влезает совсем.
     */
    static String gradient(String plain, int[] stops, boolean hex, String fmt, int budget) {
        int visible = 0;
        for (char c : plain.toCharArray()) if (c != ' ') visible++;
        if (visible == 0) return plain;
        int per = (hex ? 8 : 2) + fmt.length();
        int maxSeg = (budget - plain.length()) / per;
        if (maxSeg < 1) return null;
        // в обычных цветах соседние отрезки часто совпадают — можно резать мельче
        int segs = Math.min(visible, hex ? maxSeg : Math.max(maxSeg, Math.min(visible, maxSeg * 2)));

        for (; segs >= 1; segs--) {
            StringBuilder b = new StringBuilder();
            String lastCode = null;
            int vi = 0;
            for (char c : plain.toCharArray()) {
                if (c != ' ') {
                    int seg = (int) ((long) vi * segs / visible);
                    double t = segs == 1 ? 0.0 : seg / (double) (segs - 1);
                    int rgb = sample(stops, t);
                    String code = hex ? String.format("&#%06X", rgb) : "&" + nearestLegacy(rgb);
                    if (!code.equals(lastCode)) {
                        b.append(code).append(fmt);
                        lastCode = code;
                    }
                    vi++;
                }
                b.append(c);
            }
            if (b.length() <= budget) return b.toString();
        }
        return null;
    }

    static int sample(int[] stops, double t) {
        if (stops.length == 1) return stops[0];
        double pos = Math.max(0, Math.min(1, t)) * (stops.length - 1);
        int i = Math.min(stops.length - 2, (int) Math.floor(pos));
        double k = pos - i;
        int a = stops[i], b = stops[i + 1];
        int r = (int) Math.round(((a >> 16) & 255) * (1 - k) + ((b >> 16) & 255) * k);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - k) + ((b >> 8) & 255) * k);
        int bl = (int) Math.round((a & 255) * (1 - k) + (b & 255) * k);
        return (r << 16) | (g << 8) | bl;
    }

    private static char nearestLegacy(int rgb) {
        char best = 'f';
        long bestD = Long.MAX_VALUE;
        for (char code : COLOR_CODES) {
            int c = Formatting.byCode(code).getColorValue();
            long dr = ((c >> 16) & 255) - ((rgb >> 16) & 255);
            long dg = ((c >> 8) & 255) - ((rgb >> 8) & 255);
            long db = (c & 255) - (rgb & 255);
            long d = dr * dr * 3 + dg * dg * 4 + db * db * 2;
            if (d < bestD) {
                bestD = d;
                best = code;
            }
        }
        return best;
    }

    /** Текст, раскрашенный по буквам — для подписей в самой панели. */
    static Text gradientText(String s, int[] stops) {
        MutableText out = Text.empty();
        int n = Math.max(1, s.length() - 1);
        for (int i = 0; i < s.length(); i++) {
            out.append(Text.literal(String.valueOf(s.charAt(i)))
                    .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(sample(stops, i / (double) n)))));
        }
        return out;
    }
}
