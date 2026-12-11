package ctr.Shaytan.util.bot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Обучаемая "память" бота-шахтёра. Не нейросеть, а онлайн-обучение на собственном опыте:
 *
 * 1. Время копания. Для каждого типа блока бот замеряет, сколько тиков реально ушло на ломание
 *    (с его киркой, эффективностью, спешкой), и держит скользящее среднее. A* строит путь по
 *    этим реальным цифрам, а не по табличной твёрдости — тоннели идут через то, что копается быстрее.
 *
 * 2. Карта неудач ("тепловая карта"). Где бот застрял, получил урон, увидел натёкшую лаву или
 *    где на него напали — клетка получает штраф. Штраф плавно забывается (полураспад ~6 минут).
 *    Путь сам начинает обходить проблемные места, а не долбиться в них снова.
 *
 * 3. Бои. По каждому типу моба копится статистика: сколько урона он в среднем наносит и сколько
 *    тиков уходит на убийство. По ней бот решает: драться или обходить/отступать.
 *
 * Время копания и статистика боёв сохраняются в files/miner_brain.json — бот умнеет от запуска к запуску.
 */
public final class MinerBrain {
    private static final File SAVE = new File("files/miner_brain.json");
    private static final double HALF_LIFE_MS = 6 * 60_000.0;

    /** Сохраняемая часть. */
    private static final class Data {
        Map<String, double[]> dig = new HashMap<>();   // блок → {среднее тиков, число замеров}
        Map<String, double[]> mobs = new HashMap<>();  // тип моба → {урон за бой, тиков на убийство, боёв}
        int sessions = 0;
        int debrisMined = 0;
    }

    private Data data = new Data();
    private final Map<Long, double[]> heat = new HashMap<>(); // клетка → {штраф, время}
    private boolean dirty = false;
    private long lastSave = 0L;

    // ---------------------------------------------------------------- копание

    public void learnDig(BlockState state, int ticks) {
        if (ticks <= 0 || ticks > 20 * 30) return;
        String id = Registries.BLOCK.getId(state.getBlock()).toString();
        double[] d = data.dig.computeIfAbsent(id, k -> new double[]{ticks, 0});
        // скользящее среднее: первые замеры весомее, потом — плавная подстройка
        double a = Math.max(0.15, 1.0 / (d[1] + 1));
        d[0] += (ticks - d[0]) * a;
        d[1]++;
        dirty = true;
    }

    /** Ожидаемое время копания в тиках или -1, если ещё не знаем. */
    public double digTicks(BlockState state) {
        double[] d = data.dig.get(Registries.BLOCK.getId(state.getBlock()).toString());
        return d == null || d[1] < 1 ? -1 : d[0];
    }

    public int knownBlocks() {
        return data.dig.size();
    }

    // ---------------------------------------------------------------- тепловая карта неудач

    public void punish(BlockPos pos, double amount) {
        double[] h = heat.computeIfAbsent(pos.asLong(), k -> new double[]{0, System.currentTimeMillis()});
        h[0] = current(h) + amount;
        h[1] = System.currentTimeMillis();
    }

    /** Штраф вокруг точки (соседние клетки — половина). */
    public void punishArea(BlockPos pos, double amount) {
        punish(pos, amount);
        for (BlockPos n : new BlockPos[]{pos.up(), pos.down(), pos.north(), pos.south(), pos.east(), pos.west()}) punish(n, amount * 0.5);
    }

    public double penalty(BlockPos pos) {
        double[] h = heat.get(pos.asLong());
        return h == null ? 0 : current(h);
    }

    private static double current(double[] h) {
        double age = System.currentTimeMillis() - h[1];
        return h[0] * Math.pow(0.5, age / HALF_LIFE_MS);
    }

    public void decay() {
        Iterator<Map.Entry<Long, double[]>> it = heat.entrySet().iterator();
        while (it.hasNext()) if (current(it.next().getValue()) < 0.2) it.remove();
    }

    public int hotCells() {
        return heat.size();
    }

    // ---------------------------------------------------------------- бои

    public void learnFight(Entity mob, double damageTaken, int ticks) {
        String id = Registries.ENTITY_TYPE.getId(mob.getType()).toString();
        double[] d = data.mobs.computeIfAbsent(id, k -> new double[]{damageTaken, ticks, 0});
        double a = Math.max(0.2, 1.0 / (d[2] + 1));
        d[0] += (damageTaken - d[0]) * a;
        d[1] += (ticks - d[1]) * a;
        d[2]++;
        dirty = true;
    }

    /** Сколько урона в среднем наносит этот тип моба за бой (по опыту); до опыта — осторожная оценка. */
    public double expectedDamage(Entity mob) {
        double[] d = data.mobs.get(Registries.ENTITY_TYPE.getId(mob.getType()).toString());
        return d == null ? 4.0 : d[0];
    }

    // ---------------------------------------------------------------- сохранение

    public void minedDebris() {
        data.debrisMined++;
        dirty = true;
    }

    public int totalMined() {
        return data.debrisMined;
    }

    public void load() {
        try {
            if (SAVE.exists()) {
                Data d = new Gson().fromJson(Files.readString(SAVE.toPath()), Data.class);
                if (d != null) {
                    if (d.dig == null) d.dig = new HashMap<>();
                    if (d.mobs == null) d.mobs = new HashMap<>();
                    data = d;
                }
            }
        } catch (Exception ignored) {
        }
        data.sessions++;
        dirty = true;
    }

    public void saveIfNeeded(boolean force) {
        long now = System.currentTimeMillis();
        if (!dirty || (!force && now - lastSave < 30_000L)) return;
        try {
            SAVE.getParentFile().mkdirs();
            Files.writeString(SAVE.toPath(), new GsonBuilder().setPrettyPrinting().create().toJson(data));
            dirty = false;
            lastSave = now;
        } catch (Exception ignored) {
        }
    }
}
