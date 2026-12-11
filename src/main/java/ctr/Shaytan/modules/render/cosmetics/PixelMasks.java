package ctr.Shaytan.modules.render.cosmetics;

import static ctr.Shaytan.modules.render.cosmetics.Mesh.p;

/**
 * Пиксельные маски на лицо в стиле ванильного Minecraft (16×16 "пикселей" на грань головы).
 *
 * Каждая маска — оболочка вокруг головы: на нужных гранях (лицо, бока, затылок, макушка) лежит
 * пиксельная пластина с рельефом. Пиксель может выступать (надбровья, нос, ремешки) или быть
 * утоплен (глазницы, прорези). Пластина имеет толщину до самой головы, поэтому сбоку не видно щели.
 *
 * Дизайны — свои, в жанре хоррора: обгоревшая кожа, хоккейная вратарская маска, фарфоровый
 * "плакальщик" в капюшоне.
 *
 * Координаты — локальные головы (как в Mesh): Y вверх от макушки (0 — верх, −0.5 — подбородок),
 * −Z — лицо, X — в сторону.
 */
public final class PixelMasks {
    private static final int FRONT = 0, BACK = 1, RIGHT = 2, LEFT = 3, TOP = 4;
    private static final int N = 16;

    /** Готовая пластина: цвета (0 — пусто) и рельеф каждого пикселя. */
    private static final class Plate {
        final int[] col = new int[N * N];
        final float[] dep = new float[N * N];
    }

    private static final class Mask {
        final float half, thick;
        final Plate[] faces = new Plate[5];

        Mask(float half, float thick) {
            this.half = half;
            this.thick = thick;
        }
    }

    private Mask burnt, hockey, wailer;

    // текущая отрисовка
    private Mesh m;
    private float H, T;

    public boolean coversTop(String mode) {
        return !"Нет".equals(mode);
    }

    public void draw(Mesh mesh, String mode) {
        // старые названия из конфига тоже понимаем
        Mask mask = switch (mode) {
            case "Фредди", "Обгоревший" -> burnt != null ? burnt : (burnt = buildFreddy());
            case "Вурхиз", "Хоккейная" -> hockey != null ? hockey : (hockey = buildHockey());
            case "Крик", "Плакальщик" -> wailer != null ? wailer : (wailer = buildGhostface());
            default -> null;
        };
        if (mask == null) return;
        m = mesh;
        H = mask.half;
        T = mask.thick;
        for (int f = 0; f < 5; f++) {
            if (mask.faces[f] != null) plate(f, mask.faces[f]);
        }
        if (mask == burnt) fedora();
    }

    // ================================================================ шляпа Фредди

    private static final int HAT = 0xFF3E2C24, HAT_DARK = 0xFF2C1F1A, HAT_BAND = 0xFF211613, HAT_LIGHT = 0xFF4E392E;

    /** Тёмная потёртая федора: надета низко, поля на уровне бровей, плоский верх с утопленной площадкой. */
    private void fedora() {
        float hs = H + 0.022f;          // тулья чуть шире головы с маской
        float brimY = -0.205f;          // уровень полей (верх головы — 0, подбородок — −0.5)
        m.specular = 0.12f;
        // тулья
        m.box(0, brimY + 0.14f, 0, hs, 0.13f, hs, HAT);
        // лента у полей
        m.box(0, brimY + 0.04f, 0, hs + 0.004f, 0.03f, hs + 0.004f, HAT_BAND);
        // поля — широкие, со всех сторон
        m.box(0, brimY, 0, hs + 0.11f, 0.014f, hs + 0.11f, HAT_DARK);
        // верх: обод и утопленная площадка
        m.box(0, brimY + 0.272f, 0, hs - 0.06f, 0.004f, hs - 0.06f, HAT_DARK);
        // потёртости
        m.box(hs * 0.5f, brimY + 0.15f, -hs - 0.002f, 0.05f, 0.04f, 0.002f, HAT_LIGHT);
        m.box(-hs * 0.6f, brimY + 0.1f, -hs - 0.002f, 0.04f, 0.03f, 0.002f, HAT_LIGHT);
        m.box(-hs - 0.002f, brimY + 0.17f, 0.08f, 0.002f, 0.04f, 0.06f, HAT_LIGHT);
    }

    // ================================================================ геометрия

