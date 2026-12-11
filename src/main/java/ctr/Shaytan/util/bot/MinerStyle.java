package ctr.Shaytan.util.bot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Обучение подражанием для бота-шахтёра: пока ты копаешь сам (режим "Обучение"), записывается твой стиль —
 * на какой высоте ты роешь тоннели, какой они длины до поворота, на каком расстоянии параллельные ветки,
 * какого сечения тоннель (1×2, 2×2, 3 в высоту), куда чаще поворачиваешь и как спускаешься (спираль или
 * лесенка). Бот, когда руды рядом нет, копает именно так. Хранится в files/miner_style.json.
 */
public final class MinerStyle {
    private static final File SAVE = new File("files/miner_style.json");

    private static final class Data {
        Map<String, int[]> yHist = new HashMap<>();   // измерение → счётчики по Y (индекс y+64)
        List<Integer> segLens = new ArrayList<>();      // длины прямых тоннелей
        List<Integer> gaps = new ArrayList<>();         // расстояния между параллельными тоннелями
        int[] profile = new int[3 * 4];                 // сбоку −1..1 × по высоте −1..2: сколько раз ломал
        int steps = 0;                                  // шагов-тоннелей (для доли профиля)
        int turnsLeft = 0, turnsRight = 0;
        int spiral = 0, stairs = 0;
        int breaks = 0;
        List<Float> oreDist = new ArrayList<>();        // с какого расстояния (от глаз) ты бьёшь руду
    }

    private Data d = new Data();
    private boolean dirty = false;
    private long lastSave = 0;

    // ---- состояние записи
    private BlockPos lastFeet = null, lastBreakAim = null;
    private Direction runDir = null;
    private int runLen = 0, runY = 0;
    private final Deque<int[]> recentRuns = new ArrayDeque<>(); // {dirOrdinal, axisCoord, y}
    private int descentSteps = 0, descentTurns = 0;
    private Direction lastStepDir = null;

    public void load() {
        try {
            if (SAVE.exists()) {
                Data r = new Gson().fromJson(Files.readString(SAVE.toPath(), StandardCharsets.UTF_8), Data.class);
                if (r != null) d = r;
                if (d.profile == null || d.profile.length != 12) d.profile = new int[12];
            }
        } catch (Exception ignored) {
        }
    }

    public void save() {
        if (!dirty) return;
        try {
            SAVE.getParentFile().mkdirs();
            Files.writeString(SAVE.toPath(), new GsonBuilder().create().toJson(d), StandardCharsets.UTF_8);
            dirty = false;
            lastSave = System.currentTimeMillis();
        } catch (Exception ignored) {
        }
    }

    /** Запись: руду сломали с такого расстояния (от глаз до точки удара). */
    public void noteOreDist(double dist) {
        if (d.oreDist == null) d.oreDist = new ArrayList<>();
        d.oreDist.add((float) dist);
        if (d.oreDist.size() > 300) d.oreDist.remove(0);
        dirty = true;
    }

    /**
     * С какого расстояния бот бьёт руду: как ты (медиана по записи), но не дальше досягаемости.
     * Пока записей мало — 4.0 (как обычный игрок: добыть руду с места, не подходя вплотную).
     */
    public double oreReach() {
        if (d.oreDist == null || d.oreDist.size() < 5) return 4.0;
        List<Float> s = new ArrayList<>(d.oreDist);
        Collections.sort(s);
        // чуть дальше медианы: 70-й процентиль — бот не должен подходить ближе, чем подходишь ты
        double v = s.get((int) (s.size() * 0.7));
        return Math.max(2.2, Math.min(4.4, v + 0.3));
    }

    public void reset() {
        d = new Data();
        dirty = true;
        save();
    }

    // ================================================================ запись

    /** Каждый тик в режиме "Обучение": твои шаги и сломанные блоки. */
    public void record(String dim) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        BlockPos feet = BlockPos.ofFloored(mc.player.getX(), mc.player.getY() + 0.25, mc.player.getZ());

        // сломанный блок: в прошлом тике ты держал ЛКМ на твёрдом блоке, теперь там пусто
        if (lastBreakAim != null && mc.world.getBlockState(lastBreakAim).isAir()) onBreak(dim, feet, lastBreakAim);
        lastBreakAim = null;
        if (mc.options.attackKey.isPressed() && mc.crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK
                && !mc.world.getBlockState(bh.getBlockPos()).isAir()) {
            lastBreakAim = bh.getBlockPos();
        }

        if (lastFeet != null && !feet.equals(lastFeet) && mc.player.isOnGround()) onStep(lastFeet, feet);
        if (mc.player.isOnGround()) lastFeet = feet;

