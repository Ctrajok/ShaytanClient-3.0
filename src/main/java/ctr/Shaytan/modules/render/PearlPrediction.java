package ctr.Shaytan.modules.render;

import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.ProcFx;
import ctr.Shaytan.util.render.RenderUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Куда прилетит эндер-перка: для каждой летящей перки (противника или своей) симулируется полёт
 * по той же физике, что у игры (сопротивление 0.99 / в воде 0.8, гравитация 0.03, столкновения с блоками
 * и игроками) — рисуется траектория, точка приземления и кто кинул / через сколько прилетит.
 * Можно показывать и свою будущую траекторию, пока перка в руке.
 */
@FunctionAnnotation(name = "PearlPrediction", desc = "Куда прилетит перка, стрела или трезубец (свои и чужие)", type = Type.Render,
        keywords = {"перка", "перл", "эндер", "pearl", "ender", "prediction", "траектория", "предикт", "стрела", "лук", "арбалет", "arrow", "bow", "трезубец"})
public class PearlPrediction extends Function {
    private final BooleanSetting others = new BooleanSetting("Перки других", true);
    private final BooleanSetting own = new BooleanSetting("Свои летящие перки", true);
    private final BooleanSetting aim = new BooleanSetting("Прицел с перкой в руке", true, "Траектория до броска, пока держишь перку");
    private final BooleanSetting showPath = new BooleanSetting("Траектория", true);
    private final BooleanSetting label = new BooleanSetting("Подпись (кто и когда)", true);
    private final SliderSetting maxTicks = new SliderSetting("Дальность симуляции", 200, 40, 400, 10);
    private final BooleanSetting arrows = new BooleanSetting("Стрелы и трезубцы", true, "Летящие стрелы/трезубцы — свои и чужие");
    private final BooleanSetting bowAim = new BooleanSetting("Прицел с луком/арбалетом", true, "Траектория стрелы, пока натягиваешь лук, держишь заряженный арбалет или трезубец");
    private final BooleanSetting trail = new BooleanSetting("Шлейф частиц", true, "За летящей перкой тянутся искры и рассеиваются; при приземлении — вспышка");

    private static final double GRAVITY = 0.03, DRAG = 0.99, WATER_DRAG = 0.8;

    /** Физика снаряда: гравитация, сопротивление (воздух/вода), до или после движения, радиус попадания. */
    private record Physics(double gravity, double drag, double waterDrag, boolean beforeMove, boolean hitsAnyLiving) {
    }

    private static final Physics PEARL = new Physics(GRAVITY, DRAG, WATER_DRAG, true, true);
    private static final Physics ARROW = new Physics(0.05, 0.99, 0.6, false, true);
    private static final Physics TRIDENT = new Physics(0.05, 0.99, 0.99, false, true);

    private static final class Prediction {
        final List<Vec3d> path = new ArrayList<>();
        Vec3d land;
        Direction face;
        int ticks;
        String owner;
        boolean mine, aimOnly;
        Entity hitEntity;
        String kind = "Перка";
    }

    // ---------------- шлейф частиц за перками
    private static final class Spark {
        double x, y, z, vx, vy, vz;
        float age, life, size;
        int color;
    }

    private final List<Spark> sparks = new ArrayList<>();
    private final Map<Integer, Vec3d> lastPearlPos = new HashMap<>();
    private final java.util.Random rnd = new java.util.Random();
    private long lastFrame = 0L;

    private final Map<Integer, Prediction> predictions = new HashMap<>();
    private Prediction aimPrediction;

    public PearlPrediction() {
        addSettings(others, own, aim, arrows, bowAim, showPath, trail, label, maxTicks);
    }

    @Override
    protected void onDisable() {
        predictions.clear();
        aimPrediction = null;
        sparks.clear();
        lastPearlPos.clear();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;
        if (event instanceof EventUpdate) {
            update();
        } else if (event instanceof EventRender3D) {
            render3D();
        } else if (event instanceof EventRender2D e && label.get()) {
            render2D(e);
        }
    }

