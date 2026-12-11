package ctr.Shaytan.util.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import ctr.Shaytan.manager.IMinecraft;

/**
 * Процедурные эффекты частиц без текстур: всё рисуется треугольниками с градиентом прозрачности.
 *
 * - glow  — мягкое радиальное свечение (три кольца с затуханием, похоже на гаусс);
 * - orb   — свечение + горячее белое ядро;
 * - ribbon — сужающийся шлейф, всегда повёрнутый к камере.
 *
 * Координаты — относительно камеры (world - camPos), как в остальном 3D-рендере клиента.
 * Использование: begin(camera, depth) → ... → end(). Между begin/end нельзя начинать другой буфер.
 */
public final class ProcFx {
    private ProcFx() {
    }

    private static final int SEG = 16;
    private static final float[] COS = new float[SEG + 1], SIN = new float[SEG + 1];

    static {
        for (int i = 0; i <= SEG; i++) {
            double a = Math.PI * 2 * i / SEG;
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private static final Matrix4f VIEW = new Matrix4f();
    private static final Vector3f TMP = new Vector3f();
    private static BufferBuilder buf;
    private static boolean depth;

    /** Начать пачку. depth=true — частицы прячутся за блоками. */
    public static void begin(Camera camera, boolean depthTest) {
        begin(camera, depthTest, true);
    }

    /** additive=false — обычное смешивание по альфе (тёмные цвета видны: кровь, дым, пепел). */
    public static void begin(Camera camera, boolean depthTest, boolean additive) {
        if (buf != null) end();
        VIEW.identity()
                .rotate(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()))
                .rotate(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180f));
        depth = depthTest;
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, additive ? GlStateManager.DstFactor.ONE : GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableCull();
        if (depthTest) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        buf = IMinecraft.tessellator().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
    }

    public static void end() {
        if (buf == null) return;
        RenderUtil.render3D.endBuilding(buf);
        buf = null;
        RenderSystem.depthMask(true);
        if (depth) RenderSystem.disableDepthTest();
        else RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableBlend();
    }

    private static Vector3f view(double x, double y, double z) {
        return VIEW.transformPosition((float) x, (float) y, (float) z, TMP);
    }

    private static void v(float x, float y, float z, int color) {
        buf.vertex(x, y, z).color(color);
    }

    private static int alpha(int color, float a) {
        int base = (color >>> 24) & 0xFF;
        int na = Math.max(0, Math.min(255, (int) (base * a)));
        return (color & 0x00FFFFFF) | (na << 24);
    }

