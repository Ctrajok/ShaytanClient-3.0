package ctr.Shaytan.modules.render;

import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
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

import java.util.*;

/**
 * KillEffects: красивый эффект на месте моба/игрока, которого ты добил.
 * Всё процедурное (ProcFx): ударная волна, столб света, взлетающая "душа", искры, молния.
 */
@FunctionAnnotation(name = "KillEffects", desc = "Эффект при убийстве цели", type = Type.Render,
        keywords = {"убийство", "kill", "эффект", "смерть"})
public class KillEffects extends Function {
    private final ModeSetting mode = new ModeSetting("Эффект", "Душа", "Душа", "Взрыв", "Молния", "Всё сразу");
    private final SliderSetting duration = new SliderSetting("Длительность (сек)", 1.4, 0.6, 3.0, 0.1);
    private final SliderSetting scale = new SliderSetting("Размер", 1.0, 0.5, 2.0, 0.05);
    private final BooleanSetting onlyPlayers = new BooleanSetting("Только игроки", false);

    private final Map<Integer, Long> hitAt = new HashMap<>();
    private final Map<Integer, LivingEntity> hitEntities = new HashMap<>();
    private final List<Fx> effects = new ArrayList<>();
    private final Random random = new Random();

    private static final class Fx {
        final double x, y, z;
        final float w, h;
        final long start;
        final long seed;
        final int colorShift;

