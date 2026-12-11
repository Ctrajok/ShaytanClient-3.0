package ctr.Shaytan.modules.render.cosmetics;

import java.util.Arrays;

/**
 * Воксельные крылья "как в Minecraft": крыло растеризуется в сетку маленьких кубиков
 * (размер вокселя ≈ пиксель скина), у каждого — свой цвет и слой глубины.
 *
 * Ангел — многослойный веер заострённых перьев (маховые, второстепенные, два ряда кроющих
 * и пёрышки по верхней кромке), бело-лавандовые, с золотыми прожилками и тёмным контуром.
 * Демон — костяной каркас (плечо, локоть, запястье с крюком, пять пальцев, шипы по кромке),
 * между пальцами багровая перепонка: тёмная у костей, яркая к краю, край рваный, на пальцах когти.
 *
 * Сетка пересчитывается каждый кадр (перья шевелятся, перепонка провисает в такт взмаху) —
 * это дёшево: ~1000 клеток.
 */
public final class VoxelWings {
    /** Размер вокселя в единицах крыла. */
    public static final float C = 0.026f;
    public static final int I0 = -6, I1 = 46, J0 = -42, J1 = 34;
    public static final int W = I1 - I0 + 1, H = J1 - J0 + 1;

    public final int[] color = new int[W * H];
    public final byte[] layer = new byte[W * H];

    public void clear() {
        Arrays.fill(color, 0);
        Arrays.fill(layer, (byte) -1);
    }

    public boolean has(int i, int j) {
        return i >= I0 && i <= I1 && j >= J0 && j <= J1 && color[idx(i, j)] != 0;
    }

    public static int idx(int i, int j) {
        return (i - I0) * H + (j - J0);
    }

    private void put(float u, float v, int col, int lay, int seed) {
        int i = (int) Math.floor(u / C), j = (int) Math.floor(v / C);
        if (i < I0 || i > I1 || j < J0 || j > J1) return;
        int k = idx(i, j);
        if (color[k] != 0 && layer[k] > lay) return;
        color[k] = jitter(col, 0.93f + 0.12f * hash(i, j, seed));
        layer[k] = (byte) lay;
    }

    // ------------------------------------------------------------------ цвета

    public static float hash(int i, int j, int k) {
        double x = Math.sin(i * 12.9898 + j * 78.233 + k * 37.719) * 43758.5453;
        return (float) (x - Math.floor(x));
    }

