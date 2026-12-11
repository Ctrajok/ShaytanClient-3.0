package ctr.Shaytan.modules.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.IEntity;
import ctr.Shaytan.util.render.RenderUtil;

import java.awt.*;
import java.util.Arrays;
import java.util.List;

@FunctionAnnotation(name = "Trails", type = Type.Render, desc = "След за игроком: линия и/или круги под ногами")
public class Trails extends Function {

    private final ModeSetting style = new ModeSetting("Вид", "Линия", "Линия", "Круги", "Линия + круги");
    private final TrailCircles circles = new TrailCircles();
    private final MultiSetting targets = new MultiSetting("Отображать у",
            Arrays.asList("Друзей", "Меня"),
            new String[]{"Игроков", "Друзей", "Меня"});

    private final SliderSetting lifetime = new SliderSetting("Длина (мс)", 350f, 100f, 1500f, 50f);
    private final SliderSetting opacity = new SliderSetting("Яркость", 0.75f, 0.1f, 1f, 0.05f);
    private final BooleanSetting gradient = new BooleanSetting("Градиент по теме", true);
    private final BooleanSetting softEdge = new BooleanSetting("Мягкий верхний край", true);
    private final BooleanSetting glow = new BooleanSetting("Неоновое свечение", true, "Светящиеся края ленты и бегущий блик — объём с любого угла");
    private final SliderSetting heightK = new SliderSetting("Высота", 1.0f, 0.15f, 1.0f, 0.05f);
    private final double minDistance = 0.01;

    public Trails() {
        addSettings(style, targets, lifetime, opacity, gradient, softEdge, glow, heightK);
    }

    private long lifetimeMs() {
        return lifetime.get().longValue();
    }

    @Override
    public void onEvent(Event event) {
        // круги под ногами (бывший Breadcrumbs)
        if (!style.is("Линия")) circles.onEvent(event);
        if (style.get().equals("Круги")) return;
        long now = System.currentTimeMillis();
        if (event instanceof EventUpdate) {
            for (PlayerEntity entity : Manager.SYNC_MANAGER.getPlayers()) {
                if (!shouldRenderTrails(entity)) continue;
                List<Trail> trails = ((IEntity) entity).shaytanClientFabric1_21_4$getTrails();
                trails.removeIf(t -> t.isExpired(now));
            }
            return;
        }

        if (event instanceof EventRender3D renderEvent) {
            float tickDelta = renderEvent.getDeltatick().getTickDelta(true);
            Vec3d cameraPos = mc.gameRenderer.getCamera().getPos();
            for (PlayerEntity entity : Manager.SYNC_MANAGER.getPlayers()) {
                if (!shouldRenderTrails(entity)) continue;
                Vec3d interp = interpolateEntityPosition(entity, tickDelta);
                List<Trail> trails = ((IEntity) entity).shaytanClientFabric1_21_4$getTrails();
                if (trails.isEmpty()) {
                    trails.add(new Trail(interp, getTrailColor(entity), now));
                } else {
                    Trail last = trails.get(trails.size() - 1);
                    if (last.pos.distanceTo(interp) >= minDistance) {
                        trails.add(new Trail(interp, getTrailColor(entity), now));
                    }
                }
                render(renderEvent, entity, cameraPos, now);
            }
        }
    }

    private int getTrailColor(PlayerEntity entity) {
        if (Manager.FRIEND_MANAGER.isFriend(entity.getName().getString())) {
            return new Color(0, 255, 0).getRGB();
        }
        return ColorUtil.getColorStyle(360);
    }

    private boolean shouldRenderTrails(PlayerEntity entity) {
        if (entity == mc.player) {
            if (mc.options.getPerspective() == Perspective.FIRST_PERSON) {
                return false;
            }
            return targets.get("Меня");
        }
        if (targets.get("Друзей") && Manager.FRIEND_MANAGER.isFriend(entity.getName().getString())) {
            return true;
        }
        return targets.get("Игроков");
    }

    private Vec3d interpolateEntityPosition(PlayerEntity entity, float tickDelta) {
        double ix = entity.prevX + (entity.getX() - entity.prevX) * tickDelta;
        double iy = entity.prevY + (entity.getY() - entity.prevY) * tickDelta;
        double iz = entity.prevZ + (entity.getZ() - entity.prevZ) * tickDelta;
        return new Vec3d(ix, iy, iz);
    }

    // буферы точек (переиспользуются между игроками и кадрами)
    private float[] px = new float[256], py = new float[256], pz = new float[256], pa = new float[256];
    private float[] sx = new float[256], sy = new float[256], sz = new float[256];
    private int[] pc = new int[256];

    private void ensureCap(int n) {
        if (px.length >= n) return;
        int m = Math.max(n, px.length * 2);
        px = new float[m];
        py = new float[m];
        pz = new float[m];
        pa = new float[m];
        sx = new float[m];
        sy = new float[m];
        sz = new float[m];
        pc = new int[m];
    }