        Fx(double x, double y, double z, float w, float h, long start, long seed, int colorShift) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.w = w;
            this.h = h;
            this.start = start;
            this.seed = seed;
            this.colorShift = colorShift;
        }
    }

    public KillEffects() {
        addSettings(mode, duration, scale, onlyPlayers);
    }

    @Override
    protected void onDisable() {
        effects.clear();
        hitAt.clear();
        hitEntities.clear();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventAttack a) {
            if (mc.player != null && a.getAttacker() == mc.player && a.getTarget() instanceof LivingEntity le
                    && !(le instanceof ArmorStandEntity)) {
                hitAt.put(le.getId(), System.currentTimeMillis());
                hitEntities.put(le.getId(), le);
            }
            return;
        }
        if (event instanceof EventUpdate) {
            tickKills();
            return;
        }
        if (event instanceof EventRender3D) {
            render();
        }
    }

    /** Цель, которую мы били в последние 3 сек, умерла — запускаем эффект. */
    private void tickKills() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<Integer, Long>> it = hitAt.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Long> e = it.next();
            LivingEntity le = hitEntities.get(e.getKey());
            if (le == null || now - e.getValue() > 3000L) {
                it.remove();
                hitEntities.remove(e.getKey());
                continue;
            }
            if (le.isDead() || le.getHealth() <= 0f) {
                if (!onlyPlayers.get() || le instanceof net.minecraft.entity.player.PlayerEntity) {
                    effects.add(new Fx(le.getX(), le.getY(), le.getZ(), le.getWidth(), le.getHeight(), now,
                            random.nextLong(), random.nextInt(360)));
                }
                it.remove();
                hitEntities.remove(e.getKey());
            }
        }
        long dur = (long) (duration.get().doubleValue() * 1000);
        effects.removeIf(f -> now - f.start > dur);
        if (effects.size() > 12) effects.remove(0);
    }

    private void render() {
        if (effects.isEmpty() || mc.gameRenderer == null) return;
        Camera camera = mc.gameRenderer.getCamera();
        if (camera == null) return;
        Vec3d cam = camera.getPos();
        long now = System.currentTimeMillis();
        float dur = (float) (duration.get().doubleValue() * 1000);
        float sc = scale.get().floatValue();

        ProcFx.begin(camera, true);
        for (Fx f : effects) {
            float p = MathHelper.clamp((now - f.start) / dur, 0f, 1f);
            double x = f.x - cam.x, y = f.y - cam.y, z = f.z - cam.z;
            boolean all = mode.is("Всё сразу");
            if (all || mode.is("Душа")) soul(f, p, x, y, z, sc);
            if (all || mode.is("Взрыв")) burst(f, p, x, y, z, sc);
            if (all || mode.is("Молния")) lightning(f, p, x, y, z, sc);
        }
        ProcFx.end();
    }

    private int col(Fx f, float idx) {
        return ColorUtil.getColorStyle(f.colorShift + idx) | 0xFF000000;
    }

    private static int a(int c, float alpha) {
        return ((int) (MathHelper.clamp(alpha, 0f, 1f) * 255) << 24) | (c & 0xFFFFFF);
    }

    /** Душа: светящийся шар поднимается по спирали, за ним шлейф, у ног — расходящееся кольцо. */
    private void soul(Fx f, float p, double x, double y, double z, float sc) {
        float fade = 1f - p * p;
        float ease = 1f - (float) Math.pow(1f - p, 3);
        // кольцо у ног
        float ringR = Math.max(0.5f, f.w) * (0.4f + 1.6f * ease) * sc;
        int pts = 28;
        for (int i = 0; i < pts; i++) {
            double ang = i * Math.PI * 2 / pts;
            ProcFx.glow(x + Math.cos(ang) * ringR, y + 0.05, z + Math.sin(ang) * ringR, 0.18f * sc, a(col(f, i * 12), 0.8f * (1f - p)));
        }
        // шар и шлейф
        int tail = 14;
        double[][] trail = new double[tail][3];
        for (int i = 0; i < tail; i++) {
            float tp = Math.max(0f, p - i * 0.02f);
            float rise = f.h * 0.5f + tp * 2.6f * sc;
            double ang = tp * 9.0;
            float r = 0.35f * sc * (1f - tp * 0.6f);
            trail[i][0] = x + Math.cos(ang) * r;
            trail[i][1] = y + rise;
            trail[i][2] = z + Math.sin(ang) * r;
        }
        ProcFx.ribbon(trail, tail, 0.09f * sc, 0.005f, a(col(f, 0), 0.7f * fade), a(col(f, 120), 0f));
        ProcFx.orb(trail[0][0], trail[0][1], trail[0][2], 0.45f * sc * (0.7f + 0.3f * (1f - p)), a(col(f, 40), fade));
    }

    /** Взрыв: вспышка в центре, искры разлетаются по параболам и гаснут. */
    private void burst(Fx f, float p, double x, double y, double z, float sc) {
        Random r = new Random(f.seed);
        double cy = y + f.h * 0.5;
        float flash = Math.max(0f, 1f - p * 4f);
        if (flash > 0f) ProcFx.glow(x, cy, z, 1.6f * sc * (0.5f + p * 2f), a(0xFFFFFFFF, flash * 0.8f));
        int sparks = 26;
        float t = p * 1.4f;
        for (int i = 0; i < sparks; i++) {
            double vx = (r.nextDouble() - 0.5) * 3.2, vy = r.nextDouble() * 2.6 + 0.6, vz = (r.nextDouble() - 0.5) * 3.2;
            double px = x + vx * t * sc, py = cy + (vy * t - 2.4 * t * t) * sc, pz = z + vz * t * sc;
            double px2 = x + vx * (t - 0.06) * sc, py2 = cy + (vy * (t - 0.06) - 2.4 * (t - 0.06) * (t - 0.06)) * sc, pz2 = z + vz * (t - 0.06) * sc;
            int c = col(f, i * 14);
            float al = (1f - p) * (0.6f + 0.4f * r.nextFloat());
            ProcFx.line(px, py, pz, px2, py2, pz2, 0.025f * sc, a(c, al), a(c, 0f));
            ProcFx.orb(px, py, pz, 0.12f * sc, a(c, al));
        }
    }

    /** Молния: ломаная лента с неба в цель, мерцает и тает. */
    private void lightning(Fx f, float p, double x, double y, double z, float sc) {
        if (p > 0.6f) return;
        float fl = (1f - p / 0.6f) * (0.6f + 0.4f * (float) Math.abs(Math.sin(p * 60)));
        Random r = new Random(f.seed + (long) (p * 12));
        int segs = 14;
        double[][] bolt = new double[segs][3];
        double top = y + 9 * sc;
        for (int i = 0; i < segs; i++) {
            float t = i / (float) (segs - 1);
            double jitter = (i == 0 || i == segs - 1) ? 0 : 0.5 * sc;
            bolt[i][0] = x + (r.nextDouble() - 0.5) * jitter;
            bolt[i][1] = top + (y + f.h * 0.5 - top) * t;
            bolt[i][2] = z + (r.nextDouble() - 0.5) * jitter;
        }
        ProcFx.ribbon(bolt, segs, 0.14f * sc, 0.10f * sc, a(col(f, 200), 0.35f * fl), a(col(f, 260), 0.35f * fl));
        ProcFx.ribbon(bolt, segs, 0.045f * sc, 0.035f * sc, a(0xFFFFFFFF, 0.9f * fl), a(0xFFFFFFFF, 0.9f * fl));
        ProcFx.glow(x, y + f.h * 0.5, z, 1.4f * sc, a(col(f, 220), 0.5f * fl));
    }
}
