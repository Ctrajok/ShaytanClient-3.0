package ctr.Shaytan.modules.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import net.minecraft.client.gl.GlUniform;
import net.minecraft.client.gl.GlUsage;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.Arrays;

/**
 * Chams — шейдерная "шкура" поверх игроков.
 *
 * Как устроено:
 *  - когда игра рисует модель игрока (LivingEntityRenderer.render), мы дописываем ту же модель в свой буфер:
 *    только внешний слой скина (шапка, куртка, рукава, штанины) — он целиком покрывает тело одной оболочкой,
 *    без двойной прозрачности. В свет/оверлей вершин кладём начало координат игрока — узор "приклеен" к телу;
 *  - после всего мира (WorldRenderer.render) — две отрисовки одним вызовом каждая на всех игроков:
 *    сквозь стены (глубина GREATER, тусклее) и видимая часть (LEQUAL поверх скина);
 *  - "Скрыть скин" — обычная модель не рисуется, остаётся только шейдер.
 */
@FunctionAnnotation(name = "Chams", desc = "Шейдерная подсветка моделей игроков: шёлк, плазма, голограмма", type = Type.Render,
        keywords = {"чамс", "шейдер", "esp", "подсветка", "скин", "shader", "wallhack"})
public class Chams extends Function {
    public static Chams INSTANCE;

    private final ModeSetting style = new ModeSetting("Стиль", "Шёлк", "Шёлк", "Плазма", "Голограмма");
    private final ModeSetting colorMode = new ModeSetting("Цвет", "Свой", "Свой", "Тема");
    private final ColorSetting color1 = new ColorSetting("Цвет 1", 0xFF8A4DFF, () -> colorMode.is("Свой"));
    private final ColorSetting color2 = new ColorSetting("Цвет 2", 0xFFFF5FD0, () -> colorMode.is("Свой"));
    private final MultiSetting targets = new MultiSetting("Кому", Arrays.asList("Игроки", "Друзья"), new String[]{"Игроки", "Друзья", "Я"});
    public final BooleanSetting throughWalls = new BooleanSetting("Сквозь стены", true);
    public final BooleanSetting hideSkin = new BooleanSetting("Скрыть скин", false, "Рисовать только шейдер, без обычного скина");
    private final SliderSetting alpha = new SliderSetting("Прозрачность", 0.6, 0.1, 1.0, 0.05);
    private final SliderSetting speed = new SliderSetting("Скорость", 1.0, 0.0, 3.0, 0.05);
    private final SliderSetting rim = new SliderSetting("Контур", 1.0, 0.0, 2.0, 0.05);

    public Chams() {
        INSTANCE = this;
        addSettings(style, colorMode, color1, color2, targets, throughWalls, hideSkin, alpha, speed, rim);
    }

    @Override
    public void onEvent(Event event) {
    }

    @Override
    protected void onDisable() {
        discard();
        super.onDisable();
    }

    /** Красить ли эту сущность (решается в updateRenderState, пока есть сама сущность). */
    public static boolean applies(LivingEntity entity) {
        Chams c = INSTANCE;
        if (c == null || !c.state || !(entity instanceof PlayerEntity player) || mc.player == null) return false;
        if (player == mc.player) return c.targets.get("Я");
        boolean friend = Manager.FRIEND_MANAGER != null && Manager.FRIEND_MANAGER.isFriend(player.getGameProfile().getName());
        return friend ? c.targets.get("Друзья") : c.targets.get("Игроки");
    }

    // ================================================================ сбор геометрии за кадр

    /** Идёт отрисовка мира: только тогда собираем (превью игрока в инвентаре рисуется другой проекцией). */
    public static boolean inWorld;

    private static final BufferAllocator ALLOC = new BufferAllocator(1 << 18);
    private BufferBuilder builder;
    private int count;
    private final Matrix4f viewMat = new Matrix4f(), projMat = new Matrix4f();
    private VertexBuffer vbo;
    private boolean broken, logged;

    /** Начало кадра мира: выбросить недорисованное с прошлого кадра. */
    public void beginFrame() {
        discard();
        inWorld = true;
    }

    private void discard() {
        if (builder != null) {
            BuiltBuffer b = builder.endNullable();
            if (b != null) b.close();
            builder = null;
        }
        count = 0;
    }

