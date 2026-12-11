package ctr.Shaytan.modules.misc;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EyeOfEnderEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKey;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BindSetting;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.PanelStyle;
import ctr.Shaytan.util.render.RenderUtil;

import java.util.*;

/**
 * Поиск крепости по броскам ока эндера (триангуляция).
 * Бросок берётся автоматически (по полёту ока) или по F3+C — позиция и угол взгляда, как в F3.
 * На экране — диаграмма сверху: линии бросков, точка пересечения, ты и направление до крепости.
 */
@FunctionAnnotation(name = "StrongholdFinder", desc = "Ищет крепость по броскам ока (авто или F3+C) и рисует диаграмму", type = Type.Misc,
        keywords = {"крепость", "стронгхолд", "око", "эндер", "энд", "stronghold", "eye", "ender", "f3", "триангуляция"})
public class StrongholdFinder extends Function {
    private final ModeSetting source = new ModeSetting("Бросок", "Авто + F3+C", "Авто + F3+C", "Авто (око)", "Только F3+C");
    private final BindSetting resetKey = new BindSetting("Сброс бросков", GLFW.GLFW_KEY_KP_0);
    private final ModeSetting style = new ModeSetting("Стиль", PanelStyle.GLASS, PanelStyle.GLASS, PanelStyle.DARK, PanelStyle.THEME);
    private final BooleanSetting chat = new BooleanSetting("Писать в чат", true);
    private final BooleanSetting hideIdle = new BooleanSetting("Прятать без бросков", true, "Показывать окно, только если есть броски или око в руке");

    public final Dragging drag = ShaytanClient.getInstance().createDrag(this, "StrongholdFinder", 10, 120);

    private static final int MAX_THROWS = 4;
    private static final int[] THROW_COLORS = {0xFF6BB8FF, 0xFFFFB86B, 0xFFB98BFF, 0xFF7FE0A0};

    /** Бросок: точка (x,z) в координатах верхнего мира и направление полёта. */
    private record Throw(double x, double z, double dx, double dz, double yaw, boolean manual) {}

    private final List<Throw> throws_ = new ArrayList<>();
    private final Map<Integer, Vec3d> eyeStart = new HashMap<>();
    private final Set<Integer> eyeDone = new HashSet<>();
    private ClientPlayNetworkHandler session;

    // результат триангуляции
    private Vec3d estimate;          // x, 0, z (верхний мир)
    private double crossAngle;       // минимальный угол между линиями, градусы
    private boolean behind;          // точка оказалась позади одного из бросков

    public StrongholdFinder() {
        addSettings(source, resetKey, style, chat, hideIdle);
    }

    @Override
    protected void onEnable() {
        clear();
        super.onEnable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;
        if (event instanceof EventUpdate) {
            onTick();
        } else if (event instanceof EventKey e) {
            onKey(e.key);
        } else if (event instanceof EventRender2D e) {
            render(e);
        }
    }

    // ------------------------------------------------------------------ ввод