    public static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = (int) ((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * t));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static int jitter(int c, float f) {
        int r = Math.min(255, (int) (((c >> 16) & 0xFF) * f)), g = Math.min(255, (int) (((c >> 8) & 0xFF) * f)), b = Math.min(255, (int) ((c & 0xFF) * f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ================================================================== ангел

    public static float[] angelArm(float t) {
        float[][] k = {{0f, 0.02f}, {0.06f, 0.42f}, {0.34f, 0.64f}, {0.60f, 0.60f}};
        float u = 1 - t;
        return new float[]{u * u * u * k[0][0] + 3 * u * u * t * k[1][0] + 3 * u * t * t * k[2][0] + t * t * t * k[3][0],
                u * u * u * k[0][1] + 3 * u * u * t * k[1][1] + 3 * u * t * t * k[2][1] + t * t * t * k[3][1]};
    }

    /**
     * @param white основной (светлый) цвет, lav — тень пера, deep — контур, gold — прожилки
     * @param time  время для шевеления перьев, spread — насколько веер раскрыт (0..1)
     */
    public void buildAngel(float time, float spread, int white, int lav, int deep, int gold) {
        clear();
        int seed = 0;
        // маховые (самые длинные, снаружи) — раскрываются веером шире при взмахе
        for (int k = 0; k < 12; k++) {
            float f = k / 11f;
            float[] a = angelArm(0.40f + 0.60f * f);
            float ang = -98 + 38 * f * (0.8f + 0.4f * spread) + (float) Math.sin(time * 3.1f - k * 0.55f) * (1.5f + 2.5f * spread);
            feather(a[0], a[1], ang, 0.62f + 0.30f * f, 0.05f, 0, k % 4 == 1, false, white, lav, deep, gold, seed++);
        }
        // второстепенные
        for (int k = 0; k < 10; k++) {
            float f = k / 9f;
            float[] a = angelArm(0.04f + 0.38f * f);
            float ang = -100 + 4 * f + (float) Math.sin(time * 2.6f - k * 0.6f) * (1.2f + 2f * spread);
            feather(a[0], a[1], ang, 0.52f + 0.14f * f, 0.052f, 1, k % 3 == 0, false, white, lav, deep, gold, seed++);
        }
        // большие кроющие
        for (int k = 0; k < 14; k++) {
            float f = k / 13f;
            float[] a = angelArm(0.02f + 0.95f * f);
            feather(a[0], a[1] - 0.01f, -96 + 34 * f, 0.28f + 0.14f * f, 0.046f, 2, k % 5 == 2, false, white, lav, deep, gold, seed++);
        }
        // малые кроющие
        for (int k = 0; k < 13; k++) {
            float f = k / 12f;
            float[] a = angelArm(0.02f + 0.92f * f);
            feather(a[0], a[1], -92 + 32 * f, 0.13f + 0.06f * f, 0.038f, 3, false, false, white, lav, deep, gold, seed++);
        }
        // пёрышки по верхней кромке — рваный "пушистый" верх
        for (int k = 0; k < 9; k++) {
            float f = k / 8f;
            float[] a = angelArm(0.22f + 0.76f * f);
            float wob = (float) Math.sin(time * 4f + k) * 4f;
            feather(a[0], a[1] + 0.005f, 78 - 48 * f + wob, 0.07f + 0.04f * (float) Math.sin(f * 3), 0.022f, 3, false, true, white, lav, deep, gold, seed++);
        }
    }

    private void feather(float bu, float bv, float ang, float len, float w, int lay, boolean goldVein, boolean tuft,
                         int white, int lav, int deep, int gold, int seed) {
        int steps = (int) (len / (C * 0.5f)) + 1;
        double a0 = Math.toRadians(ang);
        for (int i = 0; i <= steps; i++) {
            float s = i / (float) steps;
            double a = Math.toRadians(ang + 10 * s * s);
            float cu = bu + (float) (Math.cos(a0) * len * s + (Math.cos(a) - Math.cos(a0)) * len * s * 0.5);
            float cv = bv + (float) (Math.sin(a0) * len * s + (Math.sin(a) - Math.sin(a0)) * len * s * 0.5);
            float pu = (float) -Math.sin(a), pv = (float) Math.cos(a);
            float wd = w * (1 - (float) Math.pow(s, 1.7)) * Math.min(1f, 0.45f + s * 5);
            int m = Math.max(0, (int) (wd / (C * 0.5f)));
            for (int j = -m; j <= m; j++) {
                float lat = j * C * 0.5f;
                float rel = Math.abs(lat) / Math.max(wd, 1e-4f);
                int col;
                if (tuft) {
                    col = white;
                } else {
                    col = mix(lav, white, s * 0.9f + 0.1f);                // к кончику светлее
                    col = mix(col, deep, 0.35f * (1 - s) * (1 - rel));     // у основания в середине — тень
                    if (goldVein && Math.abs(lat) < C * 0.6f && s > 0.15f) col = mix(gold, mix(gold, white, 0.6f), s);
                    if (rel > 0.82f) col = mix(col, deep, 0.55f);          // тёмный контур — перья читаются отдельно
                    else if (j > 0 && rel > 0.45f) col = mix(col, white, 0.35f); // освещённая сторона опахала
                }
                put(cu + pu * lat, cv + pv * lat, col, lay, seed);
            }
        }
    }

    // ================================================================== демон

    public static final float[] D_SHOULDER = {0f, 0.02f}, D_ELBOW = {0.14f, 0.27f}, D_WRIST = {0.34f, 0.43f}, D_HOOK = {0.66f, 0.52f};
    public static final float[][] D_TIPS = {{0.76f, 0.22f}, {0.74f, -0.10f}, {0.60f, -0.40f}, {0.40f, -0.55f}, {0.19f, -0.48f}};
    public static final float[] D_ROOT_LOW = {0.03f, -0.26f};

    /**
     * @param sag провис перепонки (больше при подъёме крыла), memDark/mem/memHi — градиент перепонки,
     *            bone/boneHi — кости, claw — когти
     */
    public void buildDemon(float sag, int memDark, int mem, int memHi, int bone, int boneHi, int claw) {
        clear();
        float[][] anchors = new float[D_TIPS.length + 2][];
        anchors[0] = D_HOOK;
        System.arraycopy(D_TIPS, 0, anchors, 1, D_TIPS.length);
        anchors[anchors.length - 1] = D_ROOT_LOW;
        for (int k = 0; k < anchors.length - 1; k++) membrane(D_WRIST, anchors[k], anchors[k + 1], true, k, sag, memDark, mem, memHi);
        membrane(D_WRIST, D_ROOT_LOW, D_SHOULDER, false, 99, sag, memDark, mem, memHi);
        membrane(D_WRIST, D_SHOULDER, D_ELBOW, false, 98, sag, memDark, mem, memHi);

        boneLine(D_SHOULDER, D_ELBOW, 0.036f, 0.032f, bone, boneHi, 2);
        boneLine(D_ELBOW, D_WRIST, 0.032f, 0.028f, bone, boneHi, 2);
        boneLine(D_WRIST, D_HOOK, 0.026f, 0.01f, bone, boneHi, 2);
        for (float[] tp : D_TIPS) {
            float[] mid = {lerp(D_WRIST[0], tp[0], 0.5f) + 0.01f, lerp(D_WRIST[1], tp[1], 0.5f)};
            boneLine(D_WRIST, mid, 0.016f, 0.012f, bone, boneHi, 2);
            boneLine(mid, tp, 0.012f, 0.004f, bone, boneHi, 2);
            put(tp[0], tp[1], claw, 3, 5);
            put(tp[0] + (tp[0] - D_WRIST[0]) * 0.04f, tp[1] + (tp[1] - D_WRIST[1]) * 0.04f, claw, 3, 6);
        }
        // шипы по верхней кромке и крюк
        for (int k = 0; k < 5; k++) {
            float s = 0.15f + 0.18f * k;
            float[] a = {lerp(D_ELBOW[0], D_HOOK[0], s), lerp(D_ELBOW[1], D_HOOK[1], s) + 0.02f};
            boneLine(a, new float[]{a[0] - 0.03f, a[1] + 0.07f - 0.01f * k}, 0.018f, 0.004f, bone, boneHi, 3);
        }
        boneLine(D_HOOK, new float[]{D_HOOK[0] + 0.05f, D_HOOK[1] + 0.06f}, 0.014f, 0.003f, claw, claw, 3);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private void membrane(float[] a, float[] b, float[] c, boolean jag, int sector, float sag, int memDark, int mem, int memHi) {
        float minu = Math.min(a[0], Math.min(b[0], c[0])), maxu = Math.max(a[0], Math.max(b[0], c[0]));
        float minv = Math.min(a[1], Math.min(b[1], c[1])), maxv = Math.max(a[1], Math.max(b[1], c[1]));
        float det = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1]);
        if (Math.abs(det) < 1e-6f) return;
        for (int i = (int) Math.floor(minu / C); i <= (int) Math.floor(maxu / C); i++) {
            for (int j = (int) Math.floor(minv / C); j <= (int) Math.floor(maxv / C); j++) {
                float u = (i + 0.5f) * C, v = (j + 0.5f) * C;
                float l1 = ((b[1] - c[1]) * (u - c[0]) + (c[0] - b[0]) * (v - c[1])) / det;
                float l2 = ((c[1] - a[1]) * (u - c[0]) + (a[0] - c[0]) * (v - c[1])) / det;
                float l3 = 1 - l1 - l2;
                if (l1 < 0 || l2 < 0 || l3 < 0) continue;
                float s = l3 / Math.max(1e-4f, l2 + l3);
                if (jag) {
                    // рваный край: провис + зубцы разной глубины + узкие надрывы
                    float sin = (float) Math.sin(Math.PI * s);
                    float tooth = 0.12f * hash((int) Math.floor(s * 11), sector, 7) + ((int) Math.floor(s * 22) % 2 == 0 ? 0.06f : 0f);
                    if (hash((int) Math.floor(s * 30), sector, 3) > 0.86f) tooth += 0.12f;
                    float need = sag * sin + tooth * (float) Math.sqrt(sin);
                    if (l1 < need) continue;
                }
                float depth = l1; // 1 — у запястья, 0 — у края
                int col = mix(memHi, mem, Math.min(1f, depth * 1.6f));
                col = mix(col, memDark, Math.max(0f, depth - 0.55f) * 1.8f);
                if (jag && Math.abs(s * 6 - Math.round(s * 6)) < 0.06f) col = mix(col, memDark, 0.5f); // прожилки
                put(u, v, col, 0, sector);
            }
        }
    }

    private void boneLine(float[] a, float[] b, float w0, float w1, int col, int hi, int lay) {
        float du = b[0] - a[0], dv = b[1] - a[1];
        float len = (float) Math.sqrt(du * du + dv * dv);
        if (len < 1e-5f) return;
        du /= len;
        dv /= len;
        int n = (int) (len / (C * 0.5f)) + 1;
        for (int i = 0; i <= n; i++) {
            float s = i / (float) n;
            float cu = lerp(a[0], b[0], s), cv = lerp(a[1], b[1], s);
            float w = lerp(w0, w1, s);
            int m = Math.max(0, (int) (w / (C * 0.5f)));
            for (int j = -m; j <= m; j++) {
                float lat = j * C * 0.5f;
                put(cu - dv * lat, cv + du * lat, j == m ? hi : col, lay, 11);
            }
        }
    }
}