    /** Точка на грани: u — слева направо (если смотреть на грань снаружи), v — сверху вниз, d — наружу. */
    private float[] pt(int face, float u, float v, float d) {
        float a = -H + 2 * H * u, cy = -0.25f, top = cy + H, y = top - 2 * H * v;
        return switch (face) {
            case FRONT -> p(a, y, -H - d);
            case BACK -> p(-a, y, H + d);
            case RIGHT -> p(-H - d, y, a);
            case LEFT -> p(H + d, y, -a);
            default -> p(a, top + d, -H + 2 * H * v); // TOP: v=0 — край у лица
        };
    }

    private void plate(int face, Plate pl) {
        float s = 1f / N;
        for (int r = 0; r < N; r++) {
            for (int c = 0; c < N; c++) {
                int i = r * N + c, col = pl.col[i];
                if (col == 0) continue;
                float d = pl.dep[i];
                float u0 = c * s, u1 = (c + 1) * s, v0 = r * s, v1 = (r + 1) * s;
                m.quad(pt(face, u0, v0, d), pt(face, u1, v0, d), pt(face, u1, v1, d), pt(face, u0, v1, d), col);
                int side = dark(col, 0.72f);
                // стенки: там, где сосед ниже (или его нет — тогда до самой головы)
                float dl = c > 0 && pl.col[i - 1] != 0 ? pl.dep[i - 1] : -T;
                float dr = c < N - 1 && pl.col[i + 1] != 0 ? pl.dep[i + 1] : -T;
                float du = r > 0 && pl.col[i - N] != 0 ? pl.dep[i - N] : -T;
                float dd = r < N - 1 && pl.col[i + N] != 0 ? pl.dep[i + N] : -T;
                if (dl < d) m.quad(pt(face, u0, v0, dl), pt(face, u0, v1, dl), pt(face, u0, v1, d), pt(face, u0, v0, d), side);
                if (dr < d) m.quad(pt(face, u1, v0, dr), pt(face, u1, v1, dr), pt(face, u1, v1, d), pt(face, u1, v0, d), side);
                if (du < d) m.quad(pt(face, u0, v0, du), pt(face, u1, v0, du), pt(face, u1, v0, d), pt(face, u0, v0, d), side);
                if (dd < d) m.quad(pt(face, u0, v1, dd), pt(face, u1, v1, dd), pt(face, u1, v1, d), pt(face, u0, v1, d), side);
            }
        }
    }

    private static int dark(int c, float f) {
        return (c & 0xFF000000) | ((int) (((c >> 16) & 0xFF) * f) << 16) | ((int) (((c >> 8) & 0xFF) * f) << 8) | (int) ((c & 0xFF) * f);
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    // ================================================================ шум

    private static float hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0xFFFFFF;
    }

    /** Гладкий шум по клеткам size×size, 0..1. */
    private static float noise(int x, int y, int seed, int size) {
        int cx = Math.floorDiv(x, size), cy = Math.floorDiv(y, size);
        float fx = (x - cx * size + 0.5f) / size, fy = (y - cy * size + 0.5f) / size;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        float a = hash(cx, cy, seed), b = hash(cx + 1, cy, seed), c = hash(cx, cy + 1, seed), d = hash(cx + 1, cy + 1, seed);
        return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
    }

    private static float fbm(int x, int y, int seed) {
        return noise(x, y, seed, 5) * 0.6f + noise(x, y, seed + 7, 2) * 0.4f;
    }

    // ================================================================ разбор карт

    /** Пластина из строк-карты. '.' — пусто; цвет и рельеф буквы — из palette/depth. */
    private static Plate fromMap(String[] rows, String keys, int[] colors, float[] depths, int seed, float grain) {
        Plate pl = new Plate();
        for (int r = 0; r < N; r++) {
            String row = r < rows.length ? rows[r] : "";
            for (int c = 0; c < N; c++) {
                char ch = c < row.length() ? row.charAt(c) : '.';
                int k = keys.indexOf(ch);
                if (k < 0) continue;
                int col = colors[k];
                // лёгкая неоднородность цвета, как в ванильных текстурах
                float n = hash(c, r, seed) - 0.5f;
                col = n > 0 ? mix(col, 0xFFFFFFFF, n * grain) : mix(col, 0xFF000000, -n * grain * 1.4f);
                pl.col[r * N + c] = col;
                pl.dep[r * N + c] = depths[k];
            }
        }
        return pl;
    }

    private static final float UP = 0.02f, DOWN = -0.022f;

