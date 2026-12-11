package ctr.Shaytan.modules.player;

import net.minecraft.block.*;
import net.minecraft.client.render.Camera;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Hand;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.bot.BotMover;
import ctr.Shaytan.util.bot.BotPath;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.ProcFx;

import java.util.*;

/**
 * NetheriteMiner: сам ищет древние обломки в аду и прокапывается к ним.
 *
 * Как работает:
 * 1. Сканирует загруженные чанки вокруг (быстро — по палитре секций) и берёт ближайший обломок.
 * 2. Строит путь A* "сквозь породу": шаги по горизонтали и ступеньками вверх/вниз, цена — время
 *    копания. Клетки с лавой запрещены, клетки рядом с лавой сильно штрафуются (обходим лаву),
 *    гравий сверху тоже штрафуется. Под ногами всегда должна быть твёрдая не опасная опора.
 * 3. Идёт по пути: ломает блоки впереди (голова → ноги), заходит в клетку. Вертикально вниз
 *    под себя не копает никогда — только лесенкой.
 * 4. Каждый тик проверяет лаву вокруг себя и следующих клеток пути: любую лаву, которая может
 *    натечь к нам, сразу заделывает блоком (незерак/камень из инвентаря). Пустоту под следующей
 *    клеткой тоже застраивает.
 * 5. Сломал обломок — подбирает его и ищет следующий.
 *
 * Страховка: горишь/в лаве — пьёт зелье огнестойкости (если есть) и отходит назад по пути;
 * мало HP или нет кирки (алмазной+) — останавливается.
 */
@FunctionAnnotation(name = "NeuroMiner", desc = "Бот-шахтёр: учится копать как ты, ищет руды с умом, обходит лаву", type = Type.Player,
        keywords = {"незерит", "обломки", "netherite", "debris", "шахта", "копать", "руда", "алмазы", "железо", "уголь", "ore", "miner"})
public class NetheriteMiner extends Function {
    private final SliderSetting scanRadius = new SliderSetting("Радиус поиска", 48, 16, 96, 8);
    private final SliderSetting lavaCost = new SliderSetting("Обход лавы", 12, 2, 40, 1);
    private final BooleanSetting fireRes = new BooleanSetting("Пить огнестойкость", true);
    private final BooleanSetting pickupDrop = new BooleanSetting("Подбирать обломки", true);
    private final BooleanSetting showPath = new BooleanSetting("Показывать путь", true);
    private final SliderSetting stopHp = new SliderSetting("Стоп при HP ниже", 8, 2, 18, 1);
    private final BooleanSetting defend = new BooleanSetting("Отбиваться от мобов", true, "Магмовые кубы, хоглины, скелеты-иссушители, ифриты");
    private final BooleanSetting showFound = new BooleanSetting("Подсвечивать найденные", true);
    private final ctr.Shaytan.modules.setting.ModeSetting mode = new ctr.Shaytan.modules.setting.ModeSetting("Режим", "Бот", "Бот", "Обучение");
    private final BooleanSetting explore = new BooleanSetting("Копать тоннели", true,
            "Когда подходящей руды рядом нет — рыть тоннели на нужной высоте (как ты в обучении)", () -> mode.is("Бот"));
    private final ctr.Shaytan.modules.setting.ModeSetting descent = new ctr.Shaytan.modules.setting.ModeSetting(() -> mode.is("Бот"),
            "Спуск", "Как я", "Как я", "Спираль", "Лесенка");
    private final BooleanSetting resetStyle = new BooleanSetting("Сбросить обучение", false, "Забыть записанный стиль копания");
    private final BooleanSetting onlyExposed = new BooleanSetting("Только открытые руды", true,
            "Как человек: идёт только к руде, которую видно (касается воздуха или воды), остальное находит, копая тоннели. "
                    + "Замурованные в камне руды на серверах — часто фейк анти-иксрея: бот лез к ним и стоял");
    private final BooleanSetting writeLog = new BooleanSetting("Писать лог", true,
            "files/neurominer_logs: в режиме Бот — что бот решил и почему стоит; в Обучении — что жмёшь и как копаешь ты");
    private final ctr.Shaytan.modules.setting.MultiSetting ores = new ctr.Shaytan.modules.setting.MultiSetting("Что копать", java.util.List.of("Древние обломки"),
            new String[]{"Древние обломки", "Алмазы", "Изумруды", "Золото", "Железо", "Медь", "Уголь", "Редстоун", "Лазурит", "Кварц", "Адское золото"});

    private final BotMover mover = new BotMover();
    private BlockPos target = null;
    private List<BlockPos> path = null;   // клетки ног
    private int index = 0;
    private BlockPos lastSafe = null;
    private final Set<BlockPos> blacklist = new HashSet<>();
    private final List<BlockPos> found = new ArrayList<>();
    private int scanCooldown = 0, repathCooldown = 0;
    private BlockPos breaking = null;
    private int breakTicks = 0, stepTicks = 0, pickupTicks = 0;
    private int mined = 0;
    private boolean warnedBlocks = false;
    /** Для какой цели построен текущий путь (обломок или клетка с выпавшим предметом). */
    private BlockPos pathGoal = null;
    /** Предметы, к которым пока не идём: id → до какого времени (мс). Раньше — навсегда, и алмаз оставался лежать. */
    private final Map<Integer, Long> ignoredItems = new HashMap<>();

    private boolean itemIgnored(int id) {
        Long until = ignoredItems.get(id);
        return until != null && until > System.currentTimeMillis();
    }

    private void ignoreItem(int id, long ms) {
        ignoredItems.put(id, System.currentTimeMillis() + ms);
    }
    private int pickupId = -1;
    private BlockPos plugging = null;
    private int plugTicks = 0;
    private boolean drinking = false;
    private int displayScan = 0;
    private int lastDir = -1;
    private final Map<Long, Double> costCache = new HashMap<>();

    // обучение и сторож от залипаний
    private final ctr.Shaytan.util.bot.MinerBrain brain = new ctr.Shaytan.util.bot.MinerBrain();
    private net.minecraft.block.BlockState breakingState = null;
    private int idleTicks = 0, stuckCount = 0, brainTick = 0;
    private float lastHealth = -1f;
    private final Map<Long, Long> ignoredLava = new HashMap<>();
    private final Map<Integer, Long> unreachableMobs = new HashMap<>();
    // текущий бой
    private int fightId = -1, fightTicks = 0, fightNoHit = 0;
    private float fightDamage = 0f;
    private net.minecraft.entity.LivingEntity fightMob = null;

