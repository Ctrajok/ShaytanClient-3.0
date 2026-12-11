package ctr.Shaytan.modules.render;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.ProcFx;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Визуалы броска эндер-перки: анимация вокруг летящей перки, след за ней и эффект приземления.
 * Всё процедурное (ProcFx), без текстур. Работает вместе с PearlPrediction или отдельно.
 */
@FunctionAnnotation(name = "PearlFx", desc = "Анимации полёта, следы и вспышки приземления эндер-перок", type = Type.Render,
        keywords = {"перка", "перл", "эндер", "pearl", "ender", "след", "trail", "анимация", "полёт"})
public class PearlFx extends Function {
    // по 2 лучших варианта на каждую часть (+ "Нет"); у старых конфигов неизвестные значения заменятся на эти
    private final ModeSetting flight = new ModeSetting("Полёт", "Комета", "Нет", "Комета", "Орбита");
    private final ModeSetting trail = new ModeSetting("След", "Лента", "Нет", "Лента", "Эндер-дым");
    private final ModeSetting landing = new ModeSetting("Приземление", "Волна", "Нет", "Волна", "Портал");
    private final ModeSetting colors = new ModeSetting("Цвет", "Эндер", "Эндер", "Тема", "Радуга");
    private final ModeSetting who = new ModeSetting("Чьи", "Все", "Все", "Только мои");
    private final SliderSetting scale = new SliderSetting("Размер", 1.0f, 0.5f, 2.0f, 0.05f);
    private final SliderSetting trailLen = new SliderSetting("Длина следа, сек", 1.2f, 0.3f, 3.0f, 0.1f, () -> !trail.is("Нет"));

    private static final class Track {
        final ArrayDeque<double[]> pts = new ArrayDeque<>(); // {x, y, z, время}
        Vec3d pos, vel = Vec3d.ZERO;
        boolean dead;
        float deadAt;
        int seed;
    }

    private static final class P {
        double x, y, z, vx, vy, vz;
        float age, life, size, grav, drag;
        int color;
        int kind; // 0 — свечение, 1 — звёздочка, 2 — уголёк, 3 — дым
    }

    private static final class Ring {
        double x, y, z;
        float age, life, r0, r1;
        int color;
        boolean column;
    }

    private final Map<Integer, Track> tracks = new HashMap<>();
    private final List<P> parts = new ArrayList<>();
    private final List<Ring> rings = new ArrayList<>();
    private final Random rnd = new Random();
    private long lastNs = 0L;
    private float clock = 0f;

    public PearlFx() {
        addSettings(flight, trail, landing, colors, who, scale, trailLen);
    }

