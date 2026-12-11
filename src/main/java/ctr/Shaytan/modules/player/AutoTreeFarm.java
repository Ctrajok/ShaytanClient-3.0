package ctr.Shaytan.modules.player;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKey;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BindSetting;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.bot.BotMover;
import ctr.Shaytan.util.bot.BotPath;
import ctr.Shaytan.util.color.ColorUtil;

import java.io.File;
import java.nio.file.Files;
import java.util.*;

/**
 * AutoTreeFarm: рубит деревья в прямоугольной зоне и сажает новые.
 *
 * Зона задаётся 4 точками (клавиша "Поставить точку" — блок под прицелом). Пока зона не готова
 * или боту нечего делать — управление полностью у игрока (можно ходить, прыгать, бегать).
 *
 * Цикл по дереву:
 *  1. рубит все достижимые брёвна снизу вверх;
 *  2. встаёт в колонну ствола (на место срубленного основания) и строит под собой столб,
 *     пока не дорубит ствол до верха;
 *  3. так же сносит всю листву этого дерева (мотыгой/ножницами), поднимаясь по столбу;
 *  4. ломает ТОЛЬКО свои блоки столба и спускается;
 *  5. сажает саженец того же дерева ровно на место каждого основания ствола.
 */
@FunctionAnnotation(name = "AutoTreeFarm", desc = "Рубит деревья в зоне и сажает новые", type = Type.Player,
        keywords = {"деревья", "рубка", "ферма", "tree", "farm"})
public class AutoTreeFarm extends Function {
    private final ctr.Shaytan.modules.setting.ModeSetting mode = new ctr.Shaytan.modules.setting.ModeSetting("Режим", "Бот", "Бот", "Обучение");
    private final BooleanSetting resetStyle = new BooleanSetting("Сбросить обучение", false, "Забыть записанный стиль рубки");
    private final BindSetting pointKey = new BindSetting("Поставить точку", GLFW.GLFW_KEY_P);
    private final BindSetting resetKey = new BindSetting("Сбросить зону", GLFW.GLFW_KEY_O);
    private final BooleanSetting boneMeal = new BooleanSetting("Костная мука", true, "Растить саженцы костной мукой");
    private final BooleanSetting clearLeavesSet = new BooleanSetting("Сносить листву", true, "Ломать всю листву срубленного дерева");
    private final BooleanSetting useHoe = new BooleanSetting("Мотыга для листвы", true);
    private final BooleanSetting pillar = new BooleanSetting("Ставить блоки под себя", true, "Чтобы достать до верха ствола и листвы");
    private final SliderSetting maxPillar = new SliderSetting("Макс. высота столба", 12, 2, 30, 1);
    private final BooleanSetting collect = new BooleanSetting("Подбирать дроп", true);
    private final BooleanSetting border = new BooleanSetting("Показывать границы", true);

    private static final File SAVE = new File("files/treefarm.json");
    private static final double REACH = 4.5;

    private final List<BlockPos> corners = new ArrayList<>();
    private int minX, maxX, minZ, maxZ, baseY;
    private boolean zoneReady = false;

    private final BotMover mover = new BotMover();
    private int tick = 0, repathCooldown = 0;

    // текущая работа
    private List<BlockPos> treeBases = null;     // основания ствола (1 или 4 для 2x2)
    private final Set<BlockPos> treeLogs = new LinkedHashSet<>();
    private final Set<BlockPos> treeLeaves = new LinkedHashSet<>();
    private String treeSapling = null;           // id саженца, подходящего к срубленному дереву
    private final Deque<BlockPos> pillarBlocks = new ArrayDeque<>(); // наши поставленные блоки (верхний — первый)
    private final Map<BlockPos, String> plantSpots = new LinkedHashMap<>(); // земля → нужный саженец
    private BlockPos breaking = null;
    private int breakTicks = 0;
    private final Map<BlockPos, Long> skip = new HashMap<>();
    private int idleNotice = 0;
    /** Сколько тиков подряд пытаемся посадить в одну клетку / сколько раз полили мукой один саженец. */
    private BlockPos plantPos = null;
    private int plantTicks = 0;
    private final Map<BlockPos, Integer> mealUses = new HashMap<>();
    private boolean warnedNoBlocks = false;