    private void onTick() {
        // новый сервер / перезаход — броски устарели
        if (mc.getNetworkHandler() != session) {
            session = mc.getNetworkHandler();
            clear();
        }
        if (source.is("Только F3+C") || mc.world.getRegistryKey() != World.OVERWORLD) {
            eyeStart.clear();
            return;
        }

        Set<Integer> alive = new HashSet<>();
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof EyeOfEnderEntity eye)) continue;
            int id = eye.getId();
            alive.add(id);
            if (eyeDone.contains(id)) continue;
            Vec3d pos = eye.getPos();
            Vec3d start = eyeStart.get(id);
            if (start == null) {
                // только свои: око появляется прямо у глаз игрока
                if (pos.squaredDistanceTo(mc.player.getEyePos()) < 3.0 * 3.0) eyeStart.put(id, pos);
                else eyeDone.add(id);
                continue;
            }
            double dx = pos.x - start.x, dz = pos.z - start.z;
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len >= 2.5) {
                eyeDone.add(id);
                eyeStart.remove(id);
                double yaw = Math.toDegrees(Math.atan2(-dx, dz));
                addThrow(new Throw(start.x, start.z, dx / len, dz / len, yaw, false));
            }
        }
        eyeStart.keySet().retainAll(alive);
        eyeDone.retainAll(alive);
    }

    private void onKey(int key) {
        if (key == resetKey.getKey() && key != 0 && key != -1) {
            clear();
            if (chat.get()) ClientManager.message(Formatting.GRAY + "[Крепость] Броски сброшены");
            return;
        }
        // F3+C: точно те же координаты и угол, что копирует игра
        if (key == GLFW.GLFW_KEY_C && !source.is("Авто (око)")
                && InputUtil.isKeyPressed(mc.getWindow().getHandle(), GLFW.GLFW_KEY_F3)) {
            if (mc.world.getRegistryKey() != World.OVERWORLD) {
                if (chat.get()) ClientManager.message(Formatting.RED + "[Крепость] Броски считаются только в верхнем мире");
                return;
            }
            double yaw = mc.player.getYaw();
            double r = Math.toRadians(yaw);
            addThrow(new Throw(mc.player.getX(), mc.player.getZ(), -Math.sin(r), Math.cos(r), MathHelper.wrapDegrees(yaw), true));
        }
    }

    private void addThrow(Throw t) {
        // повторный замер почти с того же места и под тем же углом — заменяем, а не копим
        if (!throws_.isEmpty()) {
            Throw last = throws_.get(throws_.size() - 1);
            double d = Math.hypot(last.x - t.x, last.z - t.z);
            if (d < 2.0) throws_.remove(throws_.size() - 1);
        }
        throws_.add(t);
        while (throws_.size() > MAX_THROWS) throws_.remove(0);
        solve();

        if (!chat.get()) return;
        String src = t.manual ? "F3+C" : "око";
        ClientManager.message(Formatting.GRAY + "[Крепость] Бросок #" + throws_.size() + " (" + src + "): "
                + Formatting.WHITE + (int) t.x + " " + (int) t.z + Formatting.GRAY + ", угол " + String.format(Locale.ROOT, "%.1f°", t.yaw));
        if (estimate != null) {
            ClientManager.message(Formatting.GREEN + "[Крепость] " + Formatting.WHITE + "X " + (int) estimate.x + "  Z " + (int) estimate.z
                    + Formatting.GRAY + "  (ад: " + (int) (estimate.x / 8) + " " + (int) (estimate.z / 8) + ")");
        } else if (throws_.size() == 1) {
            ClientManager.message(Formatting.GRAY + "[Крепость] Отойди вбок на 100+ блоков и брось ещё раз");
        }
    }

    private void clear() {
        throws_.clear();
        eyeStart.clear();
        estimate = null;
        crossAngle = 0;
        behind = false;
    }

    // ------------------------------------------------------------ триангуляция

    /** Точка, ближайшая ко всем линиям бросков (метод наименьших квадратов). */
    private void solve() {
        estimate = null;
        behind = false;
        crossAngle = 0;
        if (throws_.size() < 2) return;

        double a11 = 0, a12 = 0, a22 = 0, b1 = 0, b2 = 0;
        for (Throw t : throws_) {
            // проектор на нормаль к линии: I - d·dᵀ
            double p11 = 1 - t.dx * t.dx, p12 = -t.dx * t.dz, p22 = 1 - t.dz * t.dz;
            a11 += p11;
            a12 += p12;
            a22 += p22;
            b1 += p11 * t.x + p12 * t.z;
            b2 += p12 * t.x + p22 * t.z;
        }
        double det = a11 * a22 - a12 * a12;

        double minAngle = 180;
        for (int i = 0; i < throws_.size(); i++) {
            for (int j = i + 1; j < throws_.size(); j++) {
                Throw a = throws_.get(i), b = throws_.get(j);
                double dot = MathHelper.clamp(a.dx * b.dx + a.dz * b.dz, -1, 1);
                double ang = Math.toDegrees(Math.acos(Math.abs(dot)));
                minAngle = Math.min(minAngle, ang);
            }
        }
        crossAngle = minAngle;
        if (Math.abs(det) < 1.0E-6 || crossAngle < 0.05) return;

        double x = (a22 * b1 - a12 * b2) / det;
        double z = (a11 * b2 - a12 * b1) / det;
        for (Throw t : throws_) {
            if ((x - t.x) * t.dx + (z - t.z) * t.dz < 0) behind = true;
        }
        estimate = new Vec3d(x, 0, z);
    }

    private String accuracy() {
        if (estimate == null) return "";
        if (behind) return "ошибка бросков";
        double dist = Math.hypot(estimate.x - throws_.get(0).x, estimate.z - throws_.get(0).z);
        // примерная ошибка ~0.5° по каждой линии, деленная на синус угла пересечения
        double err = dist * Math.toRadians(0.5) / Math.max(0.02, Math.sin(Math.toRadians(crossAngle)));
        if (err < 25) return "отличная";
        if (err < 80) return "хорошая";
        if (err < 200) return "средняя";
        return "плохая — отойди дальше вбок";
    }

    // --------------------------------------------------------------- диаграмма

    private static final int W = 184, MAP_H = 120, PAD = 6;

    private void render(EventRender2D e) {
        boolean editing = mc.currentScreen instanceof ChatScreen;
        boolean holdingEye = mc.player.getMainHandStack().isOf(Items.ENDER_EYE) || mc.player.getOffHandStack().isOf(Items.ENDER_EYE);
        if (hideIdle.get() && throws_.isEmpty() && !holdingEye && !editing) return;
        if (mc.world.getRegistryKey() == World.END) return;

        RenderFonts title = FontUtils.sf_medium[13];
        RenderFonts small = FontUtils.sf_medium[11];
        if (title == null || small == null) return;

        List<String[]> lines = infoLines();
        int head = 15;
        int textH = lines.size() * 10 + 4;
        int h = head + MAP_H + textH + PAD;
        drag.setWidth(W);
        drag.setHeight(h);

        DrawContext ctx = e.getDrawContext();
        MatrixStack m = ctx.getMatrices();
        drag.begin(m);
        try {
            float x = drag.getX(), y = drag.getY();
            ctx.draw();
            PanelStyle.draw(m, x, y, W, h, 7f, style.get(), 0.85f, true, true);

            int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
            int c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
            ctr.Shaytan.util.render.HudIcons.draw(m, "eye", x + PAD, y + 3.5f, 9f, 1f);
            title.drawLeftAligned(m, "Крепость", x + PAD + 12, y + 4f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.92f));
            String cnt = throws_.size() + " бр.";
            small.drawLeftAligned(m, cnt, x + W - PAD - small.getWidth(cnt), y + 5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.5f));

            float mx = x + PAD, my = y + head, mw = W - PAD * 2;
            drawMap(m, small, mx, my, mw, MAP_H);

            float ty = my + MAP_H + 5;
            for (String[] line : lines) {
                small.drawLeftAligned(m, line[0], mx, ty, ColorUtil.applyAlpha(0xFFFFFFFF, 0.55f));
                if (line.length > 1) {
                    small.drawLeftAligned(m, line[1], mx + small.getWidth(line[0]) + 3, ty, (int) Long.parseLong(line[2], 16));
                }
                ty += 10;
            }
        } finally {
            drag.end(m);
        }
    }

    private List<String[]> infoLines() {
        List<String[]> out = new ArrayList<>();
        if (throws_.isEmpty()) {
            out.add(new String[]{"Брось око или нажми F3+C, глядя"});
            out.add(new String[]{"на летящее око"});
            return out;
        }
        if (estimate == null) {
            if (throws_.size() == 1) {
                out.add(new String[]{"Отойди вбок на 100+ блоков"});
                out.add(new String[]{"и брось око ещё раз"});
            } else {
                out.add(new String[]{"Линии почти параллельны —"});
                out.add(new String[]{"отойди дальше вбок"});
            }
            return out;
        }
        out.add(new String[]{"Крепость:", "X " + (int) estimate.x + "  Z " + (int) estimate.z, "FFFFFFFF"});
        out.add(new String[]{"В аду:", "X " + (int) Math.floor(estimate.x / 8) + "  Z " + (int) Math.floor(estimate.z / 8), "FFFF8A6B"});

        Vec3d me = playerOverworld();
        double dx = estimate.x - me.x, dz = estimate.z - me.z;
        double dist = Math.hypot(dx, dz);
        boolean nether = mc.world.getRegistryKey() == World.NETHER;
        double shown = nether ? dist / 8 : dist;
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double turn = MathHelper.wrapDegrees(targetYaw - mc.player.getYaw());
        String arrow = Math.abs(turn) < 3 ? "прямо" : (turn > 0 ? "→ " : "← ") + (int) Math.abs(Math.round(turn)) + "°";
        out.add(new String[]{"Идти:", (int) shown + " бл. " + arrow, "FF7FE0A0"});
        String acc = accuracy();
        out.add(new String[]{"Точность:", acc, behind || acc.startsWith("плох") ? "FFFF6B6B" : "FFBFC3D0"});
        return out;
    }

    /** Позиция игрока в координатах верхнего мира (в аду ×8). */
    private Vec3d playerOverworld() {
        Vec3d p = mc.player.getPos();
        if (mc.world.getRegistryKey() == World.NETHER) return new Vec3d(p.x * 8, p.y, p.z * 8);
        return p;
    }

    private void drawMap(MatrixStack m, RenderFonts font, float x, float y, float w, float h) {
        RenderUtil.drawRoundedRect(m, x, y, w, h, 4f, ColorUtil.applyAlpha(0xFF000000, 0.35f));

        Vec3d me = playerOverworld();
        // границы карты: ты, точки бросков, оценка; без оценки — луч на 1000 блоков вперёд
        double minX = me.x, maxX = me.x, minZ = me.z, maxZ = me.z;
        for (Throw t : throws_) {
            minX = Math.min(minX, t.x); maxX = Math.max(maxX, t.x);
            minZ = Math.min(minZ, t.z); maxZ = Math.max(maxZ, t.z);
            if (estimate == null) {
                double fx = t.x + t.dx * 1000, fz = t.z + t.dz * 1000;
                minX = Math.min(minX, fx); maxX = Math.max(maxX, fx);
                minZ = Math.min(minZ, fz); maxZ = Math.max(maxZ, fz);
            }
        }
        if (estimate != null) {
            minX = Math.min(minX, estimate.x); maxX = Math.max(maxX, estimate.x);
            minZ = Math.min(minZ, estimate.z); maxZ = Math.max(maxZ, estimate.z);
        }
        double span = Math.max(64, Math.max(maxX - minX, maxZ - minZ));
        double cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2;
        double inner = 8;
        double scale = Math.min((w - inner * 2) / Math.max(64, maxX - minX), (h - inner * 2) / Math.max(64, maxZ - minZ));
        if (!Double.isFinite(scale) || scale <= 0) scale = (h - inner * 2) / span;

        final double fs = scale, fcx = cx, fcz = cz;
        float ox = x + w / 2f, oy = y + h / 2f;
        java.util.function.BiFunction<Double, Double, float[]> map = (wx, wz) ->
                new float[]{(float) (ox + (wx - fcx) * fs), (float) (oy + (wz - fcz) * fs)};

        // сетка: шаг подбирается под масштаб
        double step = niceStep(40 / scale);
        int grid = ColorUtil.applyAlpha(0xFFFFFFFF, 0.05f);
        double gx0 = Math.floor((cx - (w / 2) / scale) / step) * step;
        for (double gx = gx0; ; gx += step) {
            float sx = map.apply(gx, cz)[0];
            if (sx > x + w) break;
            if (sx >= x) RenderUtil.drawRoundedRect(m, sx, y + 1, 0.5f, h - 2, 0f, grid);
        }
        double gz0 = Math.floor((cz - (h / 2) / scale) / step) * step;
        for (double gz = gz0; ; gz += step) {
            float sy = map.apply(cx, gz)[1];
            if (sy > y + h) break;
            if (sy >= y) RenderUtil.drawRoundedRect(m, x + 1, sy, w - 2, 0.5f, 0f, grid);
        }
        font.drawLeftAligned(m, "клетка " + (int) step + " бл.", x + 3, y + h - 9, ColorUtil.applyAlpha(0xFFFFFFFF, 0.3f));
        font.drawLeftAligned(m, "С", x + w / 2f - 2, y + 2, ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f));

        // линии бросков
        for (int i = 0; i < throws_.size(); i++) {
            Throw t = throws_.get(i);
            int col = THROW_COLORS[i % THROW_COLORS.length];
            float[] a = map.apply(t.x, t.z);
            float[] b = map.apply(t.x + t.dx * span * 4, t.z + t.dz * span * 4);
            line(m, a[0], a[1], b[0], b[1], x, y, w, h, 1f, ColorUtil.applyAlpha(col, 0.85f));
            RenderUtil.drawCircle(m, a[0], a[1], 4.5f, col);
        }

        float[] p = map.apply(me.x, me.z);
        if (estimate != null) {
            float[] s = map.apply(estimate.x, estimate.z);
            // пунктир от тебя до крепости
            dashed(m, p[0], p[1], s[0], s[1], x, y, w, h, ColorUtil.applyAlpha(0xFF7FE0A0, 0.7f));
            float pulse = (float) (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 250.0));
            RenderUtil.drawCircle(m, s[0], s[1], 10f + pulse * 4f, ColorUtil.applyAlpha(0xFF7FE0A0, 0.18f));
            RenderUtil.drawCircle(m, s[0], s[1], 6f, 0xFF7FE0A0);
            RenderUtil.drawCircle(m, s[0], s[1], 2.5f, 0xFF0C0D12);
        }

        // игрок: точка и направление взгляда
        if (inside(p[0], p[1], x, y, w, h)) {
            double r = Math.toRadians(mc.player.getYaw());
            line(m, p[0], p[1], p[0] + (float) (-Math.sin(r) * 9), p[1] + (float) (Math.cos(r) * 9), x, y, w, h, 1.2f, 0xFFFFFFFF);
            RenderUtil.drawCircle(m, p[0], p[1], 5f, 0xFFFFFFFF);
        }
    }

    private static double niceStep(double raw) {
        double[] steps = {16, 32, 64, 128, 256, 500, 1000, 2000, 5000};
        for (double s : steps) if (s >= raw) return s;
        return 10000;
    }

    private static boolean inside(float px, float py, float x, float y, float w, float h) {
        return px >= x && px <= x + w && py >= y && py <= y + h;
    }

    private void dashed(MatrixStack m, float x1, float y1, float x2, float y2, float rx, float ry, float rw, float rh, int color) {
        float len = (float) Math.hypot(x2 - x1, y2 - y1);
        if (len < 1) return;
        int n = (int) (len / 4);
        for (int i = 0; i < n; i += 2) {
            float t1 = i / (float) n, t2 = Math.min(1f, (i + 1) / (float) n);
            line(m, x1 + (x2 - x1) * t1, y1 + (y2 - y1) * t1, x1 + (x2 - x1) * t2, y1 + (y2 - y1) * t2, rx, ry, rw, rh, 1f, color);
        }
    }

    /** Отрезок, обрезанный по прямоугольнику карты (Лианг–Барски), рисуется повёрнутым прямоугольником. */
    private void line(MatrixStack m, float x1, float y1, float x2, float y2, float rx, float ry, float rw, float rh, float thick, int color) {
        float dx = x2 - x1, dy = y2 - y1;
        float t0 = 0f, t1 = 1f;
        float[] pp = {-dx, dx, -dy, dy};
        float[] qq = {x1 - rx, rx + rw - x1, y1 - ry, ry + rh - y1};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(pp[i]) < 1.0E-6f) {
                if (qq[i] < 0) return;
                continue;
            }
            float r = qq[i] / pp[i];
            if (pp[i] < 0) {
                if (r > t1) return;
                if (r > t0) t0 = r;
            } else {
                if (r < t0) return;
                if (r < t1) t1 = r;
            }
        }
        float ax = x1 + dx * t0, ay = y1 + dy * t0;
        float len = (float) Math.hypot(dx, dy) * (t1 - t0);
        if (len < 0.3f) return;
        float ang = (float) Math.atan2(dy, dx);
        m.push();
        m.translate(ax, ay, 0);
        m.multiply(RotationAxis.POSITIVE_Z.rotation(ang));
        RenderUtil.drawRoundedRect(m, 0, -thick / 2f, len, thick, 0f, color);
        m.pop();
    }
}
