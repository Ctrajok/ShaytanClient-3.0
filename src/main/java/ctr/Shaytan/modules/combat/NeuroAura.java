package ctr.Shaytan.modules.combat;

import net.minecraft.item.Items;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.util.math.Box;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKeyBoard;
import ctr.Shaytan.events.impl.player.EventAttack;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.player.AutoEat;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.neuro.NeuroNet;
import ctr.Shaytan.util.render.PanelStyle;
import ctr.Shaytan.util.render.RenderUtil;

import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MaceItem;
import net.minecraft.item.SwordItem;
import net.minecraft.item.TridentItem;

import java.io.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * NeuroAura — аура, которая учится драться как ты.
 *
 * Режим "Обучение": ты сам пвпшишься (с игроком, мобом или манекеном TrainingDummy). Аура держит короткое
 * окно последних тиков (где цель, куда смотришь, как ведёшь мышью, прыгаешь, двигаешься) и отправляет его
 * в обучение ТОЛЬКО когда за ним следует подтверждённый сильный удар (крит — с двойным весом).
 * Всё, что не относится к драке — еда, зелья, перки, отворот спиной, отход/убегание, открытые меню —
 * рвёт окно, и эти тики в данные не попадают вообще.
 *
 * Режим "Бой": нейросеть сама решает, как вести прицел, когда бить, когда прыгать (криты)
 * и как двигаться — так, как делал ты в своих удачных разменах.
 */
@FunctionAnnotation(name = "NeuroAura", desc = "Аура с нейросетью: учится по твоему пвп и дерётся как ты", type = Type.Combat,
        keywords = {"аура", "нейро", "нейросеть", "киллаура", "aura", "killaura", "neuro", "ai", "обучение", "пвп", "pvp", "криты"})
public class NeuroAura extends Function {
    private final ModeSetting mode = new ModeSetting("Режим", "Обучение", "Обучение", "Бой");
    private final MultiSetting targets = new MultiSetting("Цели", Arrays.asList("Игроки", "Манекен"), new String[]{"Игроки", "Мобы", "Манекен"});
    private final SliderSetting range = new SliderSetting("Дальность поиска", 6, 3, 8, 0.5);
    private final SliderSetting fov = new SliderSetting("Угол поиска", 120, 30, 360, 10, () -> fightMode());
    private final BooleanSetting throughWalls = new BooleanSetting("Сквозь блоки", false,
            "Выключено — не бьёт, если между тобой и целью блок (стена, угол, потолок)", this::fightMode);
    private final BooleanSetting onlyAimed = new BooleanSetting("Бить только при наведении", true,
            "Удар — только когда прицел на цели (как у человека). Выключи — будет бить при любом решении сети", () -> fightMode());
    private final BooleanSetting jumps = new BooleanSetting("Прыжки (криты)", true, "Прыгать, когда прыгал бы ты", () -> fightMode());
    private final ModeSetting movement = new ModeSetting(() -> fightMode(), "Движение", "Стрейф", "Стрейф", "Как я", "Нет");
    private final BooleanSetting waitCrit = new BooleanSetting("Ждать крит", true,
            "В воздухе не бьёт на подъёме, а ждёт падения — как при ручных критах", () -> fightMode() && jumps.get());
    private final SliderSetting human = new SliderSetting("Человечность", 0.6, 0, 1.5, 0.05, () -> fightMode());
    private final BooleanSetting hud = new BooleanSetting("Окно статуса", true);
    private final BooleanSetting reset = new BooleanSetting("Сбросить обучение", false, "Стереть всё, чему научилась сеть");
    private final BooleanSetting selfTrain = new BooleanSetting("Дообучение", false,
            "Аура дерётся сама (поставь Манекен) и дообучается на своих удачных критах", () -> fightMode());
    private final ctr.Shaytan.modules.setting.BindSetting lockKey = new ctr.Shaytan.modules.setting.BindSetting("Захват цели", org.lwjgl.glfw.GLFW.GLFW_KEY_Z,
            () -> fightMode());
    private final SliderSetting lockRange = new SliderSetting("Держать захват до, м", 16, 6, 48, 1, () -> fightMode());
    /** Захваченная цель: аура бьёт только её, пока она не умрёт, не исчезнет или не уйдёт дальше lockRange. */
    private Entity locked = null;
    final BooleanSetting writeDiary = new BooleanSetting("Дневник боя", true,
            "Пишет каждый тик боя в files/neuroaura_log.csv — по нему можно разобрать, как ты дерёшься, и подстроить ауру");

    public final Dragging drag = ShaytanClient.getInstance().createDrag(this, "NeuroAura", 10, 200);
    public final Dragging lockDrag = ShaytanClient.getInstance().createDrag(this, "NeuroLock", 300, 250);
    private float lockAnim = 0f;
    private long lockedAt = 0L;
    private Entity shownLock = null;

    // ----------------------------------------------------------- сеть и данные
    private static final int IN = 17, OUT = 6;
    private static final int MAX_SAMPLES = 30000, MIN_SAMPLES = 300;
    /** Сколько тиков перед ударом считаем "подводкой" к нему (≈0.8 сек). */
    private static final int WINDOW = 16;
    /** Сколько тиков ждём, пока сервер покажет, что удар прошёл. */
    private static final int CONFIRM_TICKS = 6;
    private static final float STRONG_HIT = 0.85f;
    private static final boolean[] BINARY = {false, false, true, true, false, false};
    private static final double[] OUT_WEIGHTS = {1.0, 1.0, 3.0, 2.0, 0.6, 0.6};
    private static final File FILE = new File(ctr.Shaytan.manager.IMinecraft.mc.runDirectory, "files" + File.separator + "neuroaura.dat");
    private static final int MAGIC = 0x4E415534; // "NAU4" — прицел как доля довода к цели (старые форматы не грузим)

    private NeuroNet net = newNet();
    private final float[][] xs = new float[MAX_SAMPLES][IN];
    private final float[][] ys = new float[MAX_SAMPLES][OUT];
    private int size = 0, head = 0;
    private boolean loaded = false, dirty = false;
    private long lastSave = 0;
    private double lossEma = Double.NaN;
    private double resYaw = 0.15, resPitch = 0.12; // разброс "доли довода" прицела
    private int recordedAttacks = 0, recordedJumps = 0, recordedCrits = 0;
    private long rejectedTicks = 0;
    private final Random rnd = new Random();

    // ---------------------------------------------------------------- запись
    private float[] pendingX;
    private float pendingYaw, pendingPitch, pendingErrYaw, pendingErrPitch;
    final NeuroDiary diary = new NeuroDiary();
    private boolean pendingOnGround;
    private Entity pendingTarget;
    private boolean attackedThisTick;
    private float attackCooldown;
    private boolean attackCrit;
    private int attackHurtBefore, attackTick;
    private float attackHealthBefore;
    private Entity attackTarget;
    private Entity lastAttacked;