    public NetheriteMiner() {
        addSettings(mode, ores, explore, descent, scanRadius, lavaCost, fireRes, pickupDrop, defend, showPath, showFound, stopHp, onlyExposed, resetStyle, writeLog);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null || mc.world == null) {
            setState(false);
            return;
        }
        style.load();
        if (mode.is("Бот") && "Древние обломки".equals(ores.getConfigValue()) && !mc.world.getRegistryKey().equals(World.NETHER)) {
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "NeuroMiner", "Древние обломки есть только в аду — выбери руды в настройках", 4);
        }
        reset();
        blacklist.clear();
        ignoredItems.clear();
        ignoredLava.clear();
        unreachableMobs.clear();
        brain.load();
        lastHealth = mc.player.getHealth();
        idleTicks = 0;
        stuckCount = 0;
        mined = 0;
        warnedBlocks = false;
        arriveFails = 0;
        status = "";
        snapTick = 0;
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        closeLogs();
        stopBreaking();
        mover.stop();
        BotMover.turnSpeed = 11f;
        brain.saveIfNeeded(true);
        style.save();
        if (drinking && mc.options != null) mc.options.useKey.setPressed(false);
        drinking = false;
        super.onDisable();
    }

    private void reset() {
        resetPlanner();
        debrisByChunk.clear();
        scanQueue.clear();
        target = null;
        path = null;
        pathGoal = null;
        index = 0;
        scanCooldown = 0;
        repathCooldown = 0;
        stopBreaking();
        mover.stop();
    }

    // =================================================================== главный цикл

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventRender3D) {
            BotMover.frame();
            if (showPath.get() || showFound.get()) renderPath();
            return;
        }
        if (event instanceof ctr.Shaytan.events.impl.render.EventRender2D r2) {
            renderHud(r2);
            return;
        }
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (mc.currentScreen != null || mc.player.isDead()) {
            mover.release();
            return;
        }
        if (resetStyle.get()) {
            resetStyle.set(false);
            style.reset();
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "NeuroMiner", "Стиль копания сброшен", 2);
        }
        if (mode.is("Обучение")) {
            // копаешь ты — запоминаем как (высота, тоннели, шаг веток, спуск, сечение) и пишем подробный журнал
            if (botLog.isOpen()) closeLogs();
            if (writeLog.get() && !recorder.active()) {
                recorder.start(dim());
                if (recorder.active()) Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "NeuroMiner",
                        "Пишу, как ты копаешь: " + recorder.file().getName(), 4);
            } else if (!writeLog.get() && recorder.active()) closeLogs();
            mover.release();
            style.record(dim());
            recorder.tick(dim());
            return;
        }
        if (recorder.active()) closeLogs();
        if (writeLog.get() && !botLog.isOpen()) {
            if (botLog.open("bot")) blog("START dim=" + dim() + " pos=" + feetPos().toShortString() + " руды=" + ores.getConfigValue()
                    + " тоннели=" + explore.get() + " досягаемость_руды=" + String.format(java.util.Locale.ROOT, "%.1f", style.oreReach()));
        } else if (!writeLog.get() && botLog.isOpen()) closeLogs();
        if (AutoEat.eating) {
            mover.stop();
            stopBreaking();
            return;
        }
        if (mc.player.getHealth() < stopHp.get().floatValue() && !mc.player.isOnFire()) {
            stop("Мало здоровья — остановлен");
            return;
        }
        if (!hasPickaxe()) {
            stop("Нужна кирка в инвентаре");
            return;
        }
        if (scanCooldown > 0) scanCooldown--;
        if (repathCooldown > 0) repathCooldown--;
        BotMover.turnSpeed = 24f; // в тоннеле крутим головой быстро — меньше ждём между блоками
        scanStep(3);

        learnFromTick();

        snapshot();

        // 1. аварийная ситуация: огонь/лава
        if (emergency()) {
            setStatus("авария: огонь/лава");
            return;
        }
        // 2. заделываем лаву, которая может натечь к нам
        if (plugLava()) {
            setStatus("заделываю лаву " + (plugging != null ? plugging.toShortString() : ""));
            return;
        }
        // 2.5 мобы рядом — отбиваемся
        if (defend.get() && fightMobs()) {
            setStatus("бой");
            return;
        }
        // 3. добыча выпала — подбираем
        if (pickupDrop.get() && pickup()) {
            setStatus("подбираю добычу");
            return;
        }
        // 4. цель
        if (target == null || !isDebris(target)) {
            if (target != null && !isDebris(target) && mc.world.getBlockState(target).isSolidBlock(mc.world, target)) {
                // руда "превратилась" в камень, а мы её не ломали — сервер показал настоящий блок (анти-иксрей)
                blog("FAKE " + target.toShortString() + " оказалась " + blockName(mc.world.getBlockState(target)) + " (анти-иксрей)");
                blacklist.add(target);
                target = null;
                path = null;
            }
            if (target != null && !isDebris(target)) {
                mined++;
                brain.minedDebris();
                stuckCount = 0;
                Manager.NOTIFICATION_MANAGER.add(NotificationType.SUCCESS, "NeuroMiner", "Руда добыта! Всего: " + mined, 2);
                blog("MINED " + target.toShortString() + " всего " + mined);
            }
            if (target != null) lastMined = target;
            target = null;
            path = null;
            if (!chooseTarget()) {
                if (explore.get()) {
                    setStatus("рою тоннели (руды рядом нет, найдено " + found.size() + ", в чёрном списке " + blacklist.size() + ")");
                    exploreTick();
                } else {
                    setStatus("жду руду: подходящих нет (найдено " + found.size() + ", в чёрном списке " + blacklist.size() + ")");
                    mover.stop();
                    stopBreaking();
                }
                return;
            }
            exploreGoal = null;
        }
        // 5. стоим рядом — ломаем обломок
        if (canMineTarget()) {
            idleTicks = 0;
            arriveFails = 0;
            mover.stop();
            BlockState ts = mc.world.getBlockState(target);
            setStatus("добываю " + blockName(ts) + " " + target.toShortString() + String.format(java.util.Locale.ROOT, " с %.1f бл.", Math.sqrt(BotMover.reachSq(target))));
            // лучшая кирка, которой руда вообще добывается (железо камнем, алмазы — от железной и т.д.)
            if (!BotMover.select(st -> st.isIn(net.minecraft.registry.tag.ItemTags.PICKAXES) && st.isSuitableFor(ts))) {
                blog("SKIP " + blockName(ts) + " " + target.toShortString() + ": нет подходящей кирки");
                blacklist.add(target);
                target = null;
                return;
            }
            BotMover.selectTool(ts);
            if (!mc.player.getMainHandStack().isSuitableFor(ts)) BotMover.select(st -> st.isIn(net.minecraft.registry.tag.ItemTags.PICKAXES) && st.isSuitableFor(ts));
            breakTick(target);
            return;
        }
        // 6. идём/копаем по пути
        if (!target.equals(pathGoal)) path = null;
        if (path != null && index >= path.size()) {
            // путь пройден (или пустой: планировщик решил, что мы уже у цели), а добыть отсюда не выходит.
            // Раньше бот тут строил тот же пустой путь каждый тик и стоял вечно
            mover.stop();
            if (!mc.player.isOnGround()) return; // приземляемся
            arriveFails++;
            blog(String.format(java.util.Locale.ROOT, "ARRIVED-NO-MINE #%d цель %s ноги %s дист %.2f рядом=%s видно=%s", arriveFails,
                    target.toShortString(), feetPos().toShortString(), Math.sqrt(BotMover.reachSq(target)),
                    adjacentToTarget(feetPos(), target), BotMover.bestAimPoint(target) != null));
            path = null;
            repathCooldown = 4;
            if (arriveFails >= 3) {
                giveUpTarget("дошёл, но добыть не выходит");
            }
            return;
        }
        if (path == null) {
            if (repathCooldown > 0) return;
            setStatus("ищу путь к " + blockName(mc.world.getBlockState(target)) + " " + target.toShortString());
            int pr = planPath(target, false);
            if (pr < 0) {
                giveUpTarget("пути нет (перебрал " + lastExpanded + " клеток)");
                repathCooldown = 10;
            } else if (pr > 0) {
                blog("PATH к " + target.toShortString() + ": " + path.size() + " шагов, перебрал " + lastExpanded + " клеток");
            }
            return;
        }
        setStatus("иду к руде " + target.toShortString() + " шаг " + index + "/" + path.size());
        followPath();
    }

    private void stop(String msg) {
        Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "NeuroMiner", msg, 4);
        setState(false);
    }

    private boolean hasPickaxe() {
        return BotMover.has(s -> s.isIn(net.minecraft.registry.tag.ItemTags.PICKAXES));
    }

    // =================================================================== поиск обломков

    private boolean wants(String name) {
        return ores.get(name);
    }

    /** Это руда, которую мы сейчас копаем? */
    public boolean isTargetOre(BlockState st) {
        if (st.isAir()) return false;
        if (st.isOf(Blocks.ANCIENT_DEBRIS)) return wants("Древние обломки");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.DIAMOND_ORES)) return wants("Алмазы");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.EMERALD_ORES)) return wants("Изумруды");
        if (st.isOf(Blocks.NETHER_GOLD_ORE)) return wants("Адское золото");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.GOLD_ORES)) return wants("Золото");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.IRON_ORES)) return wants("Железо");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.COPPER_ORES)) return wants("Медь");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.COAL_ORES)) return wants("Уголь");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.REDSTONE_ORES)) return wants("Редстоун");
        if (st.isIn(net.minecraft.registry.tag.BlockTags.LAPIS_ORES)) return wants("Лазурит");
        if (st.isOf(Blocks.NETHER_QUARTZ_ORE)) return wants("Кварц");
        return false;
    }

    /** Есть ли в инвентаре кирка, которой эту руду можно добыть (иначе дроп пропадёт). */
    private boolean canHarvest(BlockState st) {
        return BotMover.has(stack -> stack.isIn(net.minecraft.registry.tag.ItemTags.PICKAXES) && stack.isSuitableFor(st));
    }

    /** Предмет — добыча с выбранных руд (или сама руда, если кирка с шёлковым касанием). */
    private boolean isLoot(ItemStack st) {
        if (st.getItem() instanceof net.minecraft.item.BlockItem bi) return isTargetOre(bi.getBlock().getDefaultState());
        return (st.isOf(Items.DIAMOND) && wants("Алмазы")) || (st.isOf(Items.EMERALD) && wants("Изумруды"))
                || (st.isOf(Items.RAW_GOLD) && wants("Золото")) || (st.isOf(Items.GOLD_NUGGET) && wants("Адское золото"))
                || (st.isOf(Items.RAW_IRON) && wants("Железо")) || (st.isOf(Items.RAW_COPPER) && wants("Медь"))
                || (st.isOf(Items.COAL) && wants("Уголь")) || (st.isOf(Items.REDSTONE) && wants("Редстоун"))
                || (st.isOf(Items.LAPIS_LAZULI) && wants("Лазурит")) || (st.isOf(Items.QUARTZ) && wants("Кварц"));
    }

    private boolean isDebris(BlockPos p) {
        return isTargetOre(mc.world.getBlockState(p));
    }

    // Скан размазан по тикам: за тик проверяется несколько чанков, результаты хранятся по чанкам.
    // Раньше весь радиус сканировался за один тик каждые 3 секунды — отсюда были пролаги.
    private final Map<Long, List<BlockPos>> debrisByChunk = new HashMap<>();
    private final ArrayDeque<long[]> scanQueue = new ArrayDeque<>();
    private boolean scannedOnce = false;

    /** Ключ секции чанка: x, z чанка и индекс секции по высоте. */
    private static long secKey(int cx, int cz, int si) {
        return ((long) cx & 0xFFFFFL) | (((long) cz & 0xFFFFFL) << 20) | (((long) si & 0xFFL) << 40);
    }

    /**
     * Порционный скан по секциям 16×16×16: за тик полностью перебираем не больше 6 секций
     * (секции без нужной руды в палитре пропускаются почти бесплатно), только в пределах
     * радиуса по высоте. В обычном мире руды есть почти везде — без бюджета был бы лаг.
     */
    private void scanStep(int ignored) {
        int r = scanRadius.get().intValue();
        BlockPos me = feetPos();
        int cr = (r >> 4) + 1;
        int pcx = me.getX() >> 4, pcz = me.getZ() >> 4;
        if (scanQueue.isEmpty()) {
            List<long[]> list = new ArrayList<>();
            int minY = me.getY() - r, maxY = me.getY() + r;
            for (int cx = pcx - cr; cx <= pcx + cr; cx++)
                for (int cz = pcz - cr; cz <= pcz + cr; cz++) {
                    if (!(mc.world.getChunkManager().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof WorldChunk chunk)) continue;
                    int n = chunk.getSectionArray().length;
                    for (int si = 0; si < n; si++) {
                        int sy = chunk.sectionIndexToCoord(si) << 4;
                        if (sy + 15 < minY || sy > maxY) continue;
                        long d = (long) (cx - pcx) * (cx - pcx) + (long) (cz - pcz) * (cz - pcz) + Math.abs((sy + 8 - me.getY()) >> 4);
                        list.add(new long[]{d, secKey(cx, cz, si), cx, cz, si});
                    }
                }
            list.sort(Comparator.comparingLong(x -> x[0]));
            for (long[] x : list) scanQueue.add(x);
            debrisByChunk.keySet().removeIf(k -> {
                int kx = (int) (k << 44 >> 44), kz = (int) (k << 24 >> 44);
                return Math.abs(kx - pcx) > cr || Math.abs(kz - pcz) > cr;
            });
        }
        int full = 0, checked = 0;
        while (!scanQueue.isEmpty() && full < 6 && checked < 48) {
            long[] q = scanQueue.poll();
            checked++;
            int cx = (int) q[2], cz = (int) q[3], si = (int) q[4];
            if (!(mc.world.getChunkManager().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof WorldChunk chunk)) {
                debrisByChunk.remove(q[1]);
                continue;
            }
            ChunkSection[] sections = chunk.getSectionArray();
            if (si >= sections.length) continue;
            ChunkSection sec = sections[si];
            // палитра секции без нужной руды — пропускаем 4096 блоков разом
            if (sec == null || sec.isEmpty() || !sec.hasAny(this::isTargetOre)) {
                debrisByChunk.remove(q[1]);
                continue;
            }
            full++;
            List<BlockPos> list = new ArrayList<>();
            int sy = chunk.sectionIndexToCoord(si) << 4;
            for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                BlockState bs = sec.getBlockState(x, y, z);
                if (isTargetOre(bs) && canHarvest(bs)) list.add(new BlockPos((cx << 4) + x, sy + y, (cz << 4) + z));
            }
            if (list.isEmpty()) debrisByChunk.remove(q[1]);
            else debrisByChunk.put(q[1], list);
        }
        if (scanQueue.isEmpty()) scannedOnce = true;
        found.clear();
        for (List<BlockPos> l : debrisByChunk.values()) {
            for (BlockPos p : l) {
                if (p.getSquaredDistance(me) <= (double) r * r && !blacklist.contains(p)) found.add(p);
            }
        }
    }

    private boolean chooseTarget() {
        found.removeIf(p -> !isDebris(p));
        if (found.isEmpty()) return false;
        BlockPos me = feetPos();
        // умный выбор: ценность руды против пути до неё. Высота дорогая (никакой беготни вверх-вниз ради угля),
        // продолжение только что вскрытой жилы — в приоритете, руды в лаве откладываем
        BlockPos best = null;
        double bestScore = 0;
        for (BlockPos p : found) {
            if (blacklist.contains(p)) continue;
            if (onlyExposed.get() && !exposed(p)) continue;
            double sc = oreScore(p, me);
            if (sc > bestScore) {
                bestScore = sc;
                best = p;
            }
        }
        if (best == null) return false;
        target = best;
        path = null;
        index = 0;
        arriveFails = 0;
        blog(String.format(java.util.Locale.ROOT, "TARGET %s %s оценка %.2f дист %.1f (найдено %d, чёрный список %d)",
                blockName(mc.world.getBlockState(best)), best.toShortString(), bestScore, Math.sqrt(best.getSquaredDistance(me)), found.size(), blacklist.size()));
        return true;
    }

    /** Последняя добытая руда — соседние блоки той же жилы берём первыми. */
    private BlockPos lastMined = null;

    /** Ценность руды: редкое — выше; уголь/медь — "по пути". */
    private double oreValue(BlockState st) {
        if (st.isOf(Blocks.ANCIENT_DEBRIS)) return 10;
        if (st.isIn(net.minecraft.registry.tag.BlockTags.DIAMOND_ORES)) return 8;
        if (st.isIn(net.minecraft.registry.tag.BlockTags.EMERALD_ORES)) return 7;
        if (st.isIn(net.minecraft.registry.tag.BlockTags.GOLD_ORES)) return st.isOf(Blocks.NETHER_GOLD_ORE) ? 1.5 : 4;
        if (st.isIn(net.minecraft.registry.tag.BlockTags.IRON_ORES)) return 3;
        if (st.isIn(net.minecraft.registry.tag.BlockTags.REDSTONE_ORES) || st.isIn(net.minecraft.registry.tag.BlockTags.LAPIS_ORES)) return 2.5;
        if (st.isIn(net.minecraft.registry.tag.BlockTags.COAL_ORES)) return 1.8;
        return 1.5; // медь, кварц
    }

    /** Оценка цели: больше — лучше; 0 — не идти вовсе. */
    private double oreScore(BlockPos p, BlockPos me) {
        double h = Math.hypot(p.getX() - me.getX(), p.getZ() - me.getZ());
        int dy = Math.abs(p.getY() - me.getY());
        double value = oreValue(mc.world.getBlockState(p));
        // дешёвые руды далеко или сильно выше/ниже — не стоят похода (они найдутся по пути на нашем уровне)
        if (value < 3 && (h > 24 || dy > 6)) return 0;
        if (dy > 20 && value < 7) return 0;
        double cost = 1 + h * 0.18 + dy * 0.9;
        double sc = value / cost;
        if (lastMined != null && p.getSquaredDistance(lastMined) <= 6) sc *= 4; // та же жила
        // видна и достаём с места — как человек, сначала добиваем то, что перед носом
        double r = style.oreReach();
        if (BotMover.reachSq(p) <= r * r && BotMover.bestAimPoint(p) != null) sc *= 5;
        if (lavaAround(p)) sc *= 0.2;
        return sc;
    }

    // =================================================================== тоннели (когда руды рядом нет)

    private final ctr.Shaytan.util.bot.MinerStyle style = new ctr.Shaytan.util.bot.MinerStyle();
    private final ctr.Shaytan.util.bot.MinerRecorder recorder = new ctr.Shaytan.util.bot.MinerRecorder(style);
    private final ctr.Shaytan.util.bot.MinerLog botLog = new ctr.Shaytan.util.bot.MinerLog();
    private String status = "";
    private int arriveFails = 0, snapTick = 0;

    private void blog(String s) {
        if (botLog.isOpen()) botLog.line(s);
    }

    private void setStatus(String s) {
        status = s;
        if (botLog.isOpen()) botLog.state(s);
    }

    /** Раз в 5 секунд — снимок: где стоим, что делаем (по нему видно, сколько бот простоял и где). */
    private void snapshot() {
        if (!botLog.isOpen() || ++snapTick % 100 != 0) return;
        blog(String.format(java.util.Locale.ROOT, "SNAP ноги %s цель %s путь %s ломаю %s простой %d тиков, застреваний %d, hp %.0f · %s",
                feetPos().toShortString(), target == null ? "-" : target.toShortString(),
                path == null ? "-" : index + "/" + path.size(), breaking == null ? "-" : breaking.toShortString(),
                idleTicks, stuckCount, mc.player.getHealth(), status));
    }

    private void closeLogs() {
        if (recorder.active()) {
            java.io.File f = recorder.file();
            recorder.stop();
            style.save();
            Manager.NOTIFICATION_MANAGER.add(NotificationType.SUCCESS, "NeuroMiner", "Запись сохранена: files/neurominer_logs/" + f.getName(), 5);
        }
        if (botLog.isOpen()) botLog.close("STOP добыто " + mined + ", в чёрном списке " + blacklist.size());
    }

    private static String blockName(BlockState s) {
        return net.minecraft.registry.Registries.BLOCK.getId(s.getBlock()).getPath();
    }
    private BlockPos exploreGoal = null;
    private Direction exploreDir = null;
    private int explorePhase = 0;   // 0 — прямой тоннель, 1 — сдвиг на шаг между ветками
    private int exploreFails = 0;
    private boolean levelMove = false;
    private final java.util.ArrayDeque<BlockPos> extraDig = new java.util.ArrayDeque<>();

    private String dim() {
        return mc.world.getRegistryKey().getValue().getPath();
    }

    /** Высота для тоннелей: твоя (из обучения) или лучшая высота генерации самой ценной выбранной руды. */
    private int levelY() {
        int def;
        if (mc.world.getRegistryKey().equals(World.NETHER)) def = wants("Древние обломки") ? 15 : 30;
        else if (wants("Алмазы") || wants("Редстоун")) def = -58;
        else if (wants("Золото")) def = -16;
        else if (wants("Лазурит")) def = 0;
        else if (wants("Железо")) def = 16;
        else if (wants("Медь")) def = 48;
        else if (wants("Изумруды")) def = 100;
        else def = 40; // уголь
        int y = style.preferredY(dim(), def);
        return Math.max(mc.world.getBottomY() + 5, Math.min(y, 118));
    }

    /**
     * Нет подходящей руды — роем тоннели "как ты": спуск/подъём на нужный уровень (по уже прорытым лестницам,
     * если они есть, или спиралью/лесенкой), там — прямые тоннели по 10–15 блоков с параллельными ветками.
     * Скан загруженных чанков идёт всё время: появилась руда — бот переключится на неё.
     */
    private void exploreTick() {
        BlockPos feet = feetPos();
        // дорыть сечение тоннеля "как ты" (3 в высоту / 2 в ширину), если ты так копаешь
        if (!extraDig.isEmpty() && mc.player.isOnGround()) {
            BlockPos c = extraDig.peekFirst();
            if (BotPath.passable(mc.world, c) || isLava(c) || lavaAround(c) || BotMover.reachSq(c) > 4.5 * 4.5) {
                extraDig.pollFirst();
                return;
            }
            mover.stop();
            BotMover.selectTool(mc.world.getBlockState(c));
            breakTick(c);
            return;
        }
        if (path != null && exploreGoal != null && exploreGoal.equals(pathGoal) && index < path.size()) {
            int before = index;
            followPath();
            if (index != before) queueProfile(feetPos());
            return;
        }
        if (exploreGoal != null && path != null && index >= path.size()) {
            // дошли до конца отрезка (спуск/подъём на уровень — не отрезок тоннеля)
            if (levelMove) levelMove = false;
            else if (explorePhase == 0) explorePhase = 1;
            else {
                explorePhase = 0;
                if (exploreDir != null) exploreDir = exploreDir.getOpposite(); // следующая ветка — обратно, параллельно
            }
            exploreGoal = null;
            path = null;
        }
        if (repathCooldown > 0) return;
        int ly = levelY();
        if (exploreDir == null) exploreDir = mc.player.getHorizontalFacing();
        if (exploreGoal == null) {
            int dy = ly - feet.getY();
            if (Math.abs(dy) > 2) {
                boolean spiral = descent.is("Спираль") || (descent.is("Как я") && style.prefersSpiral());
                if (dy < 0 && spiral) {
                    path = spiralDown(feet, Math.min(-dy, 32));
                    index = 0;
                    stepTicks = 0;
                    exploreGoal = path.isEmpty() ? null : path.get(path.size() - 1);
                    pathGoal = exploreGoal;
                    levelMove = true;
                    return;
                }
                // лесенка (или подъём): цель на 8 вперёд и до 8 по высоте — A* сам пройдёт по уже прорытому
                int step = Math.max(-8, Math.min(8, dy));
                exploreGoal = feet.offset(exploreDir, 8).up(step);
                levelMove = true;
            } else {
                int len = explorePhase == 0 ? style.segmentLength() : style.branchGap() + 1;
                Direction d = explorePhase == 0 ? exploreDir
                        : (style.turnsRight() ? exploreDir.rotateYClockwise() : exploreDir.rotateYCounterclockwise());
                exploreGoal = new BlockPos(feet.getX(), feet.getY(), feet.getZ()).offset(d, len);
            }
        }
        int r = planPath(exploreGoal, true);
        if (r < 0) {
            // туда не пройти (лава, бедрок, край мира) — другое направление
            exploreGoal = null;
            exploreDir = exploreDir.rotateYClockwise();
            explorePhase = 0;
            repathCooldown = 10;
            if (++exploreFails > 8) {
                exploreFails = 0;
                stop("Некуда копать — всё вокруг лава или недоступно");
            }
        } else if (r > 0) {
            exploreFails = 0;
        }
    }

    /** Спиральный спуск вокруг квадрата 2×2: каждый шаг — вбок на 1 и вниз на 1. */
    private List<BlockPos> spiralDown(BlockPos start, int depth) {
        int[][] ring = {{1, 0}, {1, 1}, {0, 1}, {0, 0}};
        // спираль разворачиваем так, чтобы первый шаг шёл по ходу взгляда
        Direction f = exploreDir != null ? exploreDir : Direction.NORTH;
        Direction rgt = f.rotateYClockwise();
        List<BlockPos> out = new ArrayList<>();
        for (int i = 1; i <= depth; i++) {
            int[] c = ring[(i - 1) % 4];
            int x = start.getX() + f.getOffsetX() * c[0] + rgt.getOffsetX() * c[1];
            int z = start.getZ() + f.getOffsetZ() * c[0] + rgt.getOffsetZ() * c[1];
            BlockPos p = new BlockPos(x, start.getY() - i, z);
            if (p.getY() <= mc.world.getBottomY() + 1) break;
            out.add(p);
        }
        return out;
    }

    /** Клетки сечения тоннеля сверх ног/головы — по твоему стилю. */
    private void queueProfile(BlockPos feet) {
        if (exploreDir == null) return;
        // то же направление, что и у текущего отрезка в exploreTick (ветка может уходить и влево)
        Direction dir = explorePhase == 0 ? exploreDir
                : (style.turnsRight() ? exploreDir.rotateYClockwise() : exploreDir.rotateYCounterclockwise());
        Direction right = dir.rotateYClockwise();
        for (int[] e : style.extraProfile()) {
            BlockPos c = feet.offset(right, e[0]).up(e[1]);
            if (!BotPath.passable(mc.world, c)) extraDig.addLast(c);
        }
        while (extraDig.size() > 8) extraDig.pollFirst();
    }

    // =================================================================== путь сквозь породу

    private boolean isLava(BlockPos p) {
        return mc.world.getFluidState(p).isIn(FluidTags.LAVA);
    }

    private boolean lavaAround(BlockPos p) {
        // лава течёт вниз и в стороны: опасны соседи сверху и по горизонтали
        if (isLava(p.up())) return true;
        for (Direction d : Direction.Type.HORIZONTAL) if (isLava(p.offset(d))) return true;
        return false;
    }

    /** Цена "освободить" клетку: 0 — уже пусто, иначе время копания; -1 — нельзя. */
    private double clearCost(BlockPos p) {
        BlockState s = mc.world.getBlockState(p);
        if (isLava(p)) return -1;
        if (!s.getFluidState().isEmpty()) return -1;
        double c = 0;
        if (!BotPath.passable(mc.world, p)) {
            float h = s.getHardness(mc.world, p);
            if (h < 0 || h > 30 || s.isOf(Blocks.ANCIENT_DEBRIS) && !p.equals(target)) return -1;
            if (s.getBlock() instanceof BlockWithEntity) return -1;
            double learned = brain.digTicks(s);
            // копать заметно дороже, чем пройти по уже прорытому: бот возвращается по старым лестницам и тоннелям,
            // а не роет новую лестницу с последнего блока
            c += learned >= 0 ? 2.5 + learned / 4.0 : 2.5 + h * 1.6;
        } else if (BotPath.danger(s)) {
            c += 2; // огонь — затушим ударом
        }
        if (lavaAround(p)) c += lavaCost.get().doubleValue();
        if (mc.world.getBlockState(p.up()).getBlock() instanceof FallingBlock) c += 3;
        c += brain.penalty(p);
        return c;
    }

    private boolean solidFloor(BlockPos below) {
        BlockState s = mc.world.getBlockState(below);
        return !isLava(below) && BotPath.standable(mc.world, below) && !(s.getBlock() instanceof FallingBlock && BotPath.passable(mc.world, below.down()));
    }

    /** Клетки, которые надо освободить для шага cur → next (по порядку: сверху вниз). */
    private List<BlockPos> stepCells(BlockPos cur, BlockPos next) {
        List<BlockPos> list = new ArrayList<>(5);
        if (next.getX() != cur.getX() && next.getZ() != cur.getZ()) {
            // шаг наискосок: кроме самой клетки нужен один открытый "угол", через который протиснется хитбокс
            BlockPos c = diagCorner(cur, next);
            if (c != null) {
                list.add(c.up());
                list.add(c);
            }
            list.add(next.up());
            list.add(next);
            return list;
        }
        int dy = next.getY() - cur.getY();
        if (dy > 0) list.add(cur.up(2));            // место над головой для прыжка
        if (dy < 0) list.add(next.up(2));           // спуск: сначала клетка на уровне нашей головы
        list.add(next.up());
        list.add(next);
        return list;
    }

    /** Угол диагонального шага уже открыт (обе клетки — ноги и голова — свободны, без лавы). */
    private boolean cornerOpen(BlockPos c) {
        return BotPath.passable(mc.world, c) && BotPath.passable(mc.world, c.up()) && !isLava(c) && !isLava(c.up());
    }

    /**
     * Какой из двух углов диагонального шага cur → next прокопать (тот, что дешевле); null — один уже открыт.
     * Тот же выбор делает планировщик, поэтому бот копает ровно то, что заложено в цену пути.
     */
    private BlockPos diagCorner(BlockPos cur, BlockPos next) {
        BlockPos a = new BlockPos(next.getX(), cur.getY(), cur.getZ());
        BlockPos b = new BlockPos(cur.getX(), cur.getY(), next.getZ());
        if (cornerOpen(a) || cornerOpen(b)) return null;
        double ca = pairCost(a, false), cb = pairCost(b, false);
        if (ca < 0) return b;
        if (cb < 0) return a;
        return cb < ca ? b : a;
    }

    /** Цена освободить клетку и клетку над ней; -1 — нельзя. */
    private double pairCost(BlockPos c, boolean cached) {
        double x = cached ? cachedCost(c) : clearCost(c);
        if (x < 0) return -1;
        double y = cached ? cachedCost(c.up()) : clearCost(c.up());
        return y < 0 ? -1 : x + y;
    }

    /** Цена шага наискосок (без высоты): клетка + дешёвый из двух углов. -1 — нельзя. */
    private double diagCost(BlockPos cur, BlockPos n) {
        double base = pairCost(n, true);
        if (base < 0) return -1;
        double ca = pairCost(new BlockPos(n.getX(), cur.getY(), cur.getZ()), true);
        double cb = pairCost(new BlockPos(cur.getX(), cur.getY(), n.getZ()), true);
        if (ca < 0 && cb < 0) return -1;
        double corner = ca < 0 ? cb : cb < 0 ? ca : Math.min(ca, cb);
        return base + corner;
    }

    /** Штраф за поворот — по углу: прямо 0, 45° почти даром, 90° заметно, разворот дорого. */
    private static double turnPenalty(int pdx, int pdz, int dx, int dz) {
        if (pdx == 0 && pdz == 0) return 0;
        double dot = (pdx * dx + pdz * dz) / (Math.hypot(pdx, pdz) * Math.hypot(dx, dz));
        if (dot > 0.99) return 0;
        if (dot > 0.7) return 0.25;
        if (dot > -0.01) return 0.8;
        return 2.5;
    }

    private static final int[][] MOVES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    // ---- состояние поиска пути (продолжается между тиками, чтобы не было фризов)
    private PriorityQueue<double[]> plOpen;
    private Map<Long, Double> plBest;
    private Map<Long, Long> plParent;
    private BlockPos plGoalBlock;
    private boolean plFeetGoal;
    private Vec3d plGoal;
    private long plStart;
    private BlockPos plOrigin;
    private int plExpanded;
    private int lastExpanded = 0;

    private void resetPlanner() {
        plOpen = null;
        plGoalBlock = null;
    }

    /**
     * Один шаг поиска пути с бюджетом ~4 мс на тик.
     * @return 1 — путь готов (в path), 0 — ещё ищем, -1 — пути нет.
     * @param goalBlock обломок (стоим вплотную) или клетка предмета (feetGoal=true — встаём в неё/рядом)
     */
    private int planPath(BlockPos goalBlock, boolean feetGoal) {
        if (plOpen == null || !goalBlock.equals(plGoalBlock) || feetGoal != plFeetGoal) {
            BlockPos start = feetPos();
            if (!BotPath.passable(mc.world, start)) start = start.up();
            costCache.clear();
            plGoalBlock = goalBlock;
            plFeetGoal = feetGoal;
            plGoal = Vec3d.ofCenter(goalBlock);
            plOrigin = start;
            plOpen = new PriorityQueue<>(Comparator.comparingDouble(x -> x[0]));
            plBest = new HashMap<>();
            plParent = new HashMap<>();
            plStart = start.asLong();
            plBest.put(plStart, 0.0);
            plOpen.add(new double[]{h(start, plGoal), 0, plStart});
            plExpanded = 0;
        }
        int r = scanRadius.get().intValue() + 16;
        long deadline = System.nanoTime() + 4_000_000L;
        int batch = 0;
        long foundKey = Long.MIN_VALUE;
        while (!plOpen.isEmpty() && plExpanded < 16000) {
            if ((++batch & 127) == 0 && System.nanoTime() > deadline) return 0; // продолжим в следующем тике
            double[] node = plOpen.poll();
            long key = (long) node[2];
            BlockPos cur = BlockPos.fromLong(key);
            double g = node[1];
            if (g > plBest.getOrDefault(key, Double.MAX_VALUE) + 1e-6) continue;
            plExpanded++;
            if (feetGoal ? itemInReachFrom(cur, goalBlock) : adjacentToTarget(cur, goalBlock)) {
                foundKey = key;
                break;
            }
            Long pk = plParent.get(key);
            int pdx = 0, pdz = 0, pdy = 0;
            if (pk != null) {
                BlockPos pp = BlockPos.fromLong(pk);
                pdx = cur.getX() - pp.getX();
                pdz = cur.getZ() - pp.getZ();
                pdy = cur.getY() - pp.getY();
            }
            int gdy = Integer.signum(goalBlock.getY() - cur.getY());
            // 8 направлений: прямо и наискосок ("в разрез"), а не лесенкой прямо-вбок-прямо
            for (int[] mv : MOVES) {
                boolean diag = mv[0] != 0 && mv[1] != 0;
                for (int dy = diag ? 0 : -1; dy <= (diag ? 0 : 1); dy++) {
                    BlockPos n = cur.add(mv[0], dy, mv[1]);
                    if (Math.abs(n.getX() - plOrigin.getX()) > r || Math.abs(n.getZ() - plOrigin.getZ()) > r || n.getY() < mc.world.getBottomY() + 1 || n.getY() > 122) continue;
                    if (!solidFloor(n.down())) continue;
                    double cost = (diag ? 1.414 : 1.0) + (dy != 0 ? 0.5 : 0);
                    if (pk != null) {
                        cost += turnPenalty(pdx, pdz, mv[0], mv[1]);
                        // "пила" вверх-вниз (поднялся, чтобы тут же спуститься) — самый тупой вариант, сильно штрафуем
                        if (dy != 0 && pdy != 0 && dy != pdy) cost += 4.0;
                    }
                    // шаг по высоте в сторону от цели (вверх, когда цель ниже, и наоборот)
                    if (dy != 0 && gdy != 0 && dy != gdy) cost += 2.5;
                    // ровная лестница к цели по высоте — дешевле, чем петлять по горизонтали
                    if (dy != 0 && dy == gdy) cost -= 0.3;
                    double cells;
                    if (diag) {
                        cells = diagCost(cur, n);
                    } else {
                        cells = 0;
                        for (BlockPos c : stepCells(cur, n)) {
                            double cc = cachedCost(c);
                            if (cc < 0) {
                                cells = -1;
                                break;
                            }
                            cells += cc;
                        }
                    }
                    if (cells < 0) continue;
                    cost += cells;
                    double ng = g + cost;
                    long nk = n.asLong();
                    if (ng < plBest.getOrDefault(nk, Double.MAX_VALUE)) {
                        plBest.put(nk, ng);
                        plParent.put(nk, key);
                        // вес эвристики > 1: путь чуть не оптимальный, зато ищется в разы быстрее
                        plOpen.add(new double[]{ng + h(n, plGoal) * 1.6, ng, nk});
                    }
                }
            }
        }
        lastExpanded = plExpanded;
        if (foundKey == Long.MIN_VALUE) {
            resetPlanner();
            return -1;
        }
        LinkedList<BlockPos> out = new LinkedList<>();
        for (long k = foundKey; k != plStart; k = plParent.get(k)) out.addFirst(BlockPos.fromLong(k));
        path = new ArrayList<>(out); // может быть пустым — мы уже у цели
        pathGoal = goalBlock;
        index = 0;
        stepTicks = 0;
        resetPlanner();
        return 1;
    }

    private double cachedCost(BlockPos c) {
        return costCache.computeIfAbsent(c.asLong(), k -> clearCost(c));
    }

    private static double h(BlockPos p, Vec3d goal) {
        return Math.sqrt(p.getSquaredDistance(goal));
    }

    /** Из клетки ног видно обломок вплотную (ногами или головой) и до него дотягиваемся. */
    private boolean adjacentToTarget(BlockPos feet, BlockPos t) {
        if (t.equals(feet.down())) return false; // под собой не копаем — там может быть лава
        for (BlockPos c : new BlockPos[]{feet, feet.up()}) {
            if (c.getManhattanDistance(t) == 1) return true;
        }
        return false;
    }

    /** Из клетки ног предмет поднимется: стоим в его клетке или рядом (он на нашем уровне или на ступеньку выше). */
    private static boolean itemInReachFrom(BlockPos feet, BlockPos item) {
        if (feet.equals(item)) return true;
        int dx = Math.abs(feet.getX() - item.getX()), dz = Math.abs(feet.getZ() - item.getZ()), dy = item.getY() - feet.getY();
        return dx + dz == 1 && (dy == 0 || dy == 1);
    }

    /** Руда касается воздуха/воды — её видно, это не фейк анти-иксрея. */
    private boolean exposed(BlockPos p) {
        for (Direction d : Direction.values()) {
            BlockPos n = p.offset(d);
            BlockState s = mc.world.getBlockState(n);
            if (s.isAir() || !s.getFluidState().isEmpty() || BotPath.passable(mc.world, n)) return true;
        }
        return false;
    }

    private boolean canMineTarget() {
        if (target == null) return false;
        BlockPos feet = feetPos();
        if (target.equals(feet.down())) return false; // под собой не копаем — там может быть лава/пустота
        if (!mc.player.isOnGround()) return false;
        double dsq = BotMover.reachSq(target);
        if (adjacentToTarget(feet, target) && dsq <= 4.5 * 4.5) return true;
        // как человек: руду, которую видно и достаём, бьём с места, не подходя вплотную
        // (раньше бот обязательно подходил вплотную, а если клетка рядом была неудобной — стоял)
        double r = style.oreReach();
        if (dsq > r * r || lavaAround(target)) return false;
        return BotMover.bestAimPoint(target) != null;
    }

    /** Цель не даётся — в чёрный список, берём другую. */
    private void giveUpTarget(String why) {
        if (target == null) return;
        blog("GIVEUP " + blockName(mc.world.getBlockState(target)) + " " + target.toShortString() + ": " + why);
        blacklist.add(target);
        target = null;
        path = null;
        arriveFails = 0;
        stopBreaking();
        mover.stop();
    }

    // =================================================================== движение по пути

    /**
     * Клетка ног. getBlockPos() на песке/почве душ (высота 14/16) отдаёт блок ПОД ногами —
     * из-за этого бот думал, что следующая клетка выше, и прыгал на месте. Берём точку чуть выше подошвы.
     */
    private BlockPos feetPos() {
        return BlockPos.ofFloored(mc.player.getX(), mc.player.getY() + 0.25, mc.player.getZ());
    }

    private void followPath() {
        if (path == null || index >= path.size()) return;
        BlockPos feet = feetPos();
        boolean ground = mc.player.isOnGround();
        // уже стоим в одной из следующих клеток пути (срезали угол, проскочили по инерции) — идём дальше от неё.
        // Раньше бот требовал встать точно в центр клетки перед поворотом: на повороте он отворачивался,
        // упирался плечом в угол и мог стоять так до срабатывания сторожа ("стоит и тупит")
        if (ground) {
            for (int k = Math.min(path.size() - 1, index + 4); k >= index; k--) {
                if (feet.equals(path.get(k))) {
                    lastSafe = path.get(k);
                    index = k + 1;
                    stepTicks = 0;
                    idleTicks = 0;
                    walkStuck = 0;
                    break;
                }
            }
            if (index >= path.size()) {
                mover.stop();
                return;
            }
        }
        BlockPos next = path.get(index);
        BlockPos cur = index == 0 ? feet : path.get(index - 1);
        // нас унесло с пути (толкнул моб, упали) — путь устарел
        if (ground && !feet.equals(cur) && feet.getManhattanDistance(next) > 3) {
            path = null;
            repathCooldown = 2;
            stopBreaking();
            mover.stop();
            return;
        }
        if (++stepTicks > 20 * 20) {
            // шаг не удаётся 20 секунд — перестраиваем
            path = null;
            repathCooldown = 5;
            stopBreaking();
            return;
        }
        // мир поменялся (лава натекла/гравий) — проверяем шаг
        if (!solidFloor(next.down())) {
            // под следующей клеткой пусто/лава — подкладываем блок (кликом по грани соседа)
            mover.stopWalking();
            if (placeBlockAt(next.down()) < 0) blacklistStepAndRepath();
            return;
        }
        List<BlockPos> todo = new ArrayList<>(5);
        for (BlockPos c : stepCells(cur, next)) {
            if (isLava(c)) {
                mover.stopWalking();
                if (placeBlockAt(c) < 0) blacklistStepAndRepath();
                return;
            }
            if (!BotPath.passable(mc.world, c) || BotPath.danger(mc.world.getBlockState(c))) todo.add(c);
        }
        if (!todo.isEmpty()) {
            if (ground && next.getY() == feet.getY() && !feet.equals(next)) {
                // "бур", как копает игрок: W не отпускаем, пока ломаем проход впереди, — как только он открылся,
                // сразу шагаем в него (раньше бот останавливался перед каждым блоком и трогался заново)
                mover.steerKeys(Vec3d.ofBottomCenter(next), 0.1);
                mover.set(mc.options.sprintKey, false);
                mc.player.setSprinting(false);
            } else {
                mover.stopWalking();
            }
            mover.set(mc.options.jumpKey, false);
            mover.set(mc.options.sneakKey, false);
            BlockPos c = visibleDig(pickCell(todo), cur, next);
            BotMover.selectTool(mc.world.getBlockState(c));
            breakTick(c);
            walkStuck = 0;
            return;
        }
        // шаг свободен — идём, а если следующий шаг тоннеля уже достаём, копаем его на ходу (как человек с зажатой ЛКМ)
        BlockPos ahead = lookaheadCell(next);
        if (ahead != null) {
            BotMover.selectTool(mc.world.getBlockState(ahead));
            breakTick(ahead);
        } else {
            stopBreaking();
        }

        // точка, к которой идём: самая дальняя клетка пути, до которой можно пройти по прямой ("по лучу",
        // наискосок через открытое место), иначе — центр следующей клетки
        Vec3d steer = steerPoint(feet, next);
        double sdx = steer.x - mc.player.getX(), sdz = steer.z - mc.player.getZ();
        double sd = Math.hypot(sdx, sdz);
        Vec3d nc = Vec3d.ofBottomCenter(next);
        double hd = Math.hypot(nc.x - mc.player.getX(), nc.z - mc.player.getZ());
        float yaw;
        if (sd > 0.55) {
            yaw = (float) Math.toDegrees(Math.atan2(sdz, sdx)) - 90f;
        } else {
            // почти над центром клетки направление "на центр" скачет влево-вправо — смотрим вдоль пути вперёд
            BlockPos from = next, to = index + 1 < path.size() ? path.get(index + 1) : next;
            if (from.equals(to)) from = cur;
            int ddx = Integer.signum(to.getX() - from.getX()), ddz = Integer.signum(to.getZ() - from.getZ());
            yaw = ddx == 0 && ddz == 0 ? mc.player.getYaw() : (float) Math.toDegrees(Math.atan2(ddz, ddx)) - 90f;
        }
        float pitch = next.getY() < feet.getY() ? 28f : next.getY() > feet.getY() ? -8f : 12f;
        // пока копаем блок впереди на ходу — прицел держит кирка, иначе смотрим по ходу движения
        if (ahead == null) BotMover.aimAngles(yaw, pitch);
        float diff = Math.abs(MathHelper.wrapDegrees(yaw - mc.player.getYaw()));
        if (ahead != null && diff > 75f) BotMover.aimAngles(yaw, mc.player.getPitch());
        // в воздухе (падение/спуск) над целью вперёд не жмём — иначе перелетим клетку
        boolean airborne = !ground && next.getY() < feet.getY() + 1;
        if (airborne && hd < 0.35) {
            mover.stopWalking();
        } else {
            // WASD к точке при любом повороте камеры: на поворотах тоннеля не надо ждать, пока голова довернётся
            boolean fwdOnly = mover.steerKeys(steer, 0.1);
            boolean run = fwdOnly && ahead == null && sd > 3.0 && diff < 15f && next.getY() == feet.getY();
            mover.set(mc.options.sprintKey, run);
            if (!run) mc.player.setSprinting(false);
        }
        mover.set(mc.options.sneakKey, false);
        // ступенька вверх: прыгаем, когда подошли к ней вплотную
        boolean jump = next.getY() > feet.getY() && ground && hd < 1.3;
        // жмём в стену и не двигаемся — подпрыгнуть (кочка, неполный блок), потом — перестроить путь
        Vec3d now = mc.player.getPos();
        if (lastWalkPos != null && now.squaredDistanceTo(lastWalkPos) < 0.0004 && sd > 0.2) walkStuck++;
        else walkStuck = 0;
        lastWalkPos = now;
        if (walkStuck > 12 && ground && mc.player.horizontalCollision) jump = true;
        if (walkStuck > 50) {
            walkStuck = 0;
            brain.punish(next, 3);
            path = null;
            repathCooldown = 2;
            mover.stop();
            return;
        }
        mover.set(mc.options.jumpKey, jump);
    }

    private int walkStuck = 0;
    private Vec3d lastWalkPos = null;

    /** Дальняя клетка пути, до которой можно дойти по прямой (та же высота, хитбокс проходит, пол есть). */
    private Vec3d steerPoint(BlockPos feet, BlockPos next) {
        Vec3d best = Vec3d.ofBottomCenter(next);
        if (next.getY() != feet.getY() || !mc.player.isOnGround()) return best;
        Vec3d me = mc.player.getPos();
        for (int j = index + 1; j < path.size() && j <= index + 8; j++) {
            BlockPos q = path.get(j);
            if (q.getY() != next.getY() || !cellOpen(q) || lavaAround(q)) break;
            Vec3d c = Vec3d.ofBottomCenter(q);
            if (!BotPath.lineWalkable(mc.world, me, c, next.getY())) break;
            best = c;
        }
        return best;
    }

    /**
     * Блок, который надо копать, не виден из глаз (загорожен углом) — сначала копаем то, что загораживает,
     * если это часть прохода (не пол, не у лавы). Так не "бьём сквозь стену", что сервер может не засчитать.
     */
    private BlockPos visibleDig(BlockPos c, BlockPos cur, BlockPos next) {
        if (BotMover.bestAimPoint(c) != null) return c;
        BlockPos occ = BotMover.occluder(c);
        if (occ == null || occ.equals(c)) return c;
        int minY = Math.min(cur.getY(), next.getY()), maxY = Math.max(cur.getY(), next.getY()) + 2;
        if (occ.getY() < minY || occ.getY() > maxY) return c;
        if (Math.abs(occ.getX() - cur.getX()) > 1 || Math.abs(occ.getZ() - cur.getZ()) > 1) return c;
        if (isLava(occ) || lavaAround(occ) || BotPath.passable(mc.world, occ)) return c;
        BlockState s = mc.world.getBlockState(occ);
        if (s.getHardness(mc.world, occ) < 0 || s.getBlock() instanceof BlockWithEntity) return c;
        return occ;
    }

    /**
     * Какой из нужных блоков ломать первым: тот, до которого меньше поворачивать голову.
     * Исключение — если сверху висит гравий/песок: тогда сверху вниз, иначе он осыпется в тоннель.
     */
    private BlockPos pickCell(List<BlockPos> cells) {
        if (cells.size() == 1) return cells.get(0);
        BlockPos top = cells.get(0);
        if (mc.world.getBlockState(top.up()).getBlock() instanceof FallingBlock
                || mc.world.getBlockState(top).getBlock() instanceof FallingBlock) return top;
        if (breaking != null && cells.contains(breaking)) return breaking; // не бросаем начатый блок
        // как игрок в тоннеле 1×2: сначала верхний блок (на уровне головы), потом нижний — сверху по грани
        boolean column = true;
        for (BlockPos c : cells) if (c.getX() != top.getX() || c.getZ() != top.getZ()) column = false;
        if (column) {
            BlockPos hi = cells.get(0);
            for (BlockPos c : cells) if (c.getY() > hi.getY()) hi = c;
            if (BotMover.bestAimPoint(hi) != null) return hi;
        }
        BlockPos best = cells.get(0);
        float bestCost = Float.MAX_VALUE;
        for (BlockPos c : cells) {
            float cost = BotMover.turnCost(c);
            if (cost < bestCost) {
                bestCost = cost;
                best = c;
            }
        }
        return best;
    }

    /**
     * Блок следующего шага, который можно начать копать, не останавливаясь: путь идёт прямо,
     * блок в досягаемости и почти по прицелу. null — копать на ходу нечего.
     */
    private BlockPos lookaheadCell(BlockPos next) {
        if (path == null || index + 1 >= path.size() || !mc.player.isOnGround()) return null;
        BlockPos after = path.get(index + 1);
        BlockPos cur = index == 0 ? feetPos() : path.get(index - 1);
        if (!sameDir(cur, next, after)) return null;
        List<BlockPos> todo = new ArrayList<>(3);
        for (BlockPos c : stepCells(next, after)) {
            if (isLava(c) || lavaAround(c)) return null; // у лавы — только по шагу, с проверками
            BlockState s = mc.world.getBlockState(c);
            if (s.getBlock() instanceof FallingBlock) return null;
            if (!BotPath.passable(mc.world, c)) todo.add(c);
        }
        if (todo.isEmpty()) return null;
        BlockPos c = pickCell(todo);
        if (BotMover.reachSq(c) > 4.3 * 4.3 || BotMover.turnCost(c) > 70f) return null;
        return c;
    }

    /** Три клетки идут в одном горизонтальном направлении (без поворота). */
    private static boolean sameDir(BlockPos a, BlockPos b, BlockPos c) {
        return Integer.signum(b.getX() - a.getX()) == Integer.signum(c.getX() - b.getX())
                && Integer.signum(b.getZ() - a.getZ()) == Integer.signum(c.getZ() - b.getZ());
    }

    /** В клетку уже можно зайти: ноги и голова свободны, пол твёрдый. */
    private boolean cellOpen(BlockPos p) {
        return BotPath.passable(mc.world, p) && BotPath.passable(mc.world, p.up()) && solidFloor(p.down()) && !isLava(p) && !isLava(p.up());
    }

    private void blacklistStepAndRepath() {
        path = null;
        repathCooldown = 10;
        mover.stop();
    }

    // =================================================================== лава

    /**
     * Заделываем лаву, которая может натечь к нам: лава течёт вниз и в стороны, поэтому опасны
     * клетки сверху и сбоку от нас и от ближайших клеток пути (и сама лава в этих клетках).
     * @return true — тик потрачен.
     */
    private boolean plugLava() {
        Set<BlockPos> ours = new LinkedHashSet<>();
        BlockPos feet = feetPos();
        ours.add(feet);
        ours.add(feet.up());
        if (path != null) {
            for (int i = index; i < Math.min(path.size(), index + 2); i++) {
                ours.add(path.get(i));
                ours.add(path.get(i).up());
                ours.add(path.get(i).up(2));
            }
        }
        if (target != null && BotMover.reachSq(target) < 30) ours.add(target);
        Direction[] dirs = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        long nowMs = System.currentTimeMillis();
        ignoredLava.values().removeIf(t -> t < nowMs);
        BlockPos worst = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos c : ours) {
            List<BlockPos> cand = new ArrayList<>(6);
            cand.add(c);
            for (Direction d : dirs) cand.add(c.offset(d));
            for (BlockPos l : cand) {
                if (!isLava(l)) continue;
                // в клетку, где стоим сами, блок не поставить (мешает хитбокс) — это забота emergency()
                if (l.equals(feet) || l.equals(feet.up()) || ignoredLava.containsKey(l.asLong())) continue;
                double dist = BotMover.reachSq(l);
                if (dist > 4.4 * 4.4 || dist >= bestD) continue;
                bestD = dist;
                worst = l;
            }
        }
        if (worst == null) {
            plugging = null;
            plugTicks = 0;
            return false;
        }
        mover.stop();
        stopBreaking();
        if (!worst.equals(plugging)) {
            plugging = worst;
            plugTicks = 0;
        }
        if (plugTicks == 1) brain.punishArea(worst, 6); // лава тут — запомним и будем обходить
        if (++plugTicks > 50 || placeBlockAt(worst) < 0) {
            // не получается заделать — больше не пялимся на неё, путь пересчитаем в обход
            ignoredLava.put(worst.asLong(), System.currentTimeMillis() + 20_000L);
            brain.punishArea(worst, 10);
            path = null;
            repathCooldown = 5;
            plugTicks = 0;
            return false;
        }
        idleTicks = 0;
        return true;
    }

    private BlockPos placingPos = null;
    private int placingTicks = 0;

    /**
     * Ставит блок в клетку (в т.ч. в лаву — она заменяемая): кликом по видимой грани твёрдого соседа, как человек.
     * @return 1 — работаем (наводимся/кликнули), -1 — не получится (нет блоков, или 2 секунды не выходит).
     */
    private int placeBlockAt(BlockPos pos) {
        if (!BotMover.select(BotMover::isScaffoldBlock)) {
            if (!warnedBlocks) {
                warnedBlocks = true;
                Manager.NOTIFICATION_MANAGER.add(NotificationType.REMOVED, "NeuroMiner", "Нет блоков, чтобы заделать лаву! Возьми незерак/камень", 4);
            }
            return -1;
        }
        if (!pos.equals(placingPos)) {
            placingPos = pos;
            placingTicks = 0;
        }
        // раньше бот мог "ставить" блок бесконечно: клик в воздух сервер не засчитывал, а бот этого не замечал
        if (++placingTicks > 40) {
            placingPos = null;
            return -1;
        }
        stopBreaking();
        if (BotMover.placeAgainst(pos) == BotMover.PLACE_NO_SUPPORT) {
            // прикрепиться не к чему — последний шанс: клик прямо в клетку
            Vec3d eye = mc.player.getEyePos();
            Vec3d c = Vec3d.ofCenter(pos);
            Direction face = Direction.getFacing(eye.x - c.x, eye.y - c.y, eye.z - c.z);
            BotMover.aimAndUse(pos, face);
        }
        return 1;
    }

    // =================================================================== аварии

    private boolean emergency() {
        boolean burning = mc.player.isOnFire() || mc.player.isInLava();
        if (!burning) {
            if (drinking) mc.options.useKey.setPressed(false);
            drinking = false;
            return false;
        }
        idleTicks = 0;
        if (fireRes.get() && !mc.player.hasStatusEffect(StatusEffects.FIRE_RESISTANCE) && drinkFireRes()) return true;
        if (mc.player.isInLava()) {
            // выплываем к последней безопасной клетке
            mover.set(mc.options.jumpKey, true);
            retreat();
            return true;
        }
        return false;
    }

    private boolean drinkFireRes() {
        if (mc.player.isUsingItem() && isFireRes(mc.player.getActiveItem())) {
            mc.options.useKey.setPressed(true);
            return true;
        }
        if (!BotMover.select(this::isFireRes)) return false;
        mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
        mc.options.useKey.setPressed(true);
        drinking = true;
        return true;
    }

    private boolean isFireRes(ItemStack s) {
        if (!s.isOf(Items.POTION)) return false;
        PotionContentsComponent pc = s.get(DataComponentTypes.POTION_CONTENTS);
        return pc != null && (pc.matches(Potions.FIRE_RESISTANCE) || pc.matches(Potions.LONG_FIRE_RESISTANCE));
    }

    private void retreat() {
        BlockPos back = lastSafe;
        if (back == null && path != null && index > 0) back = path.get(index - 1);
        if (back == null) {
            mover.set(mc.options.backKey, true);
            return;
        }
        Vec3d to = Vec3d.ofBottomCenter(back);
        float yaw = (float) Math.toDegrees(Math.atan2(to.z - mc.player.getZ(), to.x - mc.player.getX())) - 90f;
        BotMover.aimAngles(yaw, 10f);
        mover.set(mc.options.forwardKey, true);
        // после отхода путь надо пересчитать с учётом новой лавы
        path = null;
        repathCooldown = 20;
    }

    // =================================================================== подбор

    private double pickupBest = Double.MAX_VALUE;
    private int pickupNoProgress = 0, pickupPathId = -1, pickupDirect = -1;

    private static String itemName(ItemEntity it) {
        return net.minecraft.registry.Registries.ITEM.getId(it.getStack().getItem()).getPath();
    }

    private boolean pickup() {
        ItemEntity best = null;
        double bestD = 8 * 8;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof ItemEntity it) || !isLoot(it.getStack()) || itemIgnored(it.getId())) continue;
            if (it.isInLava()) continue;
            // инвентарь забит — предмет не поднимется, сколько ни стой на нём
            if (!hasRoomFor(it.getStack())) continue;
            double d = mc.player.squaredDistanceTo(it);
            if (d < bestD) {
                bestD = d;
                best = it;
            }
        }
        if (best == null) {
            pickupTicks = 0;
            pickupId = -1;
            return false;
        }
        if (best.getId() != pickupId) {
            pickupId = best.getId();
            pickupTicks = 0;
            pickupBest = Double.MAX_VALUE;
            pickupNoProgress = 0;
            pickupPathId = -1;
            pickupDirect = -1;
        }
        if (++pickupTicks > 20 * 15) {
            blog("PICKUP-SKIP " + itemName(best) + ": 15 с не дойти");
            ignoreItem(best.getId(), 20_000L); // не достать — пока бросаем
            path = null;
            return false;
        }
        // не приближаемся к предмету — значит, он в щели/за стеной: не стоим, бросаем его
        double dist = Math.sqrt(bestD);
        if (dist < pickupBest - 0.25) {
            pickupBest = dist;
            pickupNoProgress = 0;
        } else if (++pickupNoProgress > (pickupPathId == best.getId() ? 160 : 50)) {
            blog(String.format(java.util.Locale.ROOT, "PICKUP-SKIP %s: не приближаюсь (%.1f бл.)", itemName(best), dist));
            ignoreItem(best.getId(), 12_000L);
            path = null;
            mover.stop();
            return false;
        }
        if (bestD < 1.0) {
            mover.stop(); // стоим на предмете — подберётся сам
            idleTicks = 0;
            if (pickupTicks > 60) { // стоим на нём 3 секунды, а он не поднимается — не наш (задержка/чужой)
                ignoreItem(best.getId(), 60_000L);
                return false;
            }
            return true;
        }
        // только что выпавший предмет ещё летит (и первые полсекунды его не поднять) — ждём, пока упадёт,
        // а не строим путь к точке в воздухе (раньше тут сразу было "пути нет", и алмаз оставался лежать)
        if (!best.isOnGround() && best.age < 40) {
            mover.stopWalking();
            stopBreaking();
            idleTicks = 0;
            return true;
        }
        BlockPos at = best.getBlockPos();
        // путь к этому предмету уже есть (предмет мог съехать на клетку — не перестраиваем из-за этого)
        boolean havePath = pickupPathId == best.getId() && path != null && index < path.size() && pathGoal != null
                && pathGoal.getManhattanDistance(at) <= 2;
        if (!havePath) {
            // предмет рядом и до него можно дойти по прямой — путь не нужен, просто шагаем к нему.
            // Раньше шагали к любому предмету ближе 2.6 бл. — даже за стеной, и упирались в неё на 15 секунд
            boolean direct = pickupDirect == best.getId() && bestD < 2.2 * 2.2;
            if (direct || bestD < 2.6 * 2.6 && Math.abs(best.getY() - mc.player.getY()) < 0.6 && mc.player.isOnGround()
                    && BotPath.lineWalkable(mc.world, mc.player.getPos(), best.getPos(), feetPos().getY())) {
                stopBreaking();
                // вплотную к предмету направление не пересчитываем — иначе голова дёргается
                double hx = best.getX() - mc.player.getX(), hz = best.getZ() - mc.player.getZ();
                float yaw = hx * hx + hz * hz > 0.5 * 0.5 ? BotMover.anglesTo(best.getPos())[0] : mc.player.getYaw();
                BotMover.aimAngles(yaw, 20f);
                mover.steerKeys(best.getPos(), 0.2);
                mover.set(mc.options.sneakKey, false);
                idleTicks = 0;
                return true;
            }
            if (repathCooldown > 0) return true;
            int pr = planPath(at, true);
            if (pr == 0) return true;
            if (pr > 0 && path != null && path.isEmpty()) {
                // пустой путь = мы уже рядом с предметом (раньше это считалось "пути нет", и алмаз бросали) — шагаем к нему
                pickupDirect = best.getId();
                path = null;
                return true;
            }
            if (pr < 0 || path == null) {
                blog("PICKUP-SKIP " + itemName(best) + ": пути нет");
                ignoreItem(best.getId(), 10_000L);
                path = null;
                repathCooldown = 10;
                return false;
            }
            pickupPathId = best.getId();
        }
        followPath();
        return true;
    }

    /** Поместится ли стопка в инвентарь (пустой слот или такая же неполная стопка). */
    private boolean hasRoomFor(ItemStack stack) {
        return BotMover.hasRoomFor(stack);
    }

    // =================================================================== мобы

    private boolean hostile(Entity e) {
        return e instanceof net.minecraft.entity.mob.Monster && e.isAlive()
                && !(e instanceof net.minecraft.entity.mob.ZombifiedPiglinEntity)
                && !(e instanceof net.minecraft.entity.mob.PiglinEntity)
                && !(e instanceof net.minecraft.entity.mob.PiglinBruteEntity)
                && !(e instanceof net.minecraft.entity.mob.EndermanEntity)
                && !(e instanceof net.minecraft.entity.mob.GhastEntity)
                && !(e instanceof net.minecraft.entity.mob.CreeperEntity);
    }

    /**
     * Бой. Цель — враждебный моб, до которого реально дойти по тоннелю (видно, почти та же высота,
     * между нами есть пол). Далеко — подходим, рядом — бьём на откате лучшим по DPS оружием (меч).
     * Упал вниз/скрылся/5 секунд не получается ударить — бросаем его и копаем дальше.
     * По опыту прошлых боёв (MinerBrain) решаем, не опаснее ли отступить.
     */
    private boolean fightMobs() {
        long now = System.currentTimeMillis();
        // в обычном мире: крипер рядом — не бьём, а отходим назад по тоннелю
        for (Entity e : mc.world.getEntities()) {
            if (e instanceof net.minecraft.entity.mob.CreeperEntity c && c.isAlive() && mc.player.distanceTo(c) < 5.5f && mc.player.canSee(c)) {
                stopBreaking();
                brain.punishArea(feetPos(), 4);
                retreat();
                return true;
            }
        }
        unreachableMobs.values().removeIf(t -> t < now);
        net.minecraft.entity.LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        int near = 0;
        double expected = 0;
        for (Entity e : mc.world.getEntities()) {
            if (!hostile(e) || !(e instanceof net.minecraft.entity.LivingEntity le)) continue;
            double d = mc.player.distanceTo(e);
            if (d < 6) {
                near++;
                expected += brain.expectedDamage(e);
            }
            if (d > 7 || unreachableMobs.containsKey(e.getId()) || !reachableMob(le)) continue;
            double score = d + (le == fightMob ? -2 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = le;
            }
        }
        if (best == null) {
            endFight(false);
            return false;
        }
        // опыт говорит, что эта толпа нас убьёт — отходим, а не геройствуем
        if (near >= 2 && mc.player.getHealth() - expected < stopHp.get().floatValue() + 2) {
            stopBreaking();
            brain.punishArea(feetPos(), 4);
            retreat();
            return true;
        }
        if (best != fightMob) {
            endFight(false);
            fightMob = best;
            fightId = best.getId();
            fightTicks = 0;
            fightNoHit = 0;
            fightDamage = 0;
        }
        fightTicks++;
        fightNoHit++;
        idleTicks = 0;
        stopBreaking();
        selectWeapon();

        Box box = best.getBoundingBox();
        Vec3d eye = mc.player.getEyePos();
        Vec3d closest = new Vec3d(MathHelper.clamp(eye.x, box.minX, box.maxX), MathHelper.clamp(eye.y, box.minY, box.maxY), MathHelper.clamp(eye.z, box.minZ, box.maxZ));
        double dist = eye.distanceTo(closest);
        Vec3d aimAt = new Vec3d(MathHelper.clamp(eye.x, box.minX + 0.1, box.maxX - 0.1),
                MathHelper.clamp(eye.y, box.minY + 0.15, box.maxY - 0.1), MathHelper.clamp(eye.z, box.minZ + 0.1, box.maxZ - 0.1));
        BotMover.aim(aimAt);
        boolean facing = BotMover.facing(box.getCenter(), 30f);
        // подходим сами, а не ждём; вплотную не лезем (магмовые кубы бьют при касании)
        boolean approach = dist > 2.6 && facing && safeStepToward(best);
        mover.set(mc.options.forwardKey, approach);
        mover.set(mc.options.backKey, false);
        mover.set(mc.options.leftKey, false);
        mover.set(mc.options.rightKey, false);
        mover.set(mc.options.sprintKey, approach && dist > 4);
        mover.set(mc.options.jumpKey, approach && mc.player.horizontalCollision && mc.player.isOnGround());

        Vec3d look = mc.player.getRotationVec(1f);
        boolean ray = box.expand(0.1).raycast(eye, eye.add(look.multiply(3.2))).isPresent() || box.contains(eye);
        if (dist <= 3.0 && ray && mc.player.getAttackCooldownProgress(0.5f) >= 0.9f) {
            mc.interactionManager.attackEntity(mc.player, best);
            mc.player.swingHand(Hand.MAIN_HAND);
            fightNoHit = 0;
        }
        // 5 секунд без единого удара — до него не добраться, бросаем
        if (fightNoHit > 100) {
            unreachableMobs.put(best.getId(), now + 15_000L);
            endFight(false);
        }
        return true;
    }

    /** До моба можно дойти: видно, высота почти та же, на линии к нему есть пол и нет лавы. */
    private boolean reachableMob(net.minecraft.entity.LivingEntity e) {
        if (!mc.player.canSee(e)) return false;
        double dy = e.getY() - mc.player.getY();
        if (dy < -1.6 || dy > 2.2) return false;
        Vec3d from = mc.player.getPos(), to = e.getPos();
        double len = Math.max(0.01, Math.hypot(to.x - from.x, to.z - from.z));
        for (double t = 0.5; t < len - 0.3; t += 0.5) {
            double x = from.x + (to.x - from.x) * t / len, z = from.z + (to.z - from.z) * t / len;
            BlockPos f = BlockPos.ofFloored(x, from.y + 0.2, z);
            if (!BotPath.passable(mc.world, f) && !BotPath.passable(mc.world, f.up())) return false;
            if (isLava(f) || isLava(f.down()) || BotPath.passable(mc.world, f.down()) && BotPath.passable(mc.world, f.down(2))) return false;
        }
        return true;
    }

    private boolean safeStepToward(net.minecraft.entity.LivingEntity e) {
        Vec3d dir = e.getPos().subtract(mc.player.getPos()).multiply(1, 0, 1);
        if (dir.lengthSquared() < 1e-4) return false;
        Vec3d ahead = mc.player.getPos().add(dir.normalize().multiply(0.8));
        BlockPos f = BlockPos.ofFloored(ahead.x, mc.player.getY() + 0.2, ahead.z);
        return !isLava(f) && !isLava(f.down()) && !BotPath.passable(mc.world, f.down()) || !BotPath.passable(mc.world, f);
    }

    private void endFight(boolean ignored) {
        if (fightMob != null && fightTicks > 0 && (!fightMob.isAlive() || fightMob.isRemoved())) {
            brain.learnFight(fightMob, fightDamage, fightTicks);
        }
        if (fightMob != null) {
            mover.set(mc.options.forwardKey, false);
            mover.set(mc.options.sprintKey, false);
            mover.set(mc.options.jumpKey, false);
        }
        fightMob = null;
        fightId = -1;
    }

    /**
     * Оружие с лучшим уроном в секунду: (1 + урон) × (4 + скорость атаки).
     * Меч (7 × 1.6) быстрее убивает, чем топор (9 × 1.0), поэтому берётся меч.
     */
    private void selectWeapon() {
        int bestSlot = -1;
        double bestDps = 1.0 * 4.0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = mc.player.getInventory().getStack(i);
            if (st.isEmpty()) continue;
            double dmg = 1.0, speed = 4.0;
            var mods = st.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, net.minecraft.component.type.AttributeModifiersComponent.DEFAULT);
            for (var entry : mods.modifiers()) {
                if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.ATTACK_DAMAGE)) dmg += entry.modifier().value();
                if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.ATTACK_SPEED)) speed += entry.modifier().value();
            }
            double dps = dmg * Math.max(0.3, speed);
            if (st.isIn(net.minecraft.registry.tag.ItemTags.SWORDS)) dps *= 1.05; // при равенстве — меч (размах по толпе)
            if (dps > bestDps) {
                bestDps = dps;
                bestSlot = i;
            }
        }
        if (bestSlot >= 0) mc.player.getInventory().selectedSlot = bestSlot;
    }

    // =================================================================== обучение и сторож

    /**
     * Каждый тик: учёт урона (штраф месту, урон текущему бою), сторож от залипаний
     * и периодическое сохранение опыта.
     */
    private void learnFromTick() {
        float hp = mc.player.getHealth();
        if (lastHealth >= 0 && hp < lastHealth - 0.01f) {
            float dmg = lastHealth - hp;
            brain.punishArea(feetPos(), 2 + dmg);
            if (fightMob != null) fightDamage += dmg;
        }
        lastHealth = hp;

        // сторож: 7 секунд без прогресса (шаг, сломанный блок, удар, заделанная лава) — значит, тупим.
        // Следит и за рытьём тоннелей (раньше там бот мог стоять до 30 секунд)
        boolean busy = target != null || exploreGoal != null;
        if (!busy) idleTicks = 0;
        if (busy && ++idleTicks > 140) {
            idleTicks = 0;
            stuckCount++;
            blog("STUCK #" + stuckCount + " 7 с без прогресса · " + status + " · ноги " + feetPos().toShortString()
                    + (path != null ? " путь " + index + "/" + path.size() : " пути нет") + (breaking != null ? " ломаю " + breaking.toShortString() : ""));
            BlockPos at = path != null && index < path.size() ? path.get(index) : feetPos();
            brain.punishArea(at, 8);
            stopBreaking();
            mover.stop();
            path = null;
            repathCooldown = 3;
            if (target == null) {
                // тоннель упёрся — следующий отрезок в другую сторону
                exploreGoal = null;
                extraDig.clear();
                if (exploreDir != null) exploreDir = exploreDir.rotateYClockwise();
                explorePhase = 0;
                if (stuckCount >= 3) stuckCount = 0;
            }
            if (target != null && stuckCount >= 3) {
                // трижды застрял на этой цели — откладываем её, займёмся другой
                blog("GIVEUP " + target.toShortString() + ": трижды застрял");
                blacklist.add(target);
                target = null;
                stuckCount = 0;
                Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "NeuroMiner", "Застрял — запомнил место и иду к другому обломку", 3);
            }
        }
        if (++brainTick % 200 == 0) brain.decay();
        brain.saveIfNeeded(false);
    }

    // =================================================================== ломание

    private void breakTick(BlockPos pos) {
        if (!pos.equals(breaking)) {
            stopBreaking();
            breaking = pos;
            breakingState = mc.world.getBlockState(pos);
            breakTicks = 0;
        }
        if (++breakTicks > 20 * 25) {
            blog("BREAK-TIMEOUT " + blockName(mc.world.getBlockState(pos)) + " " + pos.toShortString() + " (25 с не ломается: приват/не та кирка?)");
            blacklist.add(pos);
            stopBreaking();
            path = null;
            // раньше цель оставалась прежней — и бот ломал её заново ещё 25 секунд, и так по кругу
            if (pos.equals(target)) target = null;
            return;
        }
        BotMover.breakBlock(pos);
    }

    private void stopBreaking() {
        if (breaking != null) {
            // блок сломан — запоминаем, сколько реально заняло (обучение стоимости пути)
            if (breakingState != null && BotPath.passable(mc.world, breaking)) {
                brain.learnDig(breakingState, breakTicks);
                idleTicks = 0;
            } else if (mc.interactionManager != null) {
                mc.interactionManager.cancelBlockBreaking();
            }
        }
        breaking = null;
        breakingState = null;
    }

    // =================================================================== отрисовка

    private void renderPath() {
        if (mc.gameRenderer == null || mc.player == null) return;
        Camera cam = mc.gameRenderer.getCamera();
        Vec3d c = cam.getPos();
        ProcFx.begin(cam, false);
        int col = ColorUtil.getColorStyle(30) | 0xFF000000;
        if (showPath.get() && path != null && index < path.size()) {
            int n = path.size() - index + 1;
            double[][] pts = new double[n][3];
            Vec3d me = mc.player.getLerpedPos(mc.getRenderTickCounter().getTickDelta(true));
            pts[0] = new double[]{me.x - c.x, me.y + 0.1 - c.y, me.z - c.z};
            for (int i = index; i < path.size(); i++) {
                BlockPos p = path.get(i);
                pts[i - index + 1] = new double[]{p.getX() + 0.5 - c.x, p.getY() + 0.1 - c.y, p.getZ() + 0.5 - c.z};
            }
            ProcFx.ribbon(pts, n, 0.05f, 0.05f, ColorUtil.applyAlpha(col, 0.8f), ColorUtil.applyAlpha(col, 0.35f));
        }
        if (showFound.get()) {
            float t = System.currentTimeMillis() / 1000f;
            // в обычном мире руд сотни — подсвечиваем только ближайшие
            List<BlockPos> show = new ArrayList<>(found);
            BlockPos me = feetPos();
            if (show.size() > 80) {
                show.sort(Comparator.comparingDouble(q -> q.getSquaredDistance(me)));
                show = show.subList(0, 80);
            }
            for (BlockPos p : show) {
                if (p.equals(target)) continue;
                debrisBox(p, c, 0xFFFF9A3C, 0.55f + 0.15f * (float) Math.sin(t * 2 + p.getX()));
            }
        }
        if (target != null) {
            float pulse = 0.7f + 0.3f * (float) Math.sin(System.currentTimeMillis() / 180.0);
            debrisBox(target, c, 0xFFFFD34D, 1f);
            ProcFx.orb(target.getX() + 0.5 - c.x, target.getY() + 0.5 - c.y, target.getZ() + 0.5 - c.z, 0.9f * pulse, 0xFFFFB347);
        }
        ProcFx.end();
    }

    /** Светящаяся рамка блока (12 рёбер) + мягкое свечение внутри. */
    private void debrisBox(BlockPos p, Vec3d c, int color, float a) {
        double x0 = p.getX() - c.x, y0 = p.getY() - c.y, z0 = p.getZ() - c.z, x1 = x0 + 1, y1 = y0 + 1, z1 = z0 + 1;
        int k = ColorUtil.applyAlpha(color, 0.9f * a);
        float w = 0.025f;
        double[][] e = {{x0, y0, z0, x1, y0, z0}, {x0, y0, z1, x1, y0, z1}, {x0, y1, z0, x1, y1, z0}, {x0, y1, z1, x1, y1, z1},
                {x0, y0, z0, x0, y0, z1}, {x1, y0, z0, x1, y0, z1}, {x0, y1, z0, x0, y1, z1}, {x1, y1, z0, x1, y1, z1},
                {x0, y0, z0, x0, y1, z0}, {x1, y0, z0, x1, y1, z0}, {x0, y0, z1, x0, y1, z1}, {x1, y0, z1, x1, y1, z1}};
        for (double[] l : e) ProcFx.line(l[0], l[1], l[2], l[3], l[4], l[5], w, k, k);
        ProcFx.glow(x0 + 0.5, y0 + 0.5, z0 + 0.5, 0.8f, ColorUtil.applyAlpha(color, 0.35f * a));
    }

    /** Плашка сверху экрана: сколько найдено и добыто, что бот делает. */
    private void renderHud(ctr.Shaytan.events.impl.render.EventRender2D e) {
        var f = ctr.Shaytan.manager.fontManager.FontUtils.sf_medium[12];
        if (f == null || mc.player == null) return;
        if (mode.is("Обучение")) {
            String t2 = "NeuroMiner · обучение: копай сам — " + style.summary(dim(), 0);
            var m2 = e.getMatrixStack();
            float w2 = f.getWidth(t2) + 16, x2 = mc.getWindow().getScaledWidth() / 2f - w2 / 2f;
            ctr.Shaytan.util.render.RenderUtil.drawRoundedRect(m2, x2, 4, w2, 14, 5, 0xC80D0E13);
            ctr.Shaytan.util.render.RenderUtil.drawRoundedRect(m2, x2 + 4, 9, 4, 4, 2, 0xFF4CE08A);
            f.drawLeftAligned(m2, t2, x2 + 11, 4 + (14 - f.getHeight()) / 2f + 0.5f, 0xFFF2F3F6);
            return;
        }
        String state = target == null ? (explore.get() ? "рою тоннели · Y " + levelY() : "ищу руду")
                : breaking != null && breaking.equals(target) ? "добываю" : "к руде · " + (int) Math.sqrt(feetPos().getSquaredDistance(target)) + "м";
        if (fightMob != null) state = "бой: " + fightMob.getName().getString();
        String text = "Руды найдено: " + found.size() + "   добыто: " + mined + " (всего " + brain.totalMined() + ")   · " + state
                + "   · опыт: " + brain.knownBlocks() + " блоков, " + brain.hotCells() + " опасных мест";
        var m = e.getMatrixStack();
        float w = f.getWidth(text) + 16, h = 14, x = mc.getWindow().getScaledWidth() / 2f - w / 2f, y = 4;
        ctr.Shaytan.util.render.RenderUtil.drawRoundedRect(m, x, y, w, h, 5, 0xC80D0E13);
        ctr.Shaytan.util.render.RenderUtil.drawRoundedRect(m, x + 4, y + 5, 4, 4, 2, 0xFFFF9A3C);
        f.drawLeftAligned(m, text, x + 11, y + (h - f.getHeight()) / 2f + 0.5f, 0xFFF2F3F6);
    }
}