    /**
     * Объём как у настоящей маски: центр лица выдвинут на amount, к краям — плавно меньше (купол).
     * stretchV < 1 — купол вытянут по вертикали (вытянутое лицо Крика).
     */
    private static void dome(Plate pl, float amount, float stretchV) {
        for (int r = 0; r < N; r++) {
            for (int c = 0; c < N; c++) {
                int i = r * N + c;
                if (pl.col[i] == 0) continue;
                float du = (c + 0.5f) / N * 2f - 1f, dv = ((r + 0.5f) / N * 2f - 1f) * stretchV;
                float k = Math.max(0f, 1f - 0.8f * du * du - 0.55f * dv * dv);
                pl.dep[i] += amount * (0.25f + 0.75f * k);
            }
        }
    }

    /** Добавить рельеф отдельным "буквам" карты (нос, надбровья) поверх купола. */
    private static void raise(Plate pl, String[] rows, char key, float extra) {
        for (int r = 0; r < Math.min(N, rows.length); r++) {
            String row = rows[r];
            for (int c = 0; c < Math.min(N, row.length()); c++) {
                if (row.charAt(c) == key && pl.col[r * N + c] != 0) pl.dep[r * N + c] += extra;
            }
        }
    }

    // ================================================================ Обгоревший

    private static final int SKIN = 0xFFD39A84, SKIN_MID = 0xFFB4705C, BURN = 0xFF8A3430, BURN_DEEP = 0xFF561A1B, BLISTER = 0xFFE3AC95;

    /** Обожжённая кожа по шуму: здоровые участки, красные ожоги, тёмные корки и вздутые волдыри. */
    private static void burntSkin(Plate pl, int seed) {
        for (int r = 0; r < N; r++) {
            for (int c = 0; c < N; c++) {
                float n = fbm(c, r, seed);
                int col;
                float d = 0f;
                if (n > 0.74f) {
                    col = BURN_DEEP;
                    d = -0.004f;
                } else if (n > 0.6f) col = BURN;
                else if (n > 0.45f) col = SKIN_MID;
                else col = SKIN;
                if (hash(c, r, seed + 99) > 0.93f && n < 0.6f) {
                    col = BLISTER;
                    d = UP;
                }
                float g = hash(c, r, seed + 5) - 0.5f;
                pl.col[r * N + c] = g > 0 ? mix(col, 0xFFFFFFFF, g * 0.12f) : mix(col, 0xFF000000, -g * 0.18f);
                pl.dep[r * N + c] = d;
            }
        }
    }

    private static void set(Plate pl, int c, int r, int col, float d) {
        if (c < 0 || r < 0 || c >= N || r >= N) return;
        pl.col[r * N + c] = col;
        pl.dep[r * N + c] = d;
    }

    private static final int F_SKIN = 0xFFD9A487, F_MID = 0xFFC48D71, F_SHADE = 0xFFA86B55, F_RED = 0xFF8E382D,
            F_DARK = 0xFF5C1E1B, F_DEEP = 0xFF2C0D0D;

    /** Кожа Фредди: персиковая, с пятнами ожогов (красные, тёмно-красные) и бугорками. */
    private static Plate freddySkin(int seed) {
        Plate pl = new Plate();
        for (int r = 0; r < N; r++) {
            for (int c = 0; c < N; c++) {
                float n = fbm(c, r, seed), h = hash(c, r, seed + 3);
                int col = h > 0.5f ? F_SKIN : F_MID;
                float d = 0f;
                if (n > 0.8f) { col = F_DARK; d = -0.003f; }
                else if (n > 0.68f) col = F_RED;
                else if (h > 0.9f) { col = F_SHADE; d = UP * 0.6f; }
                pl.col[r * N + c] = col;
                pl.dep[r * N + c] = d;
            }
        }
        return pl;
    }

