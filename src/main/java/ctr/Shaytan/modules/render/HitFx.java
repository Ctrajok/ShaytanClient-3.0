package ctr.Shaytan.modules.render;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.player.EventAttack;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.ProcFx;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Эффекты при ударе по игрокам и мобам — процедурные, без текстур, с физикой (гравитация, отскок
 * от блоков, лужицы на земле). Отдельно от модуля Particles (там — картинки-спрайты).
 */
@FunctionAnnotation(name = "HitFx", desc = "Эффекты при ударе: искры, кровь, энергия", type = Type.Render,
        keywords = {"частицы", "партиклы", "particles", "удар", "hit", "кровь", "искры", "эффект", "крит"})
public class HitFx extends Function {
    // три лучших эффекта вместо семи: каждый доведён до ума (у старых конфигов значение не найдётся — будут "Искры")
    private final ModeSetting mode = new ModeSetting("Эффект", "Искры", "Искры", "Кровь", "Энергия");
    private final ModeSetting colorMode = new ModeSetting("Цвет", "Натуральный", "Натуральный", "Тема");
    private final BooleanSetting critStars = new BooleanSetting("Звёзды на крит", true, "При крите — дополнительная вспышка звёздочек");
    private final SliderSetting amount = new SliderSetting("Количество", 1.0f, 0.3f, 3.0f, 0.1f);
    private final SliderSetting size = new SliderSetting("Размер", 1.0f, 0.4f, 2.5f, 0.05f);
    private final BooleanSetting throughWalls = new BooleanSetting("Видно сквозь стены", false);

    private static final int GLOW = 0, SPARK = 1, DROP = 2, SPLAT = 3, MIST = 4, EMBER = 5, MOTE = 6, STAR = 7, RING = 8, BOLT = 9;

    private static final class P {
        double x, y, z, vx, vy, vz;
        float age, life, size, rot, spin;
        int color, kind;
        boolean ground;
        double[][] bolt; // ломаная молнии
        boolean cool;    // искра остывает: бело-жёлтая → оранжевая → тёмно-красная
        double nx, ny, nz; // ось кольца
    }

    private final List<P> parts = new ArrayList<>();
    private final Random rnd = new Random();
    private long lastNs = 0L;

    public HitFx() {
        addSettings(mode, colorMode, critStars, amount, size, throughWalls);
    }

    @Override
    protected void onDisable() {
        parts.clear();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;
        if (event instanceof EventAttack e && e.getAttacker() == mc.player && e.getTarget() instanceof LivingEntity t) {
            burst(t, critNow());
        } else if (event instanceof EventRender3D) {
            long now = System.nanoTime();
            float dt = lastNs == 0L ? 0f : Math.min(0.05f, (now - lastNs) / 1e9f);
            lastNs = now;
            update(dt);
            if (parts.isEmpty()) return;
            Camera cam = mc.gameRenderer.getCamera();
            Vec3d c = cam.getPos();
            boolean depth = !throughWalls.get();
            // непрозрачные (кровь, пиксели) — обычное смешивание, светящиеся — аддитивное
            ProcFx.begin(cam, depth, false);
            try {
                for (P p : parts) if (opaque(p.kind)) draw(p, c);
            } finally {
                ProcFx.end();
            }
            ProcFx.begin(cam, depth, true);
            try {
                for (P p : parts) if (!opaque(p.kind)) draw(p, c);
            } finally {
                ProcFx.end();
            }
        }
    }

    /** Кровь рисуется обычным смешиванием (тёмная), всё светящееся — сложением. */
    private static boolean opaque(int kind) {
        return kind == DROP || kind == SPLAT || kind == MIST;
    }

    /** Остывающий металл: бело-жёлтый → оранжевый → тёмно-красный. */
    private static int cooling(float k) {
        int c;
        if (k < 0.25f) c = ColorUtil.interpolateColor(0xFFFFF6D8, 0xFFFFC14A, k / 0.25f);
        else if (k < 0.6f) c = ColorUtil.interpolateColor(0xFFFFC14A, 0xFFFF6A1A, (k - 0.25f) / 0.35f);
        else c = ColorUtil.interpolateColor(0xFFFF6A1A, 0xFF9A1E0A, Math.min(1f, (k - 0.6f) / 0.4f));
        return c | 0xFF000000;
    }