    private static int mix(int c1, int c2, float t) {
        int a = (int) (((c1 >>> 24) & 0xFF) + ((((c2 >>> 24) & 0xFF) - ((c1 >>> 24) & 0xFF)) * t));
        int r = (int) (((c1 >> 16) & 0xFF) + ((((c2 >> 16) & 0xFF) - ((c1 >> 16) & 0xFF)) * t));
        int g = (int) (((c1 >> 8) & 0xFF) + ((((c2 >> 8) & 0xFF) - ((c1 >> 8) & 0xFF)) * t));
        int b = (int) ((c1 & 0xFF) + (((c2 & 0xFF) - (c1 & 0xFF)) * t));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Кольцо между радиусами r0 и r1 с цветами c0 → c1 (в плоскости экрана, центр в view-space). */
    private static void annulus(float cx, float cy, float cz, float r0, float r1, int c0, int c1) {
        for (int i = 0; i < SEG; i++) {
            float ax0 = cx + COS[i] * r0, ay0 = cy + SIN[i] * r0;
            float bx0 = cx + COS[i + 1] * r0, by0 = cy + SIN[i + 1] * r0;
            float ax1 = cx + COS[i] * r1, ay1 = cy + SIN[i] * r1;
            float bx1 = cx + COS[i + 1] * r1, by1 = cy + SIN[i + 1] * r1;
            v(ax0, ay0, cz, c0);
            v(ax1, ay1, cz, c1);
            v(bx1, by1, cz, c1);
            v(ax0, ay0, cz, c0);
            v(bx1, by1, cz, c1);
            v(bx0, by0, cz, c0);
        }
    }

    private static void disk(float cx, float cy, float cz, float r, int center, int edge) {
        for (int i = 0; i < SEG; i++) {
            v(cx, cy, cz, center);
            v(cx + COS[i] * r, cy + SIN[i] * r, cz, edge);
            v(cx + COS[i + 1] * r, cy + SIN[i + 1] * r, cz, edge);
        }
    }

    /** Мягкое свечение радиуса r. Цвет ARGB, альфа цвета — яркость. */
    public static void glow(double x, double y, double z, float r, int color) {
        if (buf == null || r <= 0.0005f || ((color >>> 24) & 0xFF) < 2) return;
        Vector3f p = view(x, y, z);
        float cx = p.x, cy = p.y, cz = p.z;
        int c0 = color, c1 = alpha(color, 0.55f), c2 = alpha(color, 0.16f), c3 = color & 0x00FFFFFF;
        disk(cx, cy, cz, r * 0.22f, c0, c1);
        annulus(cx, cy, cz, r * 0.22f, r * 0.55f, c1, c2);
        annulus(cx, cy, cz, r * 0.55f, r, c2, c3);
    }

    /** Светящийся шар: ореол + горячее светлое ядро. */
    public static void orb(double x, double y, double z, float r, int color) {
        if (buf == null || r <= 0.0005f) return;
        glow(x, y, z, r, alpha(color, 0.75f));
        Vector3f p = view(x, y, z);
        int hot = mix(color, (color & 0xFF000000) | 0xFFFFFF, 0.65f);
        disk(p.x, p.y, p.z, r * 0.20f, hot, alpha(color, 0.6f));
    }

    /**
     * Шлейф по точкам (camera-relative): ширина и цвет плавно меняются от головы к хвосту.
     * pts — массив [n][3].
     */
    public static void ribbon(double[][] pts, int n, float headWidth, float tailWidth, int headColor, int tailColor) {
        if (buf == null || n < 2) return;
        float[] vx = new float[n], vy = new float[n], vz = new float[n];
        for (int i = 0; i < n; i++) {
            Vector3f p = view(pts[i][0], pts[i][1], pts[i][2]);
            vx[i] = p.x;
            vy[i] = p.y;
            vz[i] = p.z;
        }
        float plx = 0, ply = 0, prx = 0, pry = 0, pz = 0;
        int pc = 0;
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            // перспектива: направление в экранной плоскости с учётом глубины
            float dx = vx[b] / -Math.min(-0.05f, vz[b]) - vx[a] / -Math.min(-0.05f, vz[a]);
            float dy = vy[b] / -Math.min(-0.05f, vz[b]) - vy[a] / -Math.min(-0.05f, vz[a]);
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            float nx, ny;
            if (len < 1e-6f) {
                nx = 0;
                ny = 1;
            } else {
                nx = -dy / len;
                ny = dx / len;
            }
            float t = i / (float) (n - 1);
            float w = headWidth + (tailWidth - headWidth) * t;
            int c = mix(headColor, tailColor, t);
            float lx = vx[i] + nx * w, ly = vy[i] + ny * w;
            float rx = vx[i] - nx * w, ry = vy[i] - ny * w;
            if (i > 0) {
                v(plx, ply, pz, pc);
                v(prx, pry, pz, pc);
                v(rx, ry, vz[i], c);
                v(plx, ply, pz, pc);
                v(rx, ry, vz[i], c);
                v(lx, ly, vz[i], c);
            }
            plx = lx;
            ply = ly;
            prx = rx;
            pry = ry;
            pz = vz[i];
            pc = c;
        }
    }

    /** Залитый четырёхугольник (camera-relative), без лишних аллокаций — для тысяч граней в кадр. */
    public static void quad(double x1, double y1, double z1, double x2, double y2, double z2,
                            double x3, double y3, double z3, double x4, double y4, double z4, int color) {
        if (buf == null) return;
        Vector3f p = view(x1, y1, z1);
        float ax = p.x, ay = p.y, az = p.z;
        p = view(x2, y2, z2);
        float bx = p.x, by = p.y, bz = p.z;
        p = view(x3, y3, z3);
        float cx = p.x, cy = p.y, cz = p.z;
        p = view(x4, y4, z4);
        float dx = p.x, dy = p.y, dz = p.z;
        v(ax, ay, az, color);
        v(bx, by, bz, color);
        v(cx, cy, cz, color);
        v(ax, ay, az, color);
        v(cx, cy, cz, color);
        v(dx, dy, dz, color);
    }

    /** Линия постоянной толщины на экране, без аллокаций (camera-relative). */
    public static void edge(double x1, double y1, double z1, double x2, double y2, double z2, float w, int color) {
        if (buf == null) return;
        Vector3f p = view(x1, y1, z1);
        float ax = p.x, ay = p.y, az = p.z;
        p = view(x2, y2, z2);
        float bx = p.x, by = p.y, bz = p.z;
        if (az > -0.05f && bz > -0.05f) return; // целиком за камерой
        float sax = ax / -Math.min(-0.05f, az), say = ay / -Math.min(-0.05f, az);
        float sbx = bx / -Math.min(-0.05f, bz), sby = by / -Math.min(-0.05f, bz);
        float dx = sbx - sax, dy = sby - say;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        float nx = len < 1e-6f ? 0 : -dy / len * w, ny = len < 1e-6f ? w : dx / len * w;
        v(ax + nx, ay + ny, az, color);
        v(ax - nx, ay - ny, az, color);
        v(bx - nx, by - ny, bz, color);
        v(ax + nx, ay + ny, az, color);
        v(bx - nx, by - ny, bz, color);
        v(bx + nx, by + ny, bz, color);
    }

    /** Тонкая светящаяся линия (две точки, camera-relative). */
    public static void line(double x1, double y1, double z1, double x2, double y2, double z2, float width, int c1, int c2) {
        double[][] p = {{x1, y1, z1}, {x2, y2, z2}};
        ribbon(p, 2, width, width, c1, c2);
    }
}