    /** Один тик "подводки": ситуация + что ты сделал. */
    private static final class Sample {
        final float[] x, y;
        final int tick;

        Sample(float[] x, float[] y, int tick) {
            this.x = x;
            this.y = y;
            this.tick = tick;
        }
    }

    /** Удар, который ждёт подтверждения от сервера (у цели должен начаться hurtTime / упасть здоровье). */
    private static final class PendingHit {
        final Sample sample;
        final LivingEntity target;
        final int tick;
        final boolean crit;
        final float health;
        final int hurtBefore;

        PendingHit(Sample sample, LivingEntity target, int tick, boolean crit, int hurtBefore, float health) {
            this.sample = sample;
            this.target = target;
            this.tick = tick;
            this.crit = crit;
            this.hurtBefore = hurtBefore;
            this.health = health;
        }
    }

    private final ArrayDeque<Sample> window = new ArrayDeque<>();
    private final List<PendingHit> pendingHits = new ArrayList<>();
    private int tick, lastAttackTick = -1000;
    private float lastYaw, lastPitch, prevDYaw, prevDPitch;

    // ------------------------------------------------------------------ бой
    private Entity target;
    private float remYaw, remPitch;
    private int readyTicks = 0;
    /** Цель, по которой считается readyTicks: при смене цели счёт заново. */
    private Entity readyFor = null;
    private String lastDropReason = "";
    private long lastFrame;
    private String status = "";

    /** Решения сети по движению — применяются в EventKeyBoard (MixinKeyboardInput). */
    public static volatile boolean moveActive = false, jumpRequest = false;
    public static volatile float moveForward = 0, moveSideways = 0;

    public NeuroAura() {
        addSettings(mode, targets, range, fov, throughWalls, onlyAimed, jumps, waitCrit, movement, human, selfTrain, lockKey, lockRange, hud, writeDiary, reset);
    }

    /** Режим боя ("Hard" — старое значение из конфига, считается как "Бой"). */
    private boolean fightMode() {
        return mode.is("Бой") || mode.is("Hard");
    }

    int tickCount() {
        return tick;
    }

    private static NeuroNet newNet() {
        return new NeuroNet(IN, 32, 32, OUT, BINARY, 1337);
    }

    @Override
    protected void onEnable() {
        if (!loaded) loadModel();
        pendingX = null;
        pendingTarget = null;
        window.clear();
        pendingHits.clear();
        target = null;
        remYaw = remPitch = 0;
        if (mc.player != null) {
            lastYaw = mc.player.getYaw();
            lastPitch = mc.player.getPitch();
        }
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        releaseMovement();
        if (dirty) saveModel();
        diary.close();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;
        if (event instanceof EventUpdate) {
            onTick();
        } else if (event instanceof EventAttack e) {
            if (e.getAttacker() == mc.player) {
                attackedThisTick = true;
                lastAttacked = e.getTarget();
                attackTarget = e.getTarget();
                // HEAD attackEntity — кулдаун ещё не сброшен, это честная сила удара
                attackCooldown = mc.player.getAttackCooldownProgress(0.5f);
                attackCrit = isCritState();
                if (mode.is("Обучение")) diary.event(tick, "ты ударил: кулдаун " + String.format(java.util.Locale.US, "%.2f", attackCooldown)
                        + (attackCrit ? ", крит-позиция" : "") + (mc.player.isSprinting() ? ", бег" : ""));
                attackTick = tick;
                if (e.getTarget() instanceof LivingEntity l) {
                    attackHurtBefore = l.hurtTime;
                    attackHealthBefore = l.getHealth();
                }
                lastAttackTick = tick;
            }
        } else if (event instanceof ctr.Shaytan.events.impl.input.EventKey key) {
            int k = lockKey.getKey();
            if (k != 0 && k != -1 && key.key == k && mc.currentScreen == null) toggleLock();
        } else if (event instanceof EventKeyBoard k) {
            // движение и прыжки, которые решила сеть (WASD — только если ты сам их не жмёшь)
            if (moveActive && k.getMovementForward() == 0 && k.getMovementStrafe() == 0) {
                k.setMovementForward(moveForward);
                k.setMovementStrafe(moveSideways);
                if (moveForward > 0 && !critPrep) k.setSprint(true);
            }
            if (critPrep && fightMode()) {
                // W-tap: на тик без "вперёд" и без спринта — клиент перестаёт бежать сам
                if (k.getMovementForward() > 0) k.setMovementForward(0);
                k.setSprint(false);
            }
            if (jumpRequest) {
                k.setJump(true);
                jumpRequest = false;
            }
        } else if (event instanceof EventRender2D e) {
            applySmoothAim();
            if (hud.get() && mode.is("Обучение")) renderHud(e); // в бою — только плашка захвата, без лишних окон
            renderLockHud(e);
        }
    }

    private void onTick() {
        tick++;
        if (reset.get()) {
            reset.set(false);
            net = newNet();
            size = head = 0;
            lossEma = Double.NaN;
            recordedAttacks = recordedJumps = recordedCrits = 0;
            rejectedTicks = 0;
            window.clear();
            pendingHits.clear();
            dirty = true;
            saveModel();
            ClientManager.message(Formatting.YELLOW + "[NeuroAura] Обучение сброшено");
        }

        float yaw = mc.player.getYaw(), pitch = mc.player.getPitch();
        // как повернулась камера за прошлый тик — "инерция" руки, тоже признак для сети
        prevDYaw = MathHelper.wrapDegrees(yaw - lastYaw);
        prevDPitch = pitch - lastPitch;

        if (mode.is("Обучение")) {
            releaseMovement();
            record(yaw, pitch);
            if (size >= 64) {
                for (int i = 0; i < 3; i++) trainBatch(32);
            }
            if (dirty && System.currentTimeMillis() - lastSave > 120_000L) saveModel();
        } else {
            if (selfTrain.get()) {
                // запись — та же, что при ручном обучении, только "игрок" теперь сама аура;
                // в данные уходят только подводки к её удачным критам
                record(yaw, pitch);
                if (size >= 64) for (int i = 0; i < 2; i++) trainBatch(32);
                if (dirty && System.currentTimeMillis() - lastSave > 120_000L) saveModel();
            }
            fight();
        }

        lastYaw = mc.player.getYaw();
        lastPitch = mc.player.getPitch();
        attackedThisTick = false;
    }

    // ================================================================ обучение

