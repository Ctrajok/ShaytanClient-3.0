package ctr.Shaytan.modules.player;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKeyBoard;
import ctr.Shaytan.events.impl.move.EventMotion;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;
import net.minecraft.block.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Scaffold.
 *
 * "Умный" (по умолчанию) — управление всегда твоё: камера не крутится, WASD никто не подменяет. Модуль вмешивается
 * только у самого края обрыва, когда следующий шаг (по твоему вводу и инерции, на 1–2 тика вперёд) оставит тебя без
 * опоры:
 *  - приседает у края (ванильный шифт не даёт сорваться), пока блок не встал;
 *  - как только из глаз видна боковая грань края, ставит блок туда, куда ты идёшь: в пакете движения этого тика
 *    сервер получает поворот на грань, а сам клик уходит в начале следующего тика — после поворота, как у человека.
 *    В этот единственный тик клавиши движения отпущены, поэтому движение не зависит от поворота и сервер (Grim
 *    сверяет ввод из пакета PlayerInput с поворотом) не видит рассинхрона;
 *  - блок встал — шифт отпускается, ты идёшь дальше. Свернул вбок, перестроился, пошёл по диагонали — блоки встают
 *    туда, куда ты реально шагаешь, ничего не "выпрямляется".
 * Мелкие ступеньки (ниже "Высоты обрыва") не трогаем — спускаться с горки можно. Прыжок на ходу держит высоту моста,
 * пробел на месте — столб.
 *
 * "Быстрый" — прежний: ставит под ноги и по ходу движения сразу, несколько блоков за тик.
 */
@FunctionAnnotation(name = "Scaffold", desc = "Ставит блоки у края, когда шагаешь в пустоту — управление остаётся твоим", type = Type.Player,
        keywords = {"скаффолд", "мост", "блоки", "bridge", "край", "обрыв"})
public class Scaffold extends Function {

    private final ModeSetting placeMode = new ModeSetting("Режим", "Умный", "Умный", "Быстрый");
    private final SliderSetting cliff = new SliderSetting("Высота обрыва", 2, 1, 5, 1, () -> placeMode.is("Умный"));
    private final BooleanSetting edgeSneak = new BooleanSetting("Шифт у края", true,
            "Пока блок не встал — присесть у края, чтобы не сорваться", () -> placeMode.is("Умный"));
    private final BooleanSetting keepY = new BooleanSetting("Держать высоту", true,
            "Прыгаешь на ходу — мост остаётся на той же высоте", () -> placeMode.is("Умный"));
    private final BooleanSetting tower = new BooleanSetting("Столб на пробел", true,
            "Пробел без движения — столб под собой", () -> placeMode.is("Умный"));
    private final BooleanSetting rotate = new BooleanSetting("Ротация", true, "Смотреть на место установки (только для сервера, камера не дёргается)",
            () -> placeMode.is("Быстрый"));
    private final BooleanSetting swapBack = new BooleanSetting("Вернуть слот", true, "После моста вернуть в руку прежний предмет");
    private final SliderSetting ahead = new SliderSetting("Упреждение", 1, 0, 3, 1, () -> placeMode.is("Быстрый"));
    private final SliderSetting perTick = new SliderSetting("Блоков за тик", 2, 1, 4, 1, () -> placeMode.is("Быстрый"));
    private final BooleanSetting counter = new BooleanSetting("Счётчик блоков", true, "Сколько блоков осталось — под прицелом");

