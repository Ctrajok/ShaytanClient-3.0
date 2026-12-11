package ctr.Shaytan.screens.dropdown;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.manager.themeManager.Style;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.*;
import ctr.Shaytan.screens.dropdown.impl.*;
import ctr.Shaytan.screens.dropdown.search.SearchState;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderAddon;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.Scissor;

import java.awt.Color;
import java.util.*;

/**
 * Меню клиента (Правый Shift) — "Колонки 2.0".
 *
 * Колонка на каждую категорию в тёмном стекле. Включённые модули — акцентная заливка
 * с полоской слева. По ПКМ настройки раскрываются аккордеоном прямо под модулем,
 * у каждой колонки своя прокрутка. Внизу поиск и кнопка "Тема" — редактор темы
 * открывается окном поверх колонок.
 *
 * Всё рисуется в "виртуальных" координатах и масштабируется целиком (fitScale);
 * клики собираются во время отрисовки (список Hit), так что геометрия описана один раз.
 */
public class ClickGUI extends Screen implements IMinecraft {
    /** Итоговый масштаб меню (его читают рендеры настроек для пересчёта мыши). */
    public static float fitScale = 1f;

    private static final int COL_W = 150, COL_H = 300, COL_GAP = 10, R = 14;
    private static final int HEADER_H = 30, ROW_H = 20;
    private static final int SET_PAD = 10;

    private final List<Type> categories = new ArrayList<>();
    private final SearchState search = new SearchState();
    /** Время открытия (с волной по колонкам) и закрытия, мс. Закрытие быстрее — меню не мешает игре. */
    private static final float OPEN_MS = 210f, CLOSE_MS = 180f;
    /** Светлый вторичный текст: читается и на тёмном небе, и на яркой траве. */
    private static final int MUTED = 0xFFA8B2C1;
    private long animStart = System.currentTimeMillis();
    private float closeFrom = 1f;
    private boolean closing = false;
    private long rshiftGuardUntil = 0L;
    private long swallowCharsUntil = 0L;
    private float appliedUserScale = 1f;

    private static final Map<Type, Float> scrollTarget = new EnumMap<>(Type.class);
    private final Map<Type, Float> scroll = new EnumMap<>(Type.class);
    private final Map<Type, Float> scrollMax = new EnumMap<>(Type.class);
    private final Map<Object, Float> anims = new HashMap<>();
    private final Map<Function, Float> expandAnim = new HashMap<>();
    private long lastFrame = System.nanoTime();
    private float dt = 0.016f;
    private Function hoveredFn = null;

    private Function bindingFn = null;

    // Перетаскивание
    private SliderSetting draggingSlider = null;
    private int draggingSliderX, draggingSliderW;
    private ColorSetting draggingColor = null;
    private int draggingColorX, draggingColorY, draggingColorW, draggingColorH;
    private int pickerDrag = -1;
    private final float[][] pickerRects = new float[4][4];

    // Окно темы
    private boolean themeOpen = false;
    private float themeAnim = 0f;
    private boolean themeWasOpen = false;
    private long themeOpenedAt = 0L;
    private static float h1 = 0.92f, s1 = 0.75f, v1 = 1f, h2 = 0.78f, s2 = 0.7f, v2 = 1f;
    private float themeScroll = 0f, themeScrollTarget = 0f;
    private float[] themeGridRect = null;

    // Окно конфигов
    private boolean configOpen = false;
    private float configAnim = 0f;
    private boolean configWasOpen = false;
    private long configOpenedAt = 0L;
    private float cfgScroll = 0f, cfgScrollTarget = 0f;
    private float[] cfgListRect = null;
    private List<String> cfgList = new ArrayList<>();
    private final Map<String, Long> cfgTimes = new HashMap<>();
    private static String cfgCurrent = null;
    private final SearchState cfgName = new SearchState();
    private String cfgConfirm = null;
    private long cfgConfirmUntil = 0L;
    private String cfgStatus = null;
    private long cfgStatusUntil = 0L;
    private boolean cfgStatusError = false;

    private interface ClickAction {
        boolean click(double mx, double my, int button);
    }

    private record Hit(float x, float y, float w, float h, ClickAction action) {
    }

    private final List<Hit> hits = new ArrayList<>();
    private float[] clip = null;
    private final ArrayDeque<float[]> clipStack = new ArrayDeque<>();

    private final BooleanSettingRenderer booleanRenderer = new BooleanSettingRenderer();
    private final BindBooleanSettingRenderer bindBooleanRenderer = new BindBooleanSettingRenderer();
    private final BindSettingRenderer bindRenderer = new BindSettingRenderer();
    private final ModeSettingRenderer modeRenderer = new ModeSettingRenderer();
    private final MultiSettingRenderer multiRenderer = new MultiSettingRenderer();
    private final SliderSettingRenderer sliderRenderer = new SliderSettingRenderer();
    private final ColorSettingRenderer colorRenderer = new ColorSettingRenderer();
    private final TextSettingRenderer textRenderer2 = new TextSettingRenderer();
    private final InfoSettingRenderer infoRenderer = new InfoSettingRenderer();

    public ClickGUI() {
        super(Text.literal("ClickGUI"));
        for (Type t : Type.values()) {
            if (!Manager.FUNCTION_MANAGER.getFunctions(t).isEmpty()) categories.add(t);
        }
        for (Type t : categories) {
            scrollTarget.putIfAbsent(t, 0f);
            scroll.put(t, scrollTarget.get(t));
        }
    }

    @Override
    public void init() {
        super.init();
        closing = false;
        rshiftGuardUntil = System.currentTimeMillis() + 220L;
        animStart = System.currentTimeMillis();
        closeFrom = 1f;
        appliedUserScale = cfg().scale.get().floatValue();
    }

    private ctr.Shaytan.modules.render.ClickGUI cfg() {
        return Manager.FUNCTION_MANAGER.clickGUI;
    }

    private int totalWidth() {
        return categories.size() * (COL_W + COL_GAP) - COL_GAP;
    }

    // =====================================================================================
    // Отрисовка
    // =====================================================================================

    private void applyFitScale() {
        int rw = mc.getWindow().getScaledWidth();
        int rh = mc.getWindow().getScaledHeight();
        // масштаб меняется, только когда ползунок "Масштаб" отпущен
        if (draggingSlider != cfg().scale) appliedUserScale = cfg().scale.get().floatValue();
        float auto = Math.min(rw / (totalWidth() + 30f), rh / (COL_H + 110f));
        fitScale = MathHelper.clamp(Math.min(appliedUserScale, auto), 0.3f, 2f);
        this.width = (int) Math.ceil(rw / fitScale);
        this.height = (int) Math.ceil(rh / fitScale);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        long now = System.nanoTime();
        dt = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;

        applyFitScale();
        int mx = (int) (mouseX / fitScale);
        int my = (int) (mouseY / fitScale);
        float open = openLinear();
        if (closing && open <= 0f) {
            if (mc.player != null) mc.mouse.lockCursor();
            super.close();
            return;
        }
        if (open <= 0.001f) return;

        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        m.push();
        m.scale(fitScale, fitScale, 1f);
        Scissor.extraScale = fitScale;
        hits.clear();
        clip = null;
        clipStack.clear();
        hoveredFn = null;

        drawBackdrop(m, easeOutCubic(Math.min(1f, open * 1.6f)));

        float t = open;
        String anim = animName();
        float startX = (width - totalWidth()) / 2f;
        float startY = (height - COL_H) / 2f;
        boolean modal = themeOpen || themeAnim > 0.02f || configOpen || configAnim > 0.02f;
        int pmx = modal ? -9999 : mx, pmy = modal ? -9999 : my;

        // "Линза" — всё окно мягко проявляется из лёгкого приближения
        m.push();
        if (anim.equals("Линза")) {
            float e = closing ? easeOutCubic(t) : easeOutExpo(t);
            RenderAddon.sizeAnimation(m, width / 2f, height / 2f, 1.07f - 0.07f * e);
        }
        for (int i = 0; i < categories.size(); i++) {
            Type cat = categories.get(i);
            float cx = startX + i * (COL_W + COL_GAP), cy = startY;
            float p = stagger(i, t, anim);
            if (p <= 0.001f) continue;
            m.push();
            float colAlpha = columnTransform(m, anim, i, p, cx, cy);
            final int fmx = pmx, fmy = pmy;
            // пока колонка в движении — клики по ней не принимаем (геометрия ещё не на месте)
            boolean settled = p >= 0.999f;
            RenderUtil.withAlpha(colAlpha, () -> drawColumn(ctx, cat, cx, cy, settled ? fmx : -9999, settled ? fmy : -9999));
            m.pop();
        }
        m.pop();
        float ui = closing ? easeOutCubic(t) : easeOutExpo(MathHelper.clamp((t - 0.1f) / 0.9f, 0f, 1f));
        m.push();
        m.translate(0, (1f - ui) * -10f, 0);
        RenderUtil.withAlpha(ui, () -> drawTopPill(m, startY));
        m.translate(0, (1f - ui) * 20f, 0);
        RenderUtil.withAlpha(ui, () -> drawBottomBar(ctx, startY + COL_H + 12, pmx, pmy));
        m.pop();
        drawThemeModal(ctx, mx, my);
        drawConfigModal(ctx, mx, my);

        DescriptionRenderQueue.renderAll(ctx);
        Scissor.extraScale = 1f;
        m.pop();
    }

    /** Линейный прогресс 0..1 открытия (при закрытии идёт обратно от того места, где было). */
    private float openLinear() {
        float el = System.currentTimeMillis() - animStart;
        if (closing) return MathHelper.clamp(closeFrom - el / CLOSE_MS, 0f, 1f);
        return MathHelper.clamp(el / OPEN_MS, 0f, 1f);
    }

    private String animName() {
        String a = cfg().openAnimation.get();
        return a.equals("Веер") ? "Волна" : a; // старое название из конфигов
    }

    /**
     * Прогресс колонки i: появление идёт "волной" (у каждой анимации свой порядок и шаг),
     * закрытие — всеми колонками сразу, чтобы меню исчезало мгновенно.
     */
    private float stagger(int index, float open, String anim) {
        if (closing) return open;
        int n = categories.size();
        float order = index;
        // ~18 мс между колонками при открытии за 210 мс
        float step = anim.equals("Линза") ? 0f : 0.085f;
        if (anim.equals("Волна")) order = Math.abs(index - (n - 1) / 2f);
        float maxOrder = anim.equals("Волна") ? (n - 1) / 2f : n - 1;
        float span = Math.max(0.5f, 1f - step * maxOrder);
        return MathHelper.clamp((open - step * order) / span, 0f, 1f);
    }