    private void record(float yaw, float pitch) {
        // 1) закрыть пример прошлого тика: что ты сделал за этот тик
        if (pendingX != null) {
            String junk = junkReason(pendingTarget);
            if (junk != null) {
                // ешь / кидаешь перку / отвернулся / убегаешь — это не драка, рвём подводку целиком
                dropWindow(junk);
            } else {
                float[] y = new float[OUT];
                // прицел учим как "какую долю угла до цели ты довёл за тик": 0 — не трогал мышь, 1 — довёл ровно,
                // >1 — перелетел. Так сеть всегда ведёт к цели твоей скоростью, а не повторяет случайные рывки мыши
                float dYawT = MathHelper.wrapDegrees(yaw - pendingYaw), dPitchT = pitch - pendingPitch;
                y[0] = Math.abs(pendingErrYaw) > 1.5f ? (float) MathHelper.clamp(dYawT / pendingErrYaw, -0.4, 1.8) : Float.NaN;
                y[1] = Math.abs(pendingErrPitch) > 1.5f ? (float) MathHelper.clamp(dPitchT / pendingErrPitch, -0.4, 1.8) : Float.NaN;
                boolean strong = attackedThisTick && attackCooldown >= STRONG_HIT && attackTarget == pendingTarget;
                // слабый спам-клик учим как "здесь бить не надо" — сеть учится бить только в полный кулдаун
                y[2] = strong ? 1 : 0;
                boolean jumped = mc.player.input.playerInput.jump();
                y[3] = pendingOnGround ? (jumped ? 1 : 0) : Float.NaN; // прыжок имеет смысл только с земли
                y[4] = mc.player.input.movementForward;
                y[5] = mc.player.input.movementSideways;
                Sample s = new Sample(pendingX, y, tick);
                window.addLast(s);
                while (window.size() > WINDOW) window.removeFirst();
                if (strong && pendingTarget instanceof LivingEntity l) {
                    pendingHits.add(new PendingHit(s, l, attackTick, attackCrit, attackHurtBefore, attackHealthBefore));
                }
            }
        }
        pendingX = null;
        pendingTarget = null;
        confirmHits();

        if (mc.currentScreen != null || mc.player.isDead()) {
            status = "пауза";
            window.clear();
            return;
        }
        // 2) новая ситуация
        Entity t = trainingTarget();
        if (t == null) {
            status = "ищу бой…";
            window.clear();
            return;
        }
        String junk = junkReason(t);
        if (junk != null) {
            dropWindow(junk);
            return;
        }
        if (!status.startsWith("крит") && !status.startsWith("удар") || tick - lastAttackTick > 20) {
            status = "учусь: " + t.getName().getString() + " · окно " + window.size();
        }
        lastDropReason = "";
        pendingX = features(t);
        pendingTarget = t;
        pendingYaw = yaw;
        pendingPitch = pitch;
        double[] err = angleTo(t);
        pendingErrYaw = (float) err[0];
        pendingErrPitch = (float) err[1];
        pendingOnGround = mc.player.isOnGround();
        diary.tick(this, "учусь", t, (float) err[0], (float) err[1]);
    }

    private void dropWindow(String why) {
        if (!why.equals(lastDropReason) || !window.isEmpty()) diary.event(tick, "пропуск: " + why + " (выкинуто " + (1 + window.size()) + " тиков)");
        lastDropReason = why;
        rejectedTicks += 1 + window.size();
        window.clear();
        pendingHits.clear();
        status = "пропуск: " + why;
    }

    /**
     * Почему этот тик — не драка (null — тик полезный).
     * Отсекает всё, что раньше засоряло обучение: еду/зелья/щит, перки и любые не-оружия в руке,
     * отворот от цели (перка за спину, побег), отход от цели без ударов, полёт/транспорт.
     */
    private String junkReason(Entity t) {
        if (t == null || !t.isAlive()) return "нет цели";
        if (mc.player.isUsingItem() || AutoEat.eating) return "ешь/пьёшь";
        if (!isWeapon(mc.player.getMainHandStack())) return "не оружие в руке";
        if (mc.player.hasVehicle() || mc.player.isGliding() || mc.player.getAbilities().flying) return "не пешком";
        double[] a = angleTo(t);
        if (Math.abs(a[0]) > 70 || Math.abs(a[1]) > 60) return "отвернулся";
        // убегаешь: двигаешься от цели и давно не бил
        Vec3d v = mc.player.getVelocity();
        double dx = t.getX() - mc.player.getX(), dz = t.getZ() - mc.player.getZ();
        double d = Math.max(1e-4, Math.sqrt(dx * dx + dz * dz));
        double toward = (v.x * dx + v.z * dz) / d;
        if (toward < -0.08 && d > 3.2 && tick - lastAttackTick > 8) return "отход";
        return null;
    }

    private static boolean isWeapon(ItemStack s) {
        if (s.isEmpty()) return true; // кулаки — тоже драка
        var it = s.getItem();
        return it instanceof SwordItem || it instanceof AxeItem || it instanceof MaceItem || it instanceof TridentItem;
    }

    private boolean isCritState() {
        return mc.player.fallDistance > 0f && !mc.player.isOnGround() && !mc.player.isClimbing()
                && !mc.player.isTouchingWater() && !mc.player.hasStatusEffect(StatusEffects.BLINDNESS)
                && !mc.player.hasVehicle() && !mc.player.isSprinting() // в спринте сервер крит не засчитывает
                && mc.player.getAttackCooldownProgress(0.5f) > 0.9f;
    }

    /** Ждём, что удар реально прошёл — и только тогда отправляем подводку к нему в обучение. */
    private void confirmHits() {
        Iterator<PendingHit> it = pendingHits.iterator();
        while (it.hasNext()) {
            PendingHit h = it.next();
            int hurt = h.target.hurtTime;
            // hurtTime сам тикает вниз; если он выше, чем был бы без удара — удар прошёл
            int expected = Math.max(0, h.hurtBefore - (tick - h.tick));
            boolean landed = hurt > expected || h.target.getHealth() < h.health - 0.01f || h.target.isDead();
            if (landed) {
                commitUpTo(h);
                it.remove();
            } else if (tick - h.tick > CONFIRM_TICKS || h.target.isRemoved()) {
                h.sample.y[2] = 0; // удар не прошёл (щит / иммунитет) — это не "хороший момент"
                diary.event(tick, "удар не засчитан сервером (щит / неуязвимость)");
                it.remove();
            }
        }
    }