        if (dirty && System.currentTimeMillis() - lastSave > 60_000L) save();
    }

    private void onBreak(String dim, BlockPos feet, BlockPos b) {
        d.breaks++;
        // высота, на которой ты роешь: блок на уровне ног/головы — это тоннель на этом уровне
        int dy = b.getY() - feet.getY();
        if (dy == 0 || dy == 1) {
            int[] h = d.yHist.computeIfAbsent(dim, k -> new int[400]);
            int i = feet.getY() + 64;
            if (i >= 0 && i < h.length) h[i]++;
        }
        // профиль тоннеля относительно направления хода
        if (runDir != null && dy >= -1 && dy <= 2) {
            Direction right = runDir.rotateYClockwise();
            int rel = (b.getX() - feet.getX()) * right.getOffsetX() + (b.getZ() - feet.getZ()) * right.getOffsetZ();
            if (rel >= -1 && rel <= 1) d.profile[(rel + 1) * 4 + (dy + 1)]++;
        }
        dirty = true;
    }

    private void onStep(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ(), dy = to.getY() - from.getY();
        if (Math.abs(dx) + Math.abs(dz) != 1) return; // телепорт/прыжок через блоки — не шаг
        Direction dir = Direction.fromVector(dx, 0, dz, null);
        if (dir == null) return;
        // спуск: подряд шаги вниз — поворачиваешь на каждом (спираль) или идёшь прямо (лесенка)
        if (dy < 0) {
            descentSteps++;
            if (lastStepDir != null && lastStepDir != dir) descentTurns++;
        } else if (descentSteps >= 4) {
            if (descentTurns >= descentSteps / 2) d.spiral++;
            else d.stairs++;
            descentSteps = descentTurns = 0;
            dirty = true;
        } else {
            descentSteps = descentTurns = 0;
        }
        lastStepDir = dir;

        if (dy != 0) {
            endRun();
            return;
        }
        if (dir == runDir && to.getY() == runY) {
            runLen++;
            d.steps++;
        } else {
            if (runDir != null && runLen >= 3) {
                if (dir == runDir.rotateYClockwise()) d.turnsRight++;
                else if (dir == runDir.rotateYCounterclockwise()) d.turnsLeft++;
            }
            endRun();
            runDir = dir;
            runLen = 1;
            runY = to.getY();
        }
    }

    private void endRun() {
        if (runDir != null && runLen >= 4) {
            d.segLens.add(runLen);
            if (d.segLens.size() > 200) d.segLens.remove(0);
            // расстояние до прошлого тоннеля той же оси на той же высоте — шаг между ветками
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null) {
                int axis = runDir.getAxis() == Direction.Axis.X ? mc.player.getBlockZ() : mc.player.getBlockX();
                for (int[] r : recentRuns) {
                    if (Direction.values()[r[0]].getAxis() == runDir.getAxis() && r[2] == runY) {
                        int gap = Math.abs(axis - r[1]);
                        if (gap >= 2 && gap <= 10) {
                            d.gaps.add(gap);
                            if (d.gaps.size() > 100) d.gaps.remove(0);
                        }
                        break;
                    }
                }
                recentRuns.addFirst(new int[]{runDir.ordinal(), axis, runY});
                while (recentRuns.size() > 6) recentRuns.removeLast();
            }
            dirty = true;
        }
        runDir = null;
        runLen = 0;
    }

    // ================================================================ выводы для бота

    /** Твоя любимая высота в этом измерении (если накопилось достаточно примеров), иначе fallback. */
    public int preferredY(String dim, int fallback) {
        int[] h = d.yHist.get(dim);
        if (h == null) return fallback;
        int best = -1, bestC = 0, total = 0;
        for (int i = 0; i < h.length; i++) {
            // сглаживаем по соседям: тоннели на ±1 — тот же уровень
            int c = h[i] + (i > 0 ? h[i - 1] : 0) / 2 + (i + 1 < h.length ? h[i + 1] : 0) / 2;
            total += h[i];
            if (c > bestC) {
                bestC = c;
                best = i;
            }
        }
        return total >= 30 && best >= 0 ? best - 64 : fallback;
    }

    /** Длина прямого тоннеля (медиана твоих), в пределах 10–15. */
    public int segmentLength() {
        return (int) clamp(median(d.segLens, 12), 10, 15);
    }

    /** Расстояние между параллельными тоннелями (медиана твоих), 2–6. */
    public int branchGap() {
        return (int) clamp(median(d.gaps, 3), 2, 6);
    }

    /** Чаще поворачиваешь направо? */
    public boolean turnsRight() {
        return d.turnsRight >= d.turnsLeft;
    }

    public boolean prefersSpiral() {
        return d.spiral > d.stairs;
    }

    /** Дополнительные клетки сечения тоннеля {сбоку, по высоте}, которые ты обычно тоже ломаешь (кроме ног/головы). */
    public List<int[]> extraProfile() {
        List<int[]> out = new ArrayList<>();
        if (d.steps < 30) return out;
        for (int rel = -1; rel <= 1; rel++) {
            for (int dy = -1; dy <= 2; dy++) {
                if (rel == 0 && (dy == 0 || dy == 1)) continue;
                if (dy == -1) continue; // пол не ломаем никогда
                int c = d.profile[(rel + 1) * 4 + (dy + 1)];
                if (c > d.steps * 0.45) out.add(new int[]{rel, dy});
            }
        }
        return out;
    }

    public String summary(String dim, int fallbackY) {
        int y = preferredY(dim, Integer.MIN_VALUE);
        return (y == Integer.MIN_VALUE ? "уровень: мало данных" : "уровень Y " + y) + " · тоннель " + segmentLength()
                + " · шаг " + branchGap() + " · " + (prefersSpiral() ? "спираль" : "лесенка") + " · блоков " + d.breaks;
    }

    private static double median(List<Integer> l, double def) {
        if (l == null || l.size() < 3) return def;
        List<Integer> s = new ArrayList<>(l);
        Collections.sort(s);
        return s.get(s.size() / 2);
    }

    private static double clamp(double v, double a, double b) {
        return Math.max(a, Math.min(b, v));
    }
}
