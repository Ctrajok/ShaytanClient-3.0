package ctr.Shaytan.modules.render;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;

/**
 * Анимация появления чанков: только что загруженный кусок мира плавно въезжает на место снизу или сверху.
 *
 * Как устроено (дёшево — никаких лишних проходов рендера):
 *  - на загрузку чанка (Fabric ClientChunkEvents) все его секции 16×16×16 помечаются "ждут показа";
 *  - отсчёт анимации секции начинается в ПЕРВЫЙ кадр, когда она реально рисуется (меш уже собран) —
 *    поэтому анимация видна целиком, даже если меш строился полсекунды;
 *  - смещение подмешивается в сдвиг секции при отрисовке:
 *      ванильный рендер — в uniform ModelOffset (миксин WorldRenderer.renderLayer),
 *      Sodium — в его вершинный шейдер добавлен массив смещений на 256 секций региона (см. ChunkAnimatorSodium);
 *  - чанки прямо под ногами не трогаем (чтобы при заходе земля не уезжала из-под игрока).
 */
@FunctionAnnotation(name = "ChunkAnimator", desc = "Чанки красиво выезжают на место при прогрузке", type = Type.Render,
        keywords = {"чанки", "прогрузка", "анимация", "chunk", "animator", "появление", "мир"})
public class ChunkAnimator extends Function {
    public static ChunkAnimator INSTANCE;

    private final ModeSetting mode = new ModeSetting("Откуда", "Снизу", "Снизу", "Сверху", "Поочерёдно");
    private final ModeSetting easing = new ModeSetting("Движение", "Пружина", "Плавно", "Пружина", "Отскок");
    private final SliderSetting duration = new SliderSetting("Длительность, мс", 900, 200, 3000, 50);
    private final SliderSetting depth = new SliderSetting("Глубина, блоков", 22, 4, 96, 1);
    private final BooleanSetting skipNear = new BooleanSetting("Не трогать рядом", true, "Чанки возле игрока появляются сразу — земля не уезжает из-под ног");
    private final SliderSetting nearRadius = new SliderSetting("Радиус без анимации, чанков", 2, 1, 6, 1, skipNear::get);

    /** секция -> время старта (мс); отрицательное — "ждёт показа с момента |v|". */
    private static final Long2LongOpenHashMap anims = new Long2LongOpenHashMap();
    private static final long ABSENT = Long.MIN_VALUE;
    /** Сколько секция может ждать первого показа (стоит за спиной) — дальше анимации уже не будет. */
    private static final long PENDING_TTL_MS = 10_000;
    private static boolean eventsRegistered = false;
    private static boolean loggedFirst = false;

    // кэш на кадр
    private static long frameNow;
    private static long frameStamp = -1;
    private static double camX, camZ;

    public ChunkAnimator() {
        INSTANCE = this;
        anims.defaultReturnValue(ABSENT);
        addSettings(mode, easing, duration, depth, skipNear, nearRadius);
        registerEvents();
    }