    /**
     * Лента следа. Раньше это была одна плоская полоса — сбоку выглядела как прямоугольник. Теперь:
     *  1) заливка-занавес: снизу насыщенный цвет, к верху мягко тает, цвет темы перетекает вдоль следа;
     *  2) свечение (сложение): неоновые линии по нижнему и верхнему краю, всегда повёрнутые к камере, —
     *     у ленты есть объём с любого угла, плюс блик, который бежит от игрока к хвосту;
     *  3) хвост и "голова" плавно гаснут, ширина неоновых краёв сужается к хвосту.
     */
    private void render(EventRender3D event, PlayerEntity entity, Vec3d cameraPos, long now) {
        List<Trail> trails = ((IEntity) entity).shaytanClientFabric1_21_4$getTrails();
        if (trails.size() < 2) return;

        final float life = (float) lifetimeMs();
        final float maxAlpha = opacity.get().floatValue();
        final boolean friend = Manager.FRIEND_MANAGER.isFriend(entity.getName().getString());
        final float time = (now % 1_000_000L) / 1000f;

        ensureCap(trails.size());
        int n = 0;
        for (Trail p : trails) {
            if (p.isExpired(now)) continue;
            float ageFrac = Math.min(1f, (float) (now - p.time) / life);
            float fade = 1f - ageFrac;
            px[n] = (float) (p.pos.x - cameraPos.x);
            py[n] = (float) (p.pos.y - cameraPos.y);
            pz[n] = (float) (p.pos.z - cameraPos.z);
            pa[n] = fade * fade * (3f - 2f * fade);
            pc[n] = (gradient.get() && !friend) ? ColorUtil.getColorStyle(n * 6 + time * 70f) : p.color;
            n++;
        }
        if (n < 2) return;
        // у самой "головы" (у ног игрока) — короткое проявление, без резкого обреза
        for (int i = Math.max(0, n - 4); i < n; i++) pa[i] *= 0.35f + 0.65f * ((n - 1 - i) / 3f);

        // сторона "к камере" для неоновых краёв: касательная × направление на камеру
        float psx = 0f, psy = 1f, psz = 0f;
        for (int i = 0; i < n; i++) {
            int i0 = Math.max(0, i - 1), i1 = Math.min(n - 1, i + 1);
            float tx = px[i1] - px[i0], ty = py[i1] - py[i0], tz = pz[i1] - pz[i0];
            float vx = -px[i], vy = -py[i], vz = -pz[i];
            float cx = ty * vz - tz * vy, cy = tz * vx - tx * vz, cz = tx * vy - ty * vx;
            float len = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (len > 1e-7f) {
                cx /= len;
                cy /= len;
                cz /= len;
                if (cx * psx + cy * psy + cz * psz < 0f) {
                    cx = -cx;
                    cy = -cy;
                    cz = -cz;
                }
                psx = cx;
                psy = cy;
                psz = cz;
            } else {
                cx = psx;
                cy = psy;
                cz = psz;
            }
            sx[i] = cx;
            sy[i] = cy;
            sz[i] = cz;
        }

        float height = entity.getHeight() * heightK.get().floatValue();
        Matrix4f m = event.getMatrixStack().peek().getPositionMatrix();

        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        try {
            // --- 1) заливка: три ряда по высоте (низ насыщенный, середина, верх тает)
            RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
            BufferBuilder fill = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            float midY = height * 0.42f;
            float topK = softEdge.get() ? 0.06f : 0.75f;
            for (int i = 0; i < n - 1; i++) {
                int j = i + 1;
                float a0 = pa[i] * maxAlpha, a1 = pa[j] * maxAlpha;
                if (a0 < 0.004f && a1 < 0.004f) continue;
                int b0 = ColorUtil.applyAlpha(pc[i], a0 * 0.92f), b1 = ColorUtil.applyAlpha(pc[j], a1 * 0.92f);
                int m0 = ColorUtil.applyAlpha(pc[i], a0 * 0.48f), m1 = ColorUtil.applyAlpha(pc[j], a1 * 0.48f);
                int t0 = ColorUtil.applyAlpha(pc[i], a0 * topK), t1 = ColorUtil.applyAlpha(pc[j], a1 * topK);
                // нижняя часть
                fill.vertex(m, px[i], py[i], pz[i]).color(b0);
                fill.vertex(m, px[j], py[j], pz[j]).color(b1);
                fill.vertex(m, px[j], py[j] + midY, pz[j]).color(m1);
                fill.vertex(m, px[i], py[i] + midY, pz[i]).color(m0);
                // верхняя часть
                fill.vertex(m, px[i], py[i] + midY, pz[i]).color(m0);
                fill.vertex(m, px[j], py[j] + midY, pz[j]).color(m1);
                fill.vertex(m, px[j], py[j] + height, pz[j]).color(t1);
                fill.vertex(m, px[i], py[i] + height, pz[i]).color(t0);
            }
            RenderUtil.render3D.endBuilding(fill);

            if (glow.get()) {
                // --- 2) свечение: сложение цветов
                RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
                BufferBuilder neon = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
                float wBottom = 0.075f, wTop = 0.04f;
                for (int i = 0; i < n - 1; i++) {
                    int j = i + 1;
                    float a0 = pa[i] * maxAlpha, a1 = pa[j] * maxAlpha;
                    if (a0 < 0.004f && a1 < 0.004f) continue;
                    // бегущий блик: волна яркости от игрока к хвосту
                    float s0 = 0.75f + 0.45f * (float) Math.sin((n - i) * 0.22f - time * 7f);
                    float s1 = 0.75f + 0.45f * (float) Math.sin((n - j) * 0.22f - time * 7f);
                    // нижний край — главный неон
                    edge(neon, m, i, j, 0f, wBottom * (0.35f + 0.65f * pa[i]), wBottom * (0.35f + 0.65f * pa[j]), a0 * s0, a1 * s1);
                    // верхний край — тоньше и тише
                    if (!softEdge.get() || heightK.get().floatValue() < 0.6f) {
                        edge(neon, m, i, j, height, wTop * pa[i], wTop * pa[j], a0 * 0.55f * s0, a1 * 0.55f * s1);
                    }
                    // подсветка нижней трети занавеса — "свечение изнутри"
                    int g0 = ColorUtil.applyAlpha(pc[i], a0 * 0.30f * s0), g1 = ColorUtil.applyAlpha(pc[j], a1 * 0.30f * s1);
                    int z0 = ColorUtil.applyAlpha(pc[i], 0f), z1 = ColorUtil.applyAlpha(pc[j], 0f);
                    float gh = height * 0.38f;
                    neon.vertex(m, px[i], py[i], pz[i]).color(g0);
                    neon.vertex(m, px[j], py[j], pz[j]).color(g1);
                    neon.vertex(m, px[j], py[j] + gh, pz[j]).color(z1);
                    neon.vertex(m, px[i], py[i] + gh, pz[i]).color(z0);
                }
                RenderUtil.render3D.endBuilding(neon);
            }
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.disableDepthTest();
        }
    }

