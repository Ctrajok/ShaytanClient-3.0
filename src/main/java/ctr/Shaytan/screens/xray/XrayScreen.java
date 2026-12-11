package ctr.Shaytan.screens.xray;

import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.render.Xray;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.GlassUI;
import ctr.Shaytan.util.render.RenderUtil;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Меню Xray. Слева — "Мои блоки" (клик — изменить цвет, × — убрать). Справа три режима:
 * настройки (добавить блок, лава, дистанция, яркость, клавиша меню), поиск блока для добавления и редактор цвета
 * (R/G/B/A от 0 до 255 с предпросмотром подсветки). Включается сам Xray в списке функций.
 * Открытие, закрытие и смена режимов анимированы.
 */
public class XrayScreen extends Screen {
    private final Xray xray;

    private static final float W = 470, H = 300, PAD = 10, ROW = 22, LEFT_W = 205;
    private float x, y;

    // анимации
    private long openedAt, closingAt = -1;
    private float modeAnim = 1f;        // 0..1 проявление текущего режима справа
    private int mode = 0, lastMode = 0; // 0 — настройки, 1 — выбор блока, 2 — цвет
    private float scrollMine = 0, scrollMineTarget = 0, scrollPick = 0, scrollPickTarget = 0;
    private final java.util.Map<Object, Float> hovers = new java.util.HashMap<>();
    private long lastFrame = System.nanoTime();
    private float dt = 0.016f;

    // данные
    private String query = "";
    /** Ctrl+A: весь текст поиска выделен — Backspace/Delete стирают его целиком, ввод заменяет. */
    private boolean queryAll = false;
    private static List<Block> ALL;
    private List<Block> filtered = new ArrayList<>();
    private Block editing = null;
    private int dragging = 0;   // 1 дистанция, 2 яркость, 10..13 — R G B A
    private boolean bindingMenu = false;

    public XrayScreen(Xray xray) {
        super(Text.literal("Xray"));
        this.xray = xray;
    }

