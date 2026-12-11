package ctr.Shaytan.modules.player;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.modules.setting.TextSetting;
import ctr.Shaytan.util.bot.BotMover;
import ctr.Shaytan.util.bot.BotPath;
import ctr.Shaytan.util.render.ProcFx;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;

/**
 * Строитель магистралей для лодок: дорога шириной 2 блока со стенками по бокам от точки А (где включил)
 * до точки Б (координаты X Z), на одной высоте.
 *
 * Дорога — это "след" квадратной кисти 2×2, протянутой по маршруту. Поэтому на повороте угол всегда
 * прокопан целиком (раньше вторая полоса считалась "справа по ходу", и на повороте оставался проход
 * в 1 блок), а внутренний угол поворота ещё и срезается — лодка проходит дугой шириной 2.
 * Стенки ставятся только вокруг следа: в клетку, куда дорога пойдёт дальше, стенка больше не встанет,
 * а если стенка уже есть (любой блок с коллизией) — ничего не ставим.
 *
 * Пол над лавой/пустотой бот ставит как человек в Scaffold «Без откатов»: подходит на шифте к краю,
 * свешивается, смотрит назад-вниз и кликает в боковую грань блока, на котором стоит. Клетку без пола
 * больше не пропускает: на неё не наступит, пока пол не встанет.
 *
 * Стенки над пустотой/лавой — как у человека: сперва опора на уровне пола сбоку от дороги (клик в боковую грань
 * пола с края на шифте или в грань предыдущей опоры), потом стенка сверху на опору (и второй ряд, если надо).
 * Клик — только когда прицел реально на нужной грани (BotMover.placeAgainstStrict), без "кликов в воздух".
 * Стенку впереди, к которой пока не прицелиться, бот не ждёт — дойдёт, и грань станет видна.
 *
 * Умный маршрут: A* окнами по ~96 блоков по загруженным чанкам — сквозь горы незерака дорога почти
 * бесплатна, над лавой — дорогая; поворот штрафуется, дорога держится прямых участков.
 *
 * Журнал: files/neurominer_logs/highway_<дата>.log — что и куда ставил/копал, где застрял.
 */
@FunctionAnnotation(name = "NetherHighway", desc = "Строит дорогу 2×N со стенками для лодок от А до Б по умному маршруту", type = Type.Player,
        keywords = {"магистраль", "дорога", "незер", "ад", "лодка", "highway", "nether", "road", "лёд"})
public class NetherHighway extends Function {
    private final TextSetting targetText = new TextSetting("Точка Б (X Z)", "0 0");
    private final SliderSetting height = new SliderSetting("Высота пола (0 — текущая)", 0, 0, 122, 1);
    private final ModeSetting floor = new ModeSetting("Пол", "Лёд, если есть", "Лёд, если есть", "Любой блок");
    private final BooleanSetting walls = new BooleanSetting("Стенки", true, "Бортики по бокам — лодка не вылетает");
    private final SliderSetting wallHeight = new SliderSetting("Высота стенок", 1, 1, 2, 1, walls::get);
    private final BooleanSetting smoothTurns = new BooleanSetting("Скруглять повороты", true,
            "На повороте срезается внутренний угол — лодка проходит дугой шириной 2, не цепляясь");
    private final BooleanSetting showRoute = new BooleanSetting("Показывать маршрут", true);
    private final SliderSetting stopHp = new SliderSetting("Стоп при HP ниже", 8, 2, 18, 1);
    private final BooleanSetting logOn = new BooleanSetting("Журнал", true,
            "Пишет files/neurominer_logs/highway_*.log: куда ставил и копал — чтобы разобрать, если бот застрял");

    private final BotMover mover = new BotMover();
    private final ctr.Shaytan.util.bot.MinerLog log = new ctr.Shaytan.util.bot.MinerLog();
    /** Что бот делает сейчас (для HUD и журнала). */
    private String action = "";
    private int roadY;               // уровень, на котором стоят ноги (пол — roadY-1)
    private BlockPos goal;           // точка Б на уровне дороги
    /** Маршрут окна: route[0] — клетка, откуда начали окно (там стоим), дальше — клетки по порядку. */
    private List<BlockPos> route = new ArrayList<>();
    private int idx = 1;
    private BlockPos anchorPrev = null; // клетка перед route[0] на прошлом окне — чтобы видеть поворот на стыке окон
    private boolean firstPlan = true;
    private int replanCooldown = 0, stuckTicks = 0, placed = 0;
    private BlockPos breaking = null;
    private boolean warnedBlocks = false;

    /** Следы дороги: пройденный (уже построен) и запланированный (текущее окно). */
    private final Set<Long> builtRoad = new HashSet<>();
    private final Set<Long> plannedRoad = new HashSet<>();
    /** Клетки, где стенку ставить нельзя (вход в дорогу за спиной в точке А). */
    private final Set<Long> noWall = new HashSet<>();

    public NetherHighway() {
        addSettings(targetText, height, floor, walls, wallHeight, smoothTurns, showRoute, stopHp, logOn);
    }

    private void log(String s) {
        if (log.isOpen()) log.line(s);
    }