    /**
     * Фредди: персиковое обожжённое лицо с пятнами, тяжёлые надбровья и тёмные глазницы, прямой нос,
     * узкий тёмный рот. Шляпа надета низко (верх лица под ней).
     */
    private static Mask buildFreddy() {
        Mask mk = new Mask(0.284f, 0.036f);
        // S — кожа, m — средний тон, h — тень, R — ожог, D — тёмный ожог, k — глубина глаз/рта, e — блик глаза, n — нос
        String keys = "SmhRDken";
        int[] cols = {F_SKIN, F_MID, F_SHADE, F_RED, F_DARK, F_DEEP, 0xFF7A2A22, 0xFFE2AE92};
        float[] deps = {0f, 0f, -0.002f, 0f, -0.003f, DOWN, DOWN * 0.6f, UP};
        String[] fr;
        Plate face = fromMap(fr = new String[]{
                "SmSSSSmSSmSSSSmS",
                "SSmSSSSSmSSSmSSS",
                "mSSSSmSSSSmSSmSS",
                "SSSmSSSmSSSSSSmS",
                "SmSSSSSSmSSmSSSS",
                "SSmSSRSmSSmSSSSm",
                "ShhhhhSmmShhhhhS",
                "hDkkkDhSShDkkkDh",
                "hkkekkDnnDkkekkh",
                "SDkkkDSnnSDkkkDS",
                "SRSmSSmnnmSSmSRS",
                "mSSRSmnnnnmSRSSm",
                "SmSSShhhhhhSSSmS",
                "SSmShkkkkkkhSmSS",
                "SRSSSShDDhSSSRSS",
                "mSmSmSSSSSSmSmSm",
        }, keys, cols, deps, 31, 0.10f);
        // пятна ожогов поверх кожи (кроме глаз/рта/носа)
        for (int r = 0; r < N; r++) {
            for (int c = 0; c < N; c++) {
                int i = r * N + c;
                int col = face.col[i];
                boolean skin = (col & 0xFFFFFF) != 0 && (Math.abs(((col >> 16) & 255) - 0xD9) < 30) && r != 7 && r != 8 && r != 13;
                if (skin && fbm(c, r, 77) > 0.78f) face.col[i] = hash(c, r, 5) > 0.35f ? F_RED : F_DARK;
            }
        }
        dome(face, 0.03f, 1f);
        raise(face, fr, 'n', 0.022f);   // нос
        raise(face, fr, 'h', 0.01f);    // надбровья и тени — выступают
        raise(face, fr, 'k', -0.01f);   // глазницы и рот глубже
        mk.faces[FRONT] = face;
        for (int f : new int[]{BACK, RIGHT, LEFT}) mk.faces[f] = freddySkin(31 + f * 17);
        // макушку закрывает шляпа
        return mk;
    }

    // ================================================================ Хоккейная

    private static Mask buildHockey() {
        Mask mk = new Mask(0.29f, 0.04f);
        String[] frontRows;
        // w — кремовый, s — потёртый край, k — дырка, R — красные метки, N — выступ носа, K — ремень, B — пряжка, b — центр пряжки
        String keys = "wskRNKBb";
        int[] cols = {0xFFE4DCC8, 0xFFBCB3A0, 0xFF161414, 0xFFB0201E, 0xFFEFE9DA, 0xFF262326, 0xFF3A373B, 0xFF6E6A70};
        float[] deps = {0f, 0f, DOWN, 0.003f, UP + 0.004f, 0.006f, UP + 0.006f, UP + 0.009f};
        mk.faces[FRONT] = fromMap(frontRows = new String[]{
                "....swwKKwws....",
                "..swwwwKKwwwws..",
                ".swwkwwwwwwkwws.",
                ".swwwwkwwkwwwws.",
                "swkwwwwwwwwwwkws",
                "swwwRRRRRRRRwwws",
                "BwkwwwRRRRwwwkwB",
                "BwwkkkkwwkkkkwwB",
                "swkkkkkwwkkkkkws",
                "swkkkkkNNkkkkkws",
                "swwkkkwNNwkkkwws",
                "swRwwwwNNwwwwRws",
                ".swRwwkwwkwwRws.",
                ".swkwkwkkwkwkws.",
                "..swkwkwwkwkws..",
                "...swwkwwkwws...",
        }, keys, cols, deps, 11, 0.10f);
        dome(mk.faces[FRONT], 0.08f, 1f);
        raise(mk.faces[FRONT], frontRows, 'N', 0.03f);   // нос
        raise(mk.faces[FRONT], frontRows, 'k', -0.012f); // дырки и глазницы глубже
        raise(mk.faces[FRONT], frontRows, 'B', 0.006f);  // пряжки
        // бока: ремень с пряжкой у края маски
        String[] side = {"", "", "ws", "ws", "wws", "wws",
                "BBKKKKKKKKKKKKKK",
                "BbKKKKKKKKKKKKKK",
                "BBKKKKKKKKKKKKKK",
                "wws", "wws", "ws", "ws", "s"};
        String[] sideL = new String[side.length];
        for (int i = 0; i < side.length; i++) sideL[i] = new StringBuilder(side[i]).reverse().toString();
        mk.faces[RIGHT] = fromMap(side, keys, cols, deps, 12, 0.06f);
        mk.faces[LEFT] = fromMap(padLeft(sideL), keys, cols, deps, 13, 0.06f);
        // затылок и макушка: ремни крестом
        String[] cross = new String[N];
        for (int i = 0; i < N; i++) cross[i] = (i >= 6 && i <= 8) ? "KKKKKKKKKKKKKKKK" : ".......KK.......";
        cross[7] = "KKKKKKKBbKKKKKKK";
        mk.faces[BACK] = fromMap(cross, keys, cols, deps, 14, 0.06f);
        String[] top = new String[N];
        for (int i = 0; i < N; i++) top[i] = (i >= 7 && i <= 8) ? "KKKKKKKKKKKKKKKK" : ".......KK.......";
        top[0] = "......KKKK......";
        mk.faces[TOP] = fromMap(top, keys, cols, deps, 15, 0.06f);
        return mk;
    }