    @Override
    protected void onDisable() {
        tracks.clear();
        parts.clear();
        rings.clear();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventRender3D) || mc.world == null || mc.player == null) return;
        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0f : Math.min(0.05f, (now - lastNs) / 1e9f);
        lastNs = now;
        clock += dt;
        update(dt);
        Camera cam = mc.gameRenderer.getCamera();
        Vec3d c = cam.getPos();
        ProcFx.begin(cam, true);
        try {
            for (Track t : tracks.values()) {
                drawTrail(t, c);
                if (!t.dead) drawFlight(t, c);
            }
            drawParts(c);
            drawRings(c);
        } finally {
            ProcFx.end();
        }
    }

    // ================================================================ цвета

    private int col(float k) {
        return switch (colors.get()) {
            case "Тема" -> ColorUtil.getColorStyle((int) (k * 360) % 360) | 0xFF000000;
            case "Радуга" -> java.awt.Color.HSBtoRGB((k + clock * 0.15f) % 1f, 0.75f, 1f) | 0xFF000000;
            default -> ColorUtil.interpolateColor(0xFF2BE3B4, 0xFFB04DFF, 0.5f + 0.5f * (float) Math.sin(k * 6.283f)) | 0xFF000000;
        };
    }

    private static int a(int c, float alpha) {
        return ColorUtil.applyAlpha(c, MathHelper.clamp(alpha, 0f, 1f));
    }

    // ================================================================ обновление

    private void update(float dt) {
        float tickDelta = mc.getRenderTickCounter().getTickDelta(true);
        java.util.Set<Integer> alive = new java.util.HashSet<>();
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof EnderPearlEntity pearl) || !pearl.isAlive()) continue;
            if (who.is("Только мои") && pearl.getOwner() != mc.player) continue;
            alive.add(e.getId());
            Track t = tracks.computeIfAbsent(e.getId(), k -> {
                Track n = new Track();
                n.seed = rnd.nextInt(1000);
                return n;
            });
            Vec3d pos = new Vec3d(MathHelper.lerp(tickDelta, e.lastRenderX, e.getX()), MathHelper.lerp(tickDelta, e.lastRenderY, e.getY()) + 0.12,
                    MathHelper.lerp(tickDelta, e.lastRenderZ, e.getZ()));
            if (t.pos != null && dt > 0) t.vel = t.vel.lerp(pos.subtract(t.pos).multiply(1.0 / dt), 0.35);
            Vec3d prev = t.pos;
            t.pos = pos;
            t.pts.addLast(new double[]{pos.x, pos.y, pos.z, clock});
            if (prev != null) emitAlong(t, prev, pos);
        }
        float keep = trailLen.get().floatValue();
        Iterator<Map.Entry<Integer, Track>> it = tracks.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            Track t = en.getValue();
            if (!t.dead && !alive.contains(en.getKey())) {
                t.dead = true;
                t.deadAt = clock;
                if (t.pos != null) land(t.pos);
            }
            while (!t.pts.isEmpty() && clock - t.pts.peekFirst()[3] > keep) t.pts.pollFirst();
            if (t.dead && (t.pts.isEmpty() || clock - t.deadAt > keep + 0.2f)) it.remove();
        }
        for (int i = parts.size() - 1; i >= 0; i--) {
            P p = parts.get(i);
            p.age += dt;
            if (p.age >= p.life) {
                parts.remove(i);
                continue;
            }
            float d = (float) Math.exp(-p.drag * dt);
            p.vx *= d;
            p.vy = p.vy * d - p.grav * dt;
            p.vz *= d;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.z += p.vz * dt;
        }
        if (parts.size() > 2500) parts.subList(0, parts.size() - 2500).clear();
        for (int i = rings.size() - 1; i >= 0; i--) {
            Ring r = rings.get(i);
            r.age += dt;
            if (r.age >= r.life) rings.remove(i);
        }
    }

    /** Частицы следа, рождающиеся вдоль пути за кадр. */
    private void emitAlong(Track t, Vec3d from, Vec3d to) {
        double len = from.distanceTo(to);
        if (len < 1e-4) return;
        float s = scale.get().floatValue();
        switch (trail.get()) {
            case "Лента" -> {
                // редкая звёздная пыль вдоль ленты — след "искрит"
                if (rnd.nextFloat() < Math.min(0.9, len * 1.6)) {
                    Vec3d at = from.lerp(to, rnd.nextDouble());
                    P p = spawn(at, 0.18, 0.7f + rnd.nextFloat() * 0.6f, (0.035f + rnd.nextFloat() * 0.03f) * s, col(rnd.nextFloat()), 1);
                    p.grav = 0.15f;
                }
            }
            case "Эндер-дым" -> {
                int n = (int) Math.min(8, Math.ceil(len / 0.18));
                for (int i = 0; i < n; i++) {
                    Vec3d at = from.lerp(to, rnd.nextDouble());
                    P p = spawn(at, 0.45, 0.9f + rnd.nextFloat() * 0.7f, (0.08f + rnd.nextFloat() * 0.06f) * s, col(rnd.nextFloat()), 3);
                    p.grav = -0.15f;
                    p.drag = 1.4f;
                }
                // частицы портала: мелкие яркие точки, медленно всплывают
                if (rnd.nextFloat() < 0.6f) {
                    Vec3d at = from.lerp(to, rnd.nextDouble());
                    P p = spawn(at, 0.3, 0.8f + rnd.nextFloat() * 0.5f, 0.025f * s, col(rnd.nextFloat()), 0);
                    p.grav = -0.4f;
                }
            }
            default -> {
            }
        }
    }

    private P spawn(Vec3d at, double spread, float life, float size, int color, int kind) {
        P p = new P();
        p.x = at.x;
        p.y = at.y;
        p.z = at.z;
        double ux = rnd.nextGaussian(), uy = rnd.nextGaussian(), uz = rnd.nextGaussian();
        double l = Math.max(1e-4, Math.sqrt(ux * ux + uy * uy + uz * uz));
        double sp = spread * (0.3 + rnd.nextDouble() * 0.7);
        p.vx = ux / l * sp;
        p.vy = uy / l * sp;
        p.vz = uz / l * sp;
        p.life = life;
        p.size = size;
        p.color = color;
        p.kind = kind;
        p.drag = 2.2f;
        parts.add(p);
        return p;
    }

    private void land(Vec3d at) {
        float s = scale.get().floatValue();
        switch (landing.get()) {
            case "Волна" -> {
                for (int i = 0; i < 3; i++) {
                    Ring r = new Ring();
                    r.x = at.x;
                    r.y = at.y - 0.08;
                    r.z = at.z;
                    r.life = 0.7f + i * 0.18f;
                    r.age = -i * 0.12f;
                    r.r0 = 0.1f;
                    r.r1 = (1.6f + i * 0.5f) * s;
                    r.color = col(i / 3f);
                    rings.add(r);
                }
                // вспышка в точке приземления
                P f = spawn(at, 0, 0.3f, 0.6f * s, col(0.2f), 0);
                f.drag = 0f;
                for (int i = 0; i < 22; i++) {
                    P p = spawn(at, 1.4, 0.5f + rnd.nextFloat() * 0.5f, (0.035f + rnd.nextFloat() * 0.03f) * s, col(rnd.nextFloat()), i % 3 == 0 ? 1 : 0);
                    p.vy = Math.abs(p.vy) + 0.8;
                    p.grav = 2.2f;
                }
            }
            case "Портал" -> {
                Ring r = new Ring();
                r.x = at.x;
                r.y = at.y - 0.1;
                r.z = at.z;
                r.life = 1.4f;
                r.r0 = 0.45f * s;
                r.r1 = 0.45f * s;
                r.color = col(0.3f);
                r.column = true;
                rings.add(r);
                Ring w = new Ring();
                w.x = at.x;
                w.y = at.y - 0.08;
                w.z = at.z;
                w.life = 0.6f;
                w.r0 = 0.15f;
                w.r1 = 1.2f * s;
                w.color = col(0.6f);
                rings.add(w);
                for (int i = 0; i < 30; i++) {
                    P p = spawn(at.add((rnd.nextDouble() - 0.5) * 0.8 * s, 0, (rnd.nextDouble() - 0.5) * 0.8 * s), 0.2, 1.0f + rnd.nextFloat() * 0.6f,
                            0.05f * s, col(rnd.nextFloat()), 1);
                    p.vy = 1.2 + rnd.nextDouble() * 1.5;
                    p.drag = 0.8f;
                }
            }
            default -> {
            }
        }
    }

    // ================================================================ рендер

    /** Базис, перпендикулярный направлению полёта: u, w. */
    private static Vec3d[] basis(Vec3d d) {
        Vec3d dir = d.lengthSquared() < 1e-6 ? new Vec3d(0, 0, 1) : d.normalize();
        Vec3d ref = Math.abs(dir.y) > 0.9 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d u = dir.crossProduct(ref).normalize();
        Vec3d w = dir.crossProduct(u).normalize();
        return new Vec3d[]{dir, u, w};
    }

    private void drawFlight(Track t, Vec3d c) {
        if (t.pos == null) return;
        float s = scale.get().floatValue();
        double x = t.pos.x - c.x, y = t.pos.y - c.y, z = t.pos.z - c.z;
        Vec3d[] b = basis(t.vel);
        Vec3d u = b[1], w = b[2];
        float tm = clock + t.seed;
        switch (flight.get()) {
            case "Орбита" -> {
                // три сферы кружат вокруг перки, у каждой — короткий светящийся хвост по орбите
                ProcFx.glow(x, y, z, 0.38f * s, a(col(0.2f), 0.4f));
                ProcFx.orb(x, y, z, 0.07f * s, a(0xFFFFFFFF, 0.9f));
                double r = 0.3 * s;
                for (int k = 0; k < 3; k++) {
                    double base = tm * 7 + k * Math.PI * 2 / 3;
                    double[][] tail = new double[10][3];
                    for (int i = 0; i < 10; i++) {
                        double ang = base - i * 0.12;
                        tail[i][0] = x + (u.x * Math.cos(ang) + w.x * Math.sin(ang)) * r;
                        tail[i][1] = y + (u.y * Math.cos(ang) + w.y * Math.sin(ang)) * r;
                        tail[i][2] = z + (u.z * Math.cos(ang) + w.z * Math.sin(ang)) * r;
                    }
                    int cc = col(k / 3f);
                    ProcFx.ribbon(tail, 10, 0.05f * s, 0.004f, a(cc, 0.75f), cc & 0x00FFFFFF);
                    ProcFx.orb(tail[0][0], tail[0][1], tail[0][2], 0.08f * s, a(cc, 1f));
                    ProcFx.glow(tail[0][0], tail[0][1], tail[0][2], 0.18f * s, a(cc, 0.45f));
                }
            }
            case "Комета" -> {
                // ядро кометы: мягкий ореол, яркое тело, белая сердцевина и две искры на орбите
                float pulse = 0.88f + 0.12f * (float) Math.sin(tm * 14);
                ProcFx.glow(x, y, z, 0.8f * s * pulse, a(col(0.1f), 0.32f));
                ProcFx.glow(x, y, z, 0.42f * s, a(col(0.35f), 0.55f));
                ProcFx.orb(x, y, z, 0.2f * s * pulse, a(col(0.4f), 1f));
                ProcFx.orb(x, y, z, 0.09f * s, a(0xFFFFFFFF, 0.95f));
                for (int k = 0; k < 2; k++) {
                    double ang = tm * 11 + k * Math.PI;
                    double rr = 0.26 * s;
                    double ox = (u.x * Math.cos(ang) + w.x * Math.sin(ang)) * rr, oy = (u.y * Math.cos(ang) + w.y * Math.sin(ang)) * rr,
                            oz = (u.z * Math.cos(ang) + w.z * Math.sin(ang)) * rr;
                    ProcFx.glow(x + ox, y + oy, z + oz, 0.09f * s, a(0xFFFFFFFF, 0.8f));
                }
            }
            default -> {
            }
        }
    }

    private void drawTrail(Track t, Vec3d c) {
        int n = t.pts.size();
        if (n < 2) return;
        float s = scale.get().floatValue();
        float keep = trailLen.get().floatValue();
        float fade = t.dead ? MathHelper.clamp(1f - (clock - t.deadAt) / Math.max(0.2f, keep), 0f, 1f) : 1f;
        double[][] pts = new double[n][3];
        int i = n - 1;
        for (double[] p : t.pts) {
            // голова — первая точка массива
            pts[i][0] = p[0] - c.x;
            pts[i][1] = p[1] - c.y;
            pts[i][2] = p[2] - c.z;
            i--;
        }
        switch (trail.get()) {
            case "Лента" -> {
                // широкое мягкое свечение, цветная лента и белая сердцевина — как светящийся неон
                ProcFx.ribbon(pts, n, 0.22f * s, 0.01f, a(col(0f), 0.22f * fade), col(0.5f) & 0x00FFFFFF);
                ProcFx.ribbon(pts, n, 0.10f * s, 0.005f, a(col(0f), 0.85f * fade), col(0.5f) & 0x00FFFFFF);
                ProcFx.ribbon(pts, n, 0.032f * s, 0.002f, a(0xFFFFFFFF, 0.75f * fade), 0x00FFFFFF);
            }
            default -> {
                // у дымного следа — тонкая светящаяся ниточка, чтобы путь читался
                if (!trail.is("Нет")) ProcFx.ribbon(pts, n, 0.025f * s, 0.002f, a(col(0.3f), 0.45f * fade), 0x00FFFFFF);
            }
        }
    }

    private void drawParts(Vec3d c) {
        for (P p : parts) {
            float k = p.age / p.life;
            float al = k < 0.1f ? k / 0.1f : 1f - (k - 0.1f) / 0.9f;
            double x = p.x - c.x, y = p.y - c.y, z = p.z - c.z;
            switch (p.kind) {
                case 1 -> { // звёздочка с мерцанием: четыре луча
                    float tw = 0.6f + 0.4f * (float) Math.sin(p.age * 18 + p.size * 100);
                    float r = p.size * tw;
                    ProcFx.edge(x - r * 1.8, y, z, x + r * 1.8, y, z, r * 0.18f, a(p.color, al));
                    ProcFx.edge(x, y - r * 1.8, z, x, y + r * 1.8, z, r * 0.18f, a(p.color, al));
                    ProcFx.glow(x, y, z, r * 1.4f, a(p.color, 0.5f * al));
                }
                case 2 -> { // уголёк: горячее ядро, остывает к красному и уменьшается
                    int cc = ColorUtil.interpolateColor(p.color, 0xFF6E0E05, k) | 0xFF000000;
                    ProcFx.orb(x, y, z, p.size * (1f - k * 0.6f), a(cc, al));
                }
                case 3 -> ProcFx.glow(x, y, z, p.size * (1f + k * 2.5f), a(p.color, 0.45f * al)); // дым расползается
                default -> ProcFx.orb(x, y, z, p.size, a(p.color, al));
            }
        }
    }

    private void drawRings(Vec3d c) {
        for (Ring r : rings) {
            if (r.age < 0) continue;
            float k = r.age / r.life;
            double x = r.x - c.x, y = r.y - c.y, z = r.z - c.z;
            int n = 40;
            if (r.column) {
                // вращающийся столб из колец, поднимается и тает
                for (int lvl = 0; lvl < 6; lvl++) {
                    double h = lvl * 0.35 + k * 0.8;
                    double rad = r.r0 * (1 - lvl * 0.1);
                    float al = (1f - k) * (1f - lvl / 6f);
                    for (int i = 0; i < n; i += 2) {
                        double a0 = clock * 3 + lvl + Math.PI * 2 * i / n, a1 = clock * 3 + lvl + Math.PI * 2 * (i + 1) / n;
                        ProcFx.edge(x + Math.cos(a0) * rad, y + h, z + Math.sin(a0) * rad, x + Math.cos(a1) * rad, y + h, z + Math.sin(a1) * rad, 0.012f, a(col(lvl / 6f), al));
                    }
                }
                continue;
            }
            float e = 1f - (1f - k) * (1f - k);
            double rad = r.r0 + (r.r1 - r.r0) * e;
            for (int i = 0; i < n; i++) {
                double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
                ProcFx.edge(x + Math.cos(a0) * rad, y, z + Math.sin(a0) * rad, x + Math.cos(a1) * rad, y, z + Math.sin(a1) * rad,
                        0.02f * (1f - k) + 0.004f, a(r.color, (1f - k) * 0.9f));
            }
        }
    }
}