    private boolean critNow() {
        var p = mc.player;
        return p.fallDistance > 0f && !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater() && !p.hasVehicle()
                && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.isSprinting() && p.getAttackCooldownProgress(0.5f) > 0.9f;
    }

    private int theme(float k) {
        return ColorUtil.getColorStyle((int) (k * 360) % 360) | 0xFF000000;
    }

    private int pick(int natural, float k) {
        return colorMode.is("Тема") ? theme(k) : natural;
    }

    // ================================================================ рождение

    private void burst(LivingEntity t, boolean crit) {
        // точка удара: на поверхности хитбокса со стороны игрока, на высоте груди
        Vec3d eye = mc.player.getEyePos();
        double cy = MathHelper.clamp(eye.y, t.getY() + t.getHeight() * 0.35, t.getY() + t.getHeight() * 0.8);
        Vec3d center = new Vec3d(t.getX(), cy, t.getZ());
        Vec3d toMe = new Vec3d(eye.x - t.getX(), 0, eye.z - t.getZ());
        Vec3d dir = toMe.lengthSquared() < 1e-4 ? new Vec3d(1, 0, 0) : toMe.normalize();
        Vec3d hit = center.add(dir.multiply(t.getWidth() * 0.5));
        float k = amount.get().floatValue(), s = size.get().floatValue();
        boolean theme = colorMode.is("Тема");
        switch (mode.get()) {
            case "Кровь" -> {
                // облачко брызг в точке удара
                for (int i = 0; i < 4; i++) {
                    P m = add(hit.add(rnd.nextGaussian() * 0.06, rnd.nextGaussian() * 0.06, rnd.nextGaussian() * 0.06), MIST,
                            0.32f + rnd.nextFloat() * 0.12f, (0.10f + rnd.nextFloat() * 0.06f) * s, pick(0xFF7A0C0C, rnd.nextFloat()));
                    Vec3d v = dir.multiply(-0.8).add(rnd.nextGaussian() * 0.3, 0.2 + rnd.nextDouble() * 0.3, rnd.nextGaussian() * 0.3);
                    m.vx = v.x;
                    m.vy = v.y;
                    m.vz = v.z;
                }
                int n = (int) (20 * k);
                for (int i = 0; i < n; i++) {
                    // капли летят прочь от удара веером, крупные — реже
                    boolean big = rnd.nextFloat() < 0.25f;
                    P p = add(hit, DROP, 2.5f, (big ? 0.05f + rnd.nextFloat() * 0.03f : 0.025f + rnd.nextFloat() * 0.025f) * s,
                            pick(rnd.nextFloat() < 0.35f ? 0xFF5A0808 : 0xFF961010, rnd.nextFloat()));
                    Vec3d v = dir.multiply(-(1.0 + rnd.nextDouble() * 2.4)).add(rnd.nextGaussian() * 1.0, 1.0 + rnd.nextDouble() * 2.4, rnd.nextGaussian() * 1.0);
                    p.vx = v.x;
                    p.vy = v.y;
                    p.vz = v.z;
                }
            }
            case "Энергия" -> {
                int c1 = theme ? theme(0f) : 0xFF7FDBFF, c2 = theme ? theme(0.5f) : 0xFFB48CFF;
                // вспышка
                add(hit, GLOW, 0.18f, 0.75f * s, c1);
                add(hit, GLOW, 0.10f, 0.35f * s, 0xFFFFFFFF);
                // кольцо к игроку и горизонтальная волна вокруг цели
                P r1 = add(hit, RING, 0.32f, 0.85f * s, c1);
                r1.nx = dir.x;
                r1.ny = 0;
                r1.nz = dir.z;
                P r2 = add(center, RING, 0.45f, t.getWidth() * 1.5f * s, c2);
                r2.age = -0.05f;
                r2.nx = 0;
                r2.ny = 1;
                r2.nz = 0;
                // разряды от точки удара
                int bolts = 3 + (int) (2 * k);
                for (int i = 0; i < bolts; i++) {
                    P b0 = add(hit, BOLT, 0.16f + rnd.nextFloat() * 0.12f, 0.010f * s, i % 2 == 0 ? c1 : c2);
                    b0.bolt = bolt(hit, randomDir(dir, 0.5).multiply((0.45 + rnd.nextDouble() * 0.45) * s), 6);
                }
                // искорки энергии разлетаются по спирали и гаснут
                int n = (int) (12 * k);
                for (int i = 0; i < n; i++) {
                    P p = add(hit, MOTE, 0.5f + rnd.nextFloat() * 0.4f, (0.028f + rnd.nextFloat() * 0.02f) * s, rnd.nextBoolean() ? c1 : c2);
                    rndVel(p, 2.4, dir, 0.9);
                    p.vy -= 0.5;
                    p.spin = (rnd.nextFloat() - 0.5f) * 14f;
                }
            }
            default -> { // Искры: раскалённые штрихи с гравитацией, остывают и отскакивают от блоков
                int n = (int) (26 * k);
                for (int i = 0; i < n; i++) {
                    P p = add(hit, SPARK, 0.35f + rnd.nextFloat() * 0.5f, (0.010f + rnd.nextFloat() * 0.010f) * s,
                            pick(0xFFFFF4C8, rnd.nextFloat()));
                    p.cool = !theme;
                    rndVel(p, 6.5, dir, 2.2);
                }
                // несколько угольков: медленные, живут дольше и тлеют
                for (int i = 0; i < (int) (5 * k); i++) {
                    P p = add(hit, EMBER, 1.0f + rnd.nextFloat() * 0.7f, (0.014f + rnd.nextFloat() * 0.01f) * s, pick(0xFFFFB347, rnd.nextFloat()));
                    p.cool = !theme;
                    rndVel(p, 2.0, dir, 1.2);
                }
                add(hit, GLOW, 0.14f, 0.55f * s, pick(0xFFFFE2A0, 0.1f));
                add(hit, GLOW, 0.07f, 0.22f * s, 0xFFFFFFFF);
            }
        }
        if (crit && critStars.get()) {
            for (int i = 0; i < (int) (8 * k); i++) {
                P p = add(hit.add(0, 0.15, 0), STAR, 0.6f + rnd.nextFloat() * 0.4f, (0.06f + rnd.nextFloat() * 0.05f) * s,
                        pick(0xFFFFE27A, rnd.nextFloat()));
                rndVel(p, 2.2, dir, 0.8);
                p.vy += 1.2;
            }
        }
        if (parts.size() > 3000) parts.subList(0, parts.size() - 3000).clear();
    }

