package ctr.Shaytan.modules.render.cosmetics;

import org.joml.Matrix4f;
import org.joml.Quaternionf;

import static ctr.Shaytan.modules.render.cosmetics.Mesh.p;

/**
 * Косметика руки: латная перчатка с четырьмя лезвиями-когтями и охотничий нож.
 *
 * От третьего лица рисуется в системе кости руки (координаты модели: плечо — 0, кисть — y≈0.625,
 * лицо — −Z). От первого лица — в пространстве предмета в руке (как у меча: рукоять внизу-слева,
 * остриё вверху-справа), поэтому замахи и анимации удара работают как с обычным оружием.
 */
public final class HandGear {
    private static final int LEATHER = 0xFF5A3A24, LEATHER_DARK = 0xFF3A2416, STRAP = 0xFF2B1A10, RIVET = 0xFFB3B3BA;
    private static final int STEEL = 0xFFC9CED6, STEEL_EDGE = 0xFFF1F4F8, STEEL_DARK = 0xFF7E848E;
    private static final int GRIP = 0xFF1A1A1C, GRIP_RING = 0xFF2C2C30, GUARD = 0xFF242428;

    private Mesh m;

    // ================================================================ третье лицо

    public void drawThirdPerson(Mesh mesh, String mode, boolean left, float t, float swing) {
        m = mesh;
        float cx = left ? 1f / 16f : -1f / 16f;
        if ("Когти".equals(mode)) clawsArm(cx, left);
        else if ("Нож".equals(mode)) knifeArm(cx);
    }

    private static final int COPPER = 0xFFB4743C, COPPER_DARK = 0xFF7C4A22;

    /**
     * Перчатка Фредди: потёртая коричневая кожа до запястья с ремнём и пряжкой, на тыльной стороне —
     * стальная пластина, на каждом пальце медная накладка с заклёпкой, к ней приклёпано длинное узкое
     * лезвие. Лезвия идут от кончиков пальцев дальше вдоль руки, чуть веером и с изгибом вперёд.
     * Ось руки: y вниз к кисти (0.625 — кончики пальцев), −Z — вперёд, X — наружу/внутрь.
     */
    private static final int SWEATER_RED = 0xFF8C1C1C, SWEATER_GREEN = 0xFF2F4826;

    private void clawsArm(float cx, boolean left) {
        float out = left ? 1f : -1f; // наружу от тела (тыльная сторона кисти)
        // рукав свитера в красно-зелёную полоску над перчаткой
        m.specular = 0.05f;
        for (int i = 0; i < 4; i++) {
            float y = 0.235f + i * 0.042f;
            m.box(cx, y, 0, 0.134f, 0.021f, 0.134f, i % 2 == 0 ? SWEATER_RED : SWEATER_GREEN);
        }
        m.specular = 0.18f;
        // перчатка: кисть и запястье чуть толще руки
        m.box(cx, 0.52f, 0, 0.137f, 0.112f, 0.137f, LEATHER);
        // манжета-ремень с пряжкой
        m.box(cx, 0.415f, 0, 0.144f, 0.026f, 0.144f, STRAP);
        m.specular = 0.8f;
        m.box(cx + out * 0.146f, 0.415f, 0, 0.004f, 0.02f, 0.03f, COPPER);
        // ремни поперёк тыльной стороны с заклёпками
        for (float y : new float[]{0.49f, 0.565f}) {
            m.specular = 0.15f;
            m.box(cx + out * 0.139f, y, 0, 0.006f, 0.014f, 0.13f, STRAP);
            m.specular = 1.0f;
            m.box(cx + out * 0.146f, y, -0.09f, 0.004f, 0.008f, 0.008f, RIVET);
            m.box(cx + out * 0.146f, y, 0.09f, 0.004f, 0.008f, 0.008f, RIVET);
        }
        // пальцы: по сегменту кожи на каждый, тёмные полоски между ними и заклёпка на суставе
        for (int k = 0; k < 4; k++) {
            float z = -0.099f + k * 0.066f;
            m.specular = 0.18f;
            m.box(cx, 0.648f, z, 0.128f, 0.024f, 0.027f, LEATHER_DARK);
            m.box(cx + out * 0.13f, 0.62f, z, 0.01f, 0.035f, 0.025f, LEATHER);
            m.specular = 1.0f;
            m.box(cx + out * 0.142f, 0.6f, z, 0.004f, 0.007f, 0.007f, RIVET);
        }
        // медные накладки на кончиках пальцев — к ним приклёпаны лезвия
        for (int k = 0; k < 4; k++) {
            float z = -0.099f + k * 0.066f;
            m.specular = 0.75f;
            m.box(cx + out * 0.132f, 0.655f, z, 0.016f, 0.022f, 0.024f, k % 2 == 0 ? COPPER : COPPER_DARK);
        }
        // лезвия: длинные, гранёные, плоские (тонкие по Z), кромка к ладони; средние длиннее, лёгкий веер и изгиб вперёд
        m.specular = 1.0f;
        for (int k = 0; k < 4; k++) {
            float z = -0.099f + k * 0.066f;
            float len = k == 0 || k == 3 ? 0.52f : 0.62f;
            float[][] path = new float[6][];
            for (int i = 0; i < 6; i++) {
                float u = i / 5f;
                path[i] = p(cx + out * (0.125f + 0.03f * u), 0.665f + len * u, z * (1f + 0.4f * u) - 0.16f * u * u);
            }
            blade(path, 0.038f, 0.011f, new float[]{0, 0, 1});
        }
    }

