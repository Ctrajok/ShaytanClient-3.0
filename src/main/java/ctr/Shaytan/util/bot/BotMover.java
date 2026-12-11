package ctr.Shaytan.util.bot;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.BlockState;
import net.minecraft.block.FallingBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Predicate;

/**
 * Ведёт игрока по пути из BotPath и даёт ботам общие действия.
 *
 * Важно:
 * - клавиши движения трогаются ТОЛЬКО пока бот реально управляет; release() возвращает
 *   клавишам физическое состояние, поэтому игрок может спокойно ходить, пока бот ждёт;
 * - камера поворачивается плавно каждый кадр (frame()), как у человека, а не рывками раз в тик;
 * - защита от обрывов: если впереди падение больше 3 блоков/лава — бот приседает и не бежит;
 * - если бот застрял в яме, escape() выбирается: столбом из блоков или выкапывая ступеньку.
 */
public final class BotMover {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private List<BlockPos> path;
    private int index;
    private Vec3d lastPos = null;
    private int stuckTicks = 0;
    public boolean sprint = true;
    /** true — бот сейчас держит клавиши движения. */
    private boolean controlling = false;
    private boolean stuck = false;

    public boolean hasPath() {
        return path != null && index < path.size();
    }

    public void setPath(List<BlockPos> p) {
        path = p;
        index = 0;
        stuckTicks = 0;
        stuck = false;
    }

    public BlockPos pathEnd() {
        return path == null || path.isEmpty() ? null : path.get(path.size() - 1);
    }

    /** Застряли на последнем пути (сбрасывается новым путём). */
    public boolean wasStuck() {
        return stuck;
    }

