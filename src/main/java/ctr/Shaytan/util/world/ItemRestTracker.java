package ctr.Shaytan.util.world;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ItemEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

/**
 * Где предмет на земле "на самом деле" лежит.
 *
 * На клиенте лежащий предмет получает гравитацию каждый тик, а двигается раз в 4 тика,
 * и после удара о землю скорость умножается на -0.5 — он подскакивает. Если предмет хоть
 * немного сидит в блоке, сервер выталкивает его вверх, клиент снова роняет — и так по кругу.
 * Запоминаем поверхность, на которой предмет лежал, и пока он не сдвинулся по горизонтали,
 * считаем, что он лежит на ней (игнорируя подскоки и "телепорты" до 1.6 блока).
 */
public final class ItemRestTracker {
    private ItemRestTracker() {
    }

    private static final Int2ObjectOpenHashMap<float[]> REST = new Int2ObjectOpenHashMap<>();
    private static final long BASE = System.currentTimeMillis();
    private static long lastCleanup = 0L;

    /** Смещение по Y до поверхности, если предмет лежит; NaN — предмет в воздухе/воде. */
    public static float restOffset(ItemEntity entity, float tickDelta) {
        if (entity.isSubmergedInWater()) return Float.NaN;
        long now = System.currentTimeMillis();
        float stamp = (float) (now - BASE);
        if (now - lastCleanup > 5000L) {
            lastCleanup = now;
            REST.values().removeIf(r -> stamp - r[1] > 10000f);
            long nano = System.nanoTime();
            VIS.values().removeIf(v -> nano - v.last > 10_000_000_000L);
        }

        double x = entity.getX(), z = entity.getZ();
        double y = MathHelper.lerp(tickDelta, entity.lastRenderY, entity.getY());
        float top = floorTop(entity.getWorld(), x, y, z);
        if (Float.isNaN(top)) {
            REST.remove(entity.getId());
            return Float.NaN;
        }
        double gap = y - top;
        double horizontal = entity.getVelocity().horizontalLength();
        float[] last = REST.get(entity.getId()); // {поверхность, время, x, z}

        boolean resting = false;
        if ((entity.isOnGround() || Math.abs(entity.getVelocity().y) < 0.25) && gap > -0.3 && gap < 0.35 && horizontal < 0.2) {
            REST.put(entity.getId(), new float[]{top, stamp, (float) x, (float) z});
            resting = true;
        } else if (last != null && Math.abs(top - last[0]) < 0.02f
                && Math.abs(x - last[2]) < 0.35 && Math.abs(z - last[3]) < 0.35
                && gap > -0.3 && gap < 1.6 && entity.getVelocity().y > -0.6) {
            // Тот же пол, предмет почти не сдвинулся: это подскок или выталкивание сервером — без
            // ограничения по времени, иначе через пару секунд предмет снова начинал прыгать.
            last[1] = stamp;
            resting = true;
        }
        return resting ? (float) MathHelper.clamp(top - y, -1.6, 0.3) : Float.NaN;
    }

    /**
     * Плавное состояние для отрисовки. Раньше предмет мгновенно переключался между позами
     * "лежит" и "летит" (плашмя ↔ вращение стоя на высоте 0.12) — каждый ложный переход был
     * виден как скачок. Теперь переход длится ~0.15 с, а вращение не обнуляется.
     */
    public static final class Visual {
        public float rest;       // 0 — летит, 1 — лежит (плавно)
        public float offset;     // смещение по Y к поверхности
        public float spin;       // поворот вокруг вертикали, градусы
        public float tumble;     // кувырок плоских предметов в полёте, градусы
        float top;
        long last;
    }

    private static final Int2ObjectOpenHashMap<Visual> VIS = new Int2ObjectOpenHashMap<>();

    public static Visual visual(ItemEntity e, float restOff, double y, float seed) {
        long now = System.nanoTime();
        boolean resting = !Float.isNaN(restOff);
        Visual v = VIS.get(e.getId());
        if (v == null) {
            v = new Visual();
            v.spin = seed * 57.2958F;
            v.tumble = 0f;
            v.rest = resting ? 1f : 0f;
            v.top = resting ? (float) (y + restOff) : (float) y;
            v.last = now;
            VIS.put(e.getId(), v);
        }
        float dt = MathHelper.clamp((now - v.last) / 1.0E9F, 0f, 0.1f);
        v.last = now;
        if (resting) v.top = (float) (y + restOff);
        float target = resting ? 1f : 0f;
        float speed = resting ? 8f : 10f;
        v.rest = v.rest < target ? Math.min(target, v.rest + dt * speed) : Math.max(target, v.rest - dt * speed);
        float k = v.rest * v.rest * (3f - 2f * v.rest);
        // лежит — рисуем на полу, летит — где есть; между ними плавно
        v.offset = (float) MathHelper.clamp(k * (v.top - y), -1.6, 0.3);
        float air = 1f - k;
        v.spin = (v.spin + dt * 57.2958F * air) % 360f;   // как ваниль: 1 рад/с
        v.tumble = (v.tumble + dt * 300f * air) % 360f;
        return v;
    }

    /** Верх поверхности под предметом (до двух блоков вниз). Проверяем центр и углы хитбокса:
     *  предмет на краю блока стоит на нём, даже если центр уже над пустотой. NaN — пола рядом нет. */
    public static float floorTop(World world, double x, double y, double z) {
        float best = Float.NaN;
        final double r = 0.12;
        double[][] pts = {{0, 0}, {r, r}, {-r, r}, {r, -r}, {-r, -r}};
        for (double[] p : pts) {
            float t = floorTopAt(world, x + p[0], y, z + p[1]);
            if (!Float.isNaN(t) && (Float.isNaN(best) || t > best)) best = t;
        }
        return best;
    }

    private static float floorTopAt(World world, double x, double y, double z) {
        if (world == null) return Float.NaN;
        int by = MathHelper.floor(y + 0.3);
        for (int dy = 0; dy >= -2; dy--) {
            BlockPos pos = BlockPos.ofFloored(x, by + dy, z);
            BlockState bs = world.getBlockState(pos);
            VoxelShape shape = bs.getCollisionShape(world, pos);
            if (shape.isEmpty()) continue;
            float top = (float) (pos.getY() + shape.getMax(Direction.Axis.Y));
            // предмет может чуть "утонуть" в блоке (его потом выталкивает сервер) — считаем это тем же полом
            if (top <= y + 0.3) return top;
        }
        return Float.NaN;
    }
}