    private void knifeArm(float cx) {
        // как ванильный предмет в руке: рукоять в кулаке, клинок вперёд (−Z), лезвие вниз
        float y = 0.62f;
        m.specular = 0.3f;
        m.box(cx, y, -0.01f, 0.03f, 0.034f, 0.085f, GRIP);
        for (float z : new float[]{-0.06f, -0.01f, 0.04f}) m.box(cx, y, z, 0.034f, 0.038f, 0.008f, GRIP_RING);
        m.specular = 0.8f;
        m.box(cx, y, 0.085f, 0.035f, 0.038f, 0.012f, GUARD);   // навершие
        m.box(cx, y - 0.005f, -0.105f, 0.022f, 0.075f, 0.012f, GUARD); // гарда
        m.specular = 1.0f;
        float[][] path = new float[5][];
        for (int i = 0; i < 5; i++) {
            float u = i / 4f;
            // кончик слегка задран вверх
            path[i] = p(cx, y + 0.012f - 0.035f * u * u, -0.115f - 0.4f * u);
        }
        knifeBlade(path, 0.055f, 0.011f, new float[]{1, 0, 0}, new float[]{0, -1, 0});
    }

    // ================================================================ первое лицо

    /** Тот же поворот, что у ванильного меча от первого лица (handheld), затем пространство предмета 0..1. */
    public void drawFirstPerson(Mesh mesh, String mode, boolean leftHanded, float t) {
        m = mesh;
        Matrix4f mat = mesh.m;
        float s = leftHanded ? -1f : 1f;
        mat.translate(s * 1.13f / 16f, 3.2f / 16f, 1.13f / 16f);
        mat.rotate(new Quaternionf().rotationXYZ(0f, (float) Math.toRadians(-90 * s), (float) Math.toRadians(25 * s)));
        mat.scale(0.68f, 0.68f, 0.68f);
        if (leftHanded) mat.scale(-1f, 1f, 1f);
        // здесь центр предмета — (0,0,0), рукоять — (-0.38,-0.38), остриё — (0.44,0.44)
        if ("Когти".equals(mode)) clawsHeld();
        else if ("Нож".equals(mode)) knifeHeld();
    }

    private static final float D = 0.70710677f;

    private void clawsHeld() {
        m.specular = 0.25f;
        // кулак в перчатке на месте рукояти
        float gx = -0.3f, gy = -0.3f;
        m.box(gx, gy, 0, 0.13f, 0.13f, 0.17f, LEATHER);
        m.box(gx - 0.1f, gy - 0.1f, 0, 0.1f, 0.1f, 0.18f, STRAP);
        m.specular = 0.9f;
        m.box(gx, gy, -0.18f, 0.02f, 0.02f, 0.012f, RIVET);
        m.box(gx, gy, 0.18f, 0.02f, 0.02f, 0.012f, RIVET);
        m.specular = 1.0f;
        // четыре лезвия веером по ширине кулака, вдоль линии меча
        for (int k = 0; k < 4; k++) {
            float z = -0.15f + k * 0.1f;
            float off = (k - 1.5f) * 0.035f;
            float len = k == 0 || k == 3 ? 0.78f : 0.88f;
            float[][] path = new float[5][];
            for (int i = 0; i < 5; i++) {
                float u = i / 4f;
                float a = -0.18f + len * u;
                // лёгкий изгиб: к концу лезвие уходит "вверх" по экрану
                float bend = 0.07f * u * u;
                path[i] = p(a * D - off * D - bend * D, a * D + off * D + bend * D, z + (k - 1.5f) * 0.02f * u);
            }
            blade(path, 0.045f, 0.016f, new float[]{0, 0, 1});
        }
    }

    private void knifeHeld() {
        m.specular = 0.3f;
        // рукоять по диагонали в кулаке
        for (int i = 0; i < 5; i++) {
            float a = -0.42f + i * 0.06f;
            m.box(a * D, a * D, 0, 0.045f, 0.045f, 0.04f, i % 2 == 0 ? GRIP : GRIP_RING);
        }
        m.specular = 0.8f;
        m.box(-0.12f * D, -0.12f * D, 0, 0.07f, 0.07f, 0.035f, GUARD);
        m.specular = 1.0f;
        float[][] path = new float[5][];
        for (int i = 0; i < 5; i++) {
            float u = i / 4f;
            float a = -0.08f + 0.6f * u;
            float up = 0.05f * u * u;
            path[i] = p(a * D - up * D, a * D + up * D, 0);
        }
        knifeBlade(path, 0.08f, 0.018f, new float[]{0, 0, 1}, new float[]{D, -D, 0});
    }