    private P add(Vec3d at, int kind, float life, float sz, int color) {
        P p = new P();
        p.x = at.x;
        p.y = at.y;
        p.z = at.z;
        p.kind = kind;
        p.life = life;
        p.size = sz;
        p.color = color;
        p.rot = rnd.nextFloat() * 6.28f;
        parts.add(p);
        return p;
    }

    /** Случайная скорость с перевесом "от игрока" (bias по −dir). */
    private void rndVel(P p, double speed, Vec3d dir, double bias) {
        Vec3d v = randomDir(dir.multiply(-1), bias).multiply(speed * (0.35 + rnd.nextDouble() * 0.65));
        p.vx = v.x;
        p.vy = v.y + 0.8;
        p.vz = v.z;
    }

    private Vec3d randomDir(Vec3d prefer, double bias) {
        Vec3d r = new Vec3d(rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian());
        if (r.lengthSquared() < 1e-6) r = new Vec3d(0, 1, 0);
        return r.normalize().add(prefer.multiply(bias)).normalize();
    }

    private double[][] bolt(Vec3d from, Vec3d span, int seg) {
        double[][] pts = new double[seg + 1][3];
        for (int i = 0; i <= seg; i++) {
            double k = i / (double) seg;
            double j = i == 0 || i == seg ? 0 : 0.12 * span.length();
            pts[i][0] = from.x + span.x * k + rnd.nextGaussian() * j;
            pts[i][1] = from.y + span.y * k + rnd.nextGaussian() * j;
            pts[i][2] = from.z + span.z * k + rnd.nextGaussian() * j;
        }
        return pts;
    }

    // ================================================================ физика

    private boolean solid(double x, double y, double z) {
        BlockPos bp = BlockPos.ofFloored(x, y, z);
        var st = mc.world.getBlockState(bp);
        return !st.getCollisionShape(mc.world, bp).isEmpty();
    }