    private static final float[] EDGE_OFF = {-1f, -0.4f, 0f, 0.4f, 1f};
    private static final float[] EDGE_A = {0f, 0.6f, 1f, 0.6f, 0f};

    /** Неоновая линия вдоль следа на высоте dy: повёрнута к камере, края прозрачные, середина почти белая. */
    private void edge(BufferBuilder bb, Matrix4f m, int i, int j, float dy, float w0, float w1, float a0, float a1) {
        int c0 = pc[i], c1 = pc[j];
        int hot0 = ColorUtil.interpolateColor(c0, 0xFFFFFFFF, 0.6f), hot1 = ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.6f);
        a0 = Math.min(1f, a0);
        a1 = Math.min(1f, a1);
        // 4 полосы поперёк: прозрачный край -> цвет -> горячая середина -> цвет -> прозрачный край
        float[] off = EDGE_OFF, ak = EDGE_A;
        for (int c = 0; c < 4; c++) {
            int k0 = c, k1 = c + 1;
            bb.vertex(m, px[i] + sx[i] * off[k0] * w0, py[i] + dy + sy[i] * off[k0] * w0, pz[i] + sz[i] * off[k0] * w0)
                    .color(ColorUtil.applyAlpha(k0 == 2 ? hot0 : c0, a0 * ak[k0]));
            bb.vertex(m, px[i] + sx[i] * off[k1] * w0, py[i] + dy + sy[i] * off[k1] * w0, pz[i] + sz[i] * off[k1] * w0)
                    .color(ColorUtil.applyAlpha(k1 == 2 ? hot0 : c0, a0 * ak[k1]));
            bb.vertex(m, px[j] + sx[j] * off[k1] * w1, py[j] + dy + sy[j] * off[k1] * w1, pz[j] + sz[j] * off[k1] * w1)
                    .color(ColorUtil.applyAlpha(k1 == 2 ? hot1 : c1, a1 * ak[k1]));
            bb.vertex(m, px[j] + sx[j] * off[k0] * w1, py[j] + dy + sy[j] * off[k0] * w1, pz[j] + sz[j] * off[k0] * w1)
                    .color(ColorUtil.applyAlpha(k0 == 2 ? hot1 : c1, a1 * ak[k0]));
        }
    }

    public class Trail {
        public final Vec3d pos;
        public final int color;
        public final long time;

        public Trail(Vec3d pos, int color, long time) {
            this.pos = pos;
            this.color = color;
            this.time = time;
        }

        public boolean isExpired(long now) {
            return (now - time) > lifetimeMs();
        }
    }
}
