package ctr.Shaytan.modules.render.cosmetics;

import net.minecraft.client.render.VertexConsumer;
import org.joml.Matrix4f;

/**
 * Мини-конструктор 3D-геометрии для косметики. Работает в локальной системе головы:
 * Y вверх от макушки (0 — верх головы), X вправо, -Z — лицо. Внутри переводится в
 * координаты модели игрока (там Y вниз, макушка на -0.5).
 *
 * Освещение считается вручную (ламберт + блик), поэтому форма читается объёмной
 * без текстур и без ванильного света.
 */
public final class Mesh {
    public VertexConsumer vc;
    /** Если задан — буфер запрашивается у провайдера на каждый квад (без "Not building!" при смене слоя). */
    public net.minecraft.client.render.VertexConsumerProvider vcp;
    public net.minecraft.client.render.RenderLayer layer;
    public Matrix4f m;
    public float lift;
    /** true — координаты модели как есть (рука, предмет от первого лица), без перевода "от макушки". */
    public boolean direct = false;
    public float alpha = 1f;
    /** Минимальная освещённость (1 — "светится", без теней). */
    public float ambient = 0.5f;
    public float specular = 0.45f;

    private static final float LX, LY, LZ, HX, HY, HZ;

    static {
        float lx = 0.35f, ly = 1f, lz = -0.55f;
        float l = (float) Math.sqrt(lx * lx + ly * ly + lz * lz);
        LX = lx / l;
        LY = ly / l;
        LZ = lz / l;
        // полувектор между светом и взглядом (смотрим примерно спереди)
        float hx = LX, hy = LY, hz = LZ - 1f;
        float h = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        HX = hx / h;
        HY = hy / h;
        HZ = hz / h;
    }

    public void raw(float x, float y, float z, int c) {
        if (deferred) {
            if (dn + 4 > dpos.length / 3) {
                dpos = java.util.Arrays.copyOf(dpos, dpos.length * 2);
                dcol = java.util.Arrays.copyOf(dcol, dcol.length * 2);
            }
            dpos[dn * 3] = x;
            dpos[dn * 3 + 1] = direct ? y : -0.5f - lift - y;
            dpos[dn * 3 + 2] = z;
            dcol[dn++] = c;
            return;
        }
        cur.vertex(m, x, direct ? y : -0.5f - lift - y, z).color(c);
    }

    // ---- отложенный режим: вершины копятся и отправляются одним пакетом (flush).
    // Если чередовать два слоя рендера квад за квадом, игра на каждой смене слоя делает
    // отдельную отрисовку — тысячи вызовов за кадр. Поэтому свечение копим и рисуем в конце.
    public boolean deferred = false;
    private float[] dpos = new float[3 * 4096];
    private int[] dcol = new int[4096];
    private int dn = 0;

    public void flush() {
        if (dn == 0 || vcp == null || layer == null) {
            dn = 0;
            return;
        }
        VertexConsumer v = vcp.getBuffer(layer);
        for (int i = 0; i < dn; i++) v.vertex(m, dpos[i * 3], dpos[i * 3 + 1], dpos[i * 3 + 2]).color(dcol[i]);
        dn = 0;
    }

    private VertexConsumer cur;

    private void acquire() {
        if (deferred) return;
        cur = vcp != null && layer != null ? vcp.getBuffer(layer) : vc;
    }

    public int shade(int color, float nx, float ny, float nz) {
        float d = Math.abs(nx * LX + ny * LY + nz * LZ);
        float f = ambient + (1f - ambient) * d;
        // блик x^22 через возведение в квадрат (Math.pow на каждую вершину был заметно дороже)
        float s = 0f;
        if (specular > 0f) {
            float h = Math.abs(nx * HX + ny * HY + nz * HZ), h2 = h * h, h4 = h2 * h2, h8 = h4 * h4, h16 = h8 * h8;
            s = h16 * h4 * h2 * specular;
        }
        int a = (int) (((color >>> 24) & 0xFF) * alpha);
        int r = (int) Math.min(255, ((color >> 16) & 0xFF) * f + 255 * s);
        int g = (int) Math.min(255, ((color >> 8) & 0xFF) * f + 255 * s);
        int b = (int) Math.min(255, (color & 0xFF) * f + 255 * s);
        return (Math.max(0, Math.min(255, a)) << 24) | (r << 16) | (g << 8) | b;
    }