    private void update(float dt) {
        List<P> born = null;
        for (int i = parts.size() - 1; i >= 0; i--) {
            P p = parts.get(i);
            p.age += dt;
            if (p.age >= p.life) {
                parts.remove(i);
                continue;
            }
            if (p.age < 0 || p.kind == SPLAT || p.kind == RING || p.kind == BOLT) continue;
            float grav = switch (p.kind) {
                case SPARK -> 9f;
                case DROP -> 14f;
                case EMBER -> 3.5f;
                case MIST -> 0.6f;
                case MOTE -> -0.4f;
                case STAR -> 2.5f;
                default -> 0f;
            };
            float drag = switch (p.kind) {
                case MIST -> 4.5f;
                case GLOW -> 3f;
                case MOTE -> 2.4f;
                case EMBER -> 1.6f;
                default -> 1.2f;
            };
            float d = (float) Math.exp(-drag * dt);
            p.vx *= d;
            p.vz *= d;
            p.vy = p.vy * d - grav * dt;
            p.rot += p.spin * dt;
            if (p.kind == MOTE) {
                // искорки энергии закручиваются вокруг вертикали
                double a = p.spin * 0.25 * dt, ca = Math.cos(a), sa = Math.sin(a);
                double vx = p.vx * ca - p.vz * sa;
                p.vz = p.vx * sa + p.vz * ca;
                p.vx = vx;
            }
            double nx = p.x + p.vx * dt, ny = p.y + p.vy * dt, nz = p.z + p.vz * dt;
            if (p.kind != GLOW && p.kind != MIST && p.kind != MOTE && solid(nx, ny, nz)) {
                if (p.kind == DROP) {
                    // капля упала — лужица на верхней грани блока
                    double top = Math.floor(ny) + 1.0;
                    if (solid(p.x, ny, p.z) && !solid(p.x, top + 0.01, p.z)) {
                        P s = new P();
                        s.kind = SPLAT;
                        s.x = p.x;
                        s.y = top + 0.012 + rnd.nextDouble() * 0.004;
                        s.z = p.z;
                        s.size = p.size * (2.2f + rnd.nextFloat() * 1.5f);
                        s.life = 3.5f;
                        s.color = p.color;
                        s.rot = rnd.nextFloat() * 6.28f;
                        if (born == null) born = new ArrayList<>();
                        born.add(s);
                    }
                    parts.remove(i);
                    continue;
                }
                // отскок: гасим скорость по оси столкновения
                if (solid(nx, p.y, p.z)) p.vx *= -0.35;
                if (solid(p.x, ny, p.z)) {
                    p.vy *= -0.35;
                    p.vx *= 0.7;
                    p.vz *= 0.7;
                    p.spin *= 0.6f;
                }
                if (solid(p.x, p.y, nz)) p.vz *= -0.35;
                continue;
            }
            p.x = nx;
            p.y = ny;
            p.z = nz;
        }
        if (born != null) parts.addAll(born);
    }

    // ================================================================ рендер

    private static int a(int c, float alpha) {
        return ColorUtil.applyAlpha(c, MathHelper.clamp(alpha, 0f, 1f));
    }