    private static String xyz(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private void setAction(String a) {
        action = a;
        if (log.isOpen()) log.state(a);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null || mc.world == null) {
            setState(false);
            return;
        }
        int[] xz = parseTarget();
        if (xz == null) {
            notify("Задай точку Б: два числа «X Z» в настройке");
            setState(false);
            return;
        }
        if (!mc.world.getRegistryKey().equals(World.NETHER)) notify("Работает в любом мире, но рассчитан на Незер");
        // клетка ног с запасом: на почве душ getBlockY() даёт блок пола, и дорога строилась на блок ниже
        roadY = height.get().intValue() > 0 ? height.get().intValue() + 1 : (int) Math.floor(mc.player.getY() + 0.25);
        goal = new BlockPos(xz[0], roadY, xz[1]);
        route.clear();
        idx = 1;
        anchorPrev = null;
        firstPlan = true;
        placed = 0;
        warnedBlocks = false;
        fillCount.clear();
        skipPlace.clear();
        skipDig.clear();
        badCells.clear();
        placedAt.clear();
        builtRoad.clear();
        plannedRoad.clear();
        noWall.clear();
        placingPos = null;
        overhangTicks = 0;
        diggingTicks = 0;
        action = "";
        if (logOn.get() && log.open("highway")) {
            log("START goal " + goal.getX() + " " + goal.getZ() + " roadY " + roadY + " pos " + String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f",
                    mc.player.getX(), mc.player.getY(), mc.player.getZ()) + " walls " + walls.get() + " h " + wallHeight.get().intValue());
        }
        if (Math.abs((int) Math.floor(mc.player.getY() + 0.25) - roadY) > 1) notify("Встань на высоту дороги (Y " + roadY + ") — бот строит на одном уровне");
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        stopBreaking();
        mover.stop();
        log.close("STOP placed " + placed);
        super.onDisable();
    }

    private int[] parseTarget() {
        try {
            String[] p = targetText.getValue().trim().replace(",", " ").split("\\s+");
            return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[p.length - 1])};
        } catch (Exception e) {
            return null;
        }
    }

    private void notify(String t) {
        Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "NetherHighway", t, 4);
    }

    // ================================================================= цикл

    private int tickNo = 0;

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventRender3D) {
            BotMover.frame();
            if (showRoute.get()) renderRoute();
            return;
        }
        if (event instanceof EventRender2D e) {
            renderHud(e);
            return;
        }
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || mc.interactionManager == null) return;
        tickNo++;
        if (mc.currentScreen != null || mc.player.isDead()) {
            mover.release();
            return;
        }
        if (AutoEat.eating) {
            mover.stop();
            stopBreaking();
            return;
        }
        if (mc.player.getHealth() < stopHp.get().floatValue()) {
            notify("Мало здоровья — остановлен");
            setState(false);
            return;
        }
        BlockPos feet = BlockPos.ofFloored(mc.player.getX(), mc.player.getY() + 0.25, mc.player.getZ());
        if (Math.abs(feet.getX() - goal.getX()) + Math.abs(feet.getZ() - goal.getZ()) <= 1) {
            notify("Дорога до точки Б готова! Поставлено блоков: " + placed);
            setState(false);
            return;
        }
        if (replanCooldown > 0) replanCooldown--;
        // маршрут кончается (окно) — планируем следующий кусок от последней пройденной клетки
        if (idx >= route.size() || route.size() - idx < 6 && replanCooldown == 0) {
            BlockPos anchor = idx >= 1 && idx - 1 < route.size() ? route.get(idx - 1) : null;
            if (anchor == null || Math.abs(anchor.getX() - feet.getX()) + Math.abs(anchor.getZ() - feet.getZ()) > 3) anchor = feet;
            BlockPos prev = idx >= 2 && idx - 2 < route.size() ? route.get(idx - 2) : anchorPrev;
            if (!plan(anchor, prev)) {
                replanCooldown = 20;
                mover.stop();
                return;
            }
            replanCooldown = 60; // следующее окно — не раньше чем через 3 с (A* тяжёлый)
        }
        if (idx >= route.size()) return;
        BlockPos next = route.get(idx);
        BlockPos cur = route.get(idx - 1);
        Direction dir = dirOf(cur, next);
        if (dir == null) {
            idx++;
            return;
        }
        // 1-4. подготовить: лава, пол, стенки, проход
        if (buildCell(cur, next, dir)) {
            if (!overhanging) {
                mover.stopWalking();
                mover.set(mc.options.jumpKey, false);
                mover.set(mc.options.sneakKey, edgeNear()); // стоим у края над лавой — не соскользнуть
            }
            stuckTicks = 0;
            return;
        }
        overhanging = false;
        // 5. шаг — только на готовый пол (и не на блок, который сервер мог ещё не подтвердить)
        stopBreaking();
        setAction("иду");
        Vec3d c = Vec3d.ofBottomCenter(next);
        double dx = c.x - mc.player.getX(), dz = c.z - mc.player.getZ();
        double hd = Math.sqrt(dx * dx + dz * dz);
        if (feet.getX() == next.getX() && feet.getZ() == next.getZ() && hd < 0.45) {
            for (BlockPos f : footprintAt(idx - 1)) builtRoad.add(f.asLong());
            idx++;
            stuckTicks = 0;
            return;
        }
        if (!floorOk(next.down()) || freshlyPlaced(next.down())) {
            mover.stopWalking();
            // ждём пол: приседаем только если правда стоим у края (раньше — всегда, бот "полз" на шифте)
            mover.set(mc.options.sneakKey, edgeNear());
            if (++stuckTicks > 20 * 12) replanStuck();
            return;
        }
        float yaw = hd > 0.3 ? (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f : mc.player.getYaw();
        BotMover.aimAngles(yaw, 20f);
        // WASD к центру клетки — не ждём, пока камера точно довернётся
        mover.steerKeys(c, 0.1);
        mover.set(mc.options.sneakKey, edgeNear()); // шифт только у края, на сплошном полу идём нормально
        mover.set(mc.options.sprintKey, false);
        mover.set(mc.options.jumpKey, false);
        if (++stuckTicks > 20 * 12) replanStuck();
    }

    /** Не можем войти в клетку 12 секунд — перестраиваем маршрут. */
    private void replanStuck() {
        stuckTicks = 0;
        replanCooldown = 5;
        log("STUCK cell " + (idx < route.size() ? xyz(route.get(idx)) : "-") + " — перестраиваю маршрут");
        // эту клетку маршрут теперь обходит (дорого), иначе A* снова поведёт в то же место
        if (idx < route.size()) badCells.add(route.get(idx).asLong());
        // окно начнём заново от клетки, где стоим
        if (idx < route.size()) route = new ArrayList<>(route.subList(0, idx));
    }

    // ================================================================= след дороги

    /** Кисть 2×2: клетка маршрута + восток, юг, юго-восток. Одна и та же при любом направлении — угол всегда целый. */
    private static List<BlockPos> brush(BlockPos c) {
        return List.of(c, c.east(), c.south(), c.south().east());
    }

    private BlockPos routeAt(int k) {
        if (k >= 0 && k < route.size()) return route.get(k);
        if (k == -1) return anchorPrev;
        return null;
    }

    /** Клетки дороги, за которые отвечает клетка маршрута k: кисть + срез внутреннего угла, если в k поворот. */
    private List<BlockPos> footprintAt(int k) {
        BlockPos c = routeAt(k);
        if (c == null) return List.of();
        List<BlockPos> out = new ArrayList<>(brush(c));
        BlockPos chamfer = chamferAt(k);
        if (chamfer != null) out.add(chamfer);
        return out;
    }

    /**
     * Срез внутреннего угла поворота a → b в клетке k: угол квадрата кисти в сторону (b − a) и ещё шаг по диагонали.
     * Пример: шли на восток, повернули на север — срезается клетка на северо-западе угла.
     */
    private BlockPos chamferAt(int k) {
        if (!smoothTurns.get()) return null;
        BlockPos p = routeAt(k - 1), c = routeAt(k), n = routeAt(k + 1);
        if (p == null || c == null || n == null) return null;
        int ax = Integer.signum(c.getX() - p.getX()), az = Integer.signum(c.getZ() - p.getZ());
        int bx = Integer.signum(n.getX() - c.getX()), bz = Integer.signum(n.getZ() - c.getZ());
        if (ax == bx && az == bz) return null;
        if (ax == -bx && az == -bz) return null; // разворот — не поворот
        int vx = bx - ax, vz = bz - az;
        BlockPos best = null;
        int bestDot = Integer.MIN_VALUE;
        for (BlockPos s : brush(c)) {
            int dot = (s.getX() - c.getX()) * vx + (s.getZ() - c.getZ()) * vz;
            if (dot > bestDot) {
                bestDot = dot;
                best = s;
            }
        }
        return best == null ? null : best.add(Integer.signum(vx), 0, Integer.signum(vz));
    }

    private boolean isRoad(BlockPos p) {
        long k = new BlockPos(p.getX(), roadY, p.getZ()).asLong();
        return builtRoad.contains(k) || plannedRoad.contains(k);
    }

    private void rebuildPlanned() {
        plannedRoad.clear();
        for (int k = 0; k < route.size(); k++) for (BlockPos f : footprintAt(k)) plannedRoad.add(f.asLong());
    }

    // ================================================================= стройка

    private static final Direction[] INFLOW = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    /** Сколько раз ставили блок в клетку — защита от "поставил-сломал" по кругу. */
    private final Map<Long, Integer> fillCount = new HashMap<>();
    /**
     * Клетки, с которыми временно не получается — не залипаем на них. Раздельно для установки и копания:
     * раньше общий список мешал выкопать блок в проходе, если в эту клетку перед этим не вышло что-то поставить,
     * и бот упирался в блок посреди дороги.
     */
    private final Map<Long, Long> skipPlace = new HashMap<>();
    private final Map<Long, Long> skipDig = new HashMap<>();
    private int diggingTicks = 0;
    /** Клетки маршрута, где лава не затыкается — маршрут их обходит. */
    private final Set<Long> badCells = new HashSet<>();
    /** Когда (тик) мы поставили блок пола — на него не наступаем, пока сервер не успел бы его откатить. */
    private final Map<Long, Integer> placedAt = new HashMap<>();
    private BlockPos placingPos = null;
    private int placingTicks = 0;
    private boolean overhanging = false;
    private int overhangTicks = 0;

    private boolean skipped(BlockPos p) {
        Long t = skipPlace.get(p.asLong());
        return t != null && t > System.currentTimeMillis();
    }

    private boolean digSkipped(BlockPos p) {
        Long t = skipDig.get(p.asLong());
        return t != null && t > System.currentTimeMillis();
    }

    private void skip(BlockPos p, long ms) {
        skipPlace.put(p.asLong(), System.currentTimeMillis() + ms);
        log("SKIP place " + xyz(p) + " " + ms + "ms (" + action + ")");
    }

    private boolean freshlyPlaced(BlockPos p) {
        Integer t = placedAt.get(p.asLong());
        return t != null && tickNo - t < 6;
    }

    /** Клетки дороги вокруг нас: прошлая, текущая и следующая клетки маршрута (с кистью и срезами). */
    private Set<BlockPos> workCells() {
        Set<BlockPos> s = new LinkedHashSet<>();
        for (int k = idx - 2; k <= idx; k++) s.addAll(footprintAt(k));
        return s;
    }

    /** @return true — тик занят стройкой. */
    private boolean buildCell(BlockPos cur, BlockPos next, Direction dir) {
        Set<BlockPos> lanes = workCells();
        Set<BlockPos> pass = new HashSet<>();
        for (BlockPos l : lanes) {
            pass.add(l);
            pass.add(l.up());
        }
        // 1. лава, которая может натечь в проход (с потолка, из стенок, спереди): затыкаем её там, где она
        //    входит, — блок становится частью стенки/потолка. Источник лавы — в первую очередь.
        BlockPos plug = null;
        double best = Double.MAX_VALUE;
        for (BlockPos p : pass) {
            for (Direction d : INFLOW) {
                BlockPos n = p.offset(d);
                if (pass.contains(n) || !isLava(n) || !inReach(n) || skipped(n)) continue;
                double sc = BotMover.reachSq(n) - (mc.world.getFluidState(n).isStill() ? 6 : 0);
                // затычка в клетку будущей дороги потом придётся выкапывать — только если иначе никак
                if (isRoadLevel(n)) sc += 8;
                if (sc < best) {
                    best = sc;
                    plug = n;
                }
            }
        }
        if (plug != null) {
            setAction("затыкаю лаву");
            return place(plug, false, "PLUG");
        }
        // 2. лава в самом проходе (подпитки уже нет) — заливаем, ниже прокопаем
        for (BlockPos l : lanes) {
            for (BlockPos q : new BlockPos[]{l, l.up()}) {
                if (isLava(q) && inReach(q) && !skipped(q)) {
                    if (fillCount.getOrDefault(q.asLong(), 0) >= 3) {
                        // заливали уже трижды, а лава возвращается (подпитка вне досягаемости) — обходим это место
                        lavaLoop(next);
                        return true;
                    }
                    setAction("заливаю лаву в проходе");
                    return place(q, false, "LAVAFILL");
                }
            }
        }
        // 3. пол: любой твёрдый блок подходит (в горе пол уже есть — ничего не ставим). Лава и пустота
        //    в полу больше не пропускаются: ставим с края, как в Scaffold.
        List<BlockPos> floors = new ArrayList<>();
        for (BlockPos l : lanes) {
            BlockPos f = l.down();
            if (!floorOk(f) && !skipped(f)) floors.add(l);
        }
        floors.sort(Comparator.comparingDouble(l -> BotMover.reachSq(l.down())));
        for (BlockPos l : floors) {
            BlockPos f = l.down();
            if (!inReach(f)) continue;
            if (!replaceable(f) && !isLava(f)) {
                if (digSkipped(f)) continue;
                return dig(f); // гриб/факел/цепь не держат — убрать, потом положить блок
            }
            if (BotMover.canPlaceAgainst(f)) {
                overhanging = false;
                setAction("кладу пол");
                return place(f, true, "FLOOR");
            }
            BlockPos from = overhangFrom(l);
            if (from != null) {
                setAction("кладу пол с края");
                return overhang(from, l, true, "FLOOR_EDGE");
            }
        }
        // 4. стенки: опора сбоку от пола → стенка на опоре (→ второй ряд). В саму дорогу — никогда.
        if (walls.get() && !windowEnd()) {
            Boolean r = buildWalls(dir);
            if (r != null) return r;
        }
        overhanging = false;
        overhangTicks = 0;
        // 5. проход высотой 2 во всех клетках следа: сначала голова, потом ноги
        List<BlockPos> digs = new ArrayList<>();
        for (BlockPos l : lanes) {
            for (BlockPos q : new BlockPos[]{l.up(), l}) {
                if (BotPath.passable(mc.world, q)) continue;
                BlockState st = mc.world.getBlockState(q);
                if (st.getHardness(mc.world, q) < 0) continue; // бедрок
                if (!inReach(q) || digSkipped(q)) continue;
                digs.add(q);
            }
        }
        if (!digs.isEmpty()) {
            setAction("копаю проход");
            if (breaking != null && digs.contains(breaking)) return dig(breaking); // не бросаем начатый блок
            // ближе всего к прицелу — голова почти не дёргается между блоками
            digs.sort(Comparator.comparingDouble(q -> BotMover.turnCost(q) + (q.getY() > roadY ? -5 : 0)));
            return dig(digs.get(0));
        }
        placingPos = null;
        return false;
    }

    /**
     * Места стенок: боковые соседи следа дороги вокруг текущей и пройденных клеток (не следующей: туда ещё не дошли,
     * и к опоре впереди не прицелиться). Сама дорога и вход за спиной в точке А — не стенка.
     */
    private List<BlockPos> wallColumns() {
        Set<BlockPos> out = new LinkedHashSet<>();
        for (int k = idx - 3; k <= idx - 1; k++) {
            for (BlockPos l : footprintAt(k)) {
                for (Direction d : Direction.Type.HORIZONTAL) {
                    BlockPos w = l.offset(d);
                    if (isRoad(w) || noWall.contains(w.asLong())) continue;
                    out.add(w);
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** Клетка дальше по ходу, чем мы стоим (к её опоре сейчас не прицелиться — подождёт, пока дойдём). */
    private boolean ahead(BlockPos w, Direction dir) {
        double along = (w.getX() + 0.5 - mc.player.getX()) * dir.getOffsetX() + (w.getZ() + 0.5 - mc.player.getZ()) * dir.getOffsetZ();
        return along > 0.3;
    }

    /**
     * Стенки, как ставит человек: под местом стенки пустота/лава — сначала опора на уровне пола (кликом в боковую грань
     * пола, свесившись с края на шифте, или в грань соседней опоры), потом на неё стенка, потом (если надо) второй ряд.
     * @return null — со стенками сейчас делать нечего (или всё оставшееся впереди), иначе — тик занят.
     */
    private Boolean buildWalls(Direction dir) {
        List<BlockPos> cols = wallColumns();
        cols.sort(Comparator.comparingDouble(BotMover::reachSq));
        int hgt = Math.max(1, wallHeight.get().intValue());
        for (BlockPos w : cols) {
            if (!inReach(w)) continue;
            boolean front = ahead(w, dir);
            // а) опора на уровне пола
            BlockPos s = w.down();
            if (!wallOk(s)) {
                if (skipped(s) || !inReach(s)) continue;
                if (!replaceable(s) && !isLava(s)) {
                    if (digSkipped(s)) continue;
                    setAction("убираю мусор под стенкой");
                    return dig(s);
                }
                if (BotMover.canPlaceAgainst(s)) {
                    overhanging = false;
                    setAction("опора стенки");
                    return place(s, false, "SUPPORT");
                }
                if (front) continue; // дойдём — грань предыдущей опоры станет видна, свешиваться не надо
                BlockPos from = overhangFrom(w);
                if (from != null) {
                    setAction("опора стенки с края");
                    return overhang(from, w, false, "SUPPORT_EDGE");
                }
                continue;
            }
            // б) стенка на опоре (и второй ряд)
            for (int h = 0; h < hgt; h++) {
                BlockPos t = w.up(h);
                if (wallOk(t)) continue;
                if (skipped(t) || !inReach(t)) break;
                if (!replaceable(t) && !isLava(t)) {
                    if (digSkipped(t)) break;
                    setAction("убираю мусор на месте стенки");
                    return dig(t);
                }
                if (BotMover.canPlaceAgainst(t)) {
                    overhanging = false;
                    setAction(h == 0 ? "стенка" : "стенка, 2-й ряд");
                    return place(t, false, h == 0 ? "WALL" : "WALL2");
                }
                if (!front) skip(t, 3000);
                break;
            }
        }
        return null;
    }

    /** Конец окна маршрута (не точка Б): впереди дороги ещё нет в плане — стенки поперёк не ставим, ждём новое окно. */
    private boolean windowEnd() {
        if (route.isEmpty()) return true;
        BlockPos last = route.get(route.size() - 1);
        boolean toGoal = last.getX() == goal.getX() && last.getZ() == goal.getZ();
        return !toGoal && idx >= route.size() - 2;
    }

    /** Клетка на уровне дороги (ноги/голова), которая входит в след дороги. */
    private boolean isRoadLevel(BlockPos p) {
        return (p.getY() == roadY || p.getY() == roadY + 1) && isRoad(p);
    }

    /**
     * Откуда свеситься, чтобы поставить пол под клеткой l: соседняя клетка дороги с готовым полом и свободным
     * проходом, ближайшая к нам. null — пока неоткуда (дойдём ближе).
     */
    private BlockPos overhangFrom(BlockPos l) {
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos b = l.offset(d);
            if (!isRoad(b) || !floorOk(b.down()) || freshlyPlaced(b.down())) continue;
            if (!BotPath.passable(mc.world, b) || !BotPath.passable(mc.world, b.up())) continue;
            Vec3d stand = Vec3d.ofBottomCenter(b);
            double dist = Math.hypot(stand.x - mc.player.getX(), stand.z - mc.player.getZ());
            if (dist > 2.6) continue; // идти дальше — это уже шаг маршрута
            if (dist < bd) {
                bd = dist;
                best = b;
            }
        }
        return best;
    }

    /**
     * Блок под клеткой l (пол дороги или опору стенки) ставим "с края", как человек в Scaffold «Без откатов»: стоим в
     * соседней клетке from, на шифте подходим к краю в сторону l, свешиваемся, смотрим назад-вниз и кликаем в боковую
     * грань блока под ногами. ice — для пола (лёд, если есть), для опоры — обычный блок.
     */
    private boolean overhang(BlockPos from, BlockPos l, boolean ice, String reason) {
        Direction d = dirOf(from, l);
        if (d == null) return false;
        overhanging = true;
        stopBreaking();
        if (++overhangTicks > 20 * 8) {
            // 8 секунд не выходит — пропускаем клетку ненадолго (маршрут сам перестроится, если застрянем)
            overhangTicks = 0;
            skip(l.down(), 4000);
            return true;
        }
        Vec3d base = Vec3d.ofBottomCenter(from);
        Vec3d stand = base.add(d.getOffsetX() * 0.85, 0, d.getOffsetZ() * 0.85); // за краем — шифт сам остановит у края
        mover.set(mc.options.sneakKey, true);
        mover.set(mc.options.sprintKey, false);
        mover.set(mc.options.jumpKey, false);
        mc.player.setSprinting(false);
        // насколько свесились за край (центр игрока за плоскостью грани)
        double edge = d.getAxis() == Direction.Axis.X ? from.getX() + (d.getOffsetX() > 0 ? 1 : 0) : from.getZ() + (d.getOffsetZ() > 0 ? 1 : 0);
        double pos = d.getAxis() == Direction.Axis.X ? mc.player.getX() : mc.player.getZ();
        double over = (pos - edge) * (d.getAxis() == Direction.Axis.X ? d.getOffsetX() : d.getOffsetZ());
        // держимся по центру полосы, к краю — шагом
        mover.steerKeys(stand, 0.05);
        BlockPos f = l.down();
        if (BotMover.canPlaceAgainst(f) && (over > 0.08 || mc.player.getVelocity().horizontalLengthSquared() < 1e-4 && over > -0.05)) {
            return place(f, ice, reason);
        }
        // пока подходим — камера уже поворачивается назад-вниз, как у человека
        BotMover.aimAngles(d.getOpposite().getPositiveHorizontalDegrees(), 78f, 16f);
        return true;
    }

    /** Лава в проходе возвращается снова и снова — запоминаем клетку как плохую и строим маршрут в обход. */
    private void lavaLoop(BlockPos next) {
        badCells.add(new BlockPos(next.getX(), roadY, next.getZ()).asLong());
        notify("Лава не затыкается — обхожу это место");
        log("LAVALOOP " + xyz(next));
        stopBreaking();
        replanCooldown = 5;
        if (idx < route.size()) route = new ArrayList<>(route.subList(0, idx));
        fillCount.clear();
    }

    private boolean dig(BlockPos q) {
        BotMover.selectTool(mc.world.getBlockState(q));
        if (!q.equals(breaking)) {
            stopBreaking();
            breaking = q;
            diggingTicks = 0;
            log("DIG " + xyz(q) + " " + net.minecraft.registry.Registries.BLOCK.getId(mc.world.getBlockState(q).getBlock()).getPath() + " (" + action + ")");
        }
        placingPos = null;
        // блок не ломается 8 с (не виден/не достать) — пропускаем ненадолго, а не долбим вечно
        // (обсидиан/обломки ломаются долго — им 30 с)
        int limit = mc.world.getBlockState(q).getHardness(mc.world, q) >= 20 ? 20 * 30 : 20 * 8;
        if (++diggingTicks > limit) {
            skipDig.put(q.asLong(), System.currentTimeMillis() + 5000);
            log("SKIP dig " + xyz(q));
            stopBreaking();
            return true;
        }
        BotMover.breakBlock(q);
        return true;
    }

    private boolean inReach(BlockPos p) {
        return BotMover.reachSq(p) <= 4.4 * 4.4;
    }

    private boolean replaceable(BlockPos p) {
        return mc.world.getBlockState(p).isReplaceable();
    }

    /** Пол годится: на нём можно стоять (почва душ, плита сверху, ступенька — тоже пол, ставить ничего не надо). */
    private boolean floorOk(BlockPos p) {
        if (isLava(p)) return false;
        BlockState s = mc.world.getBlockState(p);
        if (s.isReplaceable()) return false;
        var shape = s.getCollisionShape(mc.world, p);
        return !shape.isEmpty() && shape.getMax(Direction.Axis.Y) >= 0.5;
    }

    /** Стенка годится: любой блок с коллизией (лодка не проедет сквозь). */
    private boolean wallOk(BlockPos p) {
        if (isLava(p)) return false;
        BlockState s = mc.world.getBlockState(p);
        return !s.isReplaceable() && !s.getCollisionShape(mc.world, p).isEmpty();
    }

    private boolean isLava(BlockPos p) {
        return mc.world.getFluidState(p).isIn(FluidTags.LAVA);
    }

    /**
     * Поставить блок в pos "честно": кликом по видимой грани твёрдого соседа (не в воздух).
     * ice — для пола: лёд, если есть. Не выходит 2.5 с — клетка пропускается ненадолго, чтобы не залипать.
     */
    private boolean place(BlockPos pos, boolean ice, String reason) {
        boolean ok = ice && floor.is("Лёд, если есть")
                ? BotMover.select(s -> s.isOf(Items.BLUE_ICE)) || BotMover.select(s -> s.isOf(Items.PACKED_ICE)) || BotMover.select(this::filler)
                : BotMover.select(this::filler);
        if (!ok) {
            if (!warnedBlocks) {
                warnedBlocks = true;
                notify("Нет блоков! Положи незерак/булыжник (и лёд для пола)");
            }
            setState(false);
            return true;
        }
        stopBreaking();
        if (!pos.equals(placingPos)) {
            placingPos = pos;
            placingTicks = 0;
        }
        if (++placingTicks > 50) {
            skip(pos, 6000);
            placingPos = null;
            return true;
        }
        // клик — только когда прицел реально на нужной грани (никаких "кликов по воздуху")
        int r = BotMover.placeAgainstStrict(pos);
        if (r == BotMover.PLACE_DONE) {
            placed++;
            fillCount.merge(pos.asLong(), 1, Integer::sum);
            placedAt.put(pos.asLong(), tickNo);
            overhangTicks = 0;
            placingTicks = Math.max(placingTicks, 30); // клик был; если блок не появится — скоро сдадимся
            log("PLACE " + reason + " " + xyz(pos) + (isRoadLevel(pos) ? " (В ДОРОГЕ)" : "")
                    + String.format(java.util.Locale.ROOT, " from %.2f %.2f %.2f yaw %.0f pitch %.0f",
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYaw(), mc.player.getPitch()));
        } else if (r == BotMover.PLACE_NO_SUPPORT && !overhanging) {
            skip(pos, 3000);
            placingPos = null;
        }
        return true;
    }

    /**
     * Нужен ли шифт: стоим у самого края, за которым нет пола (пустота/лава). На сплошном полу (в горе) не приседаем.
     * Радиус 0.45, а не 0.7: с 0.7 бот, идущий по центру полосы готовой дороги без стенок, "видел" пустоту сбоку
     * и всю дорогу шёл на шифте. Теперь шифт — только когда центр игрока реально у края (меньше полублока).
     */
    private boolean edgeNear() {
        if (!mc.player.isOnGround()) return false;
        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            double px = x + Math.cos(a) * 0.45, pz = z + Math.sin(a) * 0.45;
            BlockPos at = BlockPos.ofFloored(px, y + 0.1, pz);
            if (!BotPath.passable(mc.world, at)) continue; // стенка — не край
            BlockPos below = BlockPos.ofFloored(px, y - 0.5, pz);
            if (isLava(below) || BotPath.passable(mc.world, below)) return true;
        }
        return false;
    }

    /** Заполнитель для стенок/опор: полный блок, не лёд, не ценное, не падающее. */
    private boolean filler(ItemStack s) {
        if (!BotMover.isScaffoldBlock(s)) return false;
        if (s.isOf(Items.BLUE_ICE) || s.isOf(Items.PACKED_ICE) || s.isOf(Items.ICE)) return false;
        if (!(s.getItem() instanceof BlockItem bi)) return false;
        String id = net.minecraft.registry.Registries.ITEM.getId(s.getItem()).getPath();
        return !id.contains("diamond") && !id.contains("netherite") && !id.contains("gold") && !id.contains("emerald")
                && !id.contains("ancient_debris") && !id.contains("obsidian") && bi.getBlock() != Blocks.MAGMA_BLOCK;
    }

    private static Direction dirOf(BlockPos a, BlockPos b) {
        int dx = Integer.signum(b.getX() - a.getX()), dz = Integer.signum(b.getZ() - a.getZ());
        if (dx != 0 && dz == 0) return dx > 0 ? Direction.EAST : Direction.WEST;
        if (dz != 0 && dx == 0) return dz > 0 ? Direction.SOUTH : Direction.NORTH;
        return null;
    }

    private void stopBreaking() {
        if (breaking != null && mc.interactionManager != null) mc.interactionManager.cancelBlockBreaking();
        breaking = null;
    }

    // ================================================================= умный маршрут

    /** Ведущий столбец кисти при шаге в направлении d (клетки, которые этот шаг добавляет к дороге). */
    private static BlockPos[] leading(BlockPos c, Direction d) {
        return switch (d) {
            case EAST -> new BlockPos[]{c.east(), c.south().east()};
            case SOUTH -> new BlockPos[]{c.south(), c.south().east()};
            case WEST -> new BlockPos[]{c, c.south()};
            default -> new BlockPos[]{c, c.east()};
        };
    }

    /**
     * Стоимость клетки маршрута в блоках (сколько надо поставить) + немного за копание.
     * Незагруженные чанки — средняя оценка.
     */
    private double cellCost(BlockPos c, Direction dir) {
        if (!mc.world.isChunkLoaded(c.getX() >> 4, c.getZ() >> 4)) return 2.0;
        double cost = badCells.contains(c.asLong()) ? 30 : 0;
        for (BlockPos l : leading(c, dir)) {
            if (!floorOk(l.down())) cost += 1;                  // пол
            for (BlockPos q : new BlockPos[]{l, l.up()}) {
                BlockState st = mc.world.getBlockState(q);
                if (isLava(q)) cost += 1.5;                         // заделать + прокопать
                else if (st.getHardness(mc.world, q) < 0) return -1; // бедрок
                else if (st.isOf(Blocks.ANCIENT_DEBRIS)) cost += 6; // очень долго копать
                else if (!BotPath.passable(mc.world, q)) cost += 0.12; // прокопать — блоки не тратим
            }
            if (isLava(l.up(2))) cost += 1;
        }
        if (walls.get()) {
            // стенки по бокам кисти: для хода по X — на z−1 и z+2, по Z — на x−1 и x+2
            boolean alongX = dir.getAxis() == Direction.Axis.X;
            BlockPos[] lead = leading(c, dir);
            BlockPos a = alongX ? new BlockPos(lead[0].getX(), c.getY(), c.getZ() - 1) : new BlockPos(c.getX() - 1, c.getY(), lead[0].getZ());
            BlockPos b = alongX ? new BlockPos(lead[0].getX(), c.getY(), c.getZ() + 2) : new BlockPos(c.getX() + 2, c.getY(), lead[0].getZ());
            if (!wallOk(a)) cost += 1;
            if (!wallOk(b)) cost += 1;
        }
        return cost;
    }

    /** A* по (x,z) на уровне дороги до точки на ~96 блоков ближе к Б. route[0] = start. */
    private boolean plan(BlockPos startCell, BlockPos prevCell) {
        int window = 96;
        double total = Math.hypot(goal.getX() - startCell.getX(), goal.getZ() - startCell.getZ());
        BlockPos sub;
        if (total <= window) sub = goal;
        else {
            double k = window / total;
            sub = new BlockPos((int) Math.round(startCell.getX() + (goal.getX() - startCell.getX()) * k), roadY,
                    (int) Math.round(startCell.getZ() + (goal.getZ() - startCell.getZ()) * k));
        }
        BlockPos s0 = new BlockPos(startCell.getX(), roadY, startCell.getZ());
        Direction startDir = prevCell == null ? null : dirOf(prevCell, s0);
        PriorityQueue<double[]> open = new PriorityQueue<>(Comparator.comparingDouble(x -> x[0]));
        Map<Long, Double> best = new HashMap<>();
        Map<Long, Long> parent = new HashMap<>();
        Map<Long, Integer> dirOfNode = new HashMap<>();
        best.put(s0.asLong(), 0.0);
        if (startDir != null) dirOfNode.put(s0.asLong(), startDir.ordinal());
        open.add(new double[]{0, 0, s0.asLong()});
        int expanded = 0;
        long found = Long.MIN_VALUE;
        int margin = 24;
        int minX = Math.min(s0.getX(), sub.getX()) - margin, maxX = Math.max(s0.getX(), sub.getX()) + margin;
        int minZ = Math.min(s0.getZ(), sub.getZ()) - margin, maxZ = Math.max(s0.getZ(), sub.getZ()) + margin;
        while (!open.isEmpty() && expanded < 60000) {
            double[] n = open.poll();
            long key = (long) n[2];
            if (n[1] > best.getOrDefault(key, Double.MAX_VALUE) + 1e-6) continue;
            expanded++;
            BlockPos cur = BlockPos.fromLong(key);
            if (cur.getX() == sub.getX() && cur.getZ() == sub.getZ()) {
                found = key;
                break;
            }
            Integer pd = dirOfNode.get(key);
            for (Direction d : Direction.Type.HORIZONTAL) {
                if (pd != null && d.getOpposite().ordinal() == pd) continue; // разворот на месте лодке не нужен
                BlockPos nb = cur.offset(d);
                if (nb.getX() < minX || nb.getX() > maxX || nb.getZ() < minZ || nb.getZ() > maxZ) continue;
                double cc = cellCost(nb, d);
                if (cc < 0) continue;
                double g = n[1] + 1.0 + cc * 2.0 + (pd != null && pd != d.ordinal() ? 3.0 : 0); // блок = 2 шага, поворот = 3
                long nk = nb.asLong();
                if (g < best.getOrDefault(nk, Double.MAX_VALUE)) {
                    best.put(nk, g);
                    parent.put(nk, key);
                    dirOfNode.put(nk, d.ordinal());
                    double h = Math.abs(nb.getX() - sub.getX()) + Math.abs(nb.getZ() - sub.getZ());
                    open.add(new double[]{g + h * 1.2, g, nk});
                }
            }
        }
        if (found == Long.MIN_VALUE) {
            notify("Не нашёл проход к точке Б на этой высоте");
            return false;
        }
        LinkedList<BlockPos> out = new LinkedList<>();
        for (long k = found; k != s0.asLong(); k = parent.get(k)) out.addFirst(BlockPos.fromLong(k));
        out.addFirst(s0);
        anchorPrev = prevCell == null ? null : new BlockPos(prevCell.getX(), roadY, prevCell.getZ());
        route = new ArrayList<>(out);
        idx = 1;
        rebuildPlanned();
        log("PLAN from " + xyz(s0) + " to " + xyz(route.get(route.size() - 1)) + " cells " + route.size());
        if (firstPlan && route.size() > 1) {
            // вход в дорогу за спиной в точке А не замуровываем
            Direction d0 = dirOf(route.get(0), route.get(1));
            if (d0 != null) for (BlockPos f : brush(route.get(0))) {
                BlockPos back = f.offset(d0.getOpposite());
                if (!isRoad(back)) noWall.add(back.asLong());
            }
            firstPlan = false;
        }
        return route.size() > 1;
    }

    // ================================================================= отрисовка

    private void renderRoute() {
        if (route.size() < 2 || mc.gameRenderer == null) return;
        var cam = mc.gameRenderer.getCamera();
        Vec3d c = cam.getPos();
        ProcFx.begin(cam, false);
        int col = ctr.Shaytan.util.color.ColorUtil.getColorStyle(30) | 0xFF000000;
        // линия по центру дороги 2×2 (угол кисти), а не по краю полосы
        for (int i = Math.max(1, idx); i < route.size(); i++) {
            BlockPos a = route.get(i - 1), b = route.get(i);
            float k = 1f - Math.min(1f, (i - idx) / 96f);
            ProcFx.edge(a.getX() + 1 - c.x, roadY + 0.05 - c.y, a.getZ() + 1 - c.z, b.getX() + 1 - c.x, roadY + 0.05 - c.y, b.getZ() + 1 - c.z,
                    0.04f, ctr.Shaytan.util.color.ColorUtil.applyAlpha(col, 0.25f + 0.6f * k));
        }
        ProcFx.end();
    }

    private void renderHud(EventRender2D e) {
        var f = ctr.Shaytan.manager.fontManager.FontUtils.sf_medium[12];
        if (f == null || mc.player == null || goal == null) return;
        int left = (int) Math.hypot(goal.getX() - mc.player.getX(), goal.getZ() - mc.player.getZ());
        String text = "NetherHighway · до Б " + left + " м · Y " + roadY + " · поставлено " + placed + (action.isEmpty() ? "" : " · " + action);
        var m = e.getMatrixStack();
        float w = f.getWidth(text) + 16, h = 14, x = mc.getWindow().getScaledWidth() / 2f - w / 2f, y = 20;
        ctr.Shaytan.util.render.RenderUtil.drawRoundedRect(m, x, y, w, h, 5, 0xC80D0E13);
        ctr.Shaytan.util.render.RenderUtil.drawRoundedRect(m, x + 4, y + 5, 4, 4, 2, 0xFF7AD8FF);
        f.drawLeftAligned(m, text, x + 11, y + (h - f.getHeight()) / 2f + 0.5f, 0xFFF2F3F6);
    }
}