    @Override
    protected void init() {
        if (openedAt == 0) openedAt = System.currentTimeMillis();
        if (ALL == null) {
            ALL = new ArrayList<>();
            for (Block b : Registries.BLOCK) {
                if (b == Blocks.AIR || b == Blocks.CAVE_AIR || b == Blocks.VOID_AIR) continue;
                ALL.add(b);
            }
            ALL.sort(Comparator.comparing(b -> b.getName().getString().toLowerCase(Locale.ROOT)));
        }
        refilter();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    /** Только для dev-проверки: открыть поиск блоков и вернуть текущий текст поиска. */
    public void devSearchMode() {
        setMode(1);
    }

    public String devQuery() {
        return query;
    }

    private void setMode(int m) {
        if (m == mode) return;
        lastMode = mode;
        mode = m;
        modeAnim = 0f;
    }

    private void refilter() {
        String q = query.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
        filtered = new ArrayList<>();
        for (Block b : ALL) {
            if (q.isEmpty()) {
                filtered.add(b);
                continue;
            }
            String name = b.getName().getString().toLowerCase(Locale.ROOT).replace('ё', 'е');
            String id = Registries.BLOCK.getId(b).getPath().replace('_', ' ');
            boolean ok = true;
            for (String tok : q.split("\\s+")) {
                if (!tok.isEmpty() && !name.contains(tok) && !id.contains(tok)) {
                    ok = false;
                    break;
                }
            }
            if (ok) filtered.add(b);
        }
        scrollPick = scrollPickTarget = 0;
    }

    // ================================================================== отрисовка

    private static RenderFonts f(int size) {
        RenderFonts[] arr = FontUtils.sf_medium;
        return arr == null ? null : arr[size];
    }

    private static RenderFonts fb(int size) {
        RenderFonts[] arr = FontUtils.sf_bold;
        return arr == null || arr[size] == null ? f(size) : arr[size];
    }

    private static float easeOut(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    private static float easeOutBack(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        float c1 = 1.3f, c3 = c1 + 1f;
        return 1f + c3 * (float) Math.pow(t - 1, 3) + c1 * (float) Math.pow(t - 1, 2);
    }

    /** Плавное значение наведения для элемента. */
    private float hover(Object key, boolean on) {
        float v = hovers.getOrDefault(key, 0f);
        v += ((on ? 1f : 0f) - v) * (1f - (float) Math.exp(-14f * dt));
        hovers.put(key, v);
        return v;
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
    }

    /** 0..1 — насколько окно открыто (с учётом закрытия). */
    private float openness() {
        long now = System.currentTimeMillis();
        if (closingAt >= 0) return 1f - easeOut((now - closingAt) / 170f);
        return MathHelper.clamp((now - openedAt) / 260f, 0f, 1f);
    }

    private float popScale() {
        float open = openness();
        return closingAt >= 0 ? 0.96f + 0.04f * open : 0.94f + 0.06f * easeOutBack(open);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        long nowNs = System.nanoTime();
        dt = Math.min(0.1f, (nowNs - lastFrame) / 1e9f);
        lastFrame = nowNs;
        float open = openness();
        if (closingAt >= 0 && open <= 0.001f) {
            super.close();
            return;
        }
        float in = closingAt >= 0 ? open : easeOut(open);
        float pop = popScale();
        modeAnim = Math.min(1f, modeAnim + dt / 0.22f);
        scrollMine += (scrollMineTarget - scrollMine) * Math.min(1f, dt * 16f);
        scrollPick += (scrollPickTarget - scrollPick) * Math.min(1f, dt * 16f);

        x = (width - W) / 2f;
        y = (height - H) / 2f + (1f - in) * 10f;
        MatrixStack m = ctx.getMatrices();
        ctx.draw();
        RenderUtil.drawRoundedRect(m, 0, 0, width, height, 0, ColorUtil.applyAlpha(0xFF05060A, 0.5f * in));
        m.push();
        m.translate(width / 2f, height / 2f, 0);
        m.scale(pop, pop, 1f);
        m.translate(-width / 2f, -height / 2f, 0);
        int mx = (int) ((mouseX - width / 2f) / pop + width / 2f), my = (int) ((mouseY - height / 2f) / pop + height / 2f);

        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000, c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
        GlassUI.panel(m, x, y, W, H, 14, 0.85f, in);
        RenderUtil.rectRGB(m, x, y, W, H, 14, ColorUtil.applyAlpha(c1, 0.07f * in), ColorUtil.applyAlpha(c1, 0f),
                ColorUtil.applyAlpha(c2, 0f), ColorUtil.applyAlpha(c2, 0.05f * in));

        RenderFonts title = fb(18), mid = f(13), small = f(11);
        if (title == null || mid == null || small == null) {
            m.pop();
            return;
        }
        // заголовок и состояние (включается Xray в списке функций)
        title.drawLeftAligned(m, "Xray", x + PAD + 2, y + 9, ColorUtil.applyAlpha(GlassUI.TEXT, in));
        boolean on = xray.state;
        float sx = x + PAD + 2 + title.getWidth("Xray") + 10;
        RenderUtil.drawShadow(m, sx, y + 14, 6, 6, 3, 3, ColorUtil.applyAlpha(on ? 0xFF34C759 : 0xFF8E8E93, 0.6f * in));
        RenderUtil.drawRoundedRect(m, sx, y + 14, 6, 6, 3, ColorUtil.applyAlpha(on ? 0xFF34C759 : 0xFF8E8E93, in));
        String st = on ? "работает · подсвечено " + xray.highlighted() : "выключен — включается в списке функций";
        small.drawLeftAligned(m, st, sx + 10, y + 13.5f, ColorUtil.applyAlpha(GlassUI.TEXT_SECONDARY, in));

        float colY = y + 36, colH = H - 36 - PAD;
        renderMine(ctx, m, x + PAD, colY, LEFT_W, colH, mx, my, in, mid, small, c1);

        float rx = x + PAD + LEFT_W + PAD, rw = x + W - PAD - rx;
        // смена режима: старый уходит влево, новый въезжает справа
        float e = easeOut(modeAnim);
        if (e < 1f) {
            m.push();
            m.translate(-14f * e, 0, 0);
            renderMode(ctx, m, lastMode, rx, colY, rw, colH, -9999, -9999, in * (1f - e), mid, small, c1, c2);
            m.pop();
        }
        m.push();
        m.translate(14f * (1f - e), 0, 0);
        renderMode(ctx, m, mode, rx, colY, rw, colH, mx, my, in * e, mid, small, c1, c2);
        m.pop();
        m.pop();
    }

    private void renderMode(DrawContext ctx, MatrixStack m, int md, float rx, float ry, float rw, float rh, int mx, int my, float a,
                            RenderFonts mid, RenderFonts small, int c1, int c2) {
        if (a <= 0.01f) return;
        if (md == 1) renderPicker(ctx, m, rx, ry, rw, rh, mx, my, a, mid, small);
        else if (md == 2 && editing != null) renderColor(ctx, m, rx, ry, rw, rh, mx, my, a, mid, small);
        else renderSettings(m, rx, ry, rw, rh, mx, my, a, mid, small, c1, c2);
    }

    private final java.util.Map<Block, float[]> toggles = new java.util.HashMap<>();

    /** Плавное положение ползунка переключателя 0..1. */
    private float toggleAnim(Block b, boolean on) {
        float[] v = toggles.computeIfAbsent(b, k -> new float[]{on ? 1f : 0f});
        v[0] += ((on ? 1f : 0f) - v[0]) * 0.25f;
        return v[0];
    }

    // ------------------------------------------------------------- мои блоки
    private void renderMine(DrawContext ctx, MatrixStack m, float lx, float ly, float lw, float lh, int mx, int my, float in,
                            RenderFonts mid, RenderFonts small, int c1) {
        RenderUtil.drawRoundedRect(m, lx, ly, lw, lh, 9, ColorUtil.applyAlpha(0xFFFFFFFF, 0.035f * in));
        mid.drawLeftAligned(m, "Мои блоки", lx + 9, ly + 7, ColorUtil.applyAlpha(GlassUI.TEXT, 0.9f * in));
        List<Block> mine = xray.getBlocks();
        String cnt = String.valueOf(mine.size());
        small.drawLeftAligned(m, cnt, lx + lw - 9 - small.getWidth(cnt), ly + 8, ColorUtil.applyAlpha(GlassUI.TEXT_SECONDARY, in));
        float listY = ly + 24, listH = lh - 28;
        scrollMineTarget = MathHelper.clamp(scrollMineTarget, 0, Math.max(0, mine.size() * ROW - listH));
        ctx.enableScissor((int) lx, (int) listY, (int) (lx + lw), (int) (listY + listH));
        if (mine.isEmpty()) {
            String e = "Пусто — нажми «Добавить блок»";
            small.drawLeftAligned(m, e, lx + (lw - small.getWidth(e)) / 2f, listY + 12, ColorUtil.applyAlpha(GlassUI.TEXT_TERTIARY, in));
        }
        for (int i = 0; i < mine.size(); i++) {
            float ry = listY + i * ROW - scrollMine;
            if (ry + ROW < listY || ry > listY + listH) continue;
            Block b = mine.get(i);
            boolean inList = my >= listY && my <= listY + listH;
            boolean hov = inList && inside(mx, my, lx + 4, ry, lw - 8, ROW - 2);
            float hv = hover(b, hov);
            boolean sel = b == editing && mode == 2;
            RenderUtil.drawRoundedRect(m, lx + 4, ry, lw - 8, ROW - 2, 6, ColorUtil.applyAlpha(0xFFFFFFFF, (0.03f + 0.05f * hv + (sel ? 0.06f : 0f)) * in));
            if (sel) RenderUtil.drawRoundedBorder(m, lx + 4, ry, lw - 8, ROW - 2, 6, 0.35f, ColorUtil.applyAlpha(c1, 0.8f * in));
            int col = xray.getColor(b);
            RenderUtil.drawShadow(m, lx + 9, ry + 6.5f, 7, 7, 3.5f, 3f, ColorUtil.applyAlpha(col | 0xFF000000, 0.5f * in));
            RenderUtil.drawRoundedRect(m, lx + 9, ry + 6.5f, 7, 7, 3.5f, ColorUtil.applyAlpha(col | 0xFF000000, in));
            drawIcon(ctx, b, lx + 20, ry + 2);
            boolean on = xray.isEnabled(b);
            float textA = on ? 1f : 0.45f;
            small.drawLeftAligned(m, trim(small, b.getName().getString(), lw - 100), lx + 40, ry + 6.5f, ColorUtil.applyAlpha(0xFFE8EAEE, textA * in));
            // переключатель вкл/выкл (блок остаётся в списке)
            float tw = 18, th = 10, tx = lx + lw - 54, ty = ry + (ROW - 2 - th) / 2f;
            float k = toggleAnim(b, on);
            int track = ColorUtil.interpolateColor(0x33FFFFFF, c1 | 0xFF000000, k);
            RenderUtil.drawRoundedRect(m, tx, ty, tw, th, th / 2f, ColorUtil.applyAlpha(track, (0.35f + 0.55f * k) * in));
            RenderUtil.drawRoundedRect(m, tx + 1.5f + (tw - th) * k, ty + 1.5f, th - 3, th - 3, (th - 3) / 2f, ColorUtil.applyAlpha(0xFFFFFFFF, in));
            // крупный крестик удаления с подложкой при наведении
            float cx = lx + lw - 18, cy = ry + (ROW - 2) / 2f;
            boolean xHover = hov && mx >= lx + lw - 28;
            if (xHover) RenderUtil.drawRoundedRect(m, cx - 8, cy - 8, 16, 16, 8, ColorUtil.applyAlpha(0xFFFF6B6B, 0.18f * in));
            var big = ctr.Shaytan.manager.fontManager.FontUtils.sf_medium[20] != null ? ctr.Shaytan.manager.fontManager.FontUtils.sf_medium[20] : mid;
            big.drawLeftAligned(m, "×", cx - big.getWidth("×") / 2f, cy - big.getHeight() / 2f + 0.5f,
                    ColorUtil.applyAlpha(xHover ? 0xFFFF6B6B : GlassUI.TEXT_SECONDARY, (0.55f + 0.45f * hv) * in));
        }
        ctx.draw();
        ctx.disableScissor();
    }

    // ------------------------------------------------------------- настройки
    private void renderSettings(MatrixStack m, float rx, float ry, float rw, float rh, int mx, int my, float a,
                                RenderFonts mid, RenderFonts small, int c1, int c2) {
        boolean hAdd = inside(mx, my, rx, ry, rw, 26);
        float hv = hover("add", hAdd);
        RenderUtil.drawRoundedRect(m, rx, ry, rw, 26, 13, ColorUtil.applyAlpha(0xFFFFFFFF, (0.06f + 0.05f * hv) * a));
        RenderUtil.rectRGB(m, rx, ry, rw, 26, 13, ColorUtil.applyAlpha(c1, (0.22f + 0.15f * hv) * a), ColorUtil.applyAlpha(c1, 0.08f * a),
                ColorUtil.applyAlpha(c2, 0.08f * a), ColorUtil.applyAlpha(c2, (0.22f + 0.15f * hv) * a));
        if (hv > 0.02f) RenderUtil.drawGlowBorder(m, rx, ry, rw, 26, 13, 0.8f, 3f, 0.3f * hv * a,
                ColorUtil.applyAlpha(c1, a), ColorUtil.applyAlpha(c2, a), 1.6f);
        String add = "+  Добавить блок";
        mid.drawLeftAligned(m, add, rx + (rw - mid.getWidth(add)) / 2f, ry + 8, ColorUtil.applyAlpha(GlassUI.TEXT, a));

        float yy = ry + 34;
        RenderUtil.drawRoundedRect(m, rx, yy, rw, 26, 8, ColorUtil.applyAlpha(0xFFFFFFFF, 0.035f * a));
        RenderUtil.drawRoundedRect(m, rx + 9, yy + 10, 6, 6, 3, ColorUtil.applyAlpha(0xFFFF6A00, a));
        mid.drawLeftAligned(m, "Показывать лаву", rx + 21, yy + 8, ColorUtil.applyAlpha(0xFFE8EAEE, a));
        drawSwitch(m, rx + rw - 36, yy + 6, xray.showLava.get(), a, c1, c2);

        yy += 32;
        drawSlider(m, rx, yy, rw, "Дистанция", xray.distance, 4.0, xray.distance.get().intValue() + " бл.", dragging == 1, mx, a, mid, small, c1, c2);
        yy += 42;
        drawSlider(m, rx, yy, rw, "Яркость", xray.opacity, 0.05, Math.round(xray.opacity.get().doubleValue() * 100) + "%", dragging == 2, mx, a, mid, small, c1, c2);
        yy += 42;
        RenderUtil.drawRoundedRect(m, rx, yy, rw, 24, 8, ColorUtil.applyAlpha(0xFFFFFFFF, 0.035f * a));
        mid.drawLeftAligned(m, "Клавиша меню", rx + 9, yy + 7, ColorUtil.applyAlpha(0xFFE8EAEE, a));
        String key = bindingMenu ? "нажми клавишу…" : keyName(xray.menuKey.getKey());
        float kw = Math.max(34, small.getWidth(key) + 14), kx = rx + rw - 6 - kw;
        float kh = hover("key", inside(mx, my, kx, yy + 4, kw, 16));
        RenderUtil.drawRoundedRect(m, kx, yy + 4, kw, 16, 8, ColorUtil.applyAlpha(0xFFFFFFFF, (0.07f + 0.06f * kh) * a));
        if (bindingMenu) RenderUtil.drawGlowBorder(m, kx, yy + 4, kw, 16, 8, 0.8f, 3f, 0.4f * a, ColorUtil.applyAlpha(c1, a), ColorUtil.applyAlpha(c2, a), 3f);
        small.drawLeftAligned(m, key, kx + (kw - small.getWidth(key)) / 2f, yy + 8, ColorUtil.applyAlpha(GlassUI.TEXT, a));

        String hint = "Нажми на блок слева — поменять цвет его подсветки";
        small.drawLeftAligned(m, hint, rx + (rw - small.getWidth(hint)) / 2f, ry + rh - 12, ColorUtil.applyAlpha(GlassUI.TEXT_TERTIARY, a));
    }

    // ------------------------------------------------------------- выбор блока
    private void renderPicker(DrawContext ctx, MatrixStack m, float rx, float ry, float rw, float rh, int mx, int my, float a,
                              RenderFonts mid, RenderFonts small) {
        drawBack(m, rx, ry, mx, my, a, mid);
        float fx = rx + 32, fw = rw - 32;
        RenderUtil.drawRoundedRect(m, fx, ry, fw, 24, 12, ColorUtil.applyAlpha(0xFFFFFFFF, 0.06f * a));
        RenderUtil.drawRoundedBorder(m, fx, ry, fw, 24, 12, 0.35f, ColorUtil.applyAlpha(ColorUtil.getColorStyle(30) | 0xFF000000, 0.6f * a));
        boolean caret = (System.currentTimeMillis() / 500) % 2 == 0;
        if (queryAll && !query.isEmpty()) {
            // выделение всего текста (Ctrl+A) — подложка цвета темы под словом
            float selW = Math.min(small.getWidth(query), fw - 18);
            RenderUtil.drawRoundedRect(m, fx + 9, ry + 6.5f, selW + 2, small.getHeight() + 2, 2f, ColorUtil.applyAlpha(ColorUtil.getColorStyle(30) | 0xFF000000, 0.45f * a));
        }
        String shown = query.isEmpty() ? "Поиск блока (рус/англ)…" : query + (caret && !queryAll ? "|" : "");
        small.drawLeftAligned(m, trim(small, shown, fw - 18), fx + 10, ry + 8, ColorUtil.applyAlpha(query.isEmpty() ? GlassUI.TEXT_TERTIARY : GlassUI.TEXT, a));

        float listY = ry + 30, listH = rh - 30;
        scrollPickTarget = MathHelper.clamp(scrollPickTarget, 0, Math.max(0, filtered.size() * ROW - listH));
        ctx.enableScissor((int) rx, (int) listY, (int) (rx + rw + 20), (int) (listY + listH));
        int first = Math.max(0, (int) (scrollPick / ROW) - 1), last = Math.min(filtered.size(), first + (int) (listH / ROW) + 3);
        for (int i = first; i < last; i++) {
            float yy = listY + i * ROW - scrollPick;
            Block b = filtered.get(i);
            boolean added = xray.hasBlock(b);
            boolean hov = my >= listY && my <= listY + listH && inside(mx, my, rx, yy, rw, ROW - 2);
            float hv = hover("p" + i, hov);
            RenderUtil.drawRoundedRect(m, rx, yy, rw, ROW - 2, 6, ColorUtil.applyAlpha(0xFFFFFFFF, (0.03f + 0.05f * hv) * a));
            if (added) RenderUtil.drawRoundedRect(m, rx + rw - 30, yy + 7, 6, 6, 3, ColorUtil.applyAlpha(0xFF34C759, a));
            drawIcon(ctx, b, rx + 4, yy + 2);
            small.drawLeftAligned(m, trim(small, b.getName().getString(), rw - 60), rx + 24, yy + 6.5f, ColorUtil.applyAlpha(0xFFE8EAEE, a));
            String mark = added ? "×" : "+";
            int mc = added ? (hov ? 0xFFFF6B6B : GlassUI.TEXT_SECONDARY) : (hov ? GlassUI.TEXT : GlassUI.TEXT_TERTIARY);
            mid.drawLeftAligned(m, mark, rx + rw - 16, yy + 3.5f, ColorUtil.applyAlpha(mc, a));
        }
        if (filtered.isEmpty()) {
            String e = "Ничего не найдено";
            small.drawLeftAligned(m, e, rx + (rw - small.getWidth(e)) / 2f, listY + 12, ColorUtil.applyAlpha(GlassUI.TEXT_TERTIARY, a));
        }
        ctx.draw();
        ctx.disableScissor();
    }

    // ------------------------------------------------------------- цвет блока
    private void renderColor(DrawContext ctx, MatrixStack m, float rx, float ry, float rw, float rh, int mx, int my, float a,
                             RenderFonts mid, RenderFonts small) {
        drawBack(m, rx, ry, mx, my, a, mid);
        drawIcon(ctx, editing, rx + 32, ry + 4);
        mid.drawLeftAligned(m, trim(mid, editing.getName().getString(), rw - 60), rx + 52, ry + 7, ColorUtil.applyAlpha(GlassUI.TEXT, a));

        int col = xray.getColor(editing);
        int ca = (col >>> 24) & 255, cr = (col >> 16) & 255, cg = (col >> 8) & 255, cb = col & 255;
        // предпросмотр: так блок будет выглядеть сквозь стену (заливка + обводка поверх "камня")
        float py = ry + 32, ph = 54;
        RenderUtil.drawRoundedRect(m, rx, py, rw, ph, 10, ColorUtil.applyAlpha(0xFF2B2D33, a));
        float cell = (rw - 8) / 9f;
        for (int i = 0; i < 9; i++) for (int j = 0; j < 3; j++) {
            if (((i + j) & 1) == 0) RenderUtil.drawRoundedRect(m, rx + 4 + i * cell, py + 4 + j * 15.3f, cell, 15.3f, 0,
                    ColorUtil.applyAlpha(0xFF33363D, a));
        }
        float bx = rx + rw / 2f - 18, by = py + ph / 2f - 18;
        float ka = ca / 255f;
        RenderUtil.drawShadow(m, bx, by, 36, 36, 4, 10, ColorUtil.applyAlpha(col | 0xFF000000, 0.45f * ka * a));
        RenderUtil.drawRoundedRect(m, bx, by, 36, 36, 3, ColorUtil.applyAlpha(col | 0xFF000000, 0.28f * ka * a));
        RenderUtil.drawRoundedBorder(m, bx, by, 36, 36, 3, 0.6f, ColorUtil.applyAlpha(col | 0xFF000000, 0.95f * ka * a));
        String hex = String.format("#%02X%02X%02X · %d%%", cr, cg, cb, Math.round(ka * 100));
        small.drawLeftAligned(m, hex, rx + 8, py + ph - 12, ColorUtil.applyAlpha(GlassUI.TEXT_SECONDARY, a));

        // ползунки 0..255 с градиентной дорожкой текущего канала
        float sy = py + ph + 8;
        String[] names = {"R", "G", "B", "A"};
        int[] vals = {cr, cg, cb, ca};
        for (int ch = 0; ch < 4; ch++) {
            float ty = sy + ch * 24;
            int id = 10 + ch;
            float tx = rx + 22, tw = rw - 62;
            if (dragging == id) {
                vals[ch] = (int) Math.round(MathHelper.clamp((mx - tx) / tw, 0, 1) * 255);
                xray.setColor(editing, (vals[3] << 24) | (vals[0] << 16) | (vals[1] << 8) | vals[2]);
            }
            int from, to;
            if (ch == 0) {
                from = 0xFF000000 | (cg << 8) | cb;
                to = 0xFF000000 | (255 << 16) | (cg << 8) | cb;
            } else if (ch == 1) {
                from = 0xFF000000 | (cr << 16) | cb;
                to = 0xFF000000 | (cr << 16) | (255 << 8) | cb;
            } else if (ch == 2) {
                from = 0xFF000000 | (cr << 16) | (cg << 8);
                to = 0xFF000000 | (cr << 16) | (cg << 8) | 255;
            } else {
                from = (col & 0xFFFFFF) | 0x10000000;
                to = col | 0xFF000000;
            }
            mid.drawLeftAligned(m, names[ch], rx + 4, ty + 3, ColorUtil.applyAlpha(GlassUI.TEXT_SECONDARY, a));
            RenderUtil.rectRGB(m, tx, ty + 4, tw, 8, 4, ColorUtil.applyAlpha(from, a), ColorUtil.applyAlpha(from, a),
                    ColorUtil.applyAlpha(to, a), ColorUtil.applyAlpha(to, a));
            RenderUtil.drawRoundedBorder(m, tx, ty + 4, tw, 8, 4, 0.3f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.15f * a));
            float kx = tx + tw * (vals[ch] / 255f);
            float kh = hover("ch" + ch, dragging == id || inside(mx, my, tx - 4, ty, tw + 8, 16));
            float ks = 9 + 2 * kh;
            RenderUtil.drawShadow(m, kx - ks / 2f, ty + 8 - ks / 2f, ks, ks, ks / 2f, 4, ColorUtil.applyAlpha(0xFF000000, 0.5f * a));
            RenderUtil.drawRoundedRect(m, kx - ks / 2f, ty + 8 - ks / 2f, ks, ks, ks / 2f, ColorUtil.applyAlpha(0xFFFFFFFF, a));
            String v = String.valueOf(vals[ch]);
            small.drawLeftAligned(m, v, rx + rw - 4 - small.getWidth(v), ty + 4.5f, ColorUtil.applyAlpha(GlassUI.TEXT, a));
        }
        // сбросить на автоматический цвет
        float by2 = sy + 4 * 24 + 2;
        boolean custom = xray.hasCustomColor(editing);
        float rh2 = hover("reset", inside(mx, my, rx, by2, rw, 20));
        RenderUtil.drawRoundedRect(m, rx, by2, rw, 20, 10, ColorUtil.applyAlpha(0xFFFFFFFF, (custom ? 0.06f + 0.06f * rh2 : 0.03f) * a));
        String rs = custom ? "Вернуть автоматический цвет" : "Сейчас автоматический цвет";
        small.drawLeftAligned(m, rs, rx + (rw - small.getWidth(rs)) / 2f, by2 + 6, ColorUtil.applyAlpha(custom ? GlassUI.TEXT : GlassUI.TEXT_TERTIARY, a));
    }

    private void drawBack(MatrixStack m, float rx, float ry, int mx, int my, float a, RenderFonts mid) {
        float hv = hover("back", inside(mx, my, rx, ry, 26, 24));
        RenderUtil.drawRoundedRect(m, rx, ry, 26, 24, 12, ColorUtil.applyAlpha(0xFFFFFFFF, (0.05f + 0.07f * hv) * a));
        mid.drawLeftAligned(m, "←", rx + 8, ry + 6.5f, ColorUtil.applyAlpha(GlassUI.TEXT, a));
    }

    private void drawSlider(MatrixStack m, float rx, float yy, float rw, String label, SliderSetting set, double step,
                            String value, boolean drag, int mx, float a, RenderFonts mid, RenderFonts small, int c1, int c2) {
        RenderUtil.drawRoundedRect(m, rx, yy, rw, 36, 8, ColorUtil.applyAlpha(0xFFFFFFFF, 0.035f * a));
        mid.drawLeftAligned(m, label, rx + 9, yy + 6, ColorUtil.applyAlpha(0xFFE8EAEE, a));
        small.drawLeftAligned(m, value, rx + rw - 9 - small.getWidth(value), yy + 7, ColorUtil.applyAlpha(GlassUI.TEXT_SECONDARY, a));
        float sx = rx + 9, sw = rw - 18, sy = yy + 25;
        double min = set.getMin(), max = set.getMax();
        if (drag) set.set(Math.round((min + MathHelper.clamp((mx - sx) / sw, 0, 1) * (max - min)) / step) * step);
        float v = (float) ((set.get().doubleValue() - min) / (max - min));
        RenderUtil.drawRoundedRect(m, sx, sy, sw, 3, 1.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.1f * a));
        RenderUtil.rectRGB(m, sx, sy, Math.max(3, sw * v), 3, 1.5f, ColorUtil.applyAlpha(c1, a), ColorUtil.applyAlpha(c1, a),
                ColorUtil.applyAlpha(c2, a), ColorUtil.applyAlpha(c2, a));
        RenderUtil.drawShadow(m, sx + sw * v - 4.5f, sy - 3f, 9, 9, 4.5f, 4, ColorUtil.applyAlpha(c1, 0.5f * a));
        RenderUtil.drawRoundedRect(m, sx + sw * v - 4.5f, sy - 3f, 9, 9, 4.5f, ColorUtil.applyAlpha(0xFFFFFFFF, a));
    }