    private void draw(P p, Vec3d c) {
        if (p.age < 0) return;
        float k = p.age / p.life;
        float al = k < 0.08f ? k / 0.08f : 1f - (k - 0.08f) / 0.92f;
        double x = p.x - c.x, y = p.y - c.y, z = p.z - c.z;
        switch (p.kind) {
            case SPARK -> {
                // штрих вдоль скорости: чем быстрее — тем длиннее; цвет остывает
                int col = p.cool ? cooling(k) : p.color;
                double l = 0.035;
                ProcFx.edge(x, y, z, x - p.vx * l, y - p.vy * l, z - p.vz * l, p.size, a(col, al));
                ProcFx.glow(x, y, z, p.size * 5f, a(col, 0.32f * al));
            }
            case EMBER -> {
                int col = p.cool ? cooling(0.15f + k * 0.7f) : p.color;
                float fl = 0.75f + 0.25f * (float) Math.sin(p.age * 23f + p.rot * 5f);
                ProcFx.glow(x, y, z, p.size * 4.5f, a(col, 0.4f * al * fl));
                ProcFx.orb(x, y, z, p.size, a(col, al * fl));
            }
            case DROP -> {
                ProcFx.orb(x, y, z, p.size, a(p.color, Math.min(1f, al * 1.5f)));
                // блик на капле
                ProcFx.orb(x, y + p.size * 0.35, z, p.size * 0.35f, a(ColorUtil.interpolateColor(p.color, 0xFFFFFFFF, 0.35f) | 0xFF000000, 0.6f * al));
            }
            case MIST -> ProcFx.glow(x, y, z, p.size * (1f + 2.2f * k), a(p.color, 0.5f * (1f - k)));
            case SPLAT -> {
                float fa = k < 0.7f ? 1f : 1f - (k - 0.7f) / 0.3f;
                int n = 9;
                for (int i = 0; i < n; i++) {
                    double a0 = p.rot + Math.PI * 2 * i / n, a1 = p.rot + Math.PI * 2 * (i + 1) / n;
                    double r0 = p.size * (0.75 + 0.35 * Math.sin(i * 2.7 + p.rot)), r1 = p.size * (0.75 + 0.35 * Math.sin((i + 1) * 2.7 + p.rot));
                    ProcFx.quad(x, y, z, x + Math.cos(a0) * r0, y, z + Math.sin(a0) * r0, x + Math.cos(a1) * r1, y, z + Math.sin(a1) * r1, x, y, z,
                            a(p.color, 0.85f * fa));
                }
            }
            case MOTE -> {
                float tw = 0.7f + 0.3f * (float) Math.sin(p.age * 18f + p.rot * 4f);
                ProcFx.glow(x, y, z, p.size * 4f, a(p.color, 0.35f * al * tw));
                ProcFx.orb(x, y, z, p.size * 0.7f, a(ColorUtil.interpolateColor(p.color, 0xFFFFFFFF, 0.5f) | 0xFF000000, al * tw));
            }
            case STAR -> {
                float tw = 0.6f + 0.4f * (float) Math.sin(p.age * 20 + p.rot * 3);
                double r = p.size * tw;
                ProcFx.edge(x - r * 2, y, z, x + r * 2, y, z, (float) r * 0.22f, a(p.color, al));
                ProcFx.edge(x, y - r * 2, z, x, y + r * 2, z, (float) r * 0.22f, a(p.color, al));
                ProcFx.glow(x, y, z, (float) r * 1.6f, a(p.color, 0.5f * al));
            }
            case RING -> {
                float e = 1f - (1f - k) * (1f - k);
                double r = p.size * (0.15 + 0.85 * e);
                // базис кольца ⟂ оси (nx, ny, nz)
                Vec3d n = new Vec3d(p.nx, p.ny, p.nz).normalize();
                Vec3d ref = Math.abs(n.y) > 0.9 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
                Vec3d u = n.crossProduct(ref).normalize(), w = n.crossProduct(u).normalize();
                int seg = 36;
                for (int i = 0; i < seg; i++) {
                    double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg;
                    ProcFx.edge(x + (u.x * Math.cos(a0) + w.x * Math.sin(a0)) * r, y + (u.y * Math.cos(a0) + w.y * Math.sin(a0)) * r, z + (u.z * Math.cos(a0) + w.z * Math.sin(a0)) * r,
                            x + (u.x * Math.cos(a1) + w.x * Math.sin(a1)) * r, y + (u.y * Math.cos(a1) + w.y * Math.sin(a1)) * r, z + (u.z * Math.cos(a1) + w.z * Math.sin(a1)) * r,
                            0.03f * (1f - k) + 0.004f, a(p.color, 0.85f * (1f - k)));
                }
            }
            case BOLT -> {
                // молния мерцает: в случайные кадры гаснет
                if (rnd.nextFloat() < 0.25f) return;
                for (int i = 0; i < p.bolt.length - 1; i++) {
                    double[] q0 = p.bolt[i], q1 = p.bolt[i + 1];
                    ProcFx.edge(q0[0] - c.x, q0[1] - c.y, q0[2] - c.z, q1[0] - c.x, q1[1] - c.y, q1[2] - c.z, p.size * 2.5f, a(p.color, 0.35f * (1f - k)));
                    ProcFx.edge(q0[0] - c.x, q0[1] - c.y, q0[2] - c.z, q1[0] - c.x, q1[1] - c.y, q1[2] - c.z, p.size, a(0xFFFFFFFF, 1f - k));
                }
            }
            default -> ProcFx.glow(x, y, z, p.size, a(p.color, al));
        }
    }
}