    public AutoTreeFarm() {
        addSettings(mode, pointKey, resetKey, boneMeal, clearLeavesSet, useHoe, pillar, maxPillar, collect, border, resetStyle);
        loadZone();
    }

    @Override
    protected void onEnable() {
        loadStyle();
        resetJob();
        warnedNoBlocks = false;
        if (!zoneReady) {
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "AutoTreeFarm",
                    "Отметь 4 угла зоны: смотри на блок и жми " + key(pointKey.getKey()), 5);
        }
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        stopBreaking();
        mover.stop();
        saveStyle();
        super.onDisable();
    }

    private void resetJob() {
        mealUses.clear();
        treeBases = null;
        treeLogs.clear();
        treeLeaves.clear();
        stopBreaking();
        mover.stop();
        mover.resetEscape();
    }

    // =====================================================================================
    @Override
    public void onEvent(Event event) {
        if (event instanceof EventKey k) {
            onKey(k.key);
            return;
        }
        if (event instanceof EventRender3D) {
            BotMover.frame();
            return;
        }
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null) return;
        tick++;
        if (resetStyle.get()) {
            resetStyle.set(false);
            style = new TreeStyle();
            saveStyle();
        }
        if (mode.is("Обучение")) {
            // рубишь ты — запоминаем как: порядок брёвен, листва, столб под собой, посадка
            stopBreaking();
            mover.stop();
            recordStyle();
            if (tick % 1200 == 0) saveStyle();
            return;
        }
        if (border.get() && tick % 4 == 0) drawBorder();
        if (!zoneReady || mc.currentScreen != null || mc.player.isDead()) {
            // пока зона не задана — бот ничего не трогает, игрок ходит сам
            stopBreaking();
            mover.stop();
            return;
        }
        if (AutoEat.eating) {
            stopBreaking();
            mover.stop();
            return;
        }
        if (repathCooldown > 0) repathCooldown--;
        long now = System.currentTimeMillis();
        skip.values().removeIf(t -> t < now);

        // 1. текущее дерево (ствол → листва)
        if (treeBases != null) {
            workTree();
            return;
        }
        // 2. спуск со своего столба — только когда дерево закончено
        if (!pillarBlocks.isEmpty()) {
            descend();
            return;
        }
        // 3. посадка на места срубленных деревьев
        if (!plantSpots.isEmpty() && BotMover.has(s -> s.isIn(ItemTags.SAPLINGS))) {
            if (plant()) return;
        }
        // 4. дроп в зоне
        if (collect.get() && collectItems()) return;
        // 5. готовое дерево
        if (tick % 10 == 0 && findTree()) return;
        // 6. костная мука на саженцы
        if (boneMeal.get() && BotMover.has(s -> s.isOf(Items.BONE_MEAL)) && fertilize()) return;
        // 7. делать нечего — отдаём управление игроку и ждём, пока деревья вырастут
        mover.stop();
        stopBreaking();
        if (++idleNotice == 20 * 30) {
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "AutoTreeFarm", "Готовых деревьев нет — жду, пока вырастут", 3);
        }
    }

    // ---------------------------------------------------------------- зона
    private void onKey(int key) {
        if (mc.player == null || mc.currentScreen != null) return;
        if (key == resetKey.getKey()) {
            corners.clear();
            zoneReady = false;
            plantSpots.clear();
            resetJob();
            saveZone();
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "AutoTreeFarm", "Зона сброшена", 2);
            return;
        }
        if (key != pointKey.getKey()) return;
        if (corners.size() >= 4) corners.clear();
        BlockPos p = mc.crosshairTarget instanceof BlockHitResult b && mc.crosshairTarget.getType() == HitResult.Type.BLOCK
                ? b.getBlockPos() : mc.player.getBlockPos().down();
        corners.add(p);
        if (corners.size() == 4) {
            buildZone();
            saveZone();
            Manager.NOTIFICATION_MANAGER.add(NotificationType.SUCCESS, "AutoTreeFarm",
                    "Зона готова: " + (maxX - minX + 1) + "×" + (maxZ - minZ + 1), 3);
        } else {
            zoneReady = false;
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "AutoTreeFarm", "Точка " + corners.size() + "/4: " + p.toShortString(), 2);
        }
    }

    private void buildZone() {
        minX = Integer.MAX_VALUE;
        minZ = Integer.MAX_VALUE;
        maxX = Integer.MIN_VALUE;
        maxZ = Integer.MIN_VALUE;
        baseY = Integer.MAX_VALUE;
        for (BlockPos c : corners) {
            minX = Math.min(minX, c.getX());
            maxX = Math.max(maxX, c.getX());
            minZ = Math.min(minZ, c.getZ());
            maxZ = Math.max(maxZ, c.getZ());
            baseY = Math.min(baseY, c.getY());
        }
        zoneReady = true;
    }

    private boolean inZone(BlockPos p) {
        return p.getX() >= minX && p.getX() <= maxX && p.getZ() >= minZ && p.getZ() <= maxZ
                && p.getY() >= baseY - 3 && p.getY() <= baseY + 45;
    }

    /** Листва/ветки рядом с зоной (до 4 блоков от края) — их можно рубить, дотягиваясь из зоны. */
    private boolean nearZone(BlockPos p) {
        return p.getX() >= minX - 4 && p.getX() <= maxX + 4 && p.getZ() >= minZ - 4 && p.getZ() <= maxZ + 4;
    }

    private void drawBorder() {
        int color = ColorUtil.getColorStyle(30) | 0xFF000000;
        DustParticleEffect dust = new DustParticleEffect(color & 0xFFFFFF, 1.0f);
        if (!zoneReady) {
            for (BlockPos c : corners) {
                mc.world.addParticle(dust, c.getX() + 0.5, c.getY() + 1.2, c.getZ() + 0.5, 0, 0, 0);
            }
            return;
        }
        double y = baseY + 1.15;
        Vec3d me = mc.player.getPos();
        int step = Math.max(1, (maxX - minX + maxZ - minZ) / 60);
        for (int x = minX; x <= maxX + 1; x += step) {
            spawn(dust, x, y, minZ, me);
            spawn(dust, x, y, maxZ + 1, me);
        }
        for (int z = minZ; z <= maxZ + 1; z += step) {
            spawn(dust, minX, y, z, me);
            spawn(dust, maxX + 1, y, z, me);
        }
    }

    private void spawn(DustParticleEffect dust, double x, double y, double z, Vec3d me) {
        if (me.squaredDistanceTo(x, y, z) > 64 * 64) return;
        mc.world.addParticle(dust, x, y + (Math.random() - 0.5) * 0.2, z, 0, 0.005, 0);
    }

    // ---------------------------------------------------------------- деревья
    private boolean isLog(BlockPos p) {
        return mc.world.getBlockState(p).isIn(BlockTags.LOGS);
    }

    private boolean isLeaf(BlockPos p) {
        return mc.world.getBlockState(p).isIn(BlockTags.LEAVES);
    }

    /** Ищет ближайшее готовое дерево: ствол на земле/дёрне внутри зоны и листва у верхушки. */
    private boolean findTree() {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        Vec3d me = mc.player.getPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = baseY - 2; y <= baseY + 4; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (skip.containsKey(p) || !isLog(p)) continue;
                    if (!mc.world.getBlockState(p.down()).isIn(BlockTags.DIRT)) continue;
                    if (!hasLeavesAbove(p)) continue;
                    double d = me.squaredDistanceTo(Vec3d.ofCenter(p));
                    if (d < bestD) {
                        bestD = d;
                        best = p;
                    }
                }
            }
        }
        if (best == null) return false;
        idleNotice = 0;
        // основания: ствол 1x1 или 2x2 — ищем квадрат 2x2 из брёвен на земле, содержащий best
        List<BlockPos> bases = new ArrayList<>();
        bases.add(best);
        for (int[] q : new int[][]{{0, 0}, {-1, 0}, {0, -1}, {-1, -1}}) {
            BlockPos o = best.add(q[0], 0, q[1]);
            BlockPos[] sq = {o, o.add(1, 0, 0), o.add(0, 0, 1), o.add(1, 0, 1)};
            boolean ok = true;
            for (BlockPos s : sq) if (!isLog(s) || !mc.world.getBlockState(s.down()).isIn(BlockTags.DIRT)) ok = false;
            if (ok) {
                bases = new ArrayList<>(Arrays.asList(sq));
                break;
            }
        }
        treeBases = bases;
        treeSapling = saplingFor(mc.world.getBlockState(best));
        treeLogs.clear();
        treeLeaves.clear();
        collectLogs(bases);
        if (clearLeavesSet.get() && style.clearsLeaves()) collectLeaves();
        warnedNoBlocks = false;
        return true;
    }

    /** oak_log → oak_sapling, mangrove_log → mangrove_propagule. */
    private static String saplingFor(BlockState log) {
        String id = Registries.BLOCK.getId(log.getBlock()).getPath();
        String wood = id.replace("stripped_", "").replace("_log", "").replace("_wood", "");
        if (wood.equals("mangrove")) return "mangrove_propagule";
        if (wood.equals("crimson") || wood.equals("warped")) return null;
        return wood + "_sapling";
    }

    private boolean hasLeavesAbove(BlockPos base) {
        BlockPos top = base;
        for (int i = 0; i < 30 && isLog(top.up()); i++) top = top.up();
        for (BlockPos p : BlockPos.iterate(top.add(-3, -2, -3), top.add(3, 2, 3))) {
            if (isLeaf(p)) return true;
        }
        return false;
    }

    /** Все брёвна дерева: вверх от оснований и ветки до 4 блоков в сторону (в т.ч. по диагонали вниз — акация). */
    private void collectLogs(List<BlockPos> bases) {
        Deque<BlockPos> queue = new ArrayDeque<>(bases);
        Set<BlockPos> seen = new HashSet<>(bases);
        int groundY = bases.get(0).getY();
        while (!queue.isEmpty() && treeLogs.size() < 300) {
            BlockPos p = queue.poll();
            treeLogs.add(p);
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos n = p.add(dx, dy, dz);
                if (n.getY() < groundY || seen.contains(n) || !isLog(n)) continue;
                // соседний ствол другого дерева на земле — не наш
                if (n.getY() == groundY && !bases.contains(n)) continue;
                boolean branchOk = false;
                for (BlockPos b : bases) if (Math.abs(n.getX() - b.getX()) <= 4 && Math.abs(n.getZ() - b.getZ()) <= 4) branchOk = true;
                if (!branchOk) continue;
                seen.add(n);
                queue.add(n);
            }
        }
    }

    /** Листва дерева: связная с его брёвнами, природная (не поставленная игроком). */
    private void collectLeaves() {
        Deque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>(treeLogs);
        for (BlockPos l : treeLogs) queue.add(l);
        BlockPos b0 = treeBases.get(0);
        while (!queue.isEmpty() && treeLeaves.size() < 400) {
            BlockPos p = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = p.offset(d);
                if (!seen.add(n)) continue;
                if (n.getY() <= b0.getY()) continue;
                if (Math.abs(n.getX() - b0.getX()) > 5 || Math.abs(n.getZ() - b0.getZ()) > 5) continue;
                BlockState s = mc.world.getBlockState(n);
                if (!s.isIn(BlockTags.LEAVES)) continue;
                if (s.contains(LeavesBlock.PERSISTENT) && s.get(LeavesBlock.PERSISTENT)) continue;
                if (!inZone(n) && !nearZone(n)) continue;
                treeLeaves.add(n);
                queue.add(n);
            }
        }
    }

    private void workTree() {
        treeLogs.removeIf(p -> !isLog(p));
        treeLeaves.removeIf(p -> !isLeaf(p) || skip.containsKey(p));

        // как только основание срублено — сразу запоминаем место под саженец
        for (BlockPos b : treeBases) {
            if (!isLog(b) && mc.world.getBlockState(b.down()).isIn(BlockTags.DIRT)) plantSpots.putIfAbsent(b.down(), treeSapling);
        }

        boolean logsPhase = !treeLogs.isEmpty();
        Set<BlockPos> work = logsPhase ? treeLogs : treeLeaves;
        if (work.isEmpty()) {
            // дерево полностью снесено
            stopBreaking();
            treeBases = null;
            return;
        }

        // 1. ближайший достижимый И ВИДИМЫЙ блок: брёвна — в твоём порядке (снизу вверх или сверху вниз), листва —
        //    ближайшая. Сквозь листву больше не рубим: если бревно закрыто листом — сначала этот лист.
        BlockPos target = null;
        double bestScore = Double.MAX_VALUE;
        BlockPos hidden = null;
        boolean topDown = style.topDown();
        for (BlockPos p : work) {
            if (skip.containsKey(p)) continue;
            double d = BotMover.reachSq(p);
            if (d > REACH * REACH) continue;
            double score = logsPhase ? (topDown ? -p.getY() : p.getY()) * 100 + d : d;
            if (BotMover.bestAimPoint(p) == null) {
                if (hidden == null || score < bestScore) hidden = p;
                continue;
            }
            if (score < bestScore) {
                bestScore = score;
                target = p;
            }
        }
        if (target == null && hidden != null) {
            BlockPos occ = BotMover.occluder(hidden);
            if (occ != null && (isLeaf(occ) || treeLogs.contains(occ)) && BotMover.bestAimPoint(occ) != null && BotMover.reachSq(occ) <= REACH * REACH) {
                target = occ; // мешающий лист (или бревно этого же дерева) — сначала его
            } else if (target == null) {
                // закрыто чем-то другим (земля, чужой блок) — отложим, займёмся остальным / подойдём ближе
                skip.put(hidden, System.currentTimeMillis() + 20_000L);
            }
        }
        if (target != null) {
            mover.stop();
            BlockState st = mc.world.getBlockState(target);
            if (logsPhase && isLog(target)) {
                if (!BotMover.select(s -> s.isIn(ItemTags.AXES))) BotMover.selectTool(st);
            } else if (!useHoe.get() || !BotMover.select(s -> s.isIn(ItemTags.HOES) || s.isOf(Items.SHEARS))) {
                BotMover.selectTool(st);
            }
            breakTick(target);
            return;
        }
        stopBreaking();

        // 2. до остатка не дотянуться. Высоко над нами → встаём в колонну ствола и строим столб.
        double eyeY = mc.player.getEyeY();
        BlockPos column = standColumn();
        boolean needUp = false;
        for (BlockPos p : work) {
            if (p.getY() + 0.5 > eyeY + 2.0 && column != null
                    && Math.abs(p.getX() - column.getX()) <= 4 && Math.abs(p.getZ() - column.getZ()) <= 4) {
                needUp = true;
                break;
            }
        }

        if (needUp && column != null) {
            boolean inColumn = mc.player.getBlockX() == column.getX() && mc.player.getBlockZ() == column.getZ();
            if (!inColumn) {
                if (!pillarBlocks.isEmpty()) {
                    // мы на чужом столбе — сначала спускаемся
                    descend();
                    return;
                }
                walkTo(Vec3d.ofBottomCenter(column), 0.6, () -> giveUp(work, logsPhase));
                return;
            }
            mover.stop();
            if (!pillar.get() || !style.usesPillar() || pillarBlocks.size() >= maxPillar.get().intValue()) {
                giveUp(work, logsPhase);
                return;
            }
            int r = mover.pillarStep();
            if (r == BotMover.PILLAR_PLACED) {
                pillarBlocks.push(new BlockPos(column.getX(), mc.player.getBlockY() - 1, column.getZ()));
                // уточняем: верхний блок — тот, что прямо под ногами
                BlockPos under = mc.player.getBlockPos().down();
                if (!mc.world.getBlockState(under).isAir()) {
                    pillarBlocks.pop();
                    pillarBlocks.push(under);
                }
            } else if (r == BotMover.PILLAR_BLOCKED) {
                // над головой лист/бревно — ломаем его
                BlockPos head = mc.player.getBlockPos().up(2);
                if (isLog(head) || isLeaf(head)) {
                    BotMover.selectTool(mc.world.getBlockState(head));
                    breakTick(head);
                } else {
                    giveUp(work, logsPhase);
                }
            } else if (r == BotMover.PILLAR_FAIL) {
                if (!warnedNoBlocks) {
                    warnedNoBlocks = true;
                    Manager.NOTIFICATION_MANAGER.add(NotificationType.REMOVED, "AutoTreeFarm",
                            "Нет блоков для столба — положи землю/камень в инвентарь", 4);
                }
                giveUp(work, logsPhase);
            }
            return;
        }

        // 3. остаток низко, но далеко по горизонтали — подходим к ближайшему блоку
        if (!pillarBlocks.isEmpty()) {
            descend();
            return;
        }
        BlockPos nearest = work.stream().filter(p -> !skip.containsKey(p)).min(Comparator.comparingDouble(BotMover::reachSq)).orElse(null);
        if (nearest == null) return;
        BlockPos fixed = nearest;
        walkTo(Vec3d.ofCenter(nearest), 3.2, () -> {
            skip.put(fixed, System.currentTimeMillis() + 120_000L);
            work.remove(fixed);
        });
    }

    /** Колонна, в которой стоим, чтобы подниматься вдоль ствола: срубленное основание, иначе соседняя клетка. */
    private BlockPos standColumn() {
        if (treeBases == null) return null;
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos b : treeBases) {
            if (!BotPath.walkable(mc.world, b) && !isOurPillarColumn(b)) continue;
            double d = mc.player.squaredDistanceTo(Vec3d.ofBottomCenter(b));
            if (d < bestD) {
                bestD = d;
                best = b;
            }
        }
        if (best != null) return best;
        // основание ещё не срублено (не достали) — встаём вплотную рядом
        for (BlockPos b : treeBases) {
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos n = b.offset(d);
                if (treeBases.contains(n) || !BotPath.walkable(mc.world, n) || !inZone(n)) continue;
                double dist = mc.player.squaredDistanceTo(Vec3d.ofBottomCenter(n));
                if (dist < bestD) {
                    bestD = dist;
                    best = n;
                }
            }
        }
        return best;
    }

    private boolean isOurPillarColumn(BlockPos b) {
        for (BlockPos p : pillarBlocks) if (p.getX() == b.getX() && p.getZ() == b.getZ()) return true;
        return false;
    }

    private void giveUp(Set<BlockPos> work, boolean logsPhase) {
        // выше не достать — остаток бросаем (листва осыплется сама)
        for (BlockPos p : work) skip.put(p, System.currentTimeMillis() + 120_000L);
        work.clear();
        if (logsPhase && clearLeavesSet.get()) collectLeaves();
    }

    private void walkTo(Vec3d goal, double reach, Runnable onFail) {
        if (!mover.hasPath() && repathCooldown == 0) {
            boolean stuckBefore = mover.wasStuck();
            if (!mover.pathTo(goal, reach, p -> inZone(p) || nearZone(p) && p.getY() >= baseY - 1)) {
                if ((stuckBefore || mover.inPit()) && mover.escape()) return;
                onFail.run();
                repathCooldown = 10;
                return;
            }
            mover.resetEscape();
            repathCooldown = 10;
        }
        mover.tick();
    }

    /** Ломаем ТОЛЬКО свои поставленные блоки сверху вниз и возвращаемся на исходную высоту. */
    private void descend() {
        BlockPos top = pillarBlocks.peek();
        if (top == null) return;
        if (mc.world.getBlockState(top).isReplaceable()) {
            pillarBlocks.pop();
            stopBreaking();
            return;
        }
        mover.stop();
        if (!mc.player.isOnGround()) return;
        // стоим не над столбом (столкнули) — блок всё равно ломаем, если дотягиваемся
        if (BotMover.reachSq(top) > REACH * REACH) {
            walkTo(Vec3d.ofCenter(top), 3.0, () -> pillarBlocks.pop());
            return;
        }
        BotMover.selectTool(mc.world.getBlockState(top));
        breakTick(top);
    }

    private boolean plant() {
        Iterator<Map.Entry<BlockPos, String>> it = plantSpots.entrySet().iterator();
        Map.Entry<BlockPos, String> entry = it.next();
        BlockPos spot = entry.getKey();
        BlockState ground = mc.world.getBlockState(spot);
        BlockState above = mc.world.getBlockState(spot.up());
        if (!ground.isIn(BlockTags.DIRT) || !above.isReplaceable() || above.isIn(BlockTags.SAPLINGS)) {
            it.remove();
            return false;
        }
        if (BotMover.reachSq(spot) > (REACH - 0.3) * (REACH - 0.3)) {
            walkTo(Vec3d.ofCenter(spot.up()), 2.5, it::remove);
            return true;
        }
        mover.stop();
        if (!spot.equals(plantPos)) {
            plantPos = spot;
            plantTicks = 0;
        }
        if (++plantTicks > 60) {
            // 3 с не сажается (моб стоит, блок мешает) — бросаем эту клетку, а не стоим вечно
            it.remove();
            plantPos = null;
            return false;
        }
        String want = entry.getValue();
        boolean picked = want != null && BotMover.select(s -> Registries.ITEM.getId(s.getItem()).getPath().equals(want));
        if (!picked && !BotMover.select(s -> s.isIn(ItemTags.SAPLINGS))) return false;
        if (BotMover.aimAndUse(spot, Direction.UP)) it.remove();
        return true;
    }

    private boolean fertilize() {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) for (int y = baseY - 1; y <= baseY + 3; y++) {
            BlockPos p = new BlockPos(x, y, z);
            if (skip.containsKey(p) || !mc.world.getBlockState(p).isIn(BlockTags.SAPLINGS)) continue;
            double d = mc.player.squaredDistanceTo(Vec3d.ofCenter(p));
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        if (best == null) return false;
        if (BotMover.reachSq(best) > REACH * REACH) {
            BlockPos b = best;
            walkTo(Vec3d.ofCenter(best), 2.5, () -> skip.put(b, System.currentTimeMillis() + 60_000L));
            return true;
        }
        mover.stop();
        if (mealUses.getOrDefault(best, 0) >= 16) {
            // 16 раз полили, а не растёт (темно, нет места под крону) — мука впустую; оставим его на 5 минут
            skip.put(best, System.currentTimeMillis() + 300_000L);
            mealUses.remove(best);
            return false;
        }
        if (tick % 4 == 0 && BotMover.select(s -> s.isOf(Items.BONE_MEAL))) {
            if (BotMover.aimAndUse(best, Direction.UP)) mealUses.merge(best, 1, Integer::sum);
        } else BotMover.aim(Vec3d.ofCenter(best));
        return true;
    }

    private boolean collectItems() {
        ItemEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof ItemEntity item) || !inZone(item.getBlockPos()) || skip.containsKey(item.getBlockPos())) continue;
            if (!BotMover.hasRoomFor(item.getStack())) continue; // инвентарь полон — не ходим к дропу зря
            double d = mc.player.squaredDistanceTo(item);
            if (d < bestD) {
                bestD = d;
                best = item;
            }
        }
        if (best == null || bestD < 0.6) return false;
        ItemEntity it = best;
        if (!mover.hasPath() && repathCooldown == 0) {
            if (!mover.pathTo(best.getPos(), 0.9, this::inZone)) {
                skip.put(it.getBlockPos(), System.currentTimeMillis() + 20_000L);
                return false;
            }
            repathCooldown = 15;
        }
        return mover.tick();
    }

    // ---------------------------------------------------------------- ломание
    private void breakTick(BlockPos pos) {
        if (!pos.equals(breaking)) {
            stopBreaking();
            breaking = pos;
            breakTicks = 0;
        }
        if (++breakTicks > 20 * 20) {
            // 20 секунд не ломается — пропускаем блок
            skip.put(pos, System.currentTimeMillis() + 60_000L);
            treeLogs.remove(pos);
            treeLeaves.remove(pos);
            pillarBlocks.remove(pos);
            stopBreaking();
            return;
        }
        // честно: только если луч попадает в сам блок (не сквозь листву/соседние блоки)
        if (!BotMover.breakBlockStrict(pos)) {
            skip.put(pos, System.currentTimeMillis() + 15_000L);
            stopBreaking();
        }
    }

    private void stopBreaking() {
        if (breaking != null && mc.interactionManager != null) mc.interactionManager.cancelBlockBreaking();
        breaking = null;
    }

    // ---------------------------------------------------------------- обучение подражанием

    /** Как рубишь ты: порядок брёвен, сносишь ли листву, строишь ли столб под собой, сажаешь ли саженцы. */
    private static final class TreeStyle {
        int logs = 0, leaves = 0, up = 0, down = 0, pillars = 0, plants = 0;

        boolean learned() {
            return logs >= 20;
        }

        boolean topDown() {
            return learned() && down > up * 1.5;
        }

        boolean clearsLeaves() {
            return !learned() || leaves >= logs * 0.5;
        }

        boolean usesPillar() {
            return !learned() || pillars > 0;
        }
    }

    private static final File STYLE_FILE = new File("files/tree_style.json");
    private TreeStyle style = new TreeStyle();
    private BlockPos styleAim = null, lastLogBroken = null, lastFeetBelow = null;
    private boolean lastBelowAir = false;

    private void recordStyle() {
        var w = mc.world;
        // сломанный блок: держал ЛКМ на блоке, теперь там пусто
        if (styleAim != null && w.getBlockState(styleAim).isAir()) {
            if (lastAimWasLog) {
                style.logs++;
                if (lastLogBroken != null) {
                    if (styleAim.getY() > lastLogBroken.getY()) style.up++;
                    else if (styleAim.getY() < lastLogBroken.getY()) style.down++;
                }
                lastLogBroken = styleAim;
            } else if (lastAimWasLeaf) {
                style.leaves++;
            }
        }
        styleAim = null;
        if (mc.options.attackKey.isPressed() && mc.crosshairTarget instanceof net.minecraft.util.hit.BlockHitResult bh
                && bh.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK) {
            styleAim = bh.getBlockPos();
            lastAimWasLog = isLog(styleAim);
            lastAimWasLeaf = isLeaf(styleAim);
        }
        // столб: блок под ногами появился, пока ты подпрыгнул (поставил под себя)
        BlockPos below = mc.player.getBlockPos().down();
        boolean airNow = w.getBlockState(below).isAir();
        if (below.equals(lastFeetBelow) && lastBelowAir && !airNow && !mc.player.isOnGround()) style.pillars++;
        lastFeetBelow = below;
        lastBelowAir = airNow;
        // посадка: в руке саженец и ты жмёшь ПКМ по земле
        if (mc.options.useKey.isPressed() && mc.player.getMainHandStack().isIn(ItemTags.SAPLINGS) && tick % 10 == 0) style.plants++;
    }

    private boolean lastAimWasLog = false, lastAimWasLeaf = false;

    private void saveStyle() {
        try {
            STYLE_FILE.getParentFile().mkdirs();
            Files.writeString(STYLE_FILE.toPath(), new com.google.gson.Gson().toJson(style));
        } catch (Exception ignored) {
        }
    }

    private void loadStyle() {
        try {
            if (STYLE_FILE.exists()) {
                TreeStyle t = new com.google.gson.Gson().fromJson(Files.readString(STYLE_FILE.toPath()), TreeStyle.class);
                if (t != null) style = t;
            }
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- сохранение зоны
    private void saveZone() {
        try {
            JsonObject o = new JsonObject();
            JsonArray arr = new JsonArray();
            for (BlockPos c : corners) {
                JsonArray a = new JsonArray();
                a.add(c.getX());
                a.add(c.getY());
                a.add(c.getZ());
                arr.add(a);
            }
            o.add("corners", arr);
            SAVE.getParentFile().mkdirs();
            Files.writeString(SAVE.toPath(), new Gson().toJson(o));
        } catch (Exception ignored) {
        }
    }

    private void loadZone() {
        try {
            if (!SAVE.exists()) return;
            JsonObject o = new Gson().fromJson(Files.readString(SAVE.toPath()), JsonObject.class);
            for (var el : o.getAsJsonArray("corners")) {
                JsonArray a = el.getAsJsonArray();
                corners.add(new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()));
            }
            if (corners.size() == 4) buildZone();
        } catch (Exception ignored) {
        }
    }

    private static String key(int code) {
        String n = GLFW.glfwGetKeyName(code, 0);
        return n == null ? String.valueOf(code) : n.toUpperCase(Locale.ROOT);
    }
}