    private void drawSwitch(MatrixStack m, float sx, float sy, boolean on, float a, int c1, int c2) {
        float k = hover("lava", on);
        RenderUtil.drawRoundedRect(m, sx, sy, 28, 14, 7, ColorUtil.applyAlpha(0xFF3A3B42, a));
        if (k > 0.01f) RenderUtil.rectRGB(m, sx, sy, 28, 14, 7, ColorUtil.applyAlpha(c1, k * a), ColorUtil.applyAlpha(c1, k * a),
                ColorUtil.applyAlpha(c2, k * a), ColorUtil.applyAlpha(c2, k * a));
        float kx = sx + 2 + 14 * k;
        RenderUtil.drawShadow(m, kx, sy + 2, 10, 10, 5, 3, ColorUtil.applyAlpha(0xFF000000, 0.4f * a));
        RenderUtil.drawRoundedRect(m, kx, sy + 2, 10, 10, 5, ColorUtil.applyAlpha(0xFFFFFFFF, a));
    }

    private void drawIcon(DrawContext ctx, Block b, float ix, float iy) {
        ItemStack st = new ItemStack(b.asItem());
        if (st.isEmpty() || st.isOf(Items.AIR)) {
            if (b == Blocks.LAVA) st = new ItemStack(Items.LAVA_BUCKET);
            else if (b == Blocks.WATER) st = new ItemStack(Items.WATER_BUCKET);
            else st = new ItemStack(Items.BARRIER);
        }
        ctx.drawItem(st, Math.round(ix), Math.round(iy));
    }