    private static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;
        try {
            ClientChunkEvents.CHUNK_LOAD.register(ChunkAnimator::onChunkLoad);
            ClientChunkEvents.CHUNK_UNLOAD.register(ChunkAnimator::onChunkUnload);
        } catch (Throwable t) {
            System.err.println("[Shaytan] ChunkAnimator: не удалось подписаться на загрузку чанков: " + t);
        }
    }

    @Override
    protected void onDisable() {
        anims.clear();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        // раз в 2 секунды выкидываем секции, которые так и не показались (воздух, за спиной)
        if (event instanceof EventUpdate && mc.player != null && mc.player.age % 40 == 0 && !anims.isEmpty()) {
            long now = System.currentTimeMillis();
            long dur = (long) duration.get().floatValue();
            ObjectIterator<Long2LongMap.Entry> it = anims.long2LongEntrySet().fastIterator();
            while (it.hasNext()) {
                long v = it.next().getLongValue();
                if (v < 0 ? now + v > PENDING_TTL_MS : now - v > dur + 500) it.remove();
            }
        }
    }

    private static void onChunkLoad(ClientWorld world, WorldChunk chunk) {
        ChunkAnimator a = INSTANCE;
        if (a == null || !a.state || world == null) return;
        ChunkPos cp = chunk.getPos();
        long now = System.currentTimeMillis();
        int bottom = world.getBottomSectionCoord(), top = world.getTopSectionCoord();
        for (int sy = bottom; sy <= top; sy++) {
            anims.put(ChunkSectionPos.asLong(cp.x, sy, cp.z), -now);
        }
    }

    private static void onChunkUnload(ClientWorld world, WorldChunk chunk) {
        if (anims.isEmpty() || world == null) return;
        ChunkPos cp = chunk.getPos();
        int bottom = world.getBottomSectionCoord(), top = world.getTopSectionCoord();
        for (int sy = bottom; sy <= top; sy++) anims.remove(ChunkSectionPos.asLong(cp.x, sy, cp.z));
    }

    /** Есть ли сейчас что анимировать (быстрая проверка для рендера). */
    public static boolean hasActive() {
        ChunkAnimator a = INSTANCE;
        return a != null && a.state && !anims.isEmpty();
    }

    /**
     * Вертикальное смещение секции (в блоках) на этот кадр. Вызывается из рендера только для секций,
     * которые реально рисуются — первый вызов и запускает анимацию.
     */
    public static float offsetY(int sx, int sy, int sz) {
        ChunkAnimator a = INSTANCE;
        if (a == null || !a.state || anims.isEmpty()) return 0f;
        long key = ChunkSectionPos.asLong(sx, sy, sz);
        long v = anims.get(key);
        if (v == ABSENT) return 0f;
        a.updateFrame();
        long now = frameNow;
        if (v < 0) {
            long since = -v;
            if (now - since > PENDING_TTL_MS || a.isNear(sx, sz)) {
                anims.remove(key);
                return 0f;
            }
            v = now;
            anims.put(key, now);
            if (!loggedFirst) {
                loggedFirst = true;
                System.out.println("[Shaytan] ChunkAnimator: анимация чанков работает");
            }
        }
        float dur = Math.max(50f, a.duration.get().floatValue());
        float t = (now - v) / dur;
        if (t >= 1f) {
            anims.remove(key);
            return 0f;
        }
        float k = 1f - a.ease(Math.max(0f, t)); // 1 в начале, 0 в конце (с перелётом у "Пружины")
        float d = a.depth.get().floatValue();
        float dir;
        if (a.mode.is("Сверху")) dir = 1f;
        else if (a.mode.is("Поочерёдно")) dir = ((sx + sz) & 1) == 0 ? -1f : 1f;
        else dir = -1f;
        return dir * d * k;
    }

    private void updateFrame() {
        long stamp = System.nanoTime() / 2_000_000L; // раз в 2 мс достаточно
        if (stamp == frameStamp) return;
        frameStamp = stamp;
        frameNow = System.currentTimeMillis();
        if (mc.gameRenderer != null && mc.gameRenderer.getCamera() != null) {
            Vec3d c = mc.gameRenderer.getCamera().getPos();
            camX = c.x;
            camZ = c.z;
        }
    }

    private boolean isNear(int sx, int sz) {
        if (!skipNear.get()) return false;
        double r = nearRadius.get().doubleValue() * 16.0 + 8.0;
        double dx = sx * 16.0 + 8.0 - camX, dz = sz * 16.0 + 8.0 - camZ;
        return dx * dx + dz * dz < r * r;
    }

    private float ease(float t) {
        t = Math.min(1f, t);
        if (easing.is("Плавно")) {
            float u = 1f - t;
            return 1f - u * u * u * u; // easeOutQuart
        }
        if (easing.is("Отскок")) return bounceOut(t);
        // "Пружина": easeOutBack — чуть проскакивает место и возвращается
        float c1 = 1.35f, c3 = c1 + 1f;
        float u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    private static float bounceOut(float t) {
        float n1 = 7.5625f, d1 = 2.75f;
        if (t < 1f / d1) return n1 * t * t;
        if (t < 2f / d1) {
            t -= 1.5f / d1;
            return n1 * t * t + 0.75f;
        }
        if (t < 2.5f / d1) {
            t -= 2.25f / d1;
            return n1 * t * t + 0.9375f;
        }
        t -= 2.625f / d1;
        return n1 * t * t + 0.984375f;
    }
}