    private static final Direction[] SIDES = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP};
    private static final double REACH = 4.5;

    public final ctr.Shaytan.manager.dragManager.Dragging counterDrag = ctr.Shaytan.ShaytanClient.getInstance().createDrag(this, "ScaffoldCounter", 400, 270);

    public Scaffold() {
        addSettings(placeMode, cliff, edgeSneak, keepY, tower, rotate, swapBack, ahead, perTick, counter);
    }

    @Override
    public void onEvent(Event event) {
        boolean smart = placeMode.is("Умный");
        if (event instanceof EventUpdate) {
            tick++;
            if (smart) smartPreTick();
            else {
                pending = null;
                wantPlace = false;
                restoreSlot(false);
            }
        } else if (event instanceof EventKeyBoard kb) {
            if (smart) smartInput(kb);
        } else if (event instanceof EventMotion motion) {
            if (smart) smartMotion(motion);
            else onMotion(motion);
        } else if (event instanceof EventRender2D render && counter.get()) {
            onRender(render);
        }
    }

    @Override
    protected void onDisable() {
        rotTicks = 0;
        pending = null;
        wantPlace = false;
        restoreSlot(true);
        failures.clear();
        super.onDisable();
    }

    // ================================================================== "Умный": помощь только у края

    private int tick = 0;
    /** Сырой ввод игрока этого тика. */
    private float rawF, rawS;
    private boolean rawJump;
    /** В этом тике клавиши движения отпущены ради установки — в пакете движения можно повернуться на грань. */
    private boolean wantPlace = false;
    private List<BlockPos> wantTargets = List.of();
    /** Установка, поворот на которую уже ушёл серверу; клик — в начале следующего тика. */
    private BlockHitResult pending;
    private BlockPos pendingTarget;
    private float spoofYaw, spoofPitch;
    /** Слот до начала моста (вернём, когда мост закончится). */
    private int prevSlot = -1;
    private int idleTicks = 0;
    /** Высота ног на последней земле — для "Держать высоту". */
    private double groundY = Double.NaN;
    /** Неудачные клики по клетке: после трёх — пропускаем её на секунду, чтобы не долбить сервер. */
    private final Map<BlockPos, int[]> failures = new HashMap<>();
    private final Random rnd = new Random();

    private boolean eligible() {
        var p = mc.player;
        if (p == null || mc.world == null || mc.interactionManager == null || mc.currentScreen != null) return false;
        return !p.getAbilities().flying && !p.isSpectator() && !p.hasVehicle() && !p.isGliding() && !p.isClimbing()
                && !p.isTouchingWater() && !p.isInLava();
    }

    private void smartPreTick() {
        if (mc.player == null || mc.world == null) {
            pending = null;
            return;
        }
        if (mc.player.isOnGround()) groundY = mc.player.getY();
        if (pending != null) executePending();
        if (++idleTicks > 14) restoreSlot(false);
        if ((tick & 63) == 0) failures.values().removeIf(f -> f[1] < tick);
    }

    /** Клик по грани, поворот на которую сервер получил в прошлом тике. Позиция с тех пор не менялась. */
    private void executePending() {
        BlockHitResult hit = pending;
        BlockPos target = pendingTarget;
        pending = null;
        if (!eligible() || !needsBlock(target)) return;
        var p = mc.player;
        if (p.getBoundingBox().intersects(new Box(target))) return;
        if (!mc.world.canPlace(Blocks.STONE.getDefaultState(), target, ShapeContext.absent())) return;
        int slot = findBlockSlot();
        if (slot < 0) return;
        selectSlot(slot);
        // луч из глаз с тем поворотом, что видел сервер, должен попасть ровно в эту грань
        BlockHitResult ray = raycast(p.getEyePos(), spoofYaw, spoofPitch);
        if (ray == null || !ray.getBlockPos().equals(hit.getBlockPos()) || ray.getSide() != hit.getSide()) {
            fail(target);
            return;
        }
        ActionResult r = mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, ray);
        if (r.isAccepted()) {
            p.swingHand(Hand.MAIN_HAND);
            failures.remove(target);
            idleTicks = 0;
        } else {
            fail(target);
        }
    }

    private void fail(BlockPos target) {
        int[] f = failures.computeIfAbsent(target.toImmutable(), k -> new int[2]);
        if (++f[0] >= 3) {
            f[0] = 0;
            f[1] = tick + 20;
        }
    }

    private boolean skipped(BlockPos pos) {
        int[] f = failures.get(pos);
        return f != null && f[1] > tick;
    }

    /** Ввод этого тика (из KeyboardInput): шифт у края и "пустой" тик под установку. */
    private void smartInput(EventKeyBoard kb) {
        rawF = kb.getMovementForward();
        rawS = kb.getMovementStrafe();
        rawJump = kb.isJump();
        wantPlace = false;
        if (!eligible()) return;
        Plan plan = plan();
        if (plan == null) return;
        idleTicks = 0;
        if (plan.holdStill) {
            kb.setMovementForward(0f);
            kb.setMovementStrafe(0f);
        }
        if (plan.sneak && edgeSneak.get()) kb.setSneak(true);
        if (plan.targets.isEmpty() || pending != null || findBlockSlot() < 0) return;
        // грань уже видна из глаз — этот тик без клавиш движения: тогда поворот в пакете не влияет на движение
        if (bestPlacement(plan.targets, mc.player.getEyePos()) == null) return;
        kb.setMovementForward(0f);
        kb.setMovementStrafe(0f);
        kb.setSprint(false);
        mc.player.setSprinting(false);
        wantPlace = true;
        wantTargets = plan.targets;
    }

    /** Пакет движения этого тика: позиция уже новая — точный поворот на грань. */
    private void smartMotion(EventMotion motion) {
        if (!wantPlace) return;
        wantPlace = false;
        if (pending != null || !eligible()) return;
        Placement pl = bestPlacement(wantTargets, mc.player.getEyePos());
        if (pl == null) return;
        int slot = findBlockSlot();
        if (slot < 0) return;
        selectSlot(slot);
        motion.setYaw(pl.yaw);
        motion.setPitch(pl.pitch);
        spoofYaw = pl.yaw;
        spoofPitch = pl.pitch;
        pending = pl.hit;
        pendingTarget = pl.target;
    }

    private record Plan(List<BlockPos> targets, boolean sneak, boolean holdStill) {
    }

    /** Что нужно сделать в этом тике, или null — опора есть, не вмешиваемся. */
    private Plan plan() {
        var p = mc.player;
        double yawR = Math.toRadians(p.getYaw());
        double sin = Math.sin(yawR), cos = Math.cos(yawR);
        // как в Entity.movementInputToVelocity: x — стрейф, z — вперёд
        double wx = rawS * cos - rawF * sin, wz = rawF * cos + rawS * sin;
        double wl = Math.sqrt(wx * wx + wz * wz);
        boolean moving = wl > 1e-4;
        if (moving) {
            wx /= wl;
            wz /= wl;
        }
        Vec3d vel = p.getVelocity();
        Box box = p.getBoundingBox();

        if (p.isOnGround()) {
            if (tower.get() && rawJump && !moving) return new Plan(List.of(), false, true);
            double hv = vel.horizontalLengthSquared();
            if (!moving && hv < 1e-5) return null;
            // предсказание на 1–2 тика (без шифта — худший случай): скорость + разгон от клавиш, трение 0.546
            double acc = moving ? p.getMovementSpeed() : 0.0;
            double v1x = vel.x + wx * acc, v1z = vel.z + wz * acc;
            double v2x = v1x * 0.546 + wx * acc, v2z = v1z * 0.546 + wz * acc;
            Box b1 = box.offset(v1x, 0, v1z), b2 = b1.offset(v2x, 0, v2z);
            if (!danger(b1) && !danger(b2)) return null;
            int row = BlockPos.ofFloored(p.getX(), p.getY() - 0.5, p.getZ()).getY();
            List<BlockPos> targets = new ArrayList<>();
            cellsUnder(b1, row, targets);
            cellsUnder(b2, row, targets);
            sortByDistance(targets, b2.getCenter());
            return new Plan(targets, true, false);
        }

        // в воздухе
        if (tower.get() && rawJump && !moving) {
            BlockPos t = BlockPos.ofFloored(p.getX(), Math.floor(p.getY() + 1e-3) - 1, p.getZ());
            List<BlockPos> targets = new ArrayList<>();
            if (needsBlock(t) && !skipped(t) && box.minY >= t.getY() + 1 - 1e-4) targets.add(t);
            return new Plan(targets, false, true);
        }
        if (keepY.get() && !Double.isNaN(groundY) && (moving || vel.horizontalLengthSquared() > 4e-4)) {
            int row = BlockPos.ofFloored(p.getX(), groundY - 0.5, p.getZ()).getY();
            // уже ниже уровня моста — сорвались, поставить "в себя" нельзя
            if (box.minY < row + 1 - 1e-4) return null;
            Box ahead2 = box.offset(vel.x * 2, 0, vel.z * 2);
            if (hasFloorAt(box, row) && hasFloorAt(ahead2, row)) return null;
            // под ногами пусто на всю высоту обрыва — держим мост на прежней высоте
            if (!danger(new Box(box.minX, row + 1, box.minZ, box.maxX, row + 1.5, box.maxZ))) return null;
            List<BlockPos> targets = new ArrayList<>();
            cellsUnder(box, row, targets);
            cellsUnder(ahead2, row, targets);
            sortByDistance(targets, ahead2.getCenter());
            return targets.isEmpty() ? null : new Plan(targets, false, false);
        }
        return null;
    }

    /** Под хитбоксом нет опоры (как ванильная проверка шифта), и до земли не меньше "Высоты обрыва". */
    private boolean danger(Box b) {
        if (hasFloor(b, 0.6)) return false;
        return !hasFloor(b, cliff.get().doubleValue() - 0.01);
    }

    private boolean hasFloor(Box b, double depth) {
        return !mc.world.isSpaceEmpty(mc.player, new Box(b.minX, b.minY - depth - 1e-5, b.minZ, b.maxX, b.minY, b.maxZ));
    }

    /** Есть ли твёрдый блок в ряду row под хитбоксом. */
    private boolean hasFloorAt(Box b, int row) {
        for (int x = MathHelper.floor(b.minX); x <= MathHelper.floor(b.maxX - 1e-6); x++) {
            for (int z = MathHelper.floor(b.minZ); z <= MathHelper.floor(b.maxZ - 1e-6); z++) {
                BlockPos pos = new BlockPos(x, row, z);
                if (hasCollision(pos)) return true;
            }
        }
        return false;
    }

    private void cellsUnder(Box b, int row, List<BlockPos> out) {
        for (int x = MathHelper.floor(b.minX + 1e-3); x <= MathHelper.floor(b.maxX - 1e-3); x++) {
            for (int z = MathHelper.floor(b.minZ + 1e-3); z <= MathHelper.floor(b.maxZ - 1e-3); z++) {
                BlockPos pos = new BlockPos(x, row, z);
                if (!out.contains(pos) && needsBlock(pos) && !skipped(pos)) out.add(pos);
            }
        }
    }

    private static void sortByDistance(List<BlockPos> list, Vec3d c) {
        list.sort((a, b) -> Double.compare(sq(a, c), sq(b, c)));
    }

    private static double sq(BlockPos p, Vec3d c) {
        double dx = p.getX() + 0.5 - c.x, dz = p.getZ() + 0.5 - c.z;
        return dx * dx + dz * dz;
    }

    private record Placement(BlockPos target, BlockHitResult hit, float yaw, float pitch) {
    }

    /** Первая клетка из списка, у которой из глаз видна грань соседнего блока, и луч в неё ничем не перекрыт. */
    private Placement bestPlacement(List<BlockPos> targets, Vec3d eye) {
        if (targets == null) return null;
        for (BlockPos t : targets) {
            if (!needsBlock(t) || skipped(t)) continue;
            if (mc.player.getBoundingBox().intersects(new Box(t))) continue;
            if (!mc.world.canPlace(Blocks.STONE.getDefaultState(), t, ShapeContext.absent())) continue;
            Placement pl = faceFor(t, eye);
            if (pl != null) return pl;
        }
        return null;
    }

    private Placement faceFor(BlockPos target, Vec3d eye) {
        Placement best = null;
        double bestScore = Double.MAX_VALUE;
        for (Direction d : SIDES) {
            BlockPos nb = target.offset(d);
            BlockState st = mc.world.getBlockState(nb);
            if (st.isReplaceable() || st.getCollisionShape(mc.world, nb).isEmpty() || isInteractive(st.getBlock())) continue;
            Direction face = d.getOpposite();
            if (!faceVisible(nb, face, eye)) continue;
            // точка на грани поближе к глазам (с отступом от краёв и лёгким разбросом — не пиксель в пиксель)
            Vec3d[] tries = {pointOnFace(nb, face, eye, true), pointOnFace(nb, face, eye, false)};
            for (Vec3d pt : tries) {
                float[] rot = rotationsTo(eye, pt);
                BlockHitResult hr = raycast(eye, rot[0], rot[1]);
                if (hr == null || !hr.getBlockPos().equals(nb) || hr.getSide() != face) continue;
                double score = Math.abs(MathHelper.wrapDegrees(rot[0] - mc.player.getYaw())) * 0.01 + eye.squaredDistanceTo(pt);
                if (score < bestScore) {
                    bestScore = score;
                    best = new Placement(target, hr, rot[0], rot[1]);
                }
                break;
            }
        }
        return best;
    }

    /** Глаз по ту сторону плоскости грани, где цель: иначе сервер увидит клик "сквозь" блок. */
    private static boolean faceVisible(BlockPos nb, Direction face, Vec3d eye) {
        Direction.Axis ax = face.getAxis();
        double c = eye.getComponentAlongAxis(ax);
        int base = switch (ax) {
            case X -> nb.getX();
            case Y -> nb.getY();
            case Z -> nb.getZ();
        };
        return face.getDirection() == Direction.AxisDirection.POSITIVE ? c > base + 1 + 0.01 : c < base - 0.01;
    }

    private Vec3d pointOnFace(BlockPos nb, Direction face, Vec3d eye, boolean nearest) {
        double inset = 0.14;
        double jx = (rnd.nextDouble() - 0.5) * 0.12, jy = (rnd.nextDouble() - 0.5) * 0.12, jz = (rnd.nextDouble() - 0.5) * 0.12;
        double x = nearest ? MathHelper.clamp(eye.x + jx, nb.getX() + inset, nb.getX() + 1 - inset) : nb.getX() + 0.5 + jx;
        double y = nearest ? MathHelper.clamp(eye.y + jy, nb.getY() + inset, nb.getY() + 1 - inset) : nb.getY() + 0.5 + jy;
        double z = nearest ? MathHelper.clamp(eye.z + jz, nb.getZ() + inset, nb.getZ() + 1 - inset) : nb.getZ() + 0.5 + jz;
        switch (face) {
            case EAST -> x = nb.getX() + 1;
            case WEST -> x = nb.getX();
            case UP -> y = nb.getY() + 1;
            case DOWN -> y = nb.getY();
            case SOUTH -> z = nb.getZ() + 1;
            case NORTH -> z = nb.getZ();
        }
        return new Vec3d(x, y, z);
    }

    /** Поворот на точку, кратный шагу мыши (как настоящее движение мыши), без прыжков через 360°. */
    private float[] rotationsTo(Vec3d eye, Vec3d target) {
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        float baseYaw = mc.player.getYaw(), basePitch = mc.player.getPitch();
        double sens = mc.options.getMouseSensitivity().getValue();
        double f = sens * 0.6 + 0.2;
        float gcd = (float) (f * f * f * 8.0 * 0.15);
        float dyaw = MathHelper.wrapDegrees(yaw - baseYaw), dpitch = pitch - basePitch;
        if (gcd > 1e-4f) {
            dyaw = Math.round(dyaw / gcd) * gcd;
            dpitch = Math.round(dpitch / gcd) * gcd;
        }
        return new float[]{baseYaw + dyaw, MathHelper.clamp(basePitch + dpitch, -90f, 90f)};
    }

    private BlockHitResult raycast(Vec3d eye, float yaw, float pitch) {
        Vec3d end = eye.add(Vec3d.fromPolar(pitch, yaw).multiply(REACH));
        BlockHitResult r = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
        return r != null && r.getType() == HitResult.Type.BLOCK ? r : null;
    }

    private void selectSlot(int slot) {
        var inv = mc.player.getInventory();
        if (inv.selectedSlot == slot) return;
        if (prevSlot < 0) prevSlot = inv.selectedSlot;
        inv.selectedSlot = slot;
    }

    /** Мост закончился — вернуть предмет, который был в руке до него. */
    private void restoreSlot(boolean force) {
        if (prevSlot < 0) return;
        if (mc.player != null && swapBack.get() && (force || idleTicks > 14)) {
            var inv = mc.player.getInventory();
            if (prevSlot != inv.selectedSlot && prevSlot >= 0 && prevSlot < 9) inv.selectedSlot = prevSlot;
        }
        prevSlot = -1;
    }

    private boolean needsBlock(BlockPos p) {
        return mc.world.getBlockState(p).isReplaceable();
    }

    private boolean hasCollision(BlockPos p) {
        return !mc.world.getBlockState(p).getCollisionShape(mc.world, p).isEmpty();
    }

    // ================================================================== "Быстрый"

    private float rotYaw, rotPitch;
    private int rotTicks;

    private void onMotion(EventMotion event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (mc.player.getAbilities().flying || mc.player.isSpectator()) return;

        int placed = 0;
        int limit = Math.max(1, perTick.get().intValue());
        for (BlockPos target : targets()) {
            if (placed >= limit) break;
            if (!mc.world.getBlockState(target).isReplaceable()) continue;

            FastPlacement p = findPlacement(target);
            if (p == null) {
                // нет опоры рядом — сперва ставим соседний блок, к которому можно прикрепиться
                p = supportPlacement(target);
                if (p == null) continue;
            }
            if (place(p, event)) placed++;
        }

        // держим серверный поворот ещё пару тиков, чтобы следующая установка шла "с правильным взглядом"
        if (placed == 0 && rotate.get() && rotTicks > 0) {
            rotTicks--;
            event.setYaw(rotYaw);
            event.setPitch(rotPitch);
        }
    }

    /** Клетка под ногами и несколько клеток по направлению движения. */
    private List<BlockPos> targets() {
        List<BlockPos> list = new ArrayList<>();
        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        BlockPos feet = BlockPos.ofFloored(x, y - 1.0, z);
        list.add(feet);

        Vec3d vel = mc.player.getVelocity();
        double speed = Math.sqrt(vel.x * vel.x + vel.z * vel.z);
        int n = ahead.get().intValue();
        if (n > 0 && speed > 0.03) {
            double dx = vel.x / speed, dz = vel.z / speed;
            for (int i = 1; i <= n; i++) {
                BlockPos p = BlockPos.ofFloored(x + dx * i * 0.8, feet.getY(), z + dz * i * 0.8);
                if (!list.contains(p)) list.add(p);
            }
        }
        return list;
    }

    private FastPlacement findPlacement(BlockPos target) {
        Vec3d eye = mc.player.getEyePos();
        for (Direction dir : SIDES) {
            BlockPos neighbor = target.offset(dir);
            BlockState state = mc.world.getBlockState(neighbor);
            if (state.isReplaceable() || state.getCollisionShape(mc.world, neighbor).isEmpty()) continue;
            if (isInteractive(state.getBlock())) continue;

            Direction face = dir.getOpposite();
            Vec3d hit = Vec3d.ofCenter(neighbor).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
            if (eye.squaredDistanceTo(hit) > REACH * REACH) continue;
            return new FastPlacement(target, neighbor, face, hit);
        }
        return null;
    }

    private FastPlacement supportPlacement(BlockPos target) {
        FastPlacement best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos support = target.offset(dir);
            if (!mc.world.getBlockState(support).isReplaceable()) continue;
            FastPlacement p = findPlacement(support);
            if (p == null) continue;
            double d = mc.player.squaredDistanceTo(Vec3d.ofCenter(support));
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private boolean place(FastPlacement p, EventMotion event) {
        int slot = findBlockSlot();
        if (slot == -1) return false;

        // нельзя ставить блок туда, где стоит другая сущность (кроме нас самих — под ногами можно)
        if (!mc.world.canPlace(Blocks.STONE.getDefaultState(), p.target, ShapeContext.absent())) return false;

        int previous = mc.player.getInventory().selectedSlot;
        mc.player.getInventory().selectedSlot = slot;

        if (rotate.get()) {
            float[] rot = rotationsTo(mc.player.getEyePos(), p.hit);
            rotYaw = rot[0];
            rotPitch = rot[1];
            rotTicks = 6;
            event.setYaw(rotYaw);
            event.setPitch(rotPitch);
        }

        BlockHitResult hitResult = new BlockHitResult(p.hit, p.face, p.neighbor, false);
        ActionResult result = mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hitResult);
        boolean ok = result.isAccepted();
        if (ok) mc.player.swingHand(Hand.MAIN_HAND);

        if (swapBack.get()) mc.player.getInventory().selectedSlot = previous;
        return ok;
    }

    private record FastPlacement(BlockPos target, BlockPos neighbor, Direction face, Vec3d hit) {
    }

    // ================================================================== общее

    /** Слот хотбара с подходящим блоком: сначала тот, что в руке, иначе самая большая стопка. */
    private int findBlockSlot() {
        int held = mc.player.getInventory().selectedSlot;
        if (isGoodBlock(mc.player.getInventory().getStack(held))) return held;
        int best = -1;
        int bestCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (isGoodBlock(stack) && stack.getCount() > bestCount) {
                best = i;
                bestCount = stack.getCount();
            }
        }
        return best;
    }

    private int countBlocks() {
        int total = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (isGoodBlock(stack)) total += stack.getCount();
        }
        return total;
    }

    private boolean isGoodBlock(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) return false;
        Block block = blockItem.getBlock();
        if (block instanceof FallingBlock || block instanceof BlockWithEntity || block instanceof TntBlock) return false;
        if (isInteractive(block)) return false;
        try {
            return block.getDefaultState().isFullCube(mc.world, BlockPos.ORIGIN);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Блоки, по которым ПКМ открывает интерфейс или переключает состояние — к ним не цепляемся. */
    private static boolean isInteractive(Block block) {
        return block instanceof BlockWithEntity
                || block instanceof CraftingTableBlock
                || block instanceof DoorBlock
                || block instanceof TrapdoorBlock
                || block instanceof FenceGateBlock
                || block instanceof ButtonBlock
                || block instanceof LeverBlock
                || block instanceof AnvilBlock
                || block instanceof BedBlock
                || block instanceof NoteBlock
                || block instanceof RepeaterBlock
                || block instanceof ComparatorBlock
                || block instanceof GrindstoneBlock
                || block instanceof StonecutterBlock
                || block instanceof LoomBlock
                || block instanceof CartographyTableBlock
                || block instanceof CakeBlock;
    }

    private void onRender(EventRender2D event) {
        boolean editing = mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen;
        if (mc.player == null || (mc.currentScreen != null && !editing)) return;
        RenderFonts font = FontUtils.sf_medium[14];
        if (font == null) return;
        MatrixStack m = event.getMatrixStack();
        int count = countBlocks();
        String text = count + " " + blocksWord(count);
        float tw = font.getWidth(text);
        float w = tw + 18f;
        float h = 13f;
        counterDrag.setWidth(w);
        counterDrag.setHeight(h);
        // по умолчанию — под прицелом; дальше игрок может перетащить в чате
        if (!counterPlaced) {
            counterPlaced = true;
            if (counterDrag.isDefaultPosition()) {
                counterDrag.setX(mc.getWindow().getScaledWidth() / 2f - w / 2f);
                counterDrag.setY(mc.getWindow().getScaledHeight() / 2f + 14f);
            }
        }

        counterDrag.begin(m);
        float x = counterDrag.getX();
        float y = counterDrag.getY();
        int accent = count == 0 ? 0xFFFF5A5A : count < 16 ? 0xFFFFB347 : (ColorUtil.getColorStyle(30) | 0xFF000000);
        ctr.Shaytan.util.render.HudStyle.pill(m, x, y, w, h, 1f);
        RenderUtil.drawRoundedRect(m, x + 5f, y + h / 2f - 2f, 4f, 4f, 1f, accent);
        font.drawLeftAligned(m, text, x + 12f, y + (h - font.getHeight()) / 2f + 0.5f, 0xFFF0F1F5);
        counterDrag.end(m);
    }

    private boolean counterPlaced = false;

    private static String blocksWord(int n) {
        int m100 = n % 100, m10 = n % 10;
        if (m100 >= 11 && m100 <= 14) return "блоков";
        if (m10 == 1) return "блок";
        if (m10 >= 2 && m10 <= 4) return "блока";
        return "блоков";
    }
}