    /** Четырёхугольник a-b-c-d с плоской заливкой и освещением. */
    public void quad(float[] a, float[] b, float[] c, float[] d, int color) {
        quad4(a, b, c, d, color, color, color, color);
    }

    public void quad4(float[] a, float[] b, float[] c, float[] d, int ca, int cb, int cc, int cd) {
        float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        float vx = d[0] - a[0], vy = d[1] - a[1], vz = d[2] - a[2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l < 1e-9f) {
            vx = c[0] - a[0];
            vy = c[1] - a[1];
            vz = c[2] - a[2];
            nx = uy * vz - uz * vy;
            ny = uz * vx - ux * vz;
            nz = ux * vy - uy * vx;
            l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l < 1e-9f) return;
        }
        nx /= l;
        ny /= l;
        nz /= l;
        acquire();
        int sa = shade(ca, nx, ny, nz);
        boolean same = ca == cb && cb == cc && cc == cd;
        raw(a[0], a[1], a[2], sa);
        raw(b[0], b[1], b[2], same ? sa : shade(cb, nx, ny, nz));
        raw(c[0], c[1], c[2], same ? sa : shade(cc, nx, ny, nz));
        raw(d[0], d[1], d[2], same ? sa : shade(cd, nx, ny, nz));
    }

    public void tri(float[] a, float[] b, float[] c, int color) {
        quad(a, b, c, c, color);
    }

    public static float[] p(float x, float y, float z) {
        return new float[]{x, y, z};
    }

    public interface Color2 {
        int at(float around, float along);
    }

    /** Тело вращения: профиль {радиус, высота} вокруг оси Y с центром (cx, cy, cz). */
    public void revolve(float cx, float cy, float cz, float[][] profile, int seg, Color2 color) {
        for (int i = 0; i < seg; i++) {
            double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            for (int j = 0; j < profile.length - 1; j++) {
                float r0 = profile[j][0], y0 = profile[j][1], r1 = profile[j + 1][0], y1 = profile[j + 1][1];
                int col = color.at((i + 0.5f) / seg, (j + 0.5f) / (profile.length - 1));
                quad(p(cx + c0 * r0, cy + y0, cz + s0 * r0), p(cx + c1 * r0, cy + y0, cz + s1 * r0),
                        p(cx + c1 * r1, cy + y1, cz + s1 * r1), p(cx + c0 * r1, cy + y1, cz + s0 * r1), col);
            }
        }
    }

    public void sphere(float cx, float cy, float cz, float r, int seg, int color) {
        int rings = Math.max(4, seg / 2);
        float[][] prof = new float[rings + 1][2];
        for (int j = 0; j <= rings; j++) {
            double t = Math.PI * j / rings;
            prof[j][0] = (float) Math.sin(t) * r;
            prof[j][1] = (float) -Math.cos(t) * r;
        }
        revolve(cx, cy, cz, prof, seg, (a, b) -> color);
    }

    /** Труба вдоль пути с переменным радиусом (рожки, тор нимба, конус шляпы). */
    public void tube(float[][] path, float[] radius, int seg, boolean closed, Color2 color) {
        int n = path.length;
        float[][][] rings = new float[n][seg][];
        float rx = 0, ry = 1, rz = 0;
        for (int i = 0; i < n; i++) {
            int a = closed ? (i - 1 + n) % n : Math.max(0, i - 1), b = closed ? (i + 1) % n : Math.min(n - 1, i + 1);
            float tx = path[b][0] - path[a][0], ty = path[b][1] - path[a][1], tz = path[b][2] - path[a][2];
            float tl = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tl < 1e-6f) tl = 1e-6f;
            tx /= tl;
            ty /= tl;
            tz /= tl;
            // опорный вектор, не параллельный касательной
            if (Math.abs(tx * rx + ty * ry + tz * rz) > 0.9f) {
                rx = 1;
                ry = 0;
                rz = 0;
            }
            float nx = ty * rz - tz * ry, ny = tz * rx - tx * rz, nz = tx * ry - ty * rx;
            float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            nx /= nl;
            ny /= nl;
            nz /= nl;
            float bx = ty * nz - tz * ny, by = tz * nx - tx * nz, bz = tx * ny - ty * nx;
            // следующий опорный — текущая бинормаль (меньше закручивания)
            rx = bx;
            ry = by;
            rz = bz;
            for (int k = 0; k < seg; k++) {
                double q = Math.PI * 2 * k / seg;
                float cs = (float) Math.cos(q) * radius[i], sn = (float) Math.sin(q) * radius[i];
                rings[i][k] = p(path[i][0] + nx * cs + bx * sn, path[i][1] + ny * cs + by * sn, path[i][2] + nz * cs + bz * sn);
            }
        }
        int last = closed ? n : n - 1;
        for (int i = 0; i < last; i++) {
            int i1 = (i + 1) % n;
            int col = color.at(0, i / (float) Math.max(1, n - 1));
            for (int k = 0; k < seg; k++) {
                int k1 = (k + 1) % seg;
                quad(rings[i][k], rings[i][k1], rings[i1][k1], rings[i1][k], col);
            }
        }
    }

    /** Прямоугольный брусок с центром (cx, cy, cz) и полуразмерами. */
    public void box(float cx, float cy, float cz, float hx, float hy, float hz, int color) {
        float x0 = cx - hx, x1 = cx + hx, y0 = cy - hy, y1 = cy + hy, z0 = cz - hz, z1 = cz + hz;
        quad(p(x0, y0, z0), p(x1, y0, z0), p(x1, y1, z0), p(x0, y1, z0), color);
        quad(p(x0, y0, z1), p(x1, y0, z1), p(x1, y1, z1), p(x0, y1, z1), color);
        quad(p(x0, y0, z0), p(x0, y0, z1), p(x0, y1, z1), p(x0, y1, z0), color);
        quad(p(x1, y0, z0), p(x1, y0, z1), p(x1, y1, z1), p(x1, y1, z0), color);
        quad(p(x0, y1, z0), p(x1, y1, z0), p(x1, y1, z1), p(x0, y1, z1), color);
        quad(p(x0, y0, z0), p(x1, y0, z0), p(x1, y0, z1), p(x0, y0, z1), color);
    }

    /** Огранённый камень (октаэдр, вытянутый по оси "наружу"). */
    public void gem(float cx, float cy, float cz, float ox, float oz, float size, int color) {
        // ox/oz — направление наружу (нормализованное), камень чуть выступает
        float px = -oz, pz = ox;
        float[] top = p(cx, cy + size, cz), bot = p(cx, cy - size, cz);
        float[] front = p(cx + ox * size * 0.9f, cy, cz + oz * size * 0.9f), back = p(cx - ox * size * 0.2f, cy, cz - oz * size * 0.2f);
        float[] l = p(cx + px * size * 0.8f, cy, cz + pz * size * 0.8f), r = p(cx - px * size * 0.8f, cy, cz - pz * size * 0.8f);
        float[][] ring = {front, l, back, r};
        for (int i = 0; i < 4; i++) {
            float[] a = ring[i], b = ring[(i + 1) % 4];
            tri(top, a, b, color);
            tri(bot, a, b, color);
        }
    }
}