    private void commitUpTo(PendingHit h) {
        if (fightMode() && selfTrain.get() && !h.crit) {
            // дообучение: обычные удары ауры не учим — только то, что привело к криту
            while (!window.isEmpty() && window.peekFirst().tick <= h.sample.tick) window.removeFirst();
            return;
        }
        int copies = h.crit ? 2 : 1; // крит — то, ради чего всё затевалось: двойной вес
        int n = 0;
        while (!window.isEmpty() && window.peekFirst().tick <= h.sample.tick) {
            Sample s = window.removeFirst();
            for (int c = 0; c < copies; c++) add(s.x, s.y);
            n++;
            if (s.y[3] == 1f) recordedJumps++;
        }
        if (n == 0) return; // подводка уже ушла вместе с прошлым ударом
        recordedAttacks++;
        if (h.crit) recordedCrits++;
        diary.event(tick, (h.crit ? "КРИТ прошёл" : "удар прошёл") + " — в обучение " + n + " тиков подводки");
        status = (h.crit ? "крит записан" : "удар записан") + " · +" + n * copies;
    }

    /** С кем ты сейчас дерёшься: последняя ударенная цель, иначе ближайшая к прицелу. */
    private Entity trainingTarget() {
        double r = range.get().doubleValue();
        if (lastAttacked != null && tick - lastAttackTick < 60 && isValid(lastAttacked) && mc.player.distanceTo(lastAttacked) <= r) {
            return lastAttacked;
        }
        Entity best = null;
        double bestAngle = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!isValid(e) || mc.player.distanceTo(e) > r) continue;
            double angle = Math.abs(angleTo(e)[0]);
            if (angle > 60) continue;
            if (angle < bestAngle) {
                bestAngle = angle;
                best = e;
            }
        }
        return best;
    }

    private void add(float[] x, float[] y) {
        System.arraycopy(x, 0, xs[head], 0, IN);
        System.arraycopy(y, 0, ys[head], 0, OUT);
        head = (head + 1) % MAX_SAMPLES;
        size = Math.min(size + 1, MAX_SAMPLES);
        dirty = true;
    }

    private void trainBatch(int n) {
        double[][] bx = new double[n][IN], by = new double[n][OUT];
        for (int k = 0; k < n; k++) {
            int idx = rnd.nextInt(size);
            for (int i = 0; i < IN; i++) bx[k][i] = xs[idx][i];
            for (int i = 0; i < OUT; i++) by[k][i] = ys[idx][i];
        }
        double loss = net.train(bx, by, OUT_WEIGHTS);
        lossEma = Double.isNaN(lossEma) ? loss : lossEma * 0.98 + loss * 0.02;

        // разброс прицела: насколько ты сам "не точен" относительно предсказания — для человечности в бою
        double[] p = net.predict(bx[0]);
        // разброс твоей "доли довода" — насколько ты сам неровно ведёшь мышь (для человечности в бою)
        if (!Double.isNaN(by[0][0])) resYaw = MathHelper.clamp(resYaw * 0.995 + Math.abs(p[0] - by[0][0]) * 0.005, 0.02, 0.6);
        if (!Double.isNaN(by[0][1])) resPitch = MathHelper.clamp(resPitch * 0.995 + Math.abs(p[1] - by[0][1]) * 0.005, 0.02, 0.6);
    }

    // ==================================================================== бой

    private int targetStillTicks = 0;
    /**
     * Падаем под крит, но ещё бежим: удар в спринте в 1.21 не бывает критом. На один тик отпускаем "вперёд" —
     * клиент сам перестаёт бежать и сам отправляет это серверу (как W-tap у человека), бьём следующим тиком.
     * Раньше тут слался отдельный пакет "стоп спринт", а следом клиент слал такой же — двойной пакет флагал.
     */
    public static volatile boolean critPrep = false;

    private void fight() {
        critPrep = false;
        if (size < MIN_SAMPLES) {
            status = "мало обучения: " + size + "/" + MIN_SAMPLES;
            releaseMovement();
            return;
        }
        if (mc.currentScreen != null || mc.player.isDead() || AutoEat.eating || mc.player.isUsingItem()
                || !isWeapon(mc.player.getMainHandStack())) {
            status = "пауза";
            releaseMovement();
            return;
        }
        target = fightTarget();
        if (target == null) {
            status = "нет цели";
            releaseMovement();
            return;
        }
        status = (locked != null ? "захват: " : "бой: ") + target.getName().getString();

        // как вести мышь, когда бить, прыгать и двигаться — решает сеть, обученная на тебе
        double[] y = net.predict(toDouble(features(target)));
        double h = human.get().doubleValue();
        double lead = leadTicks();
        double[] err = aimAt(target, lead);
        double[] follow = angularVelocity(target, lead);
        double gy = MathHelper.clamp(y[0] + rnd.nextGaussian() * resYaw * h, 0.05, 1.3);
        double gp = MathHelper.clamp(y[1] + rnd.nextGaussian() * resPitch * h, 0.05, 1.3);
        double ay = Math.abs(err[0]);
        if (ay > 18) gy = Math.max(gy, Math.min(0.95, 0.5 + (ay - 18) / 70.0));
        if (Math.abs(err[1]) > 18) gp = Math.max(gp, 0.5);
        double box = Math.toDegrees(Math.atan2(target.getWidth() * 0.5, Math.max(0.5, err[2])));
        if (Math.abs(err[0]) < box * 0.5) gy *= 0.35;
        if (Math.abs(err[1]) < 6) gp *= 0.35;
        // ведение вслед за бегущей целью (прицел больше не отстаёт в сторону её бега), но только когда цель
        // уже почти в прицеле — издалека это давало перелёт и удары в пустоту
        double ff = ay < 25 ? 0.7 : 0.25;
        float dYaw = (float) MathHelper.clamp(follow[0] * ff + err[0] * gy, -40, 40);
        float dPitch = (float) MathHelper.clamp(follow[1] * 0.4 + err[1] * gp, -25, 25);
        remYaw = dYaw;
        remPitch = dPitch;
        diary.tick(this, "бой", target, (float) err[0], (float) err[1]);

        double tSpeed = Math.hypot(target.getX() - target.prevX, target.getZ() - target.prevZ);
        targetStillTicks = tSpeed < 0.03 ? targetStillTicks + 1 : 0;

        float cd = mc.player.getAttackCooldownProgress(0.5f);
        boolean ready = cd >= 0.9f;
        // "кулдаун давно готов" считаем только пока цель в досягаемости. Раньше счётчик копился, пока целей не было
        // вообще, и в начале серии аура думала, что ждёт слишком долго — била на взлёте без крита
        boolean inReach = err[2] <= mc.player.getEntityInteractionRange() + 0.3;
        if (target != readyFor) {
            readyFor = target;
            readyTicks = 0;
        }
        if (!ready || !inReach) readyTicks = 0;
        else readyTicks++;
        boolean onGround = mc.player.isOnGround();
        boolean canJump = jumps.get() && !mc.player.isTouchingWater() && !mc.player.isInLava() && !mc.player.isClimbing()
                && !mc.player.hasVehicle() && headroom();
        boolean airborne = !onGround && !mc.player.isTouchingWater() && !mc.player.isClimbing();
        boolean falling = airborne && mc.player.fallDistance > 0f && mc.player.getVelocity().y < 0;
        boolean rising = airborne && !falling;
        boolean escaping = err[2] > mc.player.getEntityInteractionRange() - 0.25 && targetAway(target);
        boolean want;
        if (falling) want = true;
        else if (rising) want = !jumps.get() || !waitCrit.get() || readyTicks > 20 || escaping; // на взлёте ждём падения
        // с земли — только если прыгнуть нельзя или цель уходит. Раньше сеть могла "разрешить" удар с земли (ты в
        // обучении часто так бил) — и после крита, приземлившись, аура била слабым ударом. Теперь сразу прыжок под крит
        // и не "добиваем" отлетающую от крита цель с земли — после отбрасывания она всегда "уходит"; лучше прыжок
        else want = !canJump || readyTicks > 20;
        if (ready && falling && mc.player.isSprinting() && !escaping) {
            critPrep = true; // сначала перестаём бежать, бьём следующим тиком — уже критом
            want = false;
        }
        if (ready && want && tick - lastAttackTick >= 2 && canHit(target)) {
            boolean crit = falling && !mc.player.isSprinting();
            diary.event(tick, "аура бьёт: кулдаун " + String.format(java.util.Locale.US, "%.2f", cd)
                    + (crit ? " (крит)" : rising ? " (на взлёте)" : onGround ? " (с земли)" : " (в спринте)") + ", сеть " + String.format(java.util.Locale.US, "%.2f", y[2]));
            mc.interactionManager.attackEntity(mc.player, target);
            mc.player.swingHand(Hand.MAIN_HAND);
            readyTicks = 0;
            lastAttackTick = tick;
        }

        // прыжок под крит: оттолкнуться так, чтобы на падении кулдаун уже был полный
        float perTick = mc.player.getAttackCooldownProgressPerTick();
        float ticksLeft = (1f - cd) * perTick;
        boolean critJump = onGround && canJump && err[2] < 4.0 && ticksLeft <= 9f;
        jumpRequest = jumps.get() && onGround && (critJump || rnd.nextDouble() < y[3] * 0.3);

        if (movement.is("Стрейф") && targetStillTicks > 6 && !escaping) {
            // цель стоит — стрейф только мешает: встаём на дистанцию крита и пробиваем с места
            moveSideways = 0;
            moveForward = err[2] > 2.85 ? 1 : err[2] < 2.0 ? -1 : 0;
            moveActive = true;
        } else if (movement.is("Стрейф")) {
            strafe(target, err[2]);
        } else if (movement.is("Как я")) {
            moveForward = y[4] > 0.35 ? 1 : y[4] < -0.35 ? -1 : 0;
            moveSideways = y[5] > 0.35 ? 1 : y[5] < -0.35 ? -1 : 0;
            moveActive = true;
        } else {
            moveActive = false;
        }
    }

    private int strafeDir = 1, strafeTimer = 0, stuckTicks = 0;

    /**
     * Стрейф как у манекена: кружим вокруг цели на дистанции крита (~2.7 м), меняем сторону раз в 0.5–1.5 сек,
     * сразу разворачиваемся, если упёрлись в стену, перестали двигаться или впереди обрыв/лава.
     */
    private void strafe(Entity t, double dist) {
        // кружим чуть ближе края досягаемости: при круговом стрейфе радиус "уплывает" наружу, поэтому подтягиваемся раньше
        double want = 2.45;
        moveForward = dist > want + 0.25 ? 1 : dist < want - 0.9 ? -1 : 0;
        if (--strafeTimer <= 0) {
            strafeTimer = 10 + rnd.nextInt(20);
            if (rnd.nextFloat() < 0.75f) strafeDir = -strafeDir;
        }
        boolean blocked = mc.player.horizontalCollision;
        if (mc.player.isOnGround() && mc.player.getVelocity().horizontalLengthSquared() < 0.0009) stuckTicks++;
        else stuckTicks = 0;
        if (blocked || stuckTicks > 3 || dangerAhead(strafeDir)) {
            strafeDir = -strafeDir;
            strafeTimer = 12 + rnd.nextInt(14);
            stuckTicks = 0;
        }
        moveSideways = strafeDir;
        moveActive = true;
    }

    /** Над головой свободно — можно прыгнуть под крит. */
    private boolean headroom() {
        BlockPos above = BlockPos.ofFloored(mc.player.getX(), mc.player.getY() + mc.player.getHeight() + 0.3, mc.player.getZ());
        return mc.world.getBlockState(above).getCollisionShape(mc.world, above).isEmpty();
    }

    /** Впереди по ходу стрейфа нет пола (обрыв) или лава — туда не идём. */
    private boolean dangerAhead(int dir) {
        double yaw = Math.toRadians(mc.player.getYaw());
        // влево в игре — это +strafe; вектор "влево" от взгляда
        double lx = Math.cos(yaw) * dir, lz = Math.sin(yaw) * dir;
        BlockPos ahead = BlockPos.ofFloored(mc.player.getX() + lx * 0.9, mc.player.getY() - 0.5, mc.player.getZ() + lz * 0.9);
        var w = mc.world;
        if (w.getFluidState(ahead).isIn(FluidTags.LAVA) || w.getFluidState(ahead.up()).isIn(FluidTags.LAVA)) return true;
        for (int dy = 0; dy < 3; dy++) {
            if (!w.getBlockState(ahead.down(dy)).getCollisionShape(w, ahead.down(dy)).isEmpty()) return false;
        }
        return true;
    }

    /** Z: захватить того, на кого смотришь (или ближайшего к прицелу), повторно — отпустить. */
    private void toggleLock() {
        if (locked != null) {
            notify("Захват снят");
            locked = null;
            ctr.Shaytan.modules.misc.ClientSounds.play(ctr.Shaytan.modules.misc.ClientSounds.LOCK, "unlock.wav");
            return;
        }
        Entity pick = null;
        if (mc.targetedEntity != null && isValid(mc.targetedEntity)) pick = mc.targetedEntity;
        if (pick == null) {
            double best = Double.MAX_VALUE;
            for (Entity e : mc.world.getEntities()) {
                if (!isValid(e) || mc.player.distanceTo(e) > lockRange.get().doubleValue()) continue;
                double[] a = angleTo(e);
                double off = Math.hypot(a[0], a[1]);
                if (off > 25) continue;
                double score = off + a[2] * 0.5;
                if (score < best) {
                    best = score;
                    pick = e;
                }
            }
        }
        if (pick == null) {
            notify("Не на кого — наведись на цель");
            return;
        }
        locked = pick;
        target = pick;
        lockedAt = System.currentTimeMillis();
        notify("Цель: " + pick.getName().getString());
        ctr.Shaytan.modules.misc.ClientSounds.play(ctr.Shaytan.modules.misc.ClientSounds.LOCK, "lock.wav");
    }

    private void notify(String text) {
        try {
            ctr.Shaytan.manager.Manager.NOTIFICATION_MANAGER.add(ctr.Shaytan.manager.notificationManager.NotificationType.INFO, "NeuroAura", text, 2);
        } catch (Throwable ignored) {
        }
    }

    /** Захват держится, пока цель жива, существует и не дальше lockRange. */
    private void checkLock() {
        if (locked == null) return;
        String why = null;
        if (locked.isRemoved()) why = "цель исчезла";
        else if (!locked.isAlive() || (locked instanceof LivingEntity l && l.isDead())) why = "цель убита";
        else if (mc.player.distanceTo(locked) > lockRange.get().doubleValue()) why = "цель ушла";
        if (why != null) {
            notify("Захват снят: " + why);
            locked = null;
            target = null;
        }
    }

    private Entity fightTarget() {
        checkLock();
        if (locked != null) return locked; // захват: только эта цель, догоняем её стрейфом
        double r = range.get().doubleValue();
        double maxAngle = fov.get().doubleValue() / 2.0;
        if (target != null && isValid(target) && mc.player.distanceTo(target) <= r) return target; // не скачем между целями
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!isValid(e)) continue;
            double d = mc.player.distanceTo(e);
            if (d > r) continue;
            double angle = Math.abs(angleTo(e)[0]);
            if (angle > maxAngle) continue;
            double score = angle + d * 10;
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    /** Луч прицела попадает в хитбокс цели в пределах досягаемости и не упирается в блок. */
    private boolean canHit(Entity t) {
        double reach = mc.player.getEntityInteractionRange();
        Vec3d eye = mc.player.getEyePos();
        Box box = t.getBoundingBox().expand(t.getTargetingMargin());
        if (!onlyAimed.get()) {
            Vec3d closest = new Vec3d(MathHelper.clamp(eye.x, box.minX, box.maxX), MathHelper.clamp(eye.y, box.minY, box.maxY),
                    MathHelper.clamp(eye.z, box.minZ, box.maxZ));
            if (eye.distanceTo(closest) > reach) return false;
            if (throughWalls.get()) return true;
            // без "сквозь блоки": хоть одна из точек тела (центр, голова, ближайшая) должна быть видна
            for (Vec3d pt : new Vec3d[]{closest, box.getCenter(), new Vec3d(box.getCenter().x, box.maxY - 0.1, box.getCenter().z)}) {
                HitResult bl = mc.world.raycast(new RaycastContext(eye, pt, RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE, mc.player));
                if (bl == null || bl.getType() == HitResult.Type.MISS) return true;
            }
            return false;
        }
        Vec3d end = eye.add(mc.player.getRotationVec(1f).multiply(reach));
        var hit = box.raycast(eye, end);
        if (hit.isEmpty()) return false;
        if (throughWalls.get()) return true;
        HitResult block = mc.world.raycast(new RaycastContext(eye, hit.get(), RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, mc.player));
        return block == null || block.getType() == HitResult.Type.MISS;
    }

    /** Плавно доводим прицел между тиками, чтобы камера не дёргалась 20 раз в секунду. */
    private void applySmoothAim() {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        if (!fightMode() || (Math.abs(remYaw) < 0.01f && Math.abs(remPitch) < 0.01f)) return;
        if (mc.currentScreen != null) {
            remYaw = remPitch = 0;
            return;
        }
        float k = 1f - (float) Math.exp(-dt * 30f);
        // мышь двигает камеру шагами, кратными чувствительности; "дробные" повороты античиты (Matrix, Vulcan,
        // Grim-аддоны) ловят как аим — поэтому округляем каждый шаг до этого шага, остаток уходит в следующий кадр
        double sens = mc.options.getMouseSensitivity().getValue();
        double f = sens * 0.6 + 0.2;
        float gcd = (float) (f * f * f * 8.0 * 0.15);
        float ay = Math.round(remYaw * k / gcd) * gcd, ap = Math.round(remPitch * k / gcd) * gcd;
        if (ay == 0f && Math.abs(remYaw) >= gcd) ay = Math.signum(remYaw) * gcd;
        if (ap == 0f && Math.abs(remPitch) >= gcd) ap = Math.signum(remPitch) * gcd;
        remYaw -= ay;
        remPitch -= ap;
        if (Math.abs(remYaw) < gcd) remYaw = 0f;
        if (Math.abs(remPitch) < gcd) remPitch = 0f;
        mc.player.setYaw(mc.player.getYaw() + ay);
        mc.player.setPitch(MathHelper.clamp(mc.player.getPitch() + ap, -90, 90));
    }

    private void releaseMovement() {
        critPrep = false;
        moveActive = false;
        jumpRequest = false;
        moveForward = moveSideways = 0;
    }

    // ================================================================ признаки

    private boolean isValid(Entity e) {
        if (!(e instanceof LivingEntity l) || e == mc.player || !l.isAlive()) return false;
        if (TrainingDummy.isDummy(e)) return targets.get("Манекен");
        if (e instanceof PlayerEntity p) {
            if (!targets.get("Игроки") || p.isSpectator()) return false;
            return Manager.FRIEND_MANAGER == null || !Manager.FRIEND_MANAGER.isFriend(p.getName().getString());
        }
        return e instanceof Monster && targets.get("Мобы");
    }

    /**
     * Куда целиться в бою: позиция цели с упреждением на lead тиков, а по высоте — ближайшая к глазам
     * точка хитбокса (меньше дёрганий по вертикали, луч всегда попадает в тело). {yaw, pitch, дистанция}.
     */
    private double[] aimAt(Entity e, double lead) {
        Vec3d eye = mc.player.getEyePos();
        double vx = MathHelper.clamp(e.getX() - e.prevX, -0.8, 0.8), vz = MathHelper.clamp(e.getZ() - e.prevZ, -0.8, 0.8);
        double ax = e.getX() + vx * lead, az = e.getZ() + vz * lead;
        double ay = MathHelper.clamp(eye.y, e.getY() + e.getHeight() * 0.25, e.getY() + e.getHeight() * 0.85);
        double dx = ax - eye.x, dy = ay - eye.y, dz = az - eye.z;
        double hd = Math.sqrt(dx * dx + dz * dz);
        double yawTo = Math.toDegrees(Math.atan2(dz, dx)) - 90;
        double pitchTo = -Math.toDegrees(Math.atan2(dy, hd));
        return new double[]{MathHelper.wrapDegrees(yawTo - mc.player.getYaw()), pitchTo - mc.player.getPitch(), Math.sqrt(hd * hd + dy * dy)};
    }

    /** Тиков упреждения: 1 + полпинга (не больше 3 — большое упреждение раскачивало прицел мимо цели). */
    private double leadTicks() {
        int ping = 0;
        try {
            var e = mc.getNetworkHandler() == null ? null : mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
            if (e != null) ping = e.getLatency();
        } catch (Throwable ignored) {
        }
        return MathHelper.clamp(1.0 + ping / 100.0, 1.0, 3.0);
    }

    /** На сколько градусов за тик смещается точка прицела из-за движения цели и нас самих. {yaw, pitch}. */
    private double[] angularVelocity(Entity e, double lead) {
        Vec3d eye = mc.player.getEyePos();
        Vec3d me = mc.player.getVelocity();
        double vx = MathHelper.clamp(e.getX() - e.prevX, -0.8, 0.8), vy = MathHelper.clamp(e.getY() - e.prevY, -0.8, 0.8),
                vz = MathHelper.clamp(e.getZ() - e.prevZ, -0.8, 0.8);
        double ty = e.getY() + e.getHeight() * 0.6;
        double[] a0 = anglesFrom(eye, e.getX() + vx * lead, ty + vy * lead, e.getZ() + vz * lead);
        double[] a1 = anglesFrom(eye.add(me.x, 0, me.z), e.getX() + vx * (lead + 1), ty + vy * (lead + 1), e.getZ() + vz * (lead + 1));
        return new double[]{MathHelper.clamp(MathHelper.wrapDegrees(a1[0] - a0[0]), -20, 20), MathHelper.clamp(a1[1] - a0[1], -10, 10)};
    }

    private static double[] anglesFrom(Vec3d eye, double x, double y, double z) {
        double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
        double hd = Math.sqrt(dx * dx + dz * dz);
        return new double[]{Math.toDegrees(Math.atan2(dz, dx)) - 90, -Math.toDegrees(Math.atan2(dy, hd))};
    }

    /** Цель удаляется от нас. */
    private boolean targetAway(Entity t) {
        double fx = t.getX() - mc.player.getX(), fz = t.getZ() - mc.player.getZ();
        double l = Math.max(1e-4, Math.hypot(fx, fz));
        return ((t.getX() - t.prevX) * fx + (t.getZ() - t.prevZ) * fz) / l > 0.05;
    }

    /** {ошибка по yaw, ошибка по pitch, дистанция} до точки на теле цели. */
    private double[] angleTo(Entity e) {
        Vec3d eye = mc.player.getEyePos();
        Vec3d aim = e.getPos().add(0, e.getHeight() * 0.75, 0);
        double dx = aim.x - eye.x, dy = aim.y - eye.y, dz = aim.z - eye.z;
        double hd = Math.sqrt(dx * dx + dz * dz);
        double yawTo = Math.toDegrees(Math.atan2(dz, dx)) - 90;
        double pitchTo = -Math.toDegrees(Math.atan2(dy, hd));
        return new double[]{MathHelper.wrapDegrees(yawTo - mc.player.getYaw()), pitchTo - mc.player.getPitch(), Math.sqrt(hd * hd + dy * dy)};
    }

    private float[] features(Entity t) {
        double[] a = angleTo(t);
        Vec3d me = mc.player.getPos();
        double fx = t.getX() - me.x, fz = t.getZ() - me.z;
        double fl = Math.max(1e-4, Math.sqrt(fx * fx + fz * fz));
        fx /= fl;
        fz /= fl;
        double tvx = t.getX() - t.prevX, tvz = t.getZ() - t.prevZ;
        double tvF = tvx * fx + tvz * fz;        // цель приближается / убегает
        double tvL = tvx * -fz + tvz * fx;       // цель стрейфит вбок
        Vec3d v = mc.player.getVelocity();

        float[] x = new float[IN];
        x[0] = (float) (a[0] / 180.0);
        x[1] = (float) (a[1] / 90.0);
        x[2] = (float) (Math.min(a[2], 8) / 8.0);
        x[3] = (float) MathHelper.clamp(tvF * 4, -3, 3);
        x[4] = (float) MathHelper.clamp(tvL * 4, -3, 3);
        x[5] = (float) MathHelper.clamp(v.y * 2, -3, 3);
        x[6] = mc.player.isOnGround() ? 1 : 0;
        x[7] = Math.min(mc.player.fallDistance, 3f) / 3f;
        x[8] = mc.player.getAttackCooldownProgress(0.5f);
        x[9] = Math.min(tick - lastAttackTick, 40) / 40f;
        x[10] = t instanceof LivingEntity l ? l.hurtTime / 10f : 0;
        x[11] = (float) MathHelper.clamp(v.horizontalLength() * 4, 0, 3);
        x[12] = (float) MathHelper.clamp(prevDYaw / 30.0, -2, 2);
        x[13] = (float) MathHelper.clamp(prevDPitch / 30.0, -2, 2);
        x[14] = mc.player.isSprinting() ? 1 : 0;
        x[15] = (float) MathHelper.clamp(a[0] / 15.0, -3, 3); // точная доводка рядом с целью
        x[16] = (float) MathHelper.clamp(a[1] / 15.0, -3, 3);
        return x;
    }

    private static double[] toDouble(float[] f) {
        double[] d = new double[f.length];
        for (int i = 0; i < f.length; i++) d[i] = f[i];
        return d;
    }

    // ======================================================================= HUD

    /**
     * Захват цели — одна компактная плашка в общем стиле HUD: "Цель <ник> захвачена · 4.2 м".
     * Подробности (голова, здоровье) показывает TargetHUD — второй "таргет-худ" не нужен.
     */
    private void renderLockHud(EventRender2D e) {
        boolean show = locked != null || mc.currentScreen instanceof ChatScreen && fightMode();
        if (locked != null) shownLock = locked;
        lockAnim += ((show ? 1f : 0f) - lockAnim) * Math.min(1f, 0.016f * 14f);
        if (lockAnim < 0.02f) return;
        RenderFonts f = FontUtils.sf_medium[13];
        if (f == null) return;
        Entity t = shownLock;
        String text;
        if (t == null) {
            text = "Захват: нажми " + lockKeyName() + " на цели";
        } else {
            String name = t.getName().getString();
            if (name.length() > 16) name = name.substring(0, 16) + "…";
            text = "Цель " + name + " захвачена · " + String.format(java.util.Locale.US, "%.1f м", mc.player.distanceTo(t));
        }
        float w = f.getWidth(text) + 30, h = 18;
        lockDrag.setWidth(w);
        lockDrag.setHeight(h);
        MatrixStack m = e.getDrawContext().getMatrices();
        drag(lockDrag, m, () -> {
            float x = lockDrag.getX(), y = lockDrag.getY();
            float a = lockAnim * lockAnim * (3f - 2f * lockAnim);
            int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
            ctr.Shaytan.util.render.HudStyle.pill(m, x, y, w, h, a);
            // точка-индикатор: цвет темы, пульсирует, пока захват держится
            float pulse = 0.6f + 0.4f * MathHelper.sin((System.currentTimeMillis() % 100000L) / 1000f * 5f);
            int dot = ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.35f) | 0xFF000000;
            RenderUtil.drawRoundedRect(m, x + 9, y + h / 2f - 2.5f, 5, 5, 2.5f, ColorUtil.applyAlpha(dot, (t == null ? 0.5f : pulse) * a));
            f.drawLeftAligned(m, text, x + 19, y + (h - f.getHeight()) / 2f + 0.5f, ColorUtil.applyAlpha(ctr.Shaytan.util.render.HudStyle.TEXT, a));
        });
    }

    private void drag(Dragging d, MatrixStack m, Runnable body) {
        d.begin(m);
        try {
            body.run();
        } finally {
            d.end(m);
        }
    }

    private String lockKeyName() {
        int k = lockKey.getKey();
        try {
            return InputUtil.fromKeyCode(k, 0).getLocalizedText().getString().toUpperCase(java.util.Locale.ROOT);
        } catch (Throwable ex) {
            return "Z";
        }
    }

    private float hudRing = 0f;

    /**
     * Статус обучения — компактная плашка в общем стиле HUD (только в режиме "Обучение"):
     * прогресс набора примеров, сами примеры и ошибка сети.
     */
    private void renderHud(EventRender2D e) {
        RenderFonts f = FontUtils.sf_medium[13], b = FontUtils.sf_bold[13];
        if (f == null || b == null) return;
        float goal = Math.min(1f, size / (float) MIN_SAMPLES);
        hudRing += (goal - hudRing) * 0.12f;
        String err = Double.isNaN(lossEma) ? "—" : String.format(java.util.Locale.US, "%.3f", lossEma);
        String title = "NeuroAura";
        String info = Math.round(hudRing * 100f) + "%  ·  " + size + " прим.  ·  ошибка " + err;
        float w = 10 + b.getWidth(title) + 8 + f.getWidth(info) + 12, h = 22;
        drag.setWidth(w);
        drag.setHeight(h);
        MatrixStack m = e.getDrawContext().getMatrices();
        drag.begin(m);
        try {
            float x = drag.getX(), y = drag.getY();
            int c1 = ColorUtil.getColorStyle(30) | 0xFF000000, c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
            ctr.Shaytan.util.render.HudStyle.pill(m, x, y, w, h, 1f);
            b.drawLeftAligned(m, title, x + 10, y + 5f, ctr.Shaytan.util.render.HudStyle.TEXT);
            f.drawLeftAligned(m, info, x + 10 + b.getWidth(title) + 8, y + 5.5f, ctr.Shaytan.util.render.HudStyle.MUTED);
            // тонкая полоса прогресса по низу плашки
            float bw = w - 20;
            RenderUtil.drawRoundedRect(m, x + 10, y + h - 4f, bw, 1.5f, 0.75f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
            if (hudRing > 0.01f) RenderUtil.rectRGB(m, x + 10, y + h - 4f, Math.max(2f, bw * hudRing), 1.5f, 0.75f, c1, c1, c2, c2);
        } finally {
            drag.end(m);
        }
    }

    // ================================================================ файл

    private void saveModel() {
        try {
            FILE.getParentFile().mkdirs();
            try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FILE)))) {
                o.writeInt(MAGIC);
                o.writeInt(IN);
                o.writeInt(OUT);
                net.write(o);
                o.writeDouble(resYaw);
                o.writeDouble(resPitch);
                o.writeInt(recordedAttacks);
                o.writeInt(recordedJumps);
                o.writeInt(recordedCrits);
                o.writeLong(rejectedTicks);
                o.writeInt(size);
                // от старых к новым
                int start = size < MAX_SAMPLES ? 0 : head;
                for (int k = 0; k < size; k++) {
                    int idx = (start + k) % MAX_SAMPLES;
                    for (float f : xs[idx]) o.writeFloat(f);
                    for (float f : ys[idx]) o.writeFloat(f);
                }
            }
            dirty = false;
            lastSave = System.currentTimeMillis();
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    private static boolean isCurrentFormat() {
        try (DataInputStream i = new DataInputStream(new FileInputStream(FILE))) {
            return i.readInt() == MAGIC;
        } catch (IOException e) {
            return false;
        }
    }

    private void loadModel() {
        loaded = true;
        lastSave = System.currentTimeMillis();
        if (!FILE.exists()) return;
        if (!isCurrentFormat()) {
            // старое обучение писало всё подряд (еду, перки, побеги) — откладываем его, учимся заново чисто
            File old = new File(FILE.getParentFile(), "neuroaura_old.dat");
            old.delete();
            if (FILE.renameTo(old)) {
                ClientManager.message(Formatting.YELLOW + "[NeuroAura] Старое обучение с мусором отложено в neuroaura_old.dat — учимся заново только на удачных ударах");
            }
            return;
        }
        try (DataInputStream i = new DataInputStream(new BufferedInputStream(new FileInputStream(FILE)))) {
            if (i.readInt() != MAGIC || i.readInt() != IN || i.readInt() != OUT) return;
            NeuroNet n = newNet();
            if (!n.read(i)) return;
            net = n;
            resYaw = i.readDouble();
            resPitch = i.readDouble();
            recordedAttacks = i.readInt();
            recordedJumps = i.readInt();
            recordedCrits = i.readInt();
            rejectedTicks = i.readLong();
            int count = Math.min(i.readInt(), MAX_SAMPLES);
            size = head = 0;
            for (int k = 0; k < count; k++) {
                float[] x = new float[IN], y = new float[OUT];
                for (int j = 0; j < IN; j++) x[j] = i.readFloat();
                for (int j = 0; j < OUT; j++) y[j] = i.readFloat();
                add(x, y);
            }
            dirty = false;
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }
}