    private static String trim(RenderFonts font, String s, float maxW) {
        if (font.getWidth(s) <= maxW) return s;
        while (s.length() > 1 && font.getWidth(s + "…") > maxW) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private static String keyName(int key) {
        if (key == 0 || key == -1) return "нет";
        try {
            String s = InputUtil.fromKeyCode(key, 0).getLocalizedText().getString();
            return s.length() > 12 ? s.substring(0, 12) : s.toUpperCase(Locale.ROOT);
        } catch (Throwable t) {
            return String.valueOf(key);
        }
    }

    private static boolean inside(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    // ===================================================================== ввод

    /** Перевод координат мыши в систему окна (окно масштабируется при появлении). */
    private double[] local(double mouseX, double mouseY) {
        float pop = popScale();
        return new double[]{(mouseX - width / 2f) / pop + width / 2f, (mouseY - height / 2f) / pop + height / 2f};
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (closingAt >= 0) return true;
        double[] l = local(mouseX, mouseY);
        double mx = l[0], my = l[1];
        if (bindingMenu) {
            bindingMenu = false;
            return true;
        }
        float colY = y + 36, colH = H - 36 - PAD;
        float lx = x + PAD, rx = lx + LEFT_W + PAD, rw = x + W - PAD - rx;
        // мои блоки: × — убрать, клик по строке — цвет
        float listY = colY + 24, listH = colH - 28;
        if (inside(mx, my, lx, listY, LEFT_W, listH)) {
            List<Block> mine = xray.getBlocks();
            int i = (int) ((my - listY + scrollMine) / ROW);
            if (i >= 0 && i < mine.size()) {
                Block b = mine.get(i);
                if (mx >= lx + LEFT_W - 58 && mx < lx + LEFT_W - 30) {
                    xray.toggleEnabled(b); // переключатель
                } else if (mx >= lx + LEFT_W - 28) {
                    xray.removeBlock(b);
                    if (b == editing) {
                        editing = null;
                        setMode(0);
                    }
                } else {
                    editing = b;
                    setMode(2);
                }
            }
            return true;
        }
        if (mode != 0 && inside(mx, my, rx, colY, 26, 24)) {
            setMode(0);
            return true;
        }
        if (mode == 1) {
            float pY = colY + 30, pH = colH - 30;
            if (inside(mx, my, rx, pY, rw, pH)) {
                int i = (int) ((my - pY + scrollPick) / ROW);
                if (i >= 0 && i < filtered.size()) {
                    Block b = filtered.get(i);
                    if (xray.hasBlock(b)) xray.removeBlock(b);
                    else xray.addBlock(b);
                }
            }
            return true;
        }
        if (mode == 2 && editing != null) {
            float sy = colY + 32 + 54 + 8;
            for (int ch = 0; ch < 4; ch++) {
                if (inside(mx, my, rx + 14, sy + ch * 24, rw - 40, 16)) {
                    dragging = 10 + ch;
                    return true;
                }
            }
            if (inside(mx, my, rx, sy + 4 * 24 + 2, rw, 20) && xray.hasCustomColor(editing)) xray.resetColor(editing);
            return true;
        }
        // настройки
        if (inside(mx, my, rx, colY, rw, 26)) {
            query = "";
            refilter();
            setMode(1);
            return true;
        }
        float yy = colY + 34;
        if (inside(mx, my, rx, yy, rw, 26)) {
            xray.showLava.set(!xray.showLava.get());
            return true;
        }
        yy += 32;
        if (inside(mx, my, rx, yy + 14, rw, 22)) {
            dragging = 1;
            return true;
        }
        yy += 42;
        if (inside(mx, my, rx, yy + 14, rw, 22)) {
            dragging = 2;
            return true;
        }
        yy += 42;
        if (inside(mx, my, rx, yy, rw, 24)) {
            bindingMenu = true;
            return true;
        }
        if (!inside(mx, my, x, y, W, H)) close(); // клик мимо окна — закрыть
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        dragging = 0;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double h, double v) {
        double[] l = local(mouseX, mouseY);
        if (l[0] < x + PAD + LEFT_W) scrollMineTarget -= (float) v * ROW * 2;
        else if (mode == 1) scrollPickTarget -= (float) v * ROW * 3;
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (bindingMenu) {
            // без клавиши меню открыть его было бы нечем — Esc только отменяет
            if (keyCode != GLFW.GLFW_KEY_ESCAPE) xray.menuKey.setKey(keyCode);
            bindingMenu = false;
            return true;
        }
        if (mode == 1) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                if (!query.isEmpty()) {
                    query = "";
                    queryAll = false;
                    refilter();
                } else {
                    setMode(0);
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_A && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
                queryAll = !query.isEmpty();
                return true;
            }
            if ((keyCode == GLFW.GLFW_KEY_BACKSPACE || keyCode == GLFW.GLFW_KEY_DELETE) && !query.isEmpty()) {
                boolean all = queryAll || (modifiers & GLFW.GLFW_MOD_CONTROL) != 0 || keyCode == GLFW.GLFW_KEY_DELETE && queryAll;
                queryAll = false;
                if (keyCode == GLFW.GLFW_KEY_DELETE && !all) return true;
                query = all ? "" : query.substring(0, query.length() - 1);
                refilter();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER && filtered.size() == 1) {
                xray.addBlock(filtered.get(0));
                return true;
            }
            return true; // буквы — через charTyped, не закрываем меню
        }
        if (mode == 2 && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            setMode(0);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || (keyCode == xray.menuKey.getKey() && System.currentTimeMillis() - openedAt > 300)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (mode == 1 && chr >= ' ' && (queryAll || query.length() < 40)) {
            query = queryAll ? String.valueOf(chr) : query + chr;
            queryAll = false;
            refilter();
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    /** Закрытие с анимацией: окно растворяется и чуть сжимается, потом экран действительно закрывается. */
    @Override
    public void close() {
        if (closingAt < 0) closingAt = System.currentTimeMillis();
    }
}