    /** Дописать модель игрока в буфер chams. matrices — те же, что у обычной модели. */
    public void capture(EntityModel<?> model, MatrixStack matrices, LivingEntityRenderState state, int seed) {
        if (broken || !inWorld) return;
        long devT = ctr.Shaytan.util.debug.DevGpuProf.ON ? System.nanoTime() : 0L;
        if (builder == null) {
            builder = new BufferBuilder(ALLOC, VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
            viewMat.set(RenderSystem.getModelViewMatrix());
            projMat.set(RenderSystem.getProjectionMatrix());
        }
        Vec3d cam = mc.gameRenderer.getCamera().getPos();
        int xq = MathHelper.clamp((int) Math.round((state.x - cam.x) * 256.0), -32768, 32767);
        int yq = MathHelper.clamp((int) Math.round((state.y - cam.y) * 256.0), -32768, 32767);
        int zq = MathHelper.clamp((int) Math.round((state.z - cam.z) * 256.0), -32768, 32767);
        int overlay = (xq & 0xFFFF) | ((yq & 0xFFFF) << 16);
        int light = (zq & 0xFFFF) | ((seed & 0xFF) << 16);

        if (model instanceof PlayerEntityModel pm) {
            ModelPart[] base = {pm.head, pm.body, pm.rightArm, pm.leftArm, pm.rightLeg, pm.leftLeg};
            ModelPart[] layer = {pm.hat, pm.jacket, pm.rightSleeve, pm.leftSleeve, pm.rightPants, pm.leftPants};
            boolean[] baseHidden = new boolean[base.length], layerVisible = new boolean[layer.length];
            for (int i = 0; i < base.length; i++) {
                baseHidden[i] = base[i].hidden;
                base[i].hidden = true;
                layerVisible[i] = layer[i].visible;
                layer[i].visible = true;
            }
            try {
                model.render(matrices, builder, light, overlay, -1);
            } finally {
                for (int i = 0; i < base.length; i++) {
                    base[i].hidden = baseHidden[i];
                    layer[i].visible = layerVisible[i];
                }
            }
        } else {
            model.render(matrices, builder, light, overlay, -1);
        }
        count++;
        if (devT != 0L) ctr.Shaytan.util.debug.DevGpuProf.cpu("chams.cap", System.nanoTime() - devT);
    }

    /** Конец мира: нарисовать всё собранное (сквозь стены + видимое). */
    public void flush() {
        inWorld = false;
        if (builder == null) return;
        BuiltBuffer built = builder.endNullable();
        builder = null;
        if (built == null || count == 0 || broken) {
            if (built != null) built.close();
            count = 0;
            return;
        }
        count = 0;
        ctr.Shaytan.util.debug.DevGpuProf.begin("chams");
        try {
            if (vbo == null) vbo = new VertexBuffer(GlUsage.DYNAMIC_WRITE);
            vbo.bind();
            vbo.upload(built);

            ShaderProgram sh = RenderSystem.setShader(ResourceProvider.CHAMS_KEY);
            if (sh == null) throw new IllegalStateException("chams shader missing");
            float[] c1 = rgb(colorMode.is("Тема") ? Manager.STYLE_MANAGER.getFirstColor() : color1.get());
            float[] c2 = rgb(colorMode.is("Тема") ? Manager.STYLE_MANAGER.getSecondColor() : color2.get());
            float time = ctr.Shaytan.util.debug.DevGpuProf.freezeTime ? 30f : (float) ((System.currentTimeMillis() % 3_600_000L) / 1000.0 * speed.get().floatValue());
            set(sh, "Time", time);
            set(sh, "Color1", c1);
            set(sh, "Color2", c2);
            set(sh, "Alpha", alpha.get().floatValue());
            set(sh, "Style", (float) style.getIndex());
            set(sh, "Rim", rim.get().floatValue());

            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SrcFactor.ZERO, GlStateManager.DstFactor.ONE);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableCull();

            if (throughWalls.get()) {
                set(sh, "Hidden", 1f);
                RenderSystem.depthFunc(GlConst.GL_GREATER);
                vbo.draw(viewMat, projMat, sh);
            }
            set(sh, "Hidden", 0f);
            RenderSystem.depthFunc(GlConst.GL_LEQUAL);
            RenderSystem.enablePolygonOffset();
            RenderSystem.polygonOffset(-1f, -4f);
            vbo.draw(viewMat, projMat, sh);
            if (!logged) {
                logged = true;
                System.out.println("[Shaytan] Chams: шейдер работает");
            }
        } catch (Throwable t) {
            broken = true;
            System.err.println("[Shaytan] Chams выключен из-за ошибки: " + t);
        } finally {
            ctr.Shaytan.util.debug.DevGpuProf.end("chams");
            VertexBuffer.unbind();
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
            RenderSystem.depthFunc(GlConst.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static float[] rgb(int c) {
        return new float[]{(c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f};
    }

    private static void set(ShaderProgram sh, String name, float v) {
        GlUniform u = sh.getUniform(name);
        if (u != null) u.set(v);
    }

    private static void set(ShaderProgram sh, String name, float[] v) {
        GlUniform u = sh.getUniform(name);
        if (u != null) u.set(v[0], v[1], v[2]);
    }
}
