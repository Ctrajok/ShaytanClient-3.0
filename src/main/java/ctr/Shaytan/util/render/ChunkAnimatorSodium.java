package ctr.Shaytan.util.render;

import ctr.Shaytan.modules.render.ChunkAnimator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * ChunkAnimator под Sodium. Sodium рисует сразу регион 8×4×8 секций одним multi-draw, поэтому отдельный
 * uniform на секцию не поставить. Делаем так:
 *  - в его вершинный шейдер дописывается массив u_ShaytanChunkAnim[256] — смещение по Y для каждой секции региона
 *    (индекс секции в регионе у Sodium уже есть в вершине: _draw_id);
 *  - перед отрисовкой региона заполняем массив для секций, которые реально рисуются в этом кадре.
 * Sodium-классы трогаем только через рефлексию (кэшируется) — без Sodium этот класс просто не используется.
 */
public final class ChunkAnimatorSodium {
    private ChunkAnimatorSodium() {
    }

    public static final String UNIFORM = "u_ShaytanChunkAnim";
    private static final String ANCHOR_DECL = "uniform vec3 u_RegionOffset;";
    private static final String ANCHOR_USE = "u_RegionOffset + _get_draw_translation(_draw_id)";

    private static boolean patchedLogged = false, uploadLogged = false, broken = false;

    /** Дописать в шейдер Sodium массив смещений секций. Возвращает тот же объект, если шейдер не тот. */
    public static String patchShader(String src) {
        if (src == null || !src.contains(ANCHOR_USE) || !src.contains(ANCHOR_DECL) || src.contains(UNIFORM)) return src;
        String out = src.replace(ANCHOR_DECL, ANCHOR_DECL + "\nuniform float " + UNIFORM + "[256];")
                .replace(ANCHOR_USE, ANCHOR_USE + " + vec3(0.0, " + UNIFORM + "[_draw_id & 255u], 0.0)");
        if (!patchedLogged) {
            patchedLogged = true;
            System.out.println("[Shaytan] ChunkAnimator: шейдер чанков Sodium дополнен");
        }
        return out;
    }

    // ---------------------------------------------------------------- загрузка смещений

    private static Method mGetRenderList, mChunkX, mChunkY, mChunkZ;
    private static Field fGeom, fGeomCount;
    private static final IntOpenHashSet DIRTY = new IntOpenHashSet();
    private static final float[] ARR = new float[256];
    private static final FloatBuffer BUF = BufferUtils.createFloatBuffer(256);

    /**
     * Вызывается из миксина перед отрисовкой региона (программа шейдера уже привязана).
     * @param region объект RenderRegion Sodium
     */
    public static void upload(Object region) {
        if (broken || region == null) return;
        boolean active = ChunkAnimator.hasActive();
        if (!active && DIRTY.isEmpty()) return; // ничего не анимируется и массивы уже нулевые — ноль работы
        try {
            int prog = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            if (prog <= 0) return;
            if (!active && !DIRTY.contains(prog)) return;
            // не кэшируем: после перезагрузки ресурсов Sodium пересоздаёт программы и номера могут совпасть
            int loc = GL20.glGetUniformLocation(prog, UNIFORM);
            if (loc < 0) return;

            boolean any = false;
            Arrays.fill(ARR, 0f);
            if (active) {
                resolve(region);
                Object list = mGetRenderList.invoke(region);
                if (list != null) {
                    byte[] idx = (byte[]) fGeom.get(list);
                    int n = fGeomCount.getInt(list);
                    int cx = (int) mChunkX.invoke(region), cy = (int) mChunkY.invoke(region), cz = (int) mChunkZ.invoke(region);
                    for (int i = 0; i < n && i < idx.length; i++) {
                        int li = idx[i] & 0xFF;
                        // упаковка Sodium (LocalSectionIndex): x — биты 5..7, z — 2..4, y — 0..1
                        int lx = (li >> 5) & 7, ly = li & 3, lz = (li >> 2) & 7;
                        float off = ChunkAnimator.offsetY(cx + lx, cy + ly, cz + lz);
                        if (off != 0f) {
                            ARR[li] = off;
                            any = true;
                        }
                    }
                }
            }
            if (!any && !DIRTY.contains(prog)) return;
            BUF.clear();
            BUF.put(ARR).flip();
            GL20.glUniform1fv(loc, BUF);
            if (any) DIRTY.add(prog);
            else DIRTY.remove(prog);
            if (any && !uploadLogged) {
                uploadLogged = true;
                System.out.println("[Shaytan] ChunkAnimator: смещения секций переданы в Sodium");
            }
        } catch (Throwable t) {
            broken = true;
            System.err.println("[Shaytan] ChunkAnimator: не получилось встроиться в Sodium, анимация чанков выключена: " + t);
        }
    }

    private static void resolve(Object region) throws Exception {
        if (mGetRenderList != null) return;
        Class<?> rc = region.getClass();
        mGetRenderList = rc.getMethod("getRenderList");
        mChunkX = rc.getMethod("getChunkX");
        mChunkY = rc.getMethod("getChunkY");
        mChunkZ = rc.getMethod("getChunkZ");
        Class<?> lc = mGetRenderList.getReturnType();
        fGeom = lc.getDeclaredField("sectionsWithGeometry");
        fGeom.setAccessible(true);
        fGeomCount = lc.getDeclaredField("sectionsWithGeometryCount");
        fGeomCount.setAccessible(true);
    }

    /** Программы шейдеров пересобраны (смена настроек Sodium/ресурспака) — забыть кэш расположений. */
    public static void reset() {
        DIRTY.clear();
    }
}