    /** Перевёрнутые пустые строки становятся "", а заполненные — ровно 16 символов: выравниваем. */
    private static String[] padLeft(String[] rows) {
        String[] out = new String[rows.length];
        for (int i = 0; i < rows.length; i++) {
            String r = rows[i];
            out[i] = r.isEmpty() ? r : ".".repeat(Math.max(0, N - r.length())) + r;
        }
        return out;
    }

    // ================================================================ Плакальщик

    private static Plate hood(int seed, boolean folds) {
        Plate pl = new Plate();
        for (int r = 0; r < N; r++) {
            for (int c = 0; c < N; c++) {
                float n = fbm(c, r, seed);
                int col = n > 0.62f ? 0xFF2E2E30 : n > 0.4f ? 0xFF232325 : 0xFF19191B;
                // складки ткани
                if (folds && (c % 5 == 2)) col = dark(col, 0.7f);
                pl.col[r * N + c] = col;
                pl.dep[r * N + c] = 0.012f + (folds && c % 5 == 0 ? 0.008f : 0f) + (n > 0.62f ? 0.004f : 0f);
            }
        }
        return pl;
    }

    /**
     * Крик (Гоустфейс): чёрный капюшон и вытянутое белое лицо — огромные чёрные глаза-капли, опущенные
     * к краям, маленький нос и длинный раскрытый в крике рот. Лицо выступает из капюшона.
     */
    private static Mask buildGhostface() {
        Mask mk = new Mask(0.3f, 0.05f);
        mk.faces[BACK] = hood(41, true);
        mk.faces[LEFT] = hood(42, true);
        mk.faces[RIGHT] = hood(43, true);
        mk.faces[TOP] = hood(44, false);
        Plate front = hood(45, false);
        // W — блик, w — белый, s — серая тень у края, k — чёрные прорези, g — серый край рта/глаз, n — нос
        String keys = "Wwskgn";
        int[] cols = {0xFFF7F7F5, 0xFFE2E2DF, 0xFFB4B4B1, 0xFF0C0C0D, 0xFF6C6C6A, 0xFF1A1A1B};
        float[] deps = {0.016f + UP * 0.5f, 0.016f, 0.012f, DOWN, 0.014f, DOWN * 0.7f};
        Plate face = fromMap(new String[]{
                "................",
                "....swwwwwws....",
                "...swwwWWwwws...",
                "..swwwwwwwwwws..",
                "..swkkwwwwkkws..",
                "..skkkkwwkkkks..",
                ".skkkkkwwkkkkks.",
                ".skkkkkwwkkkkks.",
                ".swkkkkwwkkkkws.",
                "..swkkwwwwkkws..",
                "..swwwwnnwwwws..",
                "...swwwwwwwws...",
                "...swwgkkgwws...",
                "....swkkkkws....",
                "....swkkkkws....",
                ".....skkkks.....",
        }, keys, cols, deps, 46, 0.03f);
        dome(face, 0.07f, 0.7f);
        for (int i = 0; i < N * N; i++) {
            if (face.col[i] != 0 && (face.col[i] & 0xFFFFFF) == 0x0C0C0D) face.dep[i] -= 0.02f; // провалы глаз и рта
        }
        for (int i = 0; i < N * N; i++) {
            if (face.col[i] != 0) {
                front.col[i] = face.col[i];
                front.dep[i] = face.dep[i];
            }
        }
        mk.faces[FRONT] = front;
        return mk;
    }
}