    // ================================================================ симуляция

    private void update() {
        predictions.clear();
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof EnderPearlEntity pearl) || !pearl.isAlive()) continue;
            Entity owner = pearl.getOwner();
            boolean mine = owner == mc.player;
            if (mine ? !own.get() : !others.get()) continue;
            Prediction p = simulate(pearl.getPos(), pearl.getVelocity(), pearl, owner);
            p.mine = mine;
            p.owner = owner instanceof PlayerEntity pl ? pl.getName().getString() : owner != null ? owner.getName().getString() : "?";
            predictions.put(pearl.getId(), p);
        }
        if (arrows.get()) {
            for (Entity e : mc.world.getEntities()) {
                if (!(e instanceof net.minecraft.entity.projectile.PersistentProjectileEntity arrow) || !arrow.isAlive()) continue;
                // воткнувшиеся не трогаем
                if (arrow.getVelocity().lengthSquared() < 0.01 || arrow.isOnGround()) continue;
                Entity owner = arrow.getOwner();
                boolean mine = owner == mc.player;
                if (mine ? !own.get() : !others.get()) continue;
                boolean trident = arrow instanceof net.minecraft.entity.projectile.TridentEntity;
                Prediction p = simulate(arrow.getPos(), arrow.getVelocity(), arrow, owner, trident ? TRIDENT : ARROW);
                p.mine = mine;
                p.kind = trident ? "Трезубец" : "Стрела";
                p.owner = owner instanceof PlayerEntity pl ? pl.getName().getString() : owner != null ? owner.getName().getString() : "?";
                predictions.put(arrow.getId(), p);
            }
        }
        aimPrediction = null;
        if (aim.get() && mc.currentScreen == null) {
            Hand hand = mc.player.getMainHandStack().isOf(Items.ENDER_PEARL) ? Hand.MAIN_HAND
                    : mc.player.getOffHandStack().isOf(Items.ENDER_PEARL) ? Hand.OFF_HAND : null;
            if (hand != null && !mc.player.getItemCooldownManager().isCoolingDown(mc.player.getStackInHand(hand))) {
                aimPrediction = simulateThrow();
            }
        }
        if (aimPrediction == null && bowAim.get() && mc.currentScreen == null) aimPrediction = simulateBow();
    }

    /** Бросок как в EnderPearlItem: из глаз − 0.1, скорость 1.5 по взгляду + движение игрока. */
    private Prediction simulateThrow() {
        var p = mc.player;
        float yaw = p.getYaw(), pitch = p.getPitch();
        double x = -MathHelper.sin(yaw * 0.017453292F) * MathHelper.cos(pitch * 0.017453292F);
        double y = -MathHelper.sin(pitch * 0.017453292F);
        double z = MathHelper.cos(yaw * 0.017453292F) * MathHelper.cos(pitch * 0.017453292F);
        Vec3d v = new Vec3d(x, y, z).normalize().multiply(1.5);
        Vec3d mv = ownerMovement(p);
        v = v.add(mv.x, p.isOnGround() ? 0 : mv.y, mv.z);
        Vec3d start = new Vec3d(p.getX(), p.getEyeY() - 0.1, p.getZ());
        Prediction pr = simulate(start, v, null, p, PEARL, 0);
        pr.mine = true;
        pr.aimOnly = true;
        pr.owner = p.getName().getString();
        return pr;
    }

    /**
     * Лук: натяжение как в BowItem (f = (t² + 2t)/3, скорость 3·f), арбалет — 3.15, трезубец — 2.5
     * (после 10 тиков замаха). К скорости прибавляется движение игрока, старт — из глаз − 0.1.
     */
    private Prediction simulateBow() {
        var p = mc.player;
        net.minecraft.item.ItemStack using = p.isUsingItem() ? p.getActiveItem() : net.minecraft.item.ItemStack.EMPTY;
        double speed = 0;
        Physics ph = ARROW;
        String kind = "Стрела";
        if (using.isOf(Items.BOW)) {
            float f = net.minecraft.item.BowItem.getPullProgress(p.getItemUseTime());
            if (f < 0.1f) return null;
            speed = f * 3.0;
        } else if (using.isOf(Items.TRIDENT)) {
            if (p.getItemUseTime() < 10) return null;
            speed = 2.5;
            ph = TRIDENT;
            kind = "Трезубец";
        } else {
            net.minecraft.item.ItemStack cb = p.getMainHandStack().isOf(Items.CROSSBOW) ? p.getMainHandStack()
                    : p.getOffHandStack().isOf(Items.CROSSBOW) ? p.getOffHandStack() : net.minecraft.item.ItemStack.EMPTY;
            if (cb.isEmpty() || !net.minecraft.item.CrossbowItem.isCharged(cb)) return null;
            var charged = cb.get(net.minecraft.component.DataComponentTypes.CHARGED_PROJECTILES);
            if (charged != null && charged.contains(Items.FIREWORK_ROCKET)) return null; // фейерверк летит по прямой — не про это
            speed = 3.15;
        }
        float yaw = p.getYaw(), pitch = p.getPitch();
        double x = -MathHelper.sin(yaw * 0.017453292F) * MathHelper.cos(pitch * 0.017453292F);
        double y = -MathHelper.sin(pitch * 0.017453292F);
        double z = MathHelper.cos(yaw * 0.017453292F) * MathHelper.cos(pitch * 0.017453292F);
        Vec3d v = new Vec3d(x, y, z).normalize().multiply(speed);
        Vec3d mv = ownerMovement(p);
        v = v.add(mv.x, p.isOnGround() ? 0 : mv.y, mv.z);
        Prediction pr = simulate(new Vec3d(p.getX(), p.getEyeY() - 0.1, p.getZ()), v, null, p, ph, 0);
        pr.mine = true;
        pr.aimOnly = true;
        pr.kind = kind;
        pr.owner = p.getName().getString();
        return pr;
    }

    private Prediction simulate(Vec3d pos, Vec3d vel, Entity self, Entity owner) {
        return simulate(pos, vel, self, owner, PEARL, self != null ? self.age : 0);
    }

    private Prediction simulate(Vec3d pos, Vec3d vel, Entity self, Entity owner, Physics ph) {
        return simulate(pos, vel, self, owner, ph, self != null ? self.age : 0);
    }

    /** Скорость бросившего так, как её видит сервер: смещение позиции за последний тик. */
    private static Vec3d ownerMovement(net.minecraft.entity.player.PlayerEntity p) {
        return new Vec3d(p.getX() - p.prevX, p.getY() - p.prevY, p.getZ() - p.prevZ);
    }

    /**
     * Полёт по физике игры 1.21.4 (ThrownEntity / PersistentProjectileEntity):
     *  - гравитация и сопротивление до движения (перка), после — у стрел и на старых версиях;
     *  - блоки — луч центра снаряда по формам коллизии;
     *  - сущности — любые, которые можно задеть (мобы, игроки, лодки, кристаллы...), с допуском,
     *    который растёт с возрастом снаряда (0 -> 0.3 за первый секунду), как ProjectileUtil.getToleranceMargin;
     *  - бросивший не задевается, пока снаряд не вылетел из его коробки.
     */
    private Prediction simulate(Vec3d pos, Vec3d vel, Entity self, Entity owner, Physics ph, int startAge) {
        Prediction pr = new Prediction();
        final boolean[] leftOwner = {owner == null || self != null && startAge > 4};
        pr.path.add(pos);
        int limit = maxTicks.get().intValue();
        // перка в 1.21.2+: гравитация и сопротивление ДО движения; старые версии (через ViaFabricPlus) и стрелы — после
        boolean newOrder = ph.beforeMove() && !ctr.Shaytan.util.player.ProtocolUtil.useItemNeedsLookPacket();
        for (int t = 1; t <= limit; t++) {
            if (newOrder) {
                boolean inWater = mc.world.getFluidState(net.minecraft.util.math.BlockPos.ofFloored(pos)).isIn(FluidTags.WATER);
                vel = vel.add(0, -ph.gravity(), 0).multiply(inWater ? ph.waterDrag() : ph.drag());
            }
            Vec3d next = pos.add(vel);
            BlockHitResult bh = mc.world.raycast(new RaycastContext(pos, next, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, self != null ? self : mc.player));
            Vec3d end = bh.getType() != HitResult.Type.MISS ? bh.getPos() : next;
            // сущности на пути: допуск растёт с возрастом, бросивший — только когда снаряд от него отлетел
            if (!leftOwner[0] && owner != null && !owner.getBoundingBox().expand(1.0).contains(end)) leftOwner[0] = true;
            float margin = (float) MathHelper.clamp((startAge + t - 2) / 20.0, 0.0, 0.3);
            Box sweep = new Box(pos, end).expand(1.0);
            EntityHitResult eh = ProjectileUtil.getEntityCollision(mc.world, self != null ? self : mc.player, pos, end, sweep,
                    e -> e.canHit() && e.isAlive() && !e.isSpectator() && e != self
                            && (ph.hitsAnyLiving() || e instanceof PlayerEntity)
                            && (e != owner || leftOwner[0]), margin);
            if (eh != null) {
                pr.land = eh.getPos();
                pr.hitEntity = eh.getEntity();
                pr.face = Direction.UP;
                pr.ticks = t;
                pr.path.add(pr.land);
                return pr;
            }
            if (bh.getType() != HitResult.Type.MISS) {
                pr.land = bh.getPos();
                pr.face = bh.getSide();
                pr.ticks = t;
                pr.path.add(pr.land);
                return pr;
            }
            if (!newOrder) {
                boolean water = mc.world.getFluidState(net.minecraft.util.math.BlockPos.ofFloored(next)).isIn(FluidTags.WATER);
                vel = vel.multiply(water ? ph.waterDrag() : ph.drag()).add(0, -ph.gravity(), 0);
            }
            pos = next;
            pr.path.add(pos);
            if (pos.y < mc.world.getBottomY() - 64) break; // улетит в пустоту
        }
        pr.ticks = -1;
        return pr;
    }

    // ================================================================== рендер

    private void render3D() {
        if (trail.get()) updateSparks();
        if (predictions.isEmpty() && aimPrediction == null && sparks.isEmpty()) return;
        Camera cam = mc.gameRenderer.getCamera();
        Vec3d c = cam.getPos();
        ProcFx.begin(cam, false);
        drawSparks(c);
        for (Prediction p : predictions.values()) drawPrediction(p, c);
        if (aimPrediction != null) drawPrediction(aimPrediction, c);
        ProcFx.end();
    }

    /** Искры: рождаются вдоль пути летящей перки, медленно расходятся в стороны, тают; при исчезновении перки — вспышка. */
    private void updateSparks() {
        long now = System.nanoTime();
        float dt = lastFrame == 0L ? 0f : Math.min(0.05f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        float tickDelta = mc.getRenderTickCounter().getTickDelta(true);
        java.util.Set<Integer> alive = new java.util.HashSet<>();
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof EnderPearlEntity pearl) || !pearl.isAlive()) continue;
            boolean mine = pearl.getOwner() == mc.player;
            if (mine ? !own.get() : !others.get()) continue;
            alive.add(e.getId());
            Vec3d pos = new Vec3d(MathHelper.lerp(tickDelta, e.lastRenderX, e.getX()), MathHelper.lerp(tickDelta, e.lastRenderY, e.getY()) + 0.12,
                    MathHelper.lerp(tickDelta, e.lastRenderZ, e.getZ()));
            Vec3d last = lastPearlPos.put(e.getId(), pos);
            if (last == null) continue;
            double len = last.distanceTo(pos);
            int n = (int) Math.min(12, Math.ceil(len / 0.12));
            for (int i = 0; i < n; i++) {
                double k = (i + rnd.nextDouble()) / Math.max(1, n);
                spawn(last.lerp(pos, k), 0.25, 0.55f + rnd.nextFloat() * 0.5f, 0.05f + rnd.nextFloat() * 0.05f);
            }
        }
        // перка исчезла — приземлилась/телепортировала: вспышка расходящихся искр
        var it = lastPearlPos.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            if (alive.contains(en.getKey())) continue;
            for (int i = 0; i < 40; i++) spawn(en.getValue(), 2.6, 0.6f + rnd.nextFloat() * 0.6f, 0.06f + rnd.nextFloat() * 0.06f);
            it.remove();
        }
        for (int i = sparks.size() - 1; i >= 0; i--) {
            Spark s = sparks.get(i);
            s.age += dt;
            if (s.age >= s.life) {
                sparks.remove(i);
                continue;
            }
            float drag = (float) Math.exp(-2.2f * dt);
            s.vx *= drag;
            s.vy = s.vy * drag + 0.12 * dt; // чуть всплывают — как пепел/дым
            s.vz *= drag;
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            s.z += s.vz * dt;
        }
        if (sparks.size() > 1500) sparks.subList(0, sparks.size() - 1500).clear();
    }

    private void spawn(Vec3d at, double spread, float life, float size) {
        Spark s = new Spark();
        s.x = at.x + (rnd.nextDouble() - 0.5) * 0.08;
        s.y = at.y + (rnd.nextDouble() - 0.5) * 0.08;
        s.z = at.z + (rnd.nextDouble() - 0.5) * 0.08;
        double ux = rnd.nextGaussian(), uy = rnd.nextGaussian(), uz = rnd.nextGaussian();
        double l = Math.max(1e-4, Math.sqrt(ux * ux + uy * uy + uz * uz));
        double sp = spread * (0.3 + rnd.nextDouble() * 0.7);
        s.vx = ux / l * sp;
        s.vy = uy / l * sp;
        s.vz = uz / l * sp;
        s.life = life;
        s.size = size;
        s.color = ColorUtil.getColorStyle(rnd.nextInt(360)) | 0xFF000000;
        sparks.add(s);
    }

    private void drawSparks(Vec3d c) {
        for (Spark s : sparks) {
            float k = s.age / s.life;
            // быстро вспыхивает, долго тает и чуть растёт — "рассеивается"
            float a = (k < 0.12f ? k / 0.12f : 1f - (k - 0.12f) / 0.88f);
            a = a * a;
            float r = s.size * (1f + k * 1.6f);
            ProcFx.glow(s.x - c.x, s.y - c.y, s.z - c.z, r * 2.2f, ColorUtil.applyAlpha(s.color, 0.35f * a));
            ProcFx.glow(s.x - c.x, s.y - c.y, s.z - c.z, r * 0.7f, ColorUtil.applyAlpha(ColorUtil.interpolateColor(s.color, 0xFFFFFFFF, 0.5f) | 0xFF000000, 0.8f * a));
        }
    }

    private int colorOf(Prediction p) {
        if (p.aimOnly) return 0xFFFFFFFF;
        if (p.mine) return 0xFF6BD5FF;
        if (!"Перка".equals(p.kind)) return 0xFFFF9F43; // чужие стрелы/трезубцы — оранжевые
        return 0xFFB04DFF;
    }

    private void drawPrediction(Prediction p, Vec3d c) {
        int col = colorOf(p);
        float a = p.aimOnly ? 0.6f : 0.95f;
        float t = (System.currentTimeMillis() % 100000L) / 1000f;
        if (showPath.get() && p.path.size() >= 2) {
            // траекторию начинаем не у глаз, а там, где она уже не закрывает экран: точки у самой камеры
            // при проекции раздуваются на пол-экрана (тот самый белый треугольник из прицела)
            int start = 0;
            double minCam = p.aimOnly ? 3.0 : 1.2;
            while (start < p.path.size() - 1 && p.path.get(start).squaredDistanceTo(c) < minCam * minCam) start++;
            int n = p.path.size() - start;
            if (n >= 2) {
                // тонкая линия: проявляется из прозрачного и густеет к месту падения
                for (int i = start; i < p.path.size() - 1; i++) {
                    Vec3d a0 = p.path.get(i), a1 = p.path.get(i + 1);
                    float k = (i - start) / (float) Math.max(1, n - 1);
                    float fade = Math.min(1f, (i - start) / 4f) * (0.35f + 0.65f * k);
                    int lc = ColorUtil.applyAlpha(col, 0.85f * fade * a);
                    ProcFx.edge(a0.x - c.x, a0.y - c.y, a0.z - c.z, a1.x - c.x, a1.y - c.y, a1.z - c.z, 0.012f, lc);
                }
                // бегущие светящиеся точки вдоль траектории — видно направление полёта
                for (int i = start; i < p.path.size(); i++) {
                    if (((i + (int) (t * 12)) % 5) != 0) continue;
                    Vec3d v = p.path.get(i);
                    float k = (i - start) / (float) Math.max(1, n - 1);
                    ProcFx.glow(v.x - c.x, v.y - c.y, v.z - c.z, 0.12f, ColorUtil.applyAlpha(col, (0.25f + 0.5f * k) * a));
                }
            }
        }
        if (p.land == null) return;
        // кольцо на грани, куда прилетит перка
        double lx = p.land.x - c.x, ly = p.land.y - c.y, lz = p.land.z - c.z;
        Direction f = p.face == null ? Direction.UP : p.face;
        Vec3d nrm = new Vec3d(f.getOffsetX(), f.getOffsetY(), f.getOffsetZ());
        Vec3d u = Math.abs(nrm.y) > 0.5 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d w = nrm.crossProduct(u).normalize();
        u = w.crossProduct(nrm).normalize();
        lx += nrm.x * 0.02;
        ly += nrm.y * 0.02;
        lz += nrm.z * 0.02;
        double camDist = Math.sqrt(lx * lx + ly * ly + lz * lz);
        float scale = (float) MathHelper.clamp(camDist / 12.0, 0.6, 2.0); // издалека метка не теряется
        int seg = 40;
        // мягкий диск + тонкое кольцо + расходящаяся волна
        float wave = (t * 0.9f) % 1f;
        double[] radii = {0.38 * scale, (0.2 + wave * 0.55) * scale};
        float[] alphas = {0.95f, 0.7f * (1f - wave)};
        for (int ring = 0; ring < 2; ring++) {
            double r = radii[ring];
            int rc = ColorUtil.applyAlpha(col, alphas[ring] * a);
            for (int i = 0; i < seg; i++) {
                double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg;
                ProcFx.edge(lx + (u.x * Math.cos(a0) + w.x * Math.sin(a0)) * r, ly + (u.y * Math.cos(a0) + w.y * Math.sin(a0)) * r,
                        lz + (u.z * Math.cos(a0) + w.z * Math.sin(a0)) * r,
                        lx + (u.x * Math.cos(a1) + w.x * Math.sin(a1)) * r, ly + (u.y * Math.cos(a1) + w.y * Math.sin(a1)) * r,
                        lz + (u.z * Math.cos(a1) + w.z * Math.sin(a1)) * r, 0.014f * scale, rc);
            }
        }
        // заливка диска
        int fill = ColorUtil.applyAlpha(col, 0.10f * a);
        double r0 = 0.38 * scale;
        for (int i = 0; i < seg; i++) {
            double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg;
            ProcFx.quad(lx, ly, lz, lx, ly, lz,
                    lx + (u.x * Math.cos(a0) + w.x * Math.sin(a0)) * r0, ly + (u.y * Math.cos(a0) + w.y * Math.sin(a0)) * r0, lz + (u.z * Math.cos(a0) + w.z * Math.sin(a0)) * r0,
                    lx + (u.x * Math.cos(a1) + w.x * Math.sin(a1)) * r0, ly + (u.y * Math.cos(a1) + w.y * Math.sin(a1)) * r0, lz + (u.z * Math.cos(a1) + w.z * Math.sin(a1)) * r0, fill);
        }
        ProcFx.orb(lx, ly, lz, 0.09f * scale, ColorUtil.applyAlpha(col, 0.9f * a));
        // тонкий луч вверх — точку видно из-за укрытий (у своего прицела не нужен)
        if (!p.aimOnly) {
            for (int i = 0; i < 8; i++) {
                double y0 = i * 0.3, y1 = (i + 1) * 0.3;
                float k = 1f - i / 8f;
                ProcFx.edge(lx, ly + y0, lz, lx, ly + y1, lz, 0.012f * scale, ColorUtil.applyAlpha(col, 0.55f * k * a));
            }
        }
    }

    private void render2D(EventRender2D e) {
        RenderFonts font = FontUtils.sf_medium[12];
        if (font == null) return;
        var m = e.getDrawContext().getMatrices();
        e.getDrawContext().draw();
        for (Prediction p : predictions.values()) {
            if (p.land == null) continue;
            Vec3d sp = RenderUtil.render3D.worldSpaceToScreenSpace(p.land.add(0, 2.4, 0));
            if (sp.z <= 0 || sp.z >= 1) continue;
            double dist = mc.player.getPos().distanceTo(p.land);
            String who = p.mine ? (p.kind.equals("Перка") ? "Твоя перка" : p.kind.equals("Стрела") ? "Твоя стрела" : "Твой трезубец")
                    : p.kind.equals("Перка") ? p.owner : p.owner + " · " + p.kind.toLowerCase(java.util.Locale.ROOT);
            String time = p.ticks > 0 ? String.format(java.util.Locale.US, "%.1fс", p.ticks / 20f) : "";
            String far = Math.round(dist) + "м";
            RenderFonts bold = FontUtils.sf_bold[12] != null ? FontUtils.sf_bold[12] : font;
            float gap = 6f;
            float w = 14 + bold.getWidth(who) + gap + font.getWidth(time) + gap + font.getWidth(far) + 8, h = 14;
            float x = (float) sp.x - w / 2f, y = (float) sp.y - h;
            int col = colorOf(p);
            // "таблетка" в стиле iOS: тёмное стекло, тонкая светлая кромка, цветная точка
            ctr.Shaytan.util.render.GlassUI.pill(m, x, y, w, h, 0.7f, 1f);
            RenderUtil.drawShadow(m, x + 5f, y + 5f, 4, 4, 2, 3f, ColorUtil.applyAlpha(col, 0.6f));
            RenderUtil.drawRoundedRect(m, x + 5f, y + 5f, 4, 4, 2, col);
            float tx = x + 13, ty = y + (h - font.getHeight()) / 2f + 0.5f;
            bold.drawLeftAligned(m, who, tx, ty, 0xFFF5F5F7);
            tx += bold.getWidth(who) + gap;
            font.drawLeftAligned(m, time, tx, ty, ColorUtil.applyAlpha(col, 1f));
            tx += font.getWidth(time) + gap;
            font.drawLeftAligned(m, far, tx, ty, 0xFF8E8E93);
        }
    }
}