    // ================================================================ клинки

    /**
     * Лезвие-когть: ромб в сечении (широкая сторона ⟂ thickDir), сужается к острию.
     * path — ось клинка от основания к кончику.
     */
    private void blade(float[][] path, float width, float thick, float[] thickDir) {
        int n = path.length;
        float[][][] ring = new float[n][4][];
        for (int i = 0; i < n; i++) {
            float[] dir = tangent(path, i);
            float[] w = norm(cross(thickDir, dir));
            float k = 1f - i / (float) (n - 1);
            float ww = width * (0.35f + 0.65f * k), tt = thick * (0.4f + 0.6f * k);
            if (i == n - 1) ww = tt = 0f;
            float[] c = path[i];
            ring[i][0] = p(c[0] + w[0] * ww, c[1] + w[1] * ww, c[2] + w[2] * ww);
            ring[i][1] = p(c[0] + thickDir[0] * tt, c[1] + thickDir[1] * tt, c[2] + thickDir[2] * tt);
            ring[i][2] = p(c[0] - w[0] * ww, c[1] - w[1] * ww, c[2] - w[2] * ww);
            ring[i][3] = p(c[0] - thickDir[0] * tt, c[1] - thickDir[1] * tt, c[2] - thickDir[2] * tt);
        }
        int[] faceCol = {STEEL_EDGE, STEEL, STEEL_DARK, STEEL};
        for (int i = 0; i < n - 1; i++) {
            for (int f = 0; f < 4; f++) {
                int f1 = (f + 1) % 4;
                m.quad(ring[i][f], ring[i][f1], ring[i + 1][f1], ring[i + 1][f], faceCol[f]);
            }
        }
        m.quad(ring[0][0], ring[0][1], ring[0][2], ring[0][3], STEEL_DARK);
    }

    /** Клинок ножа: широкая плоская полоса с толстым обухом сверху и острой кромкой снизу (edgeDir). */
    private void knifeBlade(float[][] path, float width, float thick, float[] thickDir, float[] edgeDir) {
        int n = path.length;
        float[][][] ring = new float[n][5][];
        for (int i = 0; i < n; i++) {
            float k = 1f - i / (float) (n - 1);
            // клинок сужается к острию по кривой "drop point": обух опускается к кончику
            float ww = width * (float) Math.sqrt(Math.max(0f, k)) , tt = thick * (0.5f + 0.5f * k);
            if (i == n - 1) ww = tt = 0f;
            float[] c = path[i];
            float[] e = edgeDir;
            ring[i][0] = c;                                                                        // обух, середина
            ring[i][1] = p(c[0] + thickDir[0] * tt + e[0] * ww * 0.4f, c[1] + thickDir[1] * tt + e[1] * ww * 0.4f, c[2] + thickDir[2] * tt + e[2] * ww * 0.4f);
            ring[i][2] = p(c[0] + e[0] * ww, c[1] + e[1] * ww, c[2] + e[2] * ww);                 // кромка
            ring[i][3] = p(c[0] - thickDir[0] * tt + e[0] * ww * 0.4f, c[1] - thickDir[1] * tt + e[1] * ww * 0.4f, c[2] - thickDir[2] * tt + e[2] * ww * 0.4f);
            ring[i][4] = c;
        }
        for (int i = 0; i < n - 1; i++) {
            m.quad(ring[i][0], ring[i][1], ring[i + 1][1], ring[i + 1][0], STEEL_DARK); // спуск к обуху
            m.quad(ring[i][1], ring[i][2], ring[i + 1][2], ring[i + 1][1], STEEL_EDGE); // подвод к кромке
            m.quad(ring[i][2], ring[i][3], ring[i + 1][3], ring[i + 1][2], STEEL_EDGE);
            m.quad(ring[i][3], ring[i][4], ring[i + 1][4], ring[i + 1][3], STEEL);
        }
        m.quad(ring[0][0], ring[0][1], ring[0][2], ring[0][3], STEEL_DARK);
    }

    private static float[] tangent(float[][] path, int i) {
        int a = Math.max(0, i - 1), b = Math.min(path.length - 1, i + 1);
        return norm(new float[]{path[b][0] - path[a][0], path[b][1] - path[a][1], path[b][2] - path[a][2]});
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static float[] norm(float[] v) {
        float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (l < 1e-6f) return new float[]{0, 1, 0};
        return new float[]{v[0] / l, v[1] / l, v[2] / l};
    }
}