    /** Один тик движения. @return true — ещё идём; false — путь пройден/нет пути. */
    public boolean tick() {
        ClientPlayerEntity p = mc.player;
        if (p == null || !hasPath()) {
            release();
            return false;
        }
        // высота ног с запасом: на почве душ/грядке getBlockY() даёт блок ниже — и бот прыгал зря
        BlockPos feet = BlockPos.ofFloored(p.getX(), p.getY() + 0.25, p.getZ());
        // уже стоим в одной из следующих клеток (срезали угол, проскочили по инерции) — перескакиваем к ней,
        // а не разворачиваемся назад к центру пропущенной клетки
        for (int k = Math.min(path.size() - 1, index + 4); k >= index; k--) {
            BlockPos n = path.get(k);
            Vec3d c = Vec3d.ofBottomCenter(n);
            double hd = Math.hypot(c.x - p.getX(), c.z - p.getZ());
            boolean last = k == path.size() - 1;
            boolean reached = last ? hd < 0.4 && Math.abs(c.y - p.getY()) < 1.3
                    : n.getX() == feet.getX() && n.getZ() == feet.getZ() && n.getY() == feet.getY();
            if (reached) {
                index = k + 1;
                break;
            }
        }
        if (!hasPath()) {
            release();
            return false;
        }
        BlockPos node = path.get(index);
        // идём не от центра к центру, а "по лучу": на самую дальнюю клетку пути, до которой можно дойти по прямой
        Vec3d target = Vec3d.ofBottomCenter(node);
        if (node.getY() == feet.getY() && p.isOnGround()) {
            for (int j = index + 1; j < path.size() && j <= index + 8; j++) {
                BlockPos q = path.get(j);
                if (q.getY() != node.getY()) break;
                Vec3d c = Vec3d.ofBottomCenter(q);
                if (!BotPath.lineWalkable(mc.world, p.getPos(), c, node.getY())) break;
                target = c;
            }
        }
        double dx = target.x - p.getX(), dz = target.z - p.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        Vec3d nodeC = Vec3d.ofBottomCenter(node);
        double nodeDist = Math.hypot(nodeC.x - p.getX(), nodeC.z - p.getZ());

        controlling = true;
        // над самой целью направление "на цель" скачет — тогда голову не крутим
        float yaw = horiz > 0.35 ? (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f : p.getYaw();
        aimAngles(yaw, MathHelper.clamp(p.getPitch() * 0.8f + 12f * 0.2f, -30f, 40f));
        float yawDiff = Math.abs(MathHelper.wrapDegrees(yaw - p.getYaw()));

        boolean stepUp = node.getY() > feet.getY();
        boolean unsafeAhead = !safeAhead(p, dx, dz);

        // клавиши — как у человека с WASD: идём к точке, даже пока камера ещё доворачивается
        boolean forwardOnly = steerKeys(target, 0.12);
        set(mc.options.sprintKey, sprint && forwardOnly && yawDiff < 20f && !unsafeAhead && horiz > 2.0);
        if (!sprint || !forwardOnly || yawDiff >= 20f || unsafeAhead) p.setSprinting(false);
        set(mc.options.sneakKey, unsafeAhead && !stepUp && node.getY() >= feet.getY());
        set(mc.options.jumpKey, p.isOnGround() && !unsafeAhead && (stepUp && nodeDist < 1.7 || p.horizontalCollision && horiz > 0.5 && yawDiff < 35f));

        // застряли — путь устарел (сломали блок, моб толкнул, упали в яму и т.п.)
        Vec3d now = p.getPos();
        if (lastPos != null && now.squaredDistanceTo(lastPos) < 0.0025) stuckTicks++;
        else stuckTicks = 0;
        lastPos = now;
        if (stuckTicks > 30) {
            path = null;
            stuck = true;
            release();
            return false;
        }
        return true;
    }

    /** Есть ли твёрдая безопасная земля там, куда нас несёт (скорость + направление движения). */
    private boolean safeAhead(ClientPlayerEntity p, double mx, double mz) {
        Vec3d vel = p.getVelocity();
        double len = Math.sqrt(mx * mx + mz * mz);
        double fx, fz;
        if (len > 1e-3) {
            fx = mx / len;
            fz = mz / len;
        } else {
            double yawR = Math.toRadians(p.getYaw());
            fx = -Math.sin(yawR);
            fz = Math.cos(yawR);
        }
        double ax = p.getX() + vel.x * 3 + fx * 0.45, az = p.getZ() + vel.z * 3 + fz * 0.45;
        if (!p.isOnGround()) return true;
        return safeGround(mc.world, ax, p.getY(), az);
    }

    /**
     * Жмёт WASD так, чтобы игрок шёл к точке при ЛЮБОМ текущем повороте камеры (8 направлений, как человек
     * с клавиатурой). Ближе deadZone — стоим. @return true — нажата только W (можно бежать).
     */
    public boolean steerKeys(Vec3d target, double deadZone) {
        ClientPlayerEntity p = mc.player;
        if (p == null) return false;
        double dx = target.x - p.getX(), dz = target.z - p.getZ();
        if (dx * dx + dz * dz < deadZone * deadZone) {
            set(mc.options.forwardKey, false);
            set(mc.options.backKey, false);
            set(mc.options.leftKey, false);
            set(mc.options.rightKey, false);
            return false;
        }
        float want = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float rel = MathHelper.wrapDegrees(want - p.getYaw()); // <0 — цель слева, >0 — справа
        boolean f = Math.abs(rel) < 67.5f, b = Math.abs(rel) > 112.5f;
        boolean l = rel < -22.5f && rel > -157.5f, r = rel > 22.5f && rel < 157.5f;
        set(mc.options.forwardKey, f);
        set(mc.options.backKey, b);
        set(mc.options.leftKey, l);
        set(mc.options.rightKey, r);
        return f && !l && !r;
    }

    /** Отпустить только клавиши ходьбы (камера/прыжок/присед не трогаются). */
    public void stopWalking() {
        set(mc.options.forwardKey, false);
        set(mc.options.backKey, false);
        set(mc.options.leftKey, false);
        set(mc.options.rightKey, false);
        set(mc.options.sprintKey, false);
        if (mc.player != null) mc.player.setSprinting(false);
    }

    /** Можно ли туда шагнуть/упасть: твёрдая не опасная опора не глубже 3 блоков. */
    public static boolean safeGround(World w, double x, double y, double z) {
        if (w == null) return true;
        BlockPos feet = BlockPos.ofFloored(x, y + 0.01, z);
        // стенка/ступенька впереди — это не обрыв
        if (!BotPath.passable(w, feet)) return !BotPath.danger(w.getBlockState(feet));
        for (int d = 1; d <= 4; d++) {
            BlockPos b = feet.down(d);
            BlockState s = w.getBlockState(b);
            if (!s.getFluidState().isEmpty()) return false;
            if (BotPath.danger(s)) return false;
            if (!BotPath.passable(w, b)) return d <= 4; // опора найдена: падение d-1 ≤ 3
        }
        return false;
    }

    /** Стоим у края обрыва? Тогда приседаем, чтобы не соскользнуть (как safewalk). */
    public void edgeGuard() {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return;
        boolean edge = false;
        if (p.isOnGround()) {
            for (int i = 0; i < 8 && !edge; i++) {
                double a = Math.PI * 2 * i / 8;
                if (!safeGround(mc.world, p.getX() + Math.cos(a) * 0.65, p.getY(), p.getZ() + Math.sin(a) * 0.65)) edge = true;
            }
        }
        controlling = true;
        set(mc.options.sneakKey, edge);
    }

    /** Нажать/отпустить клавишу от имени бота. */
    public void set(KeyBinding key, boolean pressed) {
        controlling = true;
        key.setPressed(pressed);
    }

    /** Отдать управление игроку: клавиши возвращаются к реальному (физическому) состоянию. */
    public void release() {
        if (!controlling || mc.options == null) return;
        controlling = false;
        restore(mc.options.forwardKey);
        restore(mc.options.backKey);
        restore(mc.options.leftKey);
        restore(mc.options.rightKey);
        restore(mc.options.jumpKey);
        restore(mc.options.sprintKey);
        restore(mc.options.sneakKey);
    }

    private void restore(KeyBinding key) {
        boolean down = false;
        try {
            if (mc.currentScreen == null && mc.getWindow() != null) {
                InputUtil.Key bound = KeyBindingHelper.getBoundKeyOf(key);
                long h = mc.getWindow().getHandle();
                if (bound.getCategory() == InputUtil.Type.MOUSE) {
                    down = GLFW.glfwGetMouseButton(h, bound.getCode()) == GLFW.GLFW_PRESS;
                } else if (bound.getCode() != InputUtil.UNKNOWN_KEY.getCode()) {
                    down = InputUtil.isKeyPressed(h, bound.getCode());
                }
            }
        } catch (Throwable ignored) {
        }
        key.setPressed(down);
    }

    public void stop() {
        path = null;
        release();
    }

    /** Строит путь к точке. */
    public boolean pathTo(Vec3d goal, double reach, Predicate<BlockPos> allowed) {
        if (mc.player == null || mc.world == null) return false;
        BlockPos start = mc.player.getBlockPos();
        // стоим на полублоке/ступеньке — клетка ног может быть "твёрдой"
        if (!BotPath.passable(mc.world, start)) start = start.up();
        List<BlockPos> p = BotPath.find(mc.world, start, goal, reach, allowed, 8000);
        setPath(p);
        return p != null;
    }

    // ============================================================ выбраться из ямы

    private int escapeTicks = 0;
    private int pillarBaseY = Integer.MIN_VALUE;

    /**
     * Бот застрял (путь не находится, прыжки не помогают). Сначала пробуем выкопать ступеньку
     * в стене ямы, если нет — строим столб под собой.
     * @return true — выбираемся (вызывать каждый тик), false — нечего делать/не получилось.
     */
    public boolean escape() {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return false;
        if (++escapeTicks > 20 * 25) {
            escapeTicks = 0;
            return false;
        }
        World w = mc.world;
        BlockPos feet = p.getBlockPos();
        if (!BotPath.passable(w, feet)) feet = feet.up();
        // 1. соседняя клетка, в которую можно шагнуть на +1: просто запрыгиваем
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = feet.offset(d);
            if (BotPath.walkable(w, n.up()) && BotPath.passable(w, feet.up(2))) {
                aimAngles(d.getPositiveHorizontalDegrees(), 10f);
                set(mc.options.forwardKey, true);
                set(mc.options.jumpKey, p.isOnGround());
                set(mc.options.sneakKey, false);
                return true;
            }
        }
        // 2. копаем ступеньку в стене: освобождаем две клетки над соседним блоком (ноги и голова),
        //    встаём туда на +1 — и так ступенька за ступенькой, хоть из ямы глубиной 5
        if (BotPath.passable(w, feet.up(2))) {
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos n = feet.offset(d);
                if (!BotPath.standable(w, n)) continue;
                if (!w.getBlockState(n.up(3)).getFluidState().isEmpty()) continue; // не выпускаем воду/лаву на себя
                BlockPos dig = !BotPath.passable(w, n.up()) ? n.up() : !BotPath.passable(w, n.up(2)) ? n.up(2) : null;
                if (dig == null) continue;
                BlockState wall = w.getBlockState(dig);
                float hard = wall.getHardness(w, dig);
                if (BotPath.danger(wall) || hard < 0 || hard > 20 || !wall.getFluidState().isEmpty()) continue;
                releaseMove();
                selectTool(wall);
                breakBlock(dig);
                return true;
            }
        }
        // 3. столб из блоков под собой
        int r = pillarStep();
        if (r == PILLAR_FAIL) {
            escapeTicks = 0;
            return false;
        }
        return true;
    }

    /** Бот в яме: ни в одну соседнюю клетку не выйти (подъём больше 1 блока). */
    public boolean inPit() {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || !p.isOnGround()) return false;
        BlockPos feet = p.getBlockPos();
        if (!BotPath.passable(mc.world, feet)) feet = feet.up();
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = feet.offset(d);
            for (int dy = 1; dy >= -3; dy--) {
                if (BotPath.walkable(mc.world, n.up(dy))) return false;
            }
        }
        return true;
    }

    public void resetEscape() {
        escapeTicks = 0;
        pillarBaseY = Integer.MIN_VALUE;
    }

    public static final int PILLAR_WAIT = 0, PILLAR_PLACED = 1, PILLAR_FAIL = 2, PILLAR_BLOCKED = 3;

    /**
     * Один тик "столба": смотрим вниз → прыгаем → в верхней точке ставим блок под ноги.
     * @return PILLAR_PLACED когда блок поставлен, PILLAR_BLOCKED если над головой нет места,
     * PILLAR_FAIL если нечего ставить.
     */
    public int pillarStep() {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return PILLAR_FAIL;
        if (!select(BotMover::isScaffoldBlock)) return PILLAR_FAIL;
        releaseMove();
        aimAngles(p.getYaw(), 90f);
        BlockPos feet = p.getBlockPos();
        if (p.isOnGround()) {
            if (!BotPath.passable(mc.world, feet.up(2))) return PILLAR_BLOCKED;
            pillarBaseY = feet.getY();
            boolean ready = p.getPitch() > 72f && p.getVelocity().horizontalLengthSquared() < 0.01;
            set(mc.options.jumpKey, ready);
            return PILLAR_WAIT;
        }
        set(mc.options.jumpKey, false);
        if (pillarBaseY == Integer.MIN_VALUE) return PILLAR_WAIT;
        BlockPos place = new BlockPos(feet.getX(), pillarBaseY, feet.getZ());
        if (p.getY() >= pillarBaseY + 1.0 && mc.world.getBlockState(place).isReplaceable()
                && !mc.world.getBlockState(place.down()).isReplaceable()) {
            if (useOn(place.down(), Direction.UP)) {
                pillarBaseY = Integer.MIN_VALUE;
                return PILLAR_PLACED;
            }
        }
        return PILLAR_WAIT;
    }

    private void releaseMove() {
        set(mc.options.forwardKey, false);
        set(mc.options.backKey, false);
        set(mc.options.leftKey, false);
        set(mc.options.rightKey, false);
        set(mc.options.sprintKey, false);
        set(mc.options.sneakKey, false);
        if (mc.player != null) mc.player.setSprinting(false);
    }

    public static boolean isScaffoldBlock(ItemStack s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!(s.getItem() instanceof BlockItem bi) || mc.world == null) return false;
        BlockState st = bi.getBlock().getDefaultState();
        return !s.isIn(ItemTags.SAPLINGS) && !s.isIn(ItemTags.LEAVES) && !st.isIn(BlockTags.LOGS)
                && st.isFullCube(mc.world, BlockPos.ORIGIN) && !(bi.getBlock() instanceof FallingBlock)
                && !st.hasBlockEntity();
    }

    /** Лучший инструмент из хотбара для блока (по скорости копания). */
    public static void selectTool(BlockState state) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        int best = -1;
        float bestSpeed = p.getMainHandStack().getMiningSpeedMultiplier(state);
        for (int i = 0; i < 9; i++) {
            if (ctr.Shaytan.modules.player.schematica.SelectionWand.isWand(p.getInventory().getStack(i))) continue;
            float s = p.getInventory().getStack(i).getMiningSpeedMultiplier(state);
            if (s > bestSpeed + 0.01f) {
                bestSpeed = s;
                best = i;
            }
        }
        if (best >= 0) p.getInventory().selectedSlot = best;
    }

    // ============================================================ плавный взгляд

    private static float aimYaw, aimPitch;
    private static boolean aiming = false;
    private static long aimUntil = 0L, lastFrame = 0L;
    /** Скорость поворота: чем больше, тем резче. */
    public static float turnSpeed = 11f;
    /** Скорость для текущей цели (если задана в aimAngles), иначе turnSpeed. */
    private static float aimSpeed = -1f;

    public static void aimAngles(float yaw, float pitch) {
        aimAngles(yaw, pitch, -1f);
    }

    /** То же, но со своей скоростью поворота (speed ≤ 0 — общая turnSpeed). */
    public static void aimAngles(float yaw, float pitch, float speed) {
        aimYaw = yaw;
        aimPitch = MathHelper.clamp(pitch, -90f, 90f);
        aimSpeed = speed;
        aiming = true;
        aimUntil = System.currentTimeMillis() + 300L;
        // если кадров нет (свёрнуто окно) — докручиваем хотя бы в тике
        frame();
    }

    /** Камера уже почти смотрит на заданный угол (yaw/pitch, допуск tol). */
    public static boolean lookingAt(float yaw, float pitch, float tol) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p != null && Math.abs(MathHelper.wrapDegrees(yaw - p.getYaw())) <= tol && Math.abs(pitch - p.getPitch()) <= tol;
    }

    public static void aim(Vec3d point) {
        float[] r = anglesTo(point);
        if (r != null) aimAngles(r[0], r[1]);
    }

    public static float[] anglesTo(Vec3d point) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return null;
        Vec3d eye = p.getEyePos();
        double dx = point.x - eye.x, dy = point.y - eye.y, dz = point.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[]{yaw, pitch};
    }

    /** Смотрим ли мы на точку с допуском tol градусов. */
    public static boolean facing(Vec3d point, float tol) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        float[] r = anglesTo(point);
        if (p == null || r == null) return false;
        return Math.abs(MathHelper.wrapDegrees(r[0] - p.getYaw())) <= tol && Math.abs(r[1] - p.getPitch()) <= tol;
    }

    /**
     * Плавный поворот камеры. Вызывать каждый кадр (EventRender3D) — частота кадров не важна,
     * поворот экспоненциально догоняет цель и квантуется под чувствительность мыши.
     */
    public static void frame() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        long now = System.nanoTime();
        if (p == null || !aiming || System.currentTimeMillis() > aimUntil) {
            aiming = false;
            lastFrame = 0L;
            return;
        }
        float dt = lastFrame == 0L ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;
        if (dt <= 0.0005f) return;
        float k = 1f - (float) Math.exp(-dt * (aimSpeed > 0 ? aimSpeed : turnSpeed));
        float dYaw = MathHelper.wrapDegrees(aimYaw - p.getYaw());
        float dPitch = aimPitch - p.getPitch();
        float maxStep = 720f * dt;
        float sy = MathHelper.clamp(dYaw * k, -maxStep, maxStep);
        float sp = MathHelper.clamp(dPitch * k, -maxStep, maxStep);
        // довод до цели, когда осталось совсем чуть-чуть
        if (Math.abs(dYaw) < 0.35f) sy = dYaw;
        if (Math.abs(dPitch) < 0.35f) sp = dPitch;
        if (Math.abs(sy) < 1e-4 && Math.abs(sp) < 1e-4) return;
        // changeLookDirection — ровно то, что делает мышь (prevYaw тоже двигается, без дёрганья)
        p.changeLookDirection(sy / 0.15, sp / 0.15);
    }

    // ============================================================ действия с блоками

    /** Ломает блок, когда навелись (вызывать каждый тик). @return true — сейчас бьём. */
    public static boolean breakBlock(BlockPos pos) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.interactionManager == null || mc.player == null || mc.world == null) return false;
        // как человек с зажатой ЛКМ: ведём прицел в ближайшую видимую точку блока, а не в его центр —
        // голова почти не дёргается между соседними блоками тоннеля
        Vec3d point = bestAimPoint(pos);
        Vec3d c = point != null ? point : Vec3d.ofCenter(pos);
        aim(c);
        // бьём, когда луч прицела реально попадает в этот блок (грань — та, в которую смотрим)
        Vec3d eye = mc.player.getEyePos();
        Vec3d end = eye.add(mc.player.getRotationVec(1f).multiply(mc.player.getBlockInteractionRange()));
        BlockHitResult hit = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, mc.player));
        Direction face;
        if (hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
            face = hit.getSide();
        } else if (facing(c, point != null ? 4f : 28f)) {
            face = closestFace(pos); // навелись, но блок перекрыт неполной формой — ломаем как раньше
        } else {
            return false;
        }
        mc.interactionManager.updateBlockBreakingProgress(pos, face);
        mc.player.swingHand(Hand.MAIN_HAND);
        return true;
    }

    /**
     * Как breakBlock, но "физически честно": бьём, только если луч из глаз упирается именно в этот блок
     * (не сквозь листву и не сквозь соседние блоки). @return false — блок не виден, ломать нельзя.
     */
    public static boolean breakBlockStrict(BlockPos pos) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.interactionManager == null || mc.player == null || mc.world == null) return false;
        Vec3d point = bestAimPoint(pos);
        if (point == null) return false;
        aim(point);
        Vec3d eye = mc.player.getEyePos();
        Vec3d end = eye.add(mc.player.getRotationVec(1f).multiply(mc.player.getBlockInteractionRange()));
        BlockHitResult hit = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, mc.player));
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return true; // ещё доводим прицел
        mc.interactionManager.updateBlockBreakingProgress(pos, hit.getSide());
        mc.player.swingHand(Hand.MAIN_HAND);
        return true;
    }

    /** Блок, который загораживает pos от глаз (первый на луче к центру), или null. */
    public static BlockPos occluder(BlockPos pos) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return null;
        BlockHitResult hit = mc.world.raycast(new RaycastContext(mc.player.getEyePos(), Vec3d.ofCenter(pos), RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, mc.player));
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().equals(pos)) return null;
        return hit.getBlockPos();
    }

    /** На сколько градусов надо повернуть голову, чтобы смотреть на точку (yaw + pitch). */
    public static float turnCost(Vec3d point) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        float[] r = anglesTo(point);
        if (p == null || r == null) return Float.MAX_VALUE;
        return Math.abs(MathHelper.wrapDegrees(r[0] - p.getYaw())) + Math.abs(r[1] - p.getPitch());
    }

    /** Поворот до ближайшей видимой точки блока (для выбора, какой блок ломать следующим). */
    public static float turnCost(BlockPos pos) {
        Vec3d p = bestAimPoint(pos);
        return p == null ? turnCost(Vec3d.ofCenter(pos)) + 60f : turnCost(p);
    }

    /**
     * Точка на открытой грани блока, до которой меньше всего поворачивать голову и которую
     * видно из глаз (луч не упирается в другой блок). null — блок не виден ниоткуда.
     */
    public static Vec3d bestAimPoint(BlockPos pos) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return null;
        Vec3d eye = p.getEyePos();
        double reach = p.getBlockInteractionRange() - 0.1;
        Vec3d best = null;
        float bestCost = Float.MAX_VALUE;
        final double[] g = {0.2, 0.5, 0.8};
        for (Direction d : Direction.values()) {
            // грань должна смотреть в сторону глаз
            double fx = pos.getX() + 0.5 + d.getOffsetX() * 0.5, fy = pos.getY() + 0.5 + d.getOffsetY() * 0.5, fz = pos.getZ() + 0.5 + d.getOffsetZ() * 0.5;
            if ((eye.x - fx) * d.getOffsetX() + (eye.y - fy) * d.getOffsetY() + (eye.z - fz) * d.getOffsetZ() <= 0) continue;
            for (double a : g) for (double b : g) {
                double px, py, pz;
                switch (d.getAxis()) {
                    case X -> { px = fx; py = pos.getY() + a; pz = pos.getZ() + b; }
                    case Y -> { px = pos.getX() + a; py = fy; pz = pos.getZ() + b; }
                    default -> { px = pos.getX() + a; py = pos.getY() + b; pz = fz; }
                }
                Vec3d pt = new Vec3d(px, py, pz);
                if (eye.squaredDistanceTo(pt) > reach * reach) continue;
                float cost = turnCost(pt);
                if (cost >= bestCost) continue;
                // чуть вглубь блока, чтобы луч точно упёрся в него, а не скользнул по ребру
                Vec3d probe = pt.add(-d.getOffsetX() * 0.05, -d.getOffsetY() * 0.05, -d.getOffsetZ() * 0.05);
                BlockHitResult hit = mc.world.raycast(new RaycastContext(eye, probe, RaycastContext.ShapeType.OUTLINE,
                        RaycastContext.FluidHandling.NONE, p));
                if (hit == null || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) continue;
                bestCost = cost;
                best = pt;
            }
        }
        return best;
    }

    public static Direction closestFace(BlockPos pos) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        Vec3d d = p.getEyePos().subtract(Vec3d.ofCenter(pos));
        return Direction.getFacing(d.x, d.y, d.z);
    }

    /** ПКМ по грани блока (поставить блок/саженец, костная мука). Взгляд не трогает. */
    public static boolean useOn(BlockPos pos, Direction face) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.interactionManager == null || mc.player == null) return false;
        Vec3d hit = Vec3d.ofCenter(pos).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
        ActionResult r = mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, new BlockHitResult(hit, face, pos, false));
        if (r.isAccepted()) mc.player.swingHand(Hand.MAIN_HAND);
        return r.isAccepted();
    }

    public static final int PLACE_DONE = 0, PLACE_AIMING = 1, PLACE_NO_SUPPORT = 2;

    /**
     * Поставить блок из руки в клетку pos "честно", как человек: выбираем грань твёрдого соседа, которая
     * смотрит на нас и не загорожена, наводимся на точку внутри неё и кликаем. В воздух/лаву не кликаем —
     * такие клики многие серверы молча отклоняют, и бот бесконечно "ставил" блок, которого нет.
     * @return PLACE_DONE — клик сделан, PLACE_AIMING — ещё наводимся, PLACE_NO_SUPPORT — не к чему прикрепить.
     */
    public static int placeAgainst(BlockPos pos) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.interactionManager == null) return PLACE_NO_SUPPORT;
        BlockHitResult best = findPlaceHit(pos);
        if (best == null) return PLACE_NO_SUPPORT;
        aim(best.getPos());
        if (!facing(best.getPos(), 9f)) return PLACE_AIMING;
        ActionResult r = mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, best);
        if (r.isAccepted()) p.swingHand(Hand.MAIN_HAND);
        return PLACE_DONE;
    }

    /**
     * Как placeAgainst, но кликаем, только когда прицел РЕАЛЬНО упирается в грань, клик по которой поставит блок
     * в pos, и шлём именно ту точку, куда смотрит прицел. Раньше клик уходил, когда камера смотрела "примерно туда"
     * (±9°): на крутых углах (пол/опора с края) луч на деле попадал в воздух или в верх соседнего блока, и сервер
     * с античитом молча отклонял такой клик — бот "кликал по воздуху".
     */
    public static int placeAgainstStrict(BlockPos pos) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.interactionManager == null) return PLACE_NO_SUPPORT;
        BlockHitResult best = findPlaceHit(pos);
        if (best == null) return PLACE_NO_SUPPORT;
        aim(best.getPos());
        Vec3d eye = p.getEyePos();
        Vec3d end = eye.add(p.getRotationVec(1f).multiply(p.getBlockInteractionRange()));
        BlockHitResult ray = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, p));
        if (ray == null || ray.getType() != HitResult.Type.BLOCK) return PLACE_AIMING;
        BlockPos hitPos = ray.getBlockPos();
        BlockState hs = mc.world.getBlockState(hitPos);
        boolean intoReplaceable = hitPos.equals(pos) && hs.isReplaceable(); // трава/ростки в самой клетке — клик заменит их
        if (!intoReplaceable) {
            if (!hitPos.offset(ray.getSide()).equals(pos)) return PLACE_AIMING; // прицел ещё не на нужной грани
            if (hs.isReplaceable() || ctr.Shaytan.modules.player.schematica.PlacementPlanner.isInteractive(hs.getBlock())) return PLACE_AIMING;
        }
        ActionResult r = mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, ray);
        if (r.isAccepted()) p.swingHand(Hand.MAIN_HAND);
        return PLACE_DONE;
    }

    /** Есть ли сейчас видимая грань твёрдого соседа, кликом по которой блок встанет в pos (без поворота камеры). */
    public static boolean canPlaceAgainst(BlockPos pos) {
        return findPlaceHit(pos) != null;
    }

    /**
     * Лучший "честный" клик для установки блока в pos: грань твёрдого соседа, повёрнутая к глазам и не загороженная,
     * до которой меньше всего крутить головой. null — сейчас не к чему прикрепить (надо подойти/свеситься с края).
     */
    public static BlockHitResult findPlaceHit(BlockPos pos) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return null;
        Vec3d eye = p.getEyePos();
        double reach = p.getBlockInteractionRange() - 0.15;
        BlockPos bestN = null;
        Direction bestFace = null;
        Vec3d bestHit = null;
        float bestCost = Float.MAX_VALUE;
        for (Direction d : Direction.values()) {
            BlockPos n = pos.offset(d);
            BlockState ns = mc.world.getBlockState(n);
            if (ns.isReplaceable() || ns.getOutlineShape(mc.world, n).isEmpty()) continue;
            if (ctr.Shaytan.modules.player.schematica.PlacementPlanner.isInteractive(ns.getBlock())) continue;
            Direction face = d.getOpposite();
            Vec3d fc = Vec3d.ofCenter(n).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
            Vec3d toEye = eye.subtract(fc);
            // грань повёрнута к глазам (иначе это клик "сквозь блок")
            if (toEye.x * face.getOffsetX() + toEye.y * face.getOffsetY() + toEye.z * face.getOffsetZ() <= 0.02) continue;
            // точка внутри грани, чуть ближе к нам — луч упрётся в грань, а не в ребро
            Vec3d hit = fc.add(MathHelper.clamp(toEye.x, -0.35, 0.35) * (face.getOffsetX() == 0 ? 1 : 0),
                    MathHelper.clamp(toEye.y, -0.35, 0.35) * (face.getOffsetY() == 0 ? 1 : 0),
                    MathHelper.clamp(toEye.z, -0.35, 0.35) * (face.getOffsetZ() == 0 ? 1 : 0));
            if (eye.squaredDistanceTo(hit) > reach * reach) continue;
            Vec3d probe = hit.add(-face.getOffsetX() * 0.05, -face.getOffsetY() * 0.05, -face.getOffsetZ() * 0.05);
            BlockHitResult ray = mc.world.raycast(new RaycastContext(eye, probe, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, p));
            if (ray == null || ray.getType() != HitResult.Type.BLOCK || !ray.getBlockPos().equals(n)) continue;
            float cost = turnCost(hit);
            if (cost < bestCost) {
                bestCost = cost;
                bestN = n;
                bestFace = face;
                bestHit = hit;
            }
        }
        if (bestN == null) return null;
        return new BlockHitResult(bestHit, bestFace, bestN, false);
    }

    /** Навестись на грань и, когда смотрим, нажать ПКМ. @return true — действие выполнено. */
    /** Влезет ли предмет в инвентарь (пустой слот или неполная стопка того же). Иначе бот стоит на дропе вечно. */
    public static boolean hasRoomFor(ItemStack stack) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return false;
        var inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) return true;
            if (ItemStack.areItemsAndComponentsEqual(s, stack) && s.getCount() < s.getMaxCount()) return true;
        }
        return false;
    }

    public static boolean aimAndUse(BlockPos pos, Direction face) {
        Vec3d hit = Vec3d.ofCenter(pos).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
        aim(hit);
        if (!facing(hit, 20f)) return false;
        return useOn(pos, face);
    }

    /**
     * Взять в руку предмет. Если его нет в хотбаре, но есть в инвентаре — переносит в хотбар.
     * @return false, если такого нет вообще.
     */
    public static boolean select(Predicate<ItemStack> userFilter) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null) return false;
        // клиентский топор выделения (AutoSchematica) — не настоящий предмет, сервер о нём не знает
        Predicate<ItemStack> filter = s -> !ctr.Shaytan.modules.player.schematica.SelectionWand.isWand(s) && userFilter.test(s);
        if (filter.test(p.getMainHandStack())) return true;
        for (int i = 0; i < 9; i++) {
            if (filter.test(p.getInventory().getStack(i))) {
                p.getInventory().selectedSlot = i;
                return true;
            }
        }
        if (mc.currentScreen != null || mc.interactionManager == null) return false;
        for (int i = 9; i < 36; i++) {
            if (filter.test(p.getInventory().getStack(i))) {
                int hb = -1;
                for (int k = 0; k < 9; k++) {
                    if (p.getInventory().getStack(k).isEmpty()) {
                        hb = k;
                        break;
                    }
                }
                if (hb < 0) hb = p.getInventory().selectedSlot;
                // слоты 9..35 в инвентаре игрока совпадают с индексами контейнера
                mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, i, hb, SlotActionType.SWAP, p);
                p.getInventory().selectedSlot = hb;
                return filter.test(p.getInventory().getStack(hb));
            }
        }
        return false;
    }

    /** Есть ли предмет где-нибудь в инвентаре (хотбар + основной). */
    public static boolean has(Predicate<ItemStack> filter) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return false;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (filter.test(s) && !ctr.Shaytan.modules.player.schematica.SelectionWand.isWand(s)) return true;
        }
        return false;
    }

    public static double reachSq(BlockPos pos) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos));
    }
}