    /**
     * Анимации появления. Закрытие — короткое и без пружины: колонки уходят ускоряясь.
     *  Всплытие       — колонки всплывают снизу с мягким пружинным доводом, проявляясь;
     *  Перелистывание — колонки по очереди переворачиваются, как карточки (из ребра, с перспективой);
     *  Волна          — волна от центра к краям: колонки падают сверху с лёгким наклоном и пружиной;
     *  Линза          — всё окно проявляется из лёгкого приближения;
     *  Шторка         — выезжают снизу одна за другой.
     * @return прозрачность колонки 0..1
     */
    private float columnTransform(MatrixStack m, String anim, int i, float p, float x, float y) {
        float ccx = x + COL_W / 2f, ccy = y + COL_H / 2f;
        float fade = closing ? easeOutCubic(p) : easeOutCubic(Math.min(1f, p * 1.6f));
        if (closing) {
            // уход: чуть вниз и меньше, без пружины
            float e = easeOutCubic(p);
            m.translate(0, (1f - e) * 8f, 0);
            float sc = 0.97f + 0.03f * e;
            m.translate(ccx, ccy, 0);
            m.scale(sc, sc, 1f);
            m.translate(-ccx, -ccy, 0);
            return fade;
        }
        switch (anim) {
            case "Перелистывание" -> {
                // карточка поворачивается вокруг вертикальной оси: ширина раскрывается из ребра,
                // ближний край чуть выше дальнего — ощущение перспективы
                float e = easeOutBack(p, 1.3f);
                float sx = Math.max(0.02f, e);
                float persp = (1f - easeOutCubic(p)) * 0.18f;
                m.translate(ccx, ccy, 0);
                m.multiplyPositionMatrix(new org.joml.Matrix4f().m01(persp * 0.35f));
                m.scale(sx, 0.94f + 0.06f * easeOutCubic(p), 1f);
                m.translate(-ccx, -ccy, 0);
                m.translate(0, (1f - easeOutCubic(p)) * 6f, 0);
            }
            case "Волна" -> {
                float e = easeOutBack(p, 1.55f);
                int n = categories.size();
                float side = i - (n - 1) / 2f;
                float tilt = (1f - easeOutCubic(p)) * (side == 0 ? 0f : Math.signum(side) * 4.5f);
                m.translate(0, (1f - e) * -26f, 0);
                m.translate(ccx, y, 0);
                m.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Z.rotationDegrees(tilt));
                float sc = 0.92f + 0.08f * easeOutCubic(p);
                m.scale(sc, sc, 1f);
                m.translate(-ccx, -y, 0);
            }
            case "Шторка" -> {
                float e = easeOutExpo(p);
                m.translate(0, (1f - e) * 70f, 0);
            }
            case "Линза" -> {
                // всё окно уже масштабируется — колонке остаётся только проявиться
            }
            default -> { // Всплытие: лёгкий подъём + масштаб + проявление, мягкая пружина в конце
                float e = easeOutBack(p, 1.15f);
                m.translate(0, (1f - e) * 14f, 0);
                float sc = 0.96f + 0.04f * easeOutCubic(p);
                m.translate(ccx, ccy, 0);
                m.scale(sc, sc, 1f);
                m.translate(-ccx, -ccy, 0);
            }
        }
        return fade;
    }

    private static float easeOutExpo(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t >= 1f ? 1f : 1f - (float) Math.pow(2, -10 * t);
    }

    private static float easeOutCubic(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    private static float easeOutBack(float t, float k) {
        t = MathHelper.clamp(t, 0f, 1f);
        float c3 = k + 1f;
        return 1f + c3 * (float) Math.pow(t - 1, 3) + k * (float) Math.pow(t - 1, 2);
    }

    /**
     * Появление окна (Тема, Конфиги): затемнение фона, окно выплывает снизу с лёгкой пружиной и проявляется,
     * закрытие — быстрое и без пружины. Возвращает прозрачность содержимого; матрица уже сдвинута (нужен m.pop()).
     */
    private float beginModal(MatrixStack m, float t, boolean opening, float H) {
        float e = opening ? easeOutBack(t, 1.25f) : easeOutCubic(t);
        float fade = easeOutCubic(Math.min(1f, t * 1.8f));
        RenderUtil.drawRoundedRect(m, -BACKDROP_PAD, -BACKDROP_PAD, width + BACKDROP_PAD * 2f, height + BACKDROP_PAD * 2f, 0,
                ColorUtil.applyAlpha(0xFF000000, 0.40f * easeOutCubic(t)));
        m.push();
        m.translate(width / 2f, height / 2f, 0);
        m.translate(0, (1f - e) * (opening ? 22f : 10f), 0);
        float sc = opening ? 0.9f + 0.1f * e : 0.96f + 0.04f * e;
        m.scale(sc, sc, 1);
        m.translate(-width / 2f, -height / 2f, 0);
        return fade;
    }

    /** Продвинуть линейный прогресс окна: открытие ~0.4 с, закрытие ~0.18 с. */
    private float modalStep(float t, boolean open) {
        return MathHelper.clamp(t + (open ? dt / 0.4f : -dt / 0.18f), 0f, 1f);
    }

    /** Элемент №i внутри окна появляется чуть позже предыдущего (каскад): 0..1 по времени с открытия. */
    private static float cascade(long openedAt, int i, float delay) {
        float el = (System.nanoTime() - openedAt) / 1_000_000_000f;
        return easeOutCubic((el - delay - Math.min(i, 14) * 0.03f) / 0.32f);
    }

    private static final float BACKDROP_PAD = 6f;

    private void drawBackdrop(MatrixStack m, float open) {
        ctr.Shaytan.modules.render.ClickGUI c = cfg();
        if (c.blur.get()) {
            RenderUtil.invalidateBlurCache();
            // размытие тоже нарастает, а не "щёлкает" в первый кадр
            // с запасом за края экрана: шейдеры прямоугольников сглаживают кромку фигуры (~1-2 px), и у краёв экрана
            // оставалась тонкая полоска неразмытого и незатемнённого мира — будто размытие не на весь экран
            RenderUtil.withAlpha(open, () -> RenderUtil.drawBlur(m, -BACKDROP_PAD, -BACKDROP_PAD, width + BACKDROP_PAD * 2f, height + BACKDROP_PAD * 2f, 0, 6, -1));
        }
        float a = open;
        float p = BACKDROP_PAD;
        RenderUtil.drawRoundedRect(m, -p, -p, width + p * 2f, height + p * 2f, 0, ColorUtil.applyAlpha(0xFF05060A, (mc.world != null ? 0.45f : 0.38f) * a));
        int w1 = ColorUtil.applyAlpha(accent1(), 0.12f * a);
        int w2 = ColorUtil.applyAlpha(accent2(), 0.12f * a);
        RenderUtil.rectRGB(m, -p, height * 0.45f, width + p * 2f, height * 0.55f + p, 0f, ColorUtil.applyAlpha(w1, 0f), w1, w2, ColorUtil.applyAlpha(w2, 0f));
        if (!c.vignette.is("Выкл")) {
            boolean strong = c.vignette.is("Сильная");
            float pad = Math.max(20f, Math.max(width, height) * 0.03f) + 2f;
            RenderUtil.drawVignette(m, -pad, -pad, width + pad * 2f, height + pad * 2f, strong ? 0.9f : 0.6f, strong ? 0.45f : 0.55f, (strong ? 0.7f : 0.45f) * a);
        }
    }

    /**
     * Liquid Glass — та же материя, что у панелей HUD: размытие, линза-фаска у кромки, блик и зеркальная кромка.
     * "Фон окна" — это тон самого стекла (в шейдере), а не заливка поверх: иначе она гасила блик и линзу.
     */
    private void drawGlass(MatrixStack m, float x, float y, float w, float h, float r, boolean shadow) {
        ctr.Shaytan.modules.render.ClickGUI c = cfg();
        Color base = c.getGuiColor();
        float dens = MathHelper.clamp(c.alpha.get().floatValue() / 255f, 0f, 1f);
        ctr.Shaytan.util.render.GlassUI.blurEnabled = c.blur.get();
        ctr.Shaytan.util.render.GlassUI.panel(m, x, y, w, h, r, dens, 1f, base.getRGB() | 0xFF000000, 0.10f * dens);
    }

    // ---------------------------------------------------------------- колонка
    private void drawColumn(DrawContext ctx, Type cat, float x, float y, int mx, int my) {
        MatrixStack m = ctx.getMatrices();
        drawGlass(m, x, y, COL_W, COL_H, R, true);
        // мягкий цветной отсвет в шапке
        RenderUtil.rectRGB(m, x, y, COL_W, 70, R,
                ColorUtil.applyAlpha(accent1(), 0.12f), ColorUtil.applyAlpha(accent1(), 0f),
                ColorUtil.applyAlpha(accent2(), 0f), ColorUtil.applyAlpha(accent2(), 0.07f));

        // шапка
        FontUtils.icomoon[18].renderGradientText(m, cat.icon, x + 11, y + 10, lighten(accent1()), lighten(accent2()));
        FontUtils.sf_bold[18].drawLeftAligned(m, cat.name(), x + 28, y + 10, ColorUtil.applyAlpha(0xFFFFFFFF, 0.96f));
        int on = 0, total = 0;
        for (Function f : Manager.FUNCTION_MANAGER.getFunctions(cat)) {
            if (!matches(f)) continue;
            total++;
            if (f.state) on++;
        }
        RenderFonts f12 = FontUtils.sf_medium[12];
        String cnt = on + "/" + total;
        f12.drawLeftAligned(m, cnt, x + COL_W - 11 - f12.getWidth(cnt), y + 12, on > 0 ? lighten(accent1()) : MUTED);

        // список модулей
        float listTop = y + HEADER_H, listH = COL_H - HEADER_H - 6;
        float content = 0;
        List<Function> fns = new ArrayList<>();
        for (Function f : Manager.FUNCTION_MANAGER.getFunctions(cat)) {
            if (!matches(f)) continue;
            fns.add(f);
            content += ROW_H + 2 + expandedHeight(f);
        }
        float max = Math.max(0f, content - listH + 4);
        scrollMax.put(cat, max);
        float target = MathHelper.clamp(scrollTarget.getOrDefault(cat, 0f), 0f, max);
        scrollTarget.put(cat, target);
        float cur = scroll.getOrDefault(cat, target);
        cur += (target - cur) * Math.min(1f, dt * 14f);
        scroll.put(cat, cur);

        pushClip(ctx, x + 1, listTop, COL_W - 2, listH);
        float ry = listTop + 2 - cur;
        for (Function f : fns) {
            float eh = expandedHeight(f);
            if (ry + ROW_H + eh >= listTop - 2 && ry <= listTop + listH + 2) {
                drawRow(ctx, f, x + 5, ry, COL_W - 10, mx, my, eh);
            }
            ry += ROW_H + 2 + eh;
        }
        popClip(ctx);

        // затухание у краёв прокрутки
        drawScrollFades(m, x + 1, listTop, COL_W - 2, listH, cur, max);
        if (max > 0.5f) {
            float thumb = Math.max(16f, listH * (listH / (listH + max)));
            float ty = listTop + (listH - thumb) * (cur / max);
            RenderUtil.rectRGB(m, x + COL_W - 3.5f, ty, 1.5f, thumb, 0.75f,
                    ColorUtil.applyAlpha(accent1(), 0.55f), ColorUtil.applyAlpha(accent2(), 0.55f),
                    ColorUtil.applyAlpha(accent2(), 0.55f), ColorUtil.applyAlpha(accent1(), 0.55f));
        }
        // прокрутка колесом — по области колонки
        columnRects.put(cat, new float[]{x, y, COL_W, COL_H});
    }

    private final Map<Type, float[]> columnRects = new EnumMap<>(Type.class);

    private float expandedHeight(Function f) {
        float target = f.expanded && !f.getSettings().isEmpty() ? 1f : 0f;
        float p = expandAnim.getOrDefault(f, target);
        if (p <= 0.001f && target == 0f) return 0f;
        return settingsBlockHeight(f) * easeOut(p);
    }

    private float settingsBlockHeight(Function f) {
        int w = COL_W - 10 - SET_PAD * 2;
        float h = 6;
        for (Setting s : f.getSettings()) if (s.isVisible()) h += settingHeight(s, w) + 3;
        return h + 4;
    }

    private void drawRow(DrawContext ctx, Function f, float x, float y, float w, int mx, int my, float eh) {
        MatrixStack m = ctx.getMatrices();
        boolean hov = insideClip(mx, my) && inside(mx, my, x, y, w, ROW_H);
        if (hov) hoveredFn = f;
        float hv = anim(f, hov ? 1f : 0f, 15f);
        float st = anim("st_" + f.name, f.state ? 1f : 0f, 12f);
        float target = f.expanded && !f.getSettings().isEmpty() ? 1f : 0f;
        float ex = expandAnim.getOrDefault(f, target);
        ex += (target - ex) * Math.min(1f, dt * 14f);
        if (Math.abs(ex - target) < 0.002f) ex = target;
        expandAnim.put(f, ex);
        boolean glow = cfg().glow.get();

        // подложка строки (вместе с раскрытыми настройками)
        float bgH = ROW_H + eh;
        RenderUtil.drawRoundedRect(m, x, y, w, bgH, 6, ColorUtil.applyAlpha(0xFFFFFFFF, 0.03f + 0.04f * hv + 0.02f * ex));
        if (st > 0.01f) {
            RenderUtil.rectRGB(m, x, y, w, ROW_H, 6,
                    ColorUtil.applyAlpha(accent1(), 0.26f * st), ColorUtil.applyAlpha(accent1(), 0.20f * st),
                    ColorUtil.applyAlpha(accent2(), 0.06f * st), ColorUtil.applyAlpha(accent2(), 0.10f * st));
            // тонкая чистая кромка (без толстого размытого свечения)
            RenderUtil.drawRoundedBorder(m, x, y, w, ROW_H, 6, 0.22f, ColorUtil.applyAlpha(lighten(accent1()), (glow ? 0.55f : 0.35f) * st));
        }

        RenderFonts nf = FontUtils.sf_medium[15];
        float tx = x + 9;
        float ty = y + (ROW_H - nf.getHeight()) / 2f;
        String name = bindingFn == f ? "Нажми клавишу…" : f.name;
        int c = ColorUtil.interpolateColor(ColorUtil.interpolateColor(0xFFBDC5D2, 0xFFF0F2F6, hv), 0xFFFFFFFF, st);
        nf.drawLeftAligned(m, name, tx, ty, bindingFn == f ? lighten(accent1()) : c);
        // подсветка совпадения при поиске
        if (!search.text.isEmpty() && bindingFn != f) {
            int i = f.name.toLowerCase(Locale.ROOT).indexOf(search.text.toLowerCase(Locale.ROOT));
            if (i >= 0) {
                float px = nf.getWidth(f.name.substring(0, i));
                String mt = f.name.substring(i, Math.min(f.name.length(), i + search.text.length()));
                nf.renderGradientText(m, mt, tx + px, ty, lighten(accent1()), lighten(accent2()));
            }
        }

        boolean hasSettings = !f.getSettings().isEmpty();
        // клавиша
        if (bindingFn != f && f.getBindCode() != 0) {
            String key = ClientManager.getKey(f.getBindCode());
            if (key != null && !key.isEmpty()) {
                if (key.length() > 6) key = key.substring(0, 6);
                RenderFonts kf = FontUtils.sf_medium[11];
                float kw = kf.getWidth(key) + 7;
                float kx = x + w - (hasSettings ? 18 : 7) - kw;
                if (kx > tx + nf.getWidth(f.name) + 4) {
                    RenderUtil.drawRoundedRect(m, kx, y + 5, kw, 10, 3, ColorUtil.applyAlpha(0xFF000000, 0.28f));
                    RenderUtil.drawRoundedBorder(m, kx, y + 5, kw, 10, 3, 0.25f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.13f));
                    kf.drawLeftAligned(m, key, kx + 3.5f, y + 5 + (10 - kf.getHeight()) / 2f + 0.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.7f));
                }
            }
        }
        // стрелка раскрытия
        if (hasSettings) {
            m.push();
            m.translate(x + w - 9 + 1.5f * hv * (1f - ex), y + ROW_H / 2f, 0);
            m.multiply(new Quaternionf().fromAxisAngleRad(new Vector3f(0, 0, 1), (float) Math.toRadians(90 * ex)));
            RenderFonts af = FontUtils.sf_medium[14];
            af.drawLeftAligned(m, "→", -3.5f, -af.getHeight() / 2f,
                    ColorUtil.applyAlpha(ColorUtil.interpolateColor(0xFFFFFFFF, lighten(accent1()), ex), 0.35f + 0.6f * Math.max(hv, ex)));
            m.pop();
        }

        hit(x, y, w, ROW_H, (px, py, b) -> {
            if (b == 0) f.toggle();
            else if (b == 1) {
                if (hasSettings) f.expanded = !f.expanded;
            } else if (b == 2) bindingFn = f;
            return true;
        });
        if (hasSettings) {
            // стрелка → раскрывает настройки и левой кнопкой
            hit(x + w - 18, y, 18, ROW_H, (px, py, b) -> {
                if (b != 0) return false;
                f.expanded = !f.expanded;
                return true;
            });
        }

        // раскрытые настройки — прямо в колонке, под строкой
        if (eh > 0.5f) {
            float top = y + ROW_H;
            pushClip(ctx, x, top, w, eh);
            RenderUtil.drawRoundedRect(m, x + 3, top + 1, w - 6, settingsBlockHeight(f) - 3, 5, ColorUtil.applyAlpha(0xFF000000, 0.22f * ex));
            int sx = (int) (x + SET_PAD);
            int sw = (int) (w - SET_PAD * 2);
            float sy = top + 6;
            for (Setting s : f.getSettings()) {
                if (!s.isVisible()) continue;
                int h = settingHeight(s, sw);
                final int fy = (int) sy;
                renderSetting(ctx, s, sx, fy, sw, h);
                hit(sx - 2, fy - 1, sw + 4, h + 2, (px, py, b) -> clickSetting(s, px, py, b, sx, fy, sw, h));
                sy += h + 3;
            }
            popClip(ctx);
        }
    }

    // ---------------------------------------------------------------- верх и низ
    private void drawTopPill(MatrixStack m, float startY) {
        if (startY < 40) return;
        String desc = hoveredFn != null && hoveredFn.desc != null && !hoveredFn.desc.isEmpty() ? hoveredFn.desc : null;
        long now = System.currentTimeMillis();
        // между строками курсор на миг ни на чём — держим описание ещё чуть-чуть, чтобы плашка не мигала
        if (desc != null) {
            lastDesc = desc;
            descHoldUntil = now + 160;
        }
        boolean showDesc = lastDesc != null && (desc != null || now < descHoldUntil);
        float descA = anim("descA", showDesc ? 1f : 0f, 12f);
        RenderFonts b = FontUtils.sf_bold[16];
        RenderFonts f = FontUtils.sf_medium[14];
        RenderFonts v = FontUtils.sf_medium[12];
        float h = 22;
        float y = startY - h - 12;
        String brand = "Shaytan";
        String ver = "client 3.0";
        float brandW = 12 + 14 + 6 + b.getWidth(brand) + 6 + v.getWidth(ver) + 12;
        float descW = lastDesc == null ? brandW : f.getWidth(lastDesc) + 24;
        // одна плашка, которая плавно меняет ширину (как "остров"), содержимое перетекает внутри
        float e = descA * descA * (3f - 2f * descA);
        float w = brandW + (descW - brandW) * e;
        float x = (width - w) / 2f;
        drawGlass(m, x, y, w, h, h / 2f, true);
        Scissor.push();
        Scissor.setFromComponentCoordinates(x + 2, y, w - 4, h);
        float ba = (1f - e) * (1f - e);
        if (ba > 0.02f) {
            float bx = (width - brandW) / 2f + 10, by = y + 4;
            // логотип клиента в цветах темы
            ctr.Shaytan.util.render.ShaytanLogo.draw(m, bx - 1f, by - 1f, 16f, ba, 0.6f);
            b.renderGradientText(m, brand, bx + 20, y + (h - b.getHeight()) / 2f, ColorUtil.applyAlpha(lighten(accent1()), ba), ColorUtil.applyAlpha(lighten(accent2()), ba));
            v.drawLeftAligned(m, ver, bx + 20 + b.getWidth(brand) + 6, y + (h - v.getHeight()) / 2f + 1, ColorUtil.applyAlpha(MUTED, ba));
        }
        float da = e * e;
        if (da > 0.02f && lastDesc != null) {
            f.drawLeftAligned(m, lastDesc, (width - descW) / 2f + 12, y + (h - f.getHeight()) / 2f + 0.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.92f * da));
        }
        Scissor.unset();
        Scissor.pop();
    }

    private long descHoldUntil = 0;

    private String lastDesc = null;

    private void drawBottomBar(DrawContext ctx, float y, int mx, int my) {
        MatrixStack m = ctx.getMatrices();
        float qw = 200, qh = 20, bw = 74, cw = 88, gap = 8;
        float total = qw + gap + bw + gap + cw;
        float qx = (width - total) / 2f;
        float focus = anim("search", search.focused ? 1f : 0f, 12f);
        drawGlass(m, qx, y, qw, qh, 8, true);
        if (focus > 0.01f) RenderUtil.drawRoundedBorder(m, qx, y, qw, qh, 8, 0.35f, ColorUtil.applyAlpha(accent1(), 0.75f * focus));
        FontUtils.icomoon[14].drawLeftAligned(m, "", qx + 8, y + 6f, ColorUtil.applyAlpha(ColorUtil.interpolateColor(MUTED, lighten(accent1()), focus), 0.95f));
        RenderFonts f = FontUtils.sf_medium[14];
        boolean placeholder = search.text.isEmpty();
        String text = placeholder ? (search.focused ? "" : "Поиск  ·  Ctrl+F") : search.text;
        float tx = qx + 22, ty = y + (qh - f.getHeight()) / 2f + 0.5f;
        f.drawLeftAligned(m, text, tx, ty, placeholder ? MUTED : 0xFFF2F4F8);
        if (search.focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            float cx = tx + f.getWidth(search.text.substring(0, Math.min(search.cursorPosition, search.text.length())));
            RenderUtil.drawRoundedRect(m, cx, ty - 1, 1f, f.getHeight() + 2, 0.5f, ColorUtil.applyAlpha(lighten(accent1()), 0.95f));
        }
        hit(qx, y, qw, qh, (px, py, b) -> {
            search.focused = true;
            search.cursorPosition = search.text.length();
            return true;
        });

        float bx = qx + qw + gap;
        boolean hov = inside(mx, my, bx, y, bw, qh);
        float hv = anim("themeBtn", hov || themeOpen ? 1f : 0f, 14f);
        drawGlass(m, bx, y, bw, qh, 8, true);
        if (hv > 0.01f) RenderUtil.rectRGB(m, bx, y, bw, qh, 8,
                ColorUtil.applyAlpha(accent1(), 0.25f * hv), ColorUtil.applyAlpha(accent1(), 0.25f * hv),
                ColorUtil.applyAlpha(accent2(), 0.10f * hv), ColorUtil.applyAlpha(accent2(), 0.10f * hv));
        drawThemeIcon(m, bx + 14f, y + qh / 2f, 14f, hv);
        f.drawLeftAligned(m, "Тема", bx + 24, ty, ColorUtil.interpolateColor(0xFFD6DCE5, 0xFFFFFFFF, hv));
        hit(bx, y, bw, qh, (px, py, b) -> {
            if (b != 0) return false;
            themeOpen = !themeOpen;
            configOpen = false;
            if (themeOpen) syncEditorFromTheme();
            return true;
        });

        // "Конфиги" — рядом с темой
        float cbx = bx + bw + gap;
        boolean chov = inside(mx, my, cbx, y, cw, qh);
        float chv = anim("configBtn", chov || configOpen ? 1f : 0f, 14f);
        drawGlass(m, cbx, y, cw, qh, 8, true);
        if (chv > 0.01f) RenderUtil.rectRGB(m, cbx, y, cw, qh, 8,
                ColorUtil.applyAlpha(accent1(), 0.25f * chv), ColorUtil.applyAlpha(accent1(), 0.25f * chv),
                ColorUtil.applyAlpha(accent2(), 0.10f * chv), ColorUtil.applyAlpha(accent2(), 0.10f * chv));
        drawFolderIcon(m, cbx + 14f, y + qh / 2f, chv);
        f.drawLeftAligned(m, "Конфиги", cbx + 25, ty, ColorUtil.interpolateColor(0xFFD6DCE5, 0xFFFFFFFF, chv));
        hit(cbx, y, cw, qh, (px, py, b) -> {
            if (b != 0) return false;
            if (configOpen) configOpen = false;
            else openConfigs();
            return true;
        });
    }

    /** Иконка "Конфиги": папка в цветах темы; при наведении крышка чуть приоткрывается. */
    private void drawFolderIcon(MatrixStack m, float cx, float cy, float hv) {
        int a = accent1(), b = accent2();
        float w = 12f, h = 9f, x = cx - w / 2f, y = cy - h / 2f + 0.5f;
        RenderUtil.drawRoundedRect(m, x, y - 1.5f, 5f, 3f, 1f, ColorUtil.applyAlpha(lighten(a), 0.95f));
        RenderUtil.rectRGB(m, x, y, w, h, 2f, ColorUtil.applyAlpha(a, 0.95f), ColorUtil.applyAlpha(a, 0.95f),
                ColorUtil.applyAlpha(b, 0.95f), ColorUtil.applyAlpha(b, 0.95f));
        float lift = 1.2f * hv;
        RenderUtil.drawRoundedRect(m, x + 0.5f, y + 2.5f - lift, w - 1f, h - 2.5f, 1.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.28f + 0.1f * hv));
    }

    /**
     * Иконка "Тема": палитра художника с вырезом под палец, четыре краски (цвета темы,
     * их смесь и белая) и кисть по диагонали. Векторная копия assets/shaytanclient/images/gui/theme.svg
     * (viewBox 24×24), поэтому чёткая на любом масштабе и всегда в цветах текущей темы.
     * hv — наведение: краски чуть увеличиваются, кисть "мажет".
     */
    private static final ctr.Shaytan.util.render.SvgIcon THEME_ICON =
            new ctr.Shaytan.util.render.SvgIcon("/assets/shaytanclient/images/gui/theme.svg", "theme_icon");

    private void drawThemeIcon(MatrixStack m, float cx, float cy, float size, float hv) {
        // статичные цвета темы (accent1/2 анимированы — иначе текстура перерисовывалась бы каждый кадр)
        int t1 = Manager.STYLE_MANAGER.getFirstColor() | 0xFF000000, t2 = Manager.STYLE_MANAGER.getSecondColor() | 0xFF000000;
        int mix = ColorUtil.interpolateColor(t1, t2, 0.5f) | 0xFF000000;
        double scale = client != null ? client.getWindow().getScaleFactor() * ctr.Shaytan.util.render.Scissor.extraScale : 2;
        net.minecraft.util.Identifier id = THEME_ICON.get((int) Math.ceil(size * 1.15f * scale * 2),
                java.util.Map.of("accent1", t1 & 0xFFFFFF, "accent2", t2 & 0xFFFFFF, "mix", mix & 0xFFFFFF));
        if (id == null) return;
        // при наведении иконка чуть увеличивается и покачивается
        float s = size * (1f + 0.12f * hv);
        float wob = (float) Math.sin(System.currentTimeMillis() / 220.0) * 8f * hv;
        m.push();
        m.translate(cx, cy, 0);
        m.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Z.rotationDegrees(wob));
        RenderUtil.drawTexture(m, id, -s / 2f, -s / 2f, s, s, 0, -1);
        m.pop();
    }

    // ---------------------------------------------------------------- окно темы
    private void drawThemeModal(DrawContext ctx, int mx, int my) {
        if (themeOpen && !themeWasOpen) themeOpenedAt = System.nanoTime();
        themeWasOpen = themeOpen;
        themeAnim = modalStep(themeAnim, themeOpen);
        if (themeAnim < 0.005f) return;
        MatrixStack m = ctx.getMatrices();
        if (themeOpen) hit(0, 0, width, height, (px, py, b) -> {
            themeOpen = false;
            return true;
        });

        float W = 460, H = 262;
        float x = (width - W) / 2f, y = (height - H) / 2f;
        float fade = beginModal(m, themeAnim, themeOpen, H);
        float gaPrev = RenderUtil.globalAlpha;
        RenderUtil.globalAlpha = gaPrev * fade;
        drawGlass(m, x, y, W, H, R, true);
        RenderUtil.rectRGB(m, x, y, W, 80, R,
                ColorUtil.applyAlpha(accent1(), 0.14f), ColorUtil.applyAlpha(accent1(), 0f),
                ColorUtil.applyAlpha(accent2(), 0f), ColorUtil.applyAlpha(accent2(), 0.08f));
        hit(x, y, W, H, (px, py, b) -> true);

        Style cur = Manager.STYLE_MANAGER.getTheme();
        FontUtils.sf_bold[20].drawLeftAligned(m, "Тема", x + 16, y + 14, 0xFFFFFFFF);
        FontUtils.sf_medium[12].drawLeftAligned(m, "Сейчас: " + displayName(cur), x + 16, y + 29, ColorUtil.applyAlpha(0xFFFFFFFF, 0.45f));
        float clx = x + W - 26, cly = y + 12;
        boolean clHov = inside(mx, my, clx, cly, 14, 14);
        RenderUtil.drawRoundedRect(m, clx, cly, 14, 14, 4, ColorUtil.applyAlpha(0xFFFFFFFF, clHov ? 0.14f : 0.06f));
        FontUtils.sf_medium[15].centeredDraw(m, "×", clx + 7, cly + 2, ColorUtil.applyAlpha(0xFFFFFFFF, 0.8f));
        hit(clx, cly, 14, 14, (px, py, b) -> {
            themeOpen = false;
            return true;
        });

        // готовые и свои темы
        float ax = x + 16, aw = W - 32;
        float yy = y + 46;
        FontUtils.sf_medium[10].drawLeftAligned(m, "ГОТОВЫЕ И СВОИ  ·  ПКМ по своей — удалить", ax, yy, ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f));
        yy += 10;
        List<Style> styles = new ArrayList<>(Manager.STYLE_MANAGER.getStyles());
        int cols = 5;
        float tw = (aw - 6 * (cols - 1)) / cols, th = 32;
        int maxRows = 2;
        // все темы — в прокручиваемой сетке (раньше показывались только первые 10, и новые "пропадали")
        int totalRows = (styles.size() + cols - 1) / cols;
        float viewH = maxRows * (th + 6) - 6;
        float maxScroll = Math.max(0f, totalRows * (th + 6) - 6 - viewH);
        themeScrollTarget = MathHelper.clamp(themeScrollTarget, 0f, maxScroll);
        themeScroll += (themeScrollTarget - themeScroll) * Math.min(1f, dt * 16f);
        themeGridRect = new float[]{ax, yy, aw, viewH};
        pushClip(ctx, ax - 2, yy - 2, aw + 4, viewH + 4);
        for (int i = 0; i < styles.size(); i++) {
            Style s = styles.get(i);
            float tp = cascade(themeOpenedAt, i, 0.10f);
            float sx = ax + (i % cols) * (tw + 6);
            float sy = yy + (i / cols) * (th + 6) - themeScroll + (1f - tp) * 10f;
            if (sy + th < yy - 2 || sy > yy + viewH + 2 || tp <= 0.001f) continue;
            float tileGa = RenderUtil.globalAlpha;
            RenderUtil.globalAlpha = tileGa * tp;
            boolean active = s == cur;
            boolean custom = s.name.toLowerCase(Locale.ROOT).startsWith("custom");
            boolean hov = insideClip(mx, my) && inside(mx, my, sx, sy, tw, th);
            float hv = anim(s, hov ? 1f : 0f, 14f);
            int a = s.colors[0] | 0xFF000000;
            int b2 = (s.colors.length > 1 ? s.colors[1] : s.colors[0]) | 0xFF000000;
            RenderUtil.drawRoundedRect(m, sx, sy, tw, th, 7, ColorUtil.applyAlpha(0xFFFFFFFF, 0.04f + 0.04f * hv));
            RenderUtil.rectRGB(m, sx + 5, sy + 5, tw - 10, 10, 3.5f, a, a, b2, b2);
            RenderFonts nf = FontUtils.sf_medium[12];
            nf.drawLeftAligned(m, ellipsize(nf, displayName(s), tw - (custom ? 20 : 10)), sx + 5, sy + 19, ColorUtil.applyAlpha(0xFFFFFFFF, 0.7f + 0.3f * hv));
            RenderUtil.drawRoundedBorder(m, sx, sy, tw, th, 7, active ? 0.4f : 0.25f,
                    active ? ColorUtil.applyAlpha(0xFFFFFFFF, 0.85f) : ColorUtil.applyAlpha(0xFFFFFFFF, 0.07f + 0.1f * hv));
            hit(sx, sy, tw, th, (px, py, btn) -> {
                if (btn == 0) {
                    Manager.STYLE_MANAGER.setTheme(s);
                    syncEditorFromTheme();
                } else if (btn == 1 && custom) {
                    Manager.STYLE_MANAGER.removeStyle(s);
                }
                return true;
            });
            if (custom && hv > 0.02f) {
                // крестик удаления своей темы
                float dx = sx + tw - 13, dy = sy + th - 13;
                boolean dh = inside(mx, my, dx, dy, 10, 10);
                RenderUtil.drawRoundedRect(m, dx, dy, 10, 10, 3, ColorUtil.applyAlpha(dh ? 0xFFFF5A5A : 0xFFFFFFFF, (dh ? 0.5f : 0.10f) * hv));
                FontUtils.sf_medium[11].centeredDraw(m, "×", dx + 5, dy + 1f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.85f * hv));
                hit(dx, dy, 10, 10, (px, py, btn) -> {
                    if (btn != 0) return false;
                    Manager.STYLE_MANAGER.removeStyle(s);
                    return true;
                });
            }
            RenderUtil.globalAlpha = tileGa;
        }
        popClip(ctx);
        if (maxScroll > 0.5f) {
            float thumb = Math.max(10f, viewH * viewH / (viewH + maxScroll));
            float tyy = yy + (viewH - thumb) * (themeScroll / maxScroll);
            RenderUtil.drawRoundedRect(m, ax + aw + 4, tyy, 2f, thumb, 1f, ColorUtil.applyAlpha(lighten(accent1()), 0.6f));
        }
        yy += viewH + 12;

        // своя тема — выезжает следом за плитками
        float own = cascade(themeOpenedAt, 0, 0.26f);
        float ownGa = RenderUtil.globalAlpha;
        RenderUtil.globalAlpha = ownGa * own;
        yy += (1f - own) * 12f;
        FontUtils.sf_medium[10].drawLeftAligned(m, "СВОЯ ТЕМА", ax, yy, ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f));
        yy += 11;
        float pw = 128, ph = 72;
        drawPicker(m, 0, ax, yy, pw, ph, h1, s1, v1, "Цвет 1", mx, my);
        drawPicker(m, 2, ax + pw + 14, yy, pw, ph, h2, s2, v2, "Цвет 2", mx, my);
        float px = ax + (pw + 14) * 2 + 2;
        float pwid = aw - (px - ax);
        int c1 = hsv(h1, s1, v1), c2 = hsv(h2, s2, v2);
        float py = yy + 9;
        RenderUtil.drawRoundedRect(m, px, py, pwid, 40, 7, ColorUtil.applyAlpha(0xFFFFFFFF, 0.04f));
        RenderUtil.rectRGB(m, px + 6, py + 6, pwid - 12, 10, 3.5f, c1, c1, c2, c2);
        FontUtils.sf_bold[15].renderGradientText(m, "Shaytan", px + 7, py + 21, ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.2f), ColorUtil.interpolateColor(c2, 0xFFFFFFFF, 0.2f));
        boolean curCustom = cur != null && cur.name.toLowerCase(Locale.ROOT).startsWith("custom");
        float by = py + 46;
        drawButton(m, "save_new", "Сохранить новой", px, by, pwid, 16, mx, my, true, () -> {
            String name = nextCustomName();
            Manager.STYLE_MANAGER.addCustomTheme(name, c1, c2);
            for (Style s : Manager.STYLE_MANAGER.getStyles()) if (s.name.equals(name)) Manager.STYLE_MANAGER.setTheme(s);
            themeScrollTarget = Float.MAX_VALUE; // прокрутить к новой теме
        });
        if (curCustom) {
            drawButton(m, "save_cur", "Обновить «" + displayName(cur) + "»", px, by + 20, pwid, 16, mx, my, false,
                    () -> Manager.STYLE_MANAGER.updateCustomTheme(cur, c1, c2));
        }
        RenderUtil.globalAlpha = gaPrev;
        m.pop();
    }

    // ---------------------------------------------------------------- окно конфигов
    private void openConfigs() {
        configOpen = true;
        themeOpen = false;
        cfgConfirm = null;
        cfgName.focused = false;
        refreshConfigs();
    }

    /** Только для dev-проверки: открыть/закрыть окна. */
    public void devOpenTheme() {
        configOpen = false;
        themeOpen = true;
        syncEditorFromTheme();
    }

    public void devCloseModals() {
        configOpen = false;
        themeOpen = false;
    }

    /** Только для dev-проверки: сразу открыть окно конфигов. */
    public void devOpenConfigs() {
        openConfigs();
    }

    private void refreshConfigs() {
        List<String> list = new ArrayList<>(Manager.CONFIG_MANAGER.getAllConfigurations());
        list.sort(String.CASE_INSENSITIVE_ORDER);
        // автоконфиг (сохраняется сам при выходе) — всегда первым
        if (list.remove("autocfg")) list.add(0, "autocfg");
        cfgList = list;
        cfgTimes.clear();
        for (String n : list) cfgTimes.put(n, new java.io.File(Manager.CONFIG_MANAGER.CONFIG_DIR, n + ".cfg").lastModified());
    }

    private void cfgSay(String text, boolean error) {
        cfgStatus = text;
        cfgStatusError = error;
        cfgStatusUntil = System.currentTimeMillis() + 3500L;
    }

    /** Двойное нажатие для опасных действий: первое — "точно?", второе в течение 3 с — выполнить. */
    private boolean cfgConfirmed(String key) {
        long now = System.currentTimeMillis();
        if (key.equals(cfgConfirm) && now < cfgConfirmUntil) {
            cfgConfirm = null;
            return true;
        }
        cfgConfirm = key;
        cfgConfirmUntil = now + 3000L;
        return false;
    }

    private boolean cfgConfirming(String key) {
        return key.equals(cfgConfirm) && System.currentTimeMillis() < cfgConfirmUntil;
    }

    private static String cleanConfigName(String raw) {
        StringBuilder b = new StringBuilder();
        for (char ch : raw.trim().replace(' ', '_').toCharArray()) {
            if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '-') b.append(ch);
        }
        String r = b.toString();
        return r.length() > 24 ? r.substring(0, 24) : r;
    }

    private void createConfig() {
        String name = cleanConfigName(cfgName.text);
        if (name.isEmpty()) {
            cfgSay("Введи имя нового конфига", true);
            cfgName.focused = true;
            return;
        }
        // на Windows имена файлов без учёта регистра: "PvP" и "pvp" — один файл
        for (String n : cfgList) {
            if (n.equalsIgnoreCase(name)) {
                name = n;
                if (!cfgConfirmed("save:" + n)) {
                    cfgSay("«" + n + "» уже есть — нажми ещё раз, чтобы перезаписать", true);
                    return;
                }
                break;
            }
        }
        Manager.CONFIG_MANAGER.saveConfiguration(name);
        cfgCurrent = name;
        cfgName.text = "";
        cfgName.cursorPosition = 0;
        cfgName.focused = false;
        refreshConfigs();
        cfgSay("Сохранено: «" + name + "»", false);
    }

    private static String ago(long time) {
        if (time <= 0) return "";
        long d = (System.currentTimeMillis() - time) / 1000L;
        if (d < 60) return "только что";
        if (d < 3600) return (d / 60) + " мин назад";
        if (d < 86400) return (d / 3600) + " ч назад";
        if (d < 86400L * 30) return (d / 86400) + " дн назад";
        return new java.text.SimpleDateFormat("dd.MM.yyyy").format(new java.util.Date(time));
    }

    private void drawConfigModal(DrawContext ctx, int mx, int my) {
        if (configOpen && !configWasOpen) configOpenedAt = System.nanoTime();
        configWasOpen = configOpen;
        configAnim = modalStep(configAnim, configOpen);
        if (configAnim < 0.005f) return;
        MatrixStack m = ctx.getMatrices();
        if (configOpen) hit(0, 0, width, height, (px, py, b) -> {
            configOpen = false;
            return true;
        });

        float W = 360, H = 286;
        float x = (width - W) / 2f, y = (height - H) / 2f;
        float fade = beginModal(m, configAnim, configOpen, H);
        float gaPrev = RenderUtil.globalAlpha;
        RenderUtil.globalAlpha = gaPrev * fade;
        drawGlass(m, x, y, W, H, R, true);
        RenderUtil.rectRGB(m, x, y, W, 80, R,
                ColorUtil.applyAlpha(accent1(), 0.14f), ColorUtil.applyAlpha(accent1(), 0f),
                ColorUtil.applyAlpha(accent2(), 0f), ColorUtil.applyAlpha(accent2(), 0.08f));
        hit(x, y, W, H, (px, py, b) -> {
            cfgName.focused = false;
            return true;
        });

        FontUtils.sf_bold[20].drawLeftAligned(m, "Конфиги", x + 16, y + 14, 0xFFFFFFFF);
        String sub = cfgCurrent != null ? "Загружен: " + cfgCurrent : "config / ShaytanClient / configs";
        FontUtils.sf_medium[12].drawLeftAligned(m, sub, x + 16, y + 29, ColorUtil.applyAlpha(0xFFFFFFFF, 0.45f));
        float clx = x + W - 26, cly = y + 12;
        boolean clHov = inside(mx, my, clx, cly, 14, 14);
        RenderUtil.drawRoundedRect(m, clx, cly, 14, 14, 4, ColorUtil.applyAlpha(0xFFFFFFFF, clHov ? 0.14f : 0.06f));
        FontUtils.sf_medium[15].centeredDraw(m, "×", clx + 7, cly + 2, ColorUtil.applyAlpha(0xFFFFFFFF, 0.8f));
        hit(clx, cly, 14, 14, (px, py, b) -> {
            configOpen = false;
            return true;
        });

        float ax = x + 16, aw = W - 32;
        float yy = y + 46;
        FontUtils.sf_medium[10].drawLeftAligned(m, "СОХРАНЁННЫЕ  ·  загрузить, перезаписать текущими настройками, удалить", ax, yy,
                ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f));
        yy += 11;

        float rowH = 26, gapR = 4;
        int visibleRows = 6;
        float viewH = visibleRows * (rowH + gapR) - gapR;
        float maxScroll = Math.max(0f, cfgList.size() * (rowH + gapR) - gapR - viewH);
        cfgScrollTarget = MathHelper.clamp(cfgScrollTarget, 0f, maxScroll);
        cfgScroll += (cfgScrollTarget - cfgScroll) * Math.min(1f, dt * 16f);
        cfgListRect = new float[]{ax, yy, aw, viewH};
        if (cfgList.isEmpty()) {
            RenderFonts ef = FontUtils.sf_medium[13];
            String t = "Пока нет конфигов — создай первый ниже";
            ef.drawLeftAligned(m, t, ax + (aw - ef.getWidth(t)) / 2f, yy + viewH / 2f - 5, ColorUtil.applyAlpha(0xFFFFFFFF, 0.4f));
        }
        pushClip(ctx, ax - 2, yy - 2, aw + 4, viewH + 4);
        RenderFonts nf = FontUtils.sf_medium[14], tf = FontUtils.sf_medium[11];
        for (int i = 0; i < cfgList.size(); i++) {
            String name = cfgList.get(i);
            float rp = cascade(configOpenedAt, i, 0.10f);
            float ry = yy + i * (rowH + gapR) - cfgScroll;
            if (ry + rowH < yy - 2 || ry > yy + viewH + 2 || rp <= 0.001f) continue;
            float rowGa = RenderUtil.globalAlpha;
            RenderUtil.globalAlpha = rowGa * rp;
            // строка выезжает слева направо
            m.push();
            m.translate((1f - rp) * -14f, 0, 0);
            boolean auto = name.equals("autocfg");
            boolean current = name.equals(cfgCurrent);
            boolean hov = insideClip(mx, my) && inside(mx, my, ax, ry, aw, rowH);
            float hv = anim("cfg_" + name, hov ? 1f : 0f, 14f);
            RenderUtil.drawRoundedRect(m, ax, ry, aw, rowH, 7, ColorUtil.applyAlpha(0xFFFFFFFF, 0.04f + 0.04f * hv));
            if (current) {
                RenderUtil.rectRGB(m, ax, ry, 3f, rowH, 1.5f, accent1(), accent1(), accent2(), accent2());
                RenderUtil.drawRoundedBorder(m, ax, ry, aw, rowH, 7, 0.35f, ColorUtil.applyAlpha(lighten(accent1()), 0.55f));
            }
            float nx = ax + 10;
            String label = auto ? "Автоконфиг" : name;
            nf.drawLeftAligned(m, ellipsize(nf, label, aw - 150), nx, ry + 4.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.8f + 0.2f * hv));
            String meta = auto ? "сохраняется сам при выходе" : ago(cfgTimes.getOrDefault(name, 0L));
            tf.drawLeftAligned(m, meta, nx, ry + 15f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f));

            // кнопки справа: Загрузить · Перезаписать · ×
            float bh = 16, by = ry + (rowH - bh) / 2f;
            float delW = 16, saveW = 58, loadW = 62;
            float dx = ax + aw - 6 - delW;
            float sx = dx - 4 - saveW;
            float lx = sx - 4 - loadW;
            drawButton(m, "cfgload_" + name, "Загрузить", lx, by, loadW, bh, mx, my, true, () -> {
                Manager.CONFIG_MANAGER.loadConfiguration(name, false);
                cfgCurrent = name;
                cfgSay("Загружен «" + (auto ? "Автоконфиг" : name) + "»", false);
            });
            boolean sc2 = cfgConfirming("save:" + name);
            drawButton(m, "cfgsave_" + name, sc2 ? "Точно?" : "Сохранить", sx, by, saveW, bh, mx, my, false, () -> {
                if (!cfgConfirmed("save:" + name)) {
                    cfgSay("Нажми ещё раз — «" + (auto ? "Автоконфиг" : name) + "» перезапишется текущими настройками", true);
                    return;
                }
                Manager.CONFIG_MANAGER.saveConfiguration(name);
                cfgCurrent = name;
                refreshConfigs();
                cfgSay("Перезаписан «" + (auto ? "Автоконфиг" : name) + "»", false);
            });
            if (!auto) {
                boolean dc = cfgConfirming("del:" + name);
                boolean dh = inside(mx, my, dx, by, delW, bh);
                RenderUtil.drawRoundedRect(m, dx, by, delW, bh, 5, ColorUtil.applyAlpha(dc || dh ? 0xFFFF5A5A : 0xFFFFFFFF, dc ? 0.55f : dh ? 0.35f : 0.06f));
                FontUtils.sf_medium[13].centeredDraw(m, "×", dx + delW / 2f, by + 2.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.9f));
                hit(dx, by, delW, bh, (px, py, b) -> {
                    if (b != 0) return false;
                    if (!cfgConfirmed("del:" + name)) {
                        cfgSay("Нажми × ещё раз, чтобы удалить «" + name + "»", true);
                        return true;
                    }
                    Manager.CONFIG_MANAGER.deleteConfig(name);
                    if (name.equals(cfgCurrent)) cfgCurrent = null;
                    refreshConfigs();
                    cfgSay("Удалён «" + name + "»", false);
                    return true;
                });
            }
            m.pop();
            RenderUtil.globalAlpha = rowGa;
        }
        popClip(ctx);
        if (maxScroll > 0.5f) {
            float thumb = Math.max(10f, viewH * viewH / (viewH + maxScroll));
            float tyy = yy + (viewH - thumb) * (cfgScroll / maxScroll);
            RenderUtil.drawRoundedRect(m, ax + aw + 4, tyy, 2f, thumb, 1f, ColorUtil.applyAlpha(lighten(accent1()), 0.6f));
        }
        yy += viewH + 12;

        // новый конфиг: имя + "Создать" — выезжает следом за списком
        float nb = cascade(configOpenedAt, 0, 0.24f);
        RenderUtil.globalAlpha = gaPrev * fade * nb;
        yy += (1f - nb) * 12f;
        FontUtils.sf_medium[10].drawLeftAligned(m, "НОВЫЙ КОНФИГ ИЗ ТЕКУЩИХ НАСТРОЕК", ax, yy, ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f));
        yy += 11;
        float fh = 20, btnW = 86, fw = aw - btnW - 6;
        float focus = anim("cfgName", cfgName.focused ? 1f : 0f, 12f);
        RenderUtil.drawRoundedRect(m, ax, yy, fw, fh, 6, ColorUtil.applyAlpha(0xFFFFFFFF, 0.05f + 0.03f * focus));
        RenderUtil.drawRoundedBorder(m, ax, yy, fw, fh, 6, 0.3f,
                ColorUtil.applyAlpha(focus > 0.01f ? accent1() : 0xFFFFFFFF, focus > 0.01f ? 0.75f * focus : 0.10f));
        RenderFonts inf = FontUtils.sf_medium[13];
        boolean ph = cfgName.text.isEmpty();
        float itx = ax + 8, ity = yy + (fh - inf.getHeight()) / 2f + 0.5f;
        inf.drawLeftAligned(m, ph ? (cfgName.focused ? "" : "Имя, например pvp") : cfgName.text, itx, ity, ph ? MUTED : 0xFFF2F4F8);
        if (cfgName.focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            float cx = itx + inf.getWidth(cfgName.text.substring(0, Math.min(cfgName.cursorPosition, cfgName.text.length())));
            RenderUtil.drawRoundedRect(m, cx, ity - 1, 1f, inf.getHeight() + 2, 0.5f, ColorUtil.applyAlpha(lighten(accent1()), 0.95f));
        }
        hit(ax, yy, fw, fh, (px, py, b) -> {
            cfgName.focused = true;
            cfgName.cursorPosition = cfgName.text.length();
            return true;
        });
        drawButton(m, "cfg_create", "Создать", ax + fw + 6, yy + 2, btnW, fh - 4, mx, my, true, this::createConfig);
        yy += fh + 8;

        // строка статуса
        if (cfgStatus != null && System.currentTimeMillis() < cfgStatusUntil) {
            float left = (cfgStatusUntil - System.currentTimeMillis()) / 3500f;
            float sa = Math.min(1f, left * 4f);
            int sc3 = cfgStatusError ? 0xFFFFB0A0 : lighten(accent1());
            RenderFonts stf = FontUtils.sf_medium[12];
            stf.drawLeftAligned(m, ellipsize(stf, cfgStatus, aw), ax, yy, ColorUtil.applyAlpha(sc3, 0.9f * sa));
        }
        RenderUtil.globalAlpha = gaPrev;
        m.pop();
    }

    /** HSV-пикер: квадрат насыщенность/яркость и полоса оттенка под ним. */
    private void drawPicker(MatrixStack m, int id, float x, float y, float w, float h, float hue, float sat, float val, String label, int mx, int my) {
        FontUtils.sf_medium[12].drawLeftAligned(m, label, x, y, ColorUtil.applyAlpha(0xFFFFFFFF, 0.7f));
        RenderUtil.drawRoundedRect(m, x + w - 16, y - 1, 16, 8, 3, hsv(hue, sat, val));
        float sy = y + 10, sh = h - 18;
        RenderUtil.rectRGB(m, x, sy, w, sh, 6, 0xFFFFFFFF, 0xFF000000, 0xFF000000, hsv(hue, 1f, 1f));
        RenderUtil.drawRoundedBorder(m, x, sy, w, sh, 6, 0.25f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.14f));
        RenderUtil.drawRoundedBorder(m, x + sat * w - 3.5f, sy + (1f - val) * sh - 3.5f, 7, 7, 3.5f, 0.6f, 0xFFFFFFFF);
        pickerRects[id] = new float[]{x, sy, w, sh};
        float hy = sy + sh + 5;
        int segs = 6;
        for (int i = 0; i < segs; i++) {
            float s0 = i / (float) segs, s1v = (i + 1) / (float) segs;
            int a = hsv(s0, 1, 1), b = hsv(s1v, 1, 1);
            RenderUtil.rectRGB(m, x + w * s0, hy, w / segs + (i < segs - 1 ? 0.6f : 0f), 6, i == 0 || i == segs - 1 ? 2.5f : 0f, a, a, b, b);
        }
        RenderUtil.drawRoundedRect(m, x + hue * w - 1.5f, hy - 1.5f, 3, 9, 1.5f, 0xFFFFFFFF);
        pickerRects[id + 1] = new float[]{x, hy - 2, w, 10};
        hit(x, sy, w, sh, (px, py, b) -> {
            if (b != 0) return false;
            pickerDrag = id;
            updatePicker(px, py);
            return true;
        });
        hit(x, hy - 2, w, 10, (px, py, b) -> {
            if (b != 0) return false;
            pickerDrag = id + 1;
            updatePicker(px, py);
            return true;
        });
    }

    private void updatePicker(double px, double py) {
        if (pickerDrag < 0) return;
        float[] r = pickerRects[pickerDrag];
        // окно темы слегка масштабируется анимацией — к концу она = 1, координаты совпадают
        float fx = MathHelper.clamp((float) ((px - r[0]) / r[2]), 0f, 1f);
        float fy = MathHelper.clamp((float) ((py - r[1]) / r[3]), 0f, 1f);
        switch (pickerDrag) {
            case 0 -> {
                s1 = fx;
                v1 = 1f - fy;
            }
            case 1 -> h1 = Math.min(fx, 0.999f);
            case 2 -> {
                s2 = fx;
                v2 = 1f - fy;
            }
            case 3 -> h2 = Math.min(fx, 0.999f);
            default -> {
            }
        }
    }

    private void drawButton(MatrixStack m, String key, String text, float x, float y, float w, float h, int mx, int my, boolean primary, Runnable action) {
        boolean hov = inside(mx, my, x, y, w, h);
        float hv = anim("btn_" + key, hov ? 1f : 0f, 14f);
        if (primary) {
            float a = 0.75f + 0.25f * hv;
            RenderUtil.rectRGB(m, x, y, w, h, 5, ColorUtil.applyAlpha(accent1(), a), ColorUtil.applyAlpha(accent1(), a),
                    ColorUtil.applyAlpha(accent2(), a), ColorUtil.applyAlpha(accent2(), a));
        } else {
            RenderUtil.drawRoundedRect(m, x, y, w, h, 5, ColorUtil.applyAlpha(0xFFFFFFFF, 0.06f + 0.06f * hv));
        }
        RenderUtil.drawRoundedBorder(m, x, y, w, h, 5, 0.25f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.15f + 0.2f * hv));
        RenderFonts f = FontUtils.sf_medium[12];
        String t = ellipsize(f, text, w - 8);
        f.drawLeftAligned(m, t, x + (w - f.getWidth(t)) / 2f, y + (h - f.getHeight()) / 2f + 0.5f, 0xFFFFFFFF);
        hit(x, y, w, h, (px, py, b) -> {
            if (b != 0) return false;
            action.run();
            return true;
        });
    }

    private void syncEditorFromTheme() {
        Style cur = Manager.STYLE_MANAGER.getTheme();
        if (cur == null || cur.colors.length == 0) return;
        float[] a = Color.RGBtoHSB((cur.colors[0] >> 16) & 0xFF, (cur.colors[0] >> 8) & 0xFF, cur.colors[0] & 0xFF, null);
        int c2 = cur.colors.length > 1 ? cur.colors[1] : cur.colors[0];
        float[] b = Color.RGBtoHSB((c2 >> 16) & 0xFF, (c2 >> 8) & 0xFF, c2 & 0xFF, null);
        h1 = a[0];
        s1 = a[1];
        v1 = a[2];
        h2 = b[0];
        s2 = b[1];
        v2 = b[2];
    }

    private String nextCustomName() {
        Set<String> names = new HashSet<>();
        for (Style s : Manager.STYLE_MANAGER.getStyles()) names.add(s.name);
        if (!names.contains("Custom")) return "Custom";
        int i = 2;
        while (names.contains("Custom-" + i)) i++;
        return "Custom-" + i;
    }

    private static String displayName(Style s) {
        if (s == null) return "—";
        if (s.name.equals("Custom")) return "Своя";
        if (s.name.startsWith("Custom-")) return "Своя " + s.name.substring(7);
        return s.name;
    }

    // ---------------------------------------------------------------- настройки: высота/отрисовка/клик
    private int settingHeight(Setting s, int w) {
        if (s instanceof ColorSetting cs) return colorRenderer.getHeight(cs, w);
        if (s instanceof BooleanSetting) return booleanRenderer.getHeight();
        if (s instanceof BindBooleanSetting) return bindBooleanRenderer.getHeight();
        if (s instanceof BindSetting) return bindRenderer.getHeight();
        if (s instanceof ModeSetting ms) return modeRenderer.getHeight(ms, w);
        if (s instanceof MultiSetting mu) return multiRenderer.getHeight(mu, w);
        if (s instanceof SliderSetting) return sliderRenderer.getHeight();
        if (s instanceof InfoSetting) return infoRenderer.getHeight();
        if (s instanceof TextSetting) return textRenderer2.getHeight();
        return 0;
    }

    private void renderSetting(DrawContext ctx, Setting s, int x, int y, int w, int h) {
        if (s instanceof ColorSetting cs) colorRenderer.render(ctx, cs, x, y, w, h);
        else if (s instanceof BooleanSetting bs) booleanRenderer.render(ctx, bs, x, y, w, h);
        else if (s instanceof BindBooleanSetting bb) bindBooleanRenderer.render(ctx, bb, x, y, w, h);
        else if (s instanceof BindSetting bi) bindRenderer.render(ctx, bi, x, y - 2, w, h);
        else if (s instanceof ModeSetting ms) modeRenderer.render(ctx, ms, x, y, w, h);
        else if (s instanceof MultiSetting mu) multiRenderer.render(ctx, mu, x, y, w, h);
        else if (s instanceof SliderSetting sl) sliderRenderer.render(ctx, sl, x, y - 2, w, h);
        else if (s instanceof InfoSetting in) infoRenderer.render(ctx, in, x, y, w, h);
        else if (s instanceof TextSetting ts) textRenderer2.render(ctx, ts, x, y, w, h);
    }

    private boolean clickSetting(Setting s, double mx, double my, int b, int x, int y, int w, int h) {
        if (s instanceof BooleanSetting bs) return booleanRenderer.mouseClicked(bs, mx, my, b, x, y, w, h);
        if (s instanceof ColorSetting cs) {
            if (colorRenderer.mouseClicked(cs, mx, my, b, x, y, w, h)) {
                if (cs.isDragging()) {
                    draggingColor = cs;
                    draggingColorX = x;
                    draggingColorY = y;
                    draggingColorW = w;
                    draggingColorH = h;
                }
                return true;
            }
            return false;
        }
        if (s instanceof BindBooleanSetting bb) return bindBooleanRenderer.mouseClicked(bb, mx, my, b, x, y, w, h);
        if (s instanceof BindSetting bi) return bindRenderer.mouseClicked(bi, mx, my, b, x, y - 2, w, h);
        if (s instanceof ModeSetting ms) return modeRenderer.mouseClicked(ms, mx, my, b, x, y, w, h);
        if (s instanceof MultiSetting mu) return multiRenderer.mouseClicked(mu, mx, my, b, x, y, w, h);
        if (s instanceof SliderSetting sl) {
            if (sliderRenderer.mouseClicked(sl, mx, my, b, x, y - 2, w, h)) {
                draggingSlider = sl;
                draggingSliderX = x;
                draggingSliderW = w;
                return true;
            }
            return false;
        }
        if (s instanceof TextSetting ts) return textRenderer2.mouseClicked(ts, mx, my, b, x, y, w, h);
        return true;
    }

    // ---------------------------------------------------------------- мелочи
    private void drawScrollFades(MatrixStack m, float x, float y, float w, float h, float scroll, float max) {
        float topA = MathHelper.clamp(scroll / 14f, 0f, 1f) * 0.65f;
        float botA = MathHelper.clamp((max - scroll) / 14f, 0f, 1f) * 0.65f;
        int base = cfg().getGuiColor().getRGB() | 0xFF000000;
        int clear = base & 0x00FFFFFF;
        if (topA > 0.01f) RenderUtil.rectRGB(m, x, y, w, 12, 0f, ColorUtil.applyAlpha(base, topA), clear, clear, ColorUtil.applyAlpha(base, topA));
        if (botA > 0.01f) RenderUtil.rectRGB(m, x, y + h - 12, w, 12, 0f, clear, ColorUtil.applyAlpha(base, botA), ColorUtil.applyAlpha(base, botA), clear);
    }

    private void pushClip(DrawContext ctx, float x, float y, float w, float h) {
        ctx.draw();
        Scissor.push();
        Scissor.setFromComponentCoordinates(x, y, w, h);
        clipStack.push(clip == null ? new float[0] : clip);
        if (clip != null) {
            float nx = Math.max(x, clip[0]), ny = Math.max(y, clip[1]);
            float nx2 = Math.min(x + w, clip[0] + clip[2]), ny2 = Math.min(y + h, clip[1] + clip[3]);
            clip = new float[]{nx, ny, Math.max(0, nx2 - nx), Math.max(0, ny2 - ny)};
        } else {
            clip = new float[]{x, y, w, h};
        }
    }

    private void popClip(DrawContext ctx) {
        ctx.draw();
        Scissor.unset();
        Scissor.pop();
        float[] prev = clipStack.isEmpty() ? new float[0] : clipStack.pop();
        clip = prev.length == 0 ? null : prev;
    }

    private boolean insideClip(int mx, int my) {
        return clip == null || inside(mx, my, clip[0], clip[1], clip[2], clip[3]);
    }

    private void hit(float x, float y, float w, float h, ClickAction action) {
        if (clip != null) {
            float nx = Math.max(x, clip[0]), ny = Math.max(y, clip[1]);
            float nx2 = Math.min(x + w, clip[0] + clip[2]), ny2 = Math.min(y + h, clip[1] + clip[3]);
            if (nx2 <= nx || ny2 <= ny) return;
            x = nx;
            y = ny;
            w = nx2 - nx;
            h = ny2 - ny;
        }
        hits.add(new Hit(x, y, w, h, action));
    }

    private float anim(Object key, float target, float speed) {
        float v = anims.getOrDefault(key, target);
        v += (target - v) * Math.min(1f, dt * speed);
        if (Math.abs(v - target) < 0.002f) v = target;
        anims.put(key, v);
        return v;
    }

    private static boolean inside(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static float easeOut(float t) {
        float i = 1f - MathHelper.clamp(t, 0f, 1f);
        return 1f - i * i * i;
    }

    private static int accent1() {
        return ColorUtil.getColorStyle(30) | 0xFF000000;
    }

    private static int accent2() {
        return ColorUtil.getColorStyle(150) | 0xFF000000;
    }

    private static int lighten(int c) {
        return ColorUtil.interpolateColor(c, 0xFFFFFFFF, 0.3f);
    }

    private static int hsv(float h, float s, float v) {
        return Color.HSBtoRGB(h, s, v) | 0xFF000000;
    }

    private static String ellipsize(RenderFonts f, String s, float max) {
        if (f.getWidth(s) <= max) return s;
        String cut = s;
        while (cut.length() > 1 && f.getWidth(cut + "…") > max) cut = cut.substring(0, cut.length() - 1);
        return cut.trim() + "…";
    }

    private boolean matches(Function f) {
        String q = search.text.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return true;
        return f.name.toLowerCase(Locale.ROOT).contains(q)
                || (f.keywords != null && f.keywords.toLowerCase(Locale.ROOT).contains(q))
                || (f.desc != null && f.desc.toLowerCase(Locale.ROOT).contains(q));
    }

    private void resetScroll() {
        for (Type t : categories) {
            scrollTarget.put(t, 0f);
            scroll.put(t, 0f);
        }
    }

    // =====================================================================================
    // Ввод
    // =====================================================================================

    private List<Setting> expandedSettings() {
        List<Setting> out = new ArrayList<>();
        for (Type t : categories) {
            for (Function f : Manager.FUNCTION_MANAGER.getFunctions(t)) {
                if (f.expanded) out.addAll(f.getSettings());
            }
        }
        return out;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double mx = mouseX / fitScale, my = mouseY / fitScale;
        if (closing) return true;

        if (bindingFn != null) {
            bindingFn.setBindCode(-(button + 2));
            bindingFn = null;
            return true;
        }
        List<Setting> open = expandedSettings();
        for (Setting s : open) {
            if (s instanceof BindBooleanSetting bb && bb.isListeningForBind()) {
                bb.setKey(-(button + 2));
                bb.setListeningForBind(false);
                return true;
            }
            if (s instanceof BindSetting bi && bi.isBinding()) {
                bi.setKey(-(button + 2));
                bi.setBinding(false);
                return true;
            }
        }
        for (Setting s : open) if (s instanceof TextSetting ts) ts.setFocused(false);
        search.focused = false;

        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (inside(mx, my, h.x, h.y, h.w, h.h) && h.action.click(mx, my, button)) return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        double mx = mouseX / fitScale, my = mouseY / fitScale;
        if (button == 0) {
            if (pickerDrag >= 0) {
                updatePicker(mx, my);
                return true;
            }
            if (draggingSlider != null) {
                sliderRenderer.mouseDragged(draggingSlider, mx, draggingSliderX, draggingSliderW);
                return true;
            }
            if (draggingColor != null && colorRenderer.mouseDragged(draggingColor, mx, my, draggingColorX, draggingColorY, draggingColorW, draggingColorH)) {
                return true;
            }
        }
        return super.mouseDragged(mx, my, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        pickerDrag = -1;
        if (draggingSlider != null) {
            sliderRenderer.mouseReleased(draggingSlider);
            draggingSlider = null; // новый масштаб применится на следующем кадре
            return true;
        }
        if (draggingColor != null) {
            colorRenderer.mouseReleased(draggingColor);
            draggingColor = null;
            return true;
        }
        return super.mouseReleased(mouseX / fitScale, mouseY / fitScale, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        double mx = mouseX / fitScale, my = mouseY / fitScale;
        if (configOpen) {
            if (cfgListRect != null && inside(mx, my, cfgListRect[0], cfgListRect[1] - 4, cfgListRect[2] + 8, cfgListRect[3] + 8)) {
                cfgScrollTarget = Math.max(0f, cfgScrollTarget - (float) scrollY * 20f);
            }
            return true;
        }
        if (themeOpen) {
            if (themeGridRect != null && inside(mx, my, themeGridRect[0], themeGridRect[1] - 4, themeGridRect[2] + 8, themeGridRect[3] + 8)) {
                themeScrollTarget = Math.max(0f, themeScrollTarget - (float) scrollY * 20f);
            }
            return true;
        }
        for (Map.Entry<Type, float[]> e : columnRects.entrySet()) {
            float[] r = e.getValue();
            if (inside(mx, my, r[0], r[1], r[2], r[3])) {
                float max = scrollMax.getOrDefault(e.getKey(), 0f);
                scrollTarget.put(e.getKey(), MathHelper.clamp(scrollTarget.getOrDefault(e.getKey(), 0f) - (float) scrollY * 18f, 0f, max));
                return true;
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (closing) return true;

        for (Setting s : expandedSettings()) {
            if (!s.isVisible()) continue;
            if (s instanceof BindBooleanSetting bb && bb.isListeningForBind()) {
                bb.setKey(keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_DELETE ? 0 : keyCode);
                bb.setListeningForBind(false);
                swallowCharsUntil = System.currentTimeMillis() + 120L;
                return true;
            }
            if (s instanceof BindSetting bi && bi.isBinding()) {
                bi.setKey(keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_DELETE ? -1 : keyCode);
                bi.setBinding(false);
                swallowCharsUntil = System.currentTimeMillis() + 120L;
                return true;
            }
            if (s instanceof TextSetting ts && ts.isFocused() && textRenderer2.keyPressed(ts, keyCode, scanCode, modifiers)) {
                return true;
            }
        }

        if (bindingFn != null) {
            int key = keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_DELETE ? 0 : keyCode;
            if (key != 0 && Manager.FUNCTION_MANAGER.hud != null && Manager.FUNCTION_MANAGER.hud.uniqueBinds.get()) {
                for (Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
                    if (f != bindingFn && f.getBindCode() == key) f.setBindCode(0);
                }
            }
            bindingFn.setBindCode(key);
            bindingFn = null;
            swallowCharsUntil = System.currentTimeMillis() + 120L;
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE && themeOpen) {
            themeOpen = false;
            return true;
        }
        if (configOpen) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                if (cfgName.focused) cfgName.focused = false;
                else configOpen = false;
                return true;
            }
            if (cfgName.focused) {
                switch (keyCode) {
                    case GLFW.GLFW_KEY_BACKSPACE -> {
                        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
                            cfgName.text = cfgName.text.substring(cfgName.cursorPosition);
                            cfgName.cursorPosition = 0;
                        } else if (cfgName.cursorPosition > 0) {
                            cfgName.text = cfgName.text.substring(0, cfgName.cursorPosition - 1) + cfgName.text.substring(cfgName.cursorPosition);
                            cfgName.cursorPosition--;
                        }
                    }
                    case GLFW.GLFW_KEY_DELETE -> {
                        if (cfgName.cursorPosition < cfgName.text.length()) {
                            cfgName.text = cfgName.text.substring(0, cfgName.cursorPosition) + cfgName.text.substring(cfgName.cursorPosition + 1);
                        }
                    }
                    case GLFW.GLFW_KEY_LEFT -> cfgName.cursorPosition = Math.max(0, cfgName.cursorPosition - 1);
                    case GLFW.GLFW_KEY_RIGHT -> cfgName.cursorPosition = Math.min(cfgName.text.length(), cfgName.cursorPosition + 1);
                    case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> createConfig();
                    default -> {
                    }
                }
                return true;
            }
            if (keyCode != GLFW.GLFW_KEY_RIGHT_SHIFT) return true;
        }
        if (keyCode == GLFW.GLFW_KEY_F && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
            search.focused = true;
            search.cursorPosition = search.text.length();
            swallowCharsUntil = System.currentTimeMillis() + 60L;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && (!search.text.isEmpty() || search.focused)) {
            search.text = "";
            search.cursorPosition = 0;
            search.focused = false;
            resetScroll();
            return true;
        }

        if (search.focused && keyCode != GLFW.GLFW_KEY_RIGHT_SHIFT) {
            String before = search.text;
            switch (keyCode) {
                case GLFW.GLFW_KEY_BACKSPACE -> {
                    if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
                        search.text = search.text.substring(search.cursorPosition);
                        search.cursorPosition = 0;
                    } else if (search.cursorPosition > 0) {
                        search.text = search.text.substring(0, search.cursorPosition - 1) + search.text.substring(search.cursorPosition);
                        search.cursorPosition--;
                    }
                }
                case GLFW.GLFW_KEY_DELETE -> {
                    if (search.cursorPosition < search.text.length()) {
                        search.text = search.text.substring(0, search.cursorPosition) + search.text.substring(search.cursorPosition + 1);
                    }
                }
                case GLFW.GLFW_KEY_LEFT -> search.cursorPosition = Math.max(0, search.cursorPosition - 1);
                case GLFW.GLFW_KEY_RIGHT -> search.cursorPosition = Math.min(search.text.length(), search.cursorPosition + 1);
                case GLFW.GLFW_KEY_ENTER -> search.focused = false;
                default -> {
                }
            }
            if (!before.equals(search.text)) resetScroll();
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT) {
            if (System.currentTimeMillis() >= rshiftGuardUntil) close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (closing || System.currentTimeMillis() < swallowCharsUntil) return true;
        for (Setting s : expandedSettings()) {
            if (s instanceof TextSetting ts && ts.isFocused() && textRenderer2.charTyped(ts, c, modifiers)) return true;
        }
        if (configOpen) {
            if (Character.isISOControl(c)) return true;
            if (!cfgName.focused) {
                cfgName.focused = true;
                cfgName.cursorPosition = cfgName.text.length();
            }
            if (cfgName.text.length() < 24 && (Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == ' ')) {
                cfgName.text = cfgName.text.substring(0, cfgName.cursorPosition) + c + cfgName.text.substring(cfgName.cursorPosition);
                cfgName.cursorPosition++;
            }
            return true;
        }
        if (Character.isISOControl(c) || themeOpen) return true;
        boolean typeToSearch = cfg().typeToSearch.get() && bindingFn == null && Character.isLetterOrDigit(c);
        if ((search.focused || typeToSearch) && search.text.length() < 30) {
            if (!search.focused) {
                search.focused = true;
                search.cursorPosition = search.text.length();
            }
            search.text = search.text.substring(0, search.cursorPosition) + c + search.text.substring(search.cursorPosition);
            search.cursorPosition++;
            resetScroll();
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public void close() {
        if (closing) return;
        closeFrom = openLinear();
        closing = true;
        animStart = System.currentTimeMillis();
        pickerDrag = -1;
    }

    @Override
    public void removed() {
        Scissor.extraScale = 1f;
        fitScale = 1f;
        super.removed();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
