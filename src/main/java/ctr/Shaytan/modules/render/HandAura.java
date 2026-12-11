package ctr.Shaytan.modules.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.systems.ProjectionType;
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
import ctr.Shaytan.util.render.SilhouetteFx;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * «Пар»: силуэт окутан молочным туманом, по краю — светлый контур с мягким свечением, сверху поднимается пар.
 * Работает на руках от первого лица (предмет или пустая рука) и на игроках (ты сам от третьего лица, другие).
 *
 * Всё считается на экране (без частиц), 4 дешёвых прохода и только когда есть что окутывать:
 *  1) силуэт рисуется в маску ({@link SilhouetteFx}); в зелёный канал пишется, какой высоты пар у этого силуэта
 *     (игрок вдалеке мал на экране — и пар над ним ниже);
 *  2) маска размывается в уменьшенном разрешении;
 *  3) там же — пар: точка парит, если под ней есть силуэт, струи рвёт и раскачивает шум;
 *  4) поверх кадра: туман внутри, пар, свечение и контур.
 * Игроков окутываем в конце отрисовки мира (за блоками не видно), руки — сразу после рук.
 */
@FunctionAnnotation(name = "HandAura", desc = "Пар: молочный туман вокруг рук и игрока, светлый контур, сверху поднимается пар", type = Type.Render,
        keywords = {"пар", "туман", "дым", "дымка", "аура", "руки", "steam", "smoke", "mist", "aura", "hand"})
public class HandAura extends Function {
    public static HandAura INSTANCE;

    private final MultiSetting where = new MultiSetting("Где", Arrays.asList("Руки", "Я"), new String[]{"Руки", "Я", "Друзья", "Игроки"});
    private final ModeSetting colorMode = new ModeSetting("Цвет", "Белый", "Белый", "Тема", "Свой");
    private final ColorSetting customColor = new ColorSetting("Свой цвет", 0xFF8FE9FF, () -> colorMode.is("Свой"));
    private final SliderSetting fill = new SliderSetting("Туман", 0.6, 0.0, 1.0, 0.05);
    private final SliderSetting glow = new SliderSetting("Свечение", 1.0, 0.0, 2.5, 0.05);
    private final SliderSetting outline = new SliderSetting("Контур", 1.5, 0.0, 4.0, 0.5);
    private final SliderSetting vapor = new SliderSetting("Пар сверху", 1.0, 0.0, 2.0, 0.05);
    private final SliderSetting height = new SliderSetting("Высота пара", 1.0, 0.3, 2.0, 0.05);
    private final BooleanSetting emptyHand = new BooleanSetting("Пустая рука", true, "Окутывать и пустую руку");
    private final ModeSetting quality = new ModeSetting("Качество", "Быстро", "Быстро", "Красиво");

    /** Предмет в руке должен оставаться узнаваемым: туман на руках реже, чем на теле. */
    private static final float HAND_FILL = 0.6f;
    /** Высота пара над руками (доля высоты экрана при «Высота пара» = 1). */
    private static final float HAND_VAPOR = 0.26f;

    private boolean broken, logged;

    public HandAura() {
        INSTANCE = this;
        addSettings(where, colorMode, customColor, fill, glow, outline, vapor, height, emptyHand, quality);
    }

    @Override
    public void onEvent(Event event) {
    }

    // ================================================================ руки от первого лица

    /** Окутывать ли руки в этом кадре (чтобы не трогать GL зря). */
    public boolean wantsHands(ClientPlayerEntity player) {
        if (!state || broken || player == null || player.isInvisible() || !where.get("Руки")) return false;
        return !player.getMainHandStack().isEmpty() || !player.getOffHandStack().isEmpty() || emptyHand.get();
    }

    /** Какие руки идут в маску: с предметом — всегда, пустая (её рисует только основная рука) — по настройке. */
    private boolean handAllowed(Hand hand, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return hand == Hand.MAIN_HAND && emptyHand.get();
        return true;
    }

    /** Из GameRenderer.renderHand сразу после обычных рук: drawMask рисует руки ещё раз в маску. */
    public void renderHands(Runnable drawMask) {
        Framebuffer main = mc.getFramebuffer();
        int w = main.textureWidth, h = main.textureHeight;
        if (w <= 0 || h <= 0) return;
        float vh = MathHelper.clamp(HAND_VAPOR * height.get().floatValue(), 0.03f, 0.9f);
        ctr.Shaytan.util.debug.DevGpuProf.begin("auraH");
        try {
            int div = div();
            SilhouetteFx.fit(w, h, div);
            ctr.Shaytan.util.debug.DevGpuProf.begin("auraH.mask");
            SilhouetteFx.drawMask(main, () -> {
                SilhouetteFx.color(255, encode(vh), 0);
                drawMask.run();
            }, this::handAllowed, false);
            ctr.Shaytan.util.debug.DevGpuProf.end("auraH.mask");
            compose(main, w, h, div, vh, HAND_FILL);
        } catch (Throwable e) {
            fail(e);
        } finally {
            SilhouetteFx.restore(main);
            ctr.Shaytan.util.debug.DevGpuProf.end("auraH");
        }
    }

    // ================================================================ игроки

    /** Кого перерисовать в маску отдельно (без сбора из основного прохода, или Chams скрыл у него скин). */
    private final List<AbstractClientPlayerEntity> targets = new ArrayList<>();
    private final List<double[]> targetPos = new ArrayList<>();
    private final List<Integer> targetVapor = new ArrayList<>();

    /**
     * Сбор силуэтов из основного прохода сущностей: игрок рисуется один раз, а его силуэт заодно копится для маски
     * (см. {@link SilhouetteFx#tee}). armed — кадр мира начался и сбор возможен; capturing — проход сущностей начался
     * (хук сработал), значит силуэты придут оттуда. Если хук не сработал — старый путь: перерисовка в маску.
     */
    private boolean armed, capturing;
    private int capCount;
    private float capRange;
    private final Matrix4f capPV = new Matrix4f();

    /** WorldRenderer.render, начало: сброс сбора за прошлый кадр. */
    public void beginWorld(Matrix4f view, Matrix4f proj) {
        SilhouetteFx.discardDeferred();
        armed = capturing = false;
        capCount = 0;
        capRange = 0f;
        targets.clear();
        targetPos.clear();
        targetVapor.clear();
        if (!state || broken || mc.world == null || mc.player == null) return;
        if (!where.get("Я") && !where.get("Друзья") && !where.get("Игроки")) return;
        if (!SilhouetteFx.canCapture()) return;
        capPV.set(proj).mul(view);
        armed = true;
    }

    /** WorldRenderer.renderEntities, начало: сущности пойдут через {@link #captureProvider}. */
    public void entitiesBegin() {
        if (armed) capturing = true;
    }

    /**
     * Для каждой сущности основного прохода: провайдер, через который её рисовать (силуэт уйдёт и в маску), или null —
     * рисовать как обычно. После отрисовки обязательно {@link #endCapture()}.
     */
    public net.minecraft.client.render.VertexConsumerProvider captureProvider(net.minecraft.entity.Entity entity, double camX, double camY, double camZ,
                                                                             float tickDelta, net.minecraft.client.render.VertexConsumerProvider vcp) {
        if (!capturing || !(entity instanceof AbstractClientPlayerEntity p)) return null;
        if (!accepts(p, camX, camY, camZ)) return null;
        double x = MathHelper.lerp(tickDelta, p.lastRenderX, p.getX()) - camX;
        double y = MathHelper.lerp(tickDelta, p.lastRenderY, p.getY()) - camY;
        double z = MathHelper.lerp(tickDelta, p.lastRenderZ, p.getZ()) - camZ;
        float vh = vaporHeight(capPV, x, y, z, p.getHeight());
        if (vh < 0f) return null;
        capRange = Math.max(capRange, vh);
        capCount++;
        Chams chams = Chams.INSTANCE;
        if (chams != null && chams.state && chams.hideSkin.get() && Chams.applies(p)) {
            // Chams не рисует саму модель — её силуэт добираем перерисовкой, как раньше
            targets.add(p);
            targetPos.add(new double[]{x, y, z});
            targetVapor.add(encode(vh));
            return null;
        }
        SilhouetteFx.color(255, encode(vh), 0);
        return SilhouetteFx.tee(vcp);
    }

    public void endCapture() {
        SilhouetteFx.endTee();
    }

    /** Цель ли этот игрок (себя игра рисует только когда видно — это решает она сама). */
    private boolean accepts(AbstractClientPlayerEntity p, double camX, double camY, double camZ) {
        if (p.isInvisible() || p.isSpectator()) return false;
        if (p == mc.player) return where.get("Я");
        boolean friend = Manager.FRIEND_MANAGER != null && Manager.FRIEND_MANAGER.isFriend(p.getGameProfile().getName());
        if (friend ? !where.get("Друзья") : !where.get("Игроки")) return false;
        return p.squaredDistanceTo(camX, camY, camZ) <= 64.0 * 64.0;
    }

    /** Высота пара над игроком (доля высоты экрана) по его высоте на экране; -1 — за спиной или за краем. */
    private float vaporHeight(Matrix4f pv, double x, double y, double z, float entityHeight) {
        Vector4f lo = pv.transform(new Vector4f((float) x, (float) y, (float) z, 1f));
        Vector4f hi = pv.transform(new Vector4f((float) x, (float) (y + entityHeight), (float) z, 1f));
        if (lo.w <= 0.05f && hi.w <= 0.05f) return -1f;
        float sh;
        if (lo.w > 0.05f && hi.w > 0.05f) {
            if (Math.abs(lo.x / lo.w) > 1.6f && Math.abs(hi.x / hi.w) > 1.6f) return -1f;
            sh = Math.abs(hi.y / hi.w - lo.y / lo.w) * 0.5f;
        } else {
            sh = 0.6f; // камера вплотную
        }
        return MathHelper.clamp(sh * 0.85f * height.get().floatValue(), 0.02f, 0.9f);
    }

    /** Из WorldRenderer.render в самом конце: мир (и глубина) уже нарисованы, руки — ещё нет. */
    public void renderWorld(RenderTickCounter counter, Camera camera, Matrix4f view, Matrix4f proj) {
        boolean fromPass = capturing;
        armed = capturing = false;
        SilhouetteFx.endTee();
        if (!state || broken || mc.world == null || mc.player == null) {
            SilhouetteFx.discardDeferred();
            return;
        }
        ctr.Shaytan.util.debug.DevGpuProf.begin("auraW");
        try {
            renderWorld0(counter, camera, view, proj, fromPass);
        } finally {
            SilhouetteFx.discardDeferred();
            ctr.Shaytan.util.debug.DevGpuProf.end("auraW");
        }
    }

    private void renderWorld0(RenderTickCounter counter, Camera camera, Matrix4f view, Matrix4f proj, boolean fromPass) {
        float tickDelta = counter.getTickDelta(true);
        float range;
        if (fromPass) {
            // силуэты уже накоплены за проход сущностей; в targets — только те, кого надо перерисовать
            if (capCount == 0) return;
            range = capRange;
        } else {
            range = collectTargets(camera, tickDelta, view, proj);
            if (range < 0f) return;
        }

        Framebuffer main = mc.getFramebuffer();
        int w = main.textureWidth, h = main.textureHeight;
        if (w <= 0 || h <= 0) return;
        Matrix4fStack mv = RenderSystem.getModelViewStack();
        try {
            int div = div();
            SilhouetteFx.fit(w, h, div);
            RenderSystem.backupProjectionMatrix();
            RenderSystem.setProjectionMatrix(proj, ProjectionType.PERSPECTIVE);
            mv.pushMatrix();
            mv.mul(view);
            ctr.Shaytan.util.debug.DevGpuProf.begin("aura.mask");
            try {
                SilhouetteFx.drawMask(main, () -> drawTargets(tickDelta), null, true);
                if (fromPass && DEV_CHECK) devCompare(main, camera, tickDelta, view, proj);
            } finally {
                mv.popMatrix();
                RenderSystem.restoreProjectionMatrix();
                ctr.Shaytan.util.debug.DevGpuProf.end("aura.mask");
            }
            compose(main, w, h, div, range, 1f);
        } catch (Throwable e) {
            fail(e);
        } finally {
            SilhouetteFx.restore(main);
        }
    }

    /** Старый путь: выбрать цели среди всех игроков мира (для перерисовки в маску). -1 — никого. */
    private float collectTargets(Camera camera, float tickDelta, Matrix4f view, Matrix4f proj) {
        targets.clear();
        targetPos.clear();
        targetVapor.clear();
        if (!where.get("Я") && !where.get("Друзья") && !where.get("Игроки")) return -1f;
        Vec3d cam = camera.getPos();
        boolean selfVisible = camera.isThirdPerson() || camera.getFocusedEntity() != mc.player
                || ctr.Shaytan.modules.movement.Freecam.active;
        Matrix4f pv = new Matrix4f(proj).mul(view);
        float range = 0f;
        for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
            if (!accepts(p, cam.x, cam.y, cam.z)) continue;
            if (p == mc.player && !selfVisible) continue;
            double x = MathHelper.lerp(tickDelta, p.lastRenderX, p.getX()) - cam.x;
            double y = MathHelper.lerp(tickDelta, p.lastRenderY, p.getY()) - cam.y;
            double z = MathHelper.lerp(tickDelta, p.lastRenderZ, p.getZ()) - cam.z;
            float vh = vaporHeight(pv, x, y, z, p.getHeight());
            if (vh < 0f) continue;
            range = Math.max(range, vh);
            targets.add(p);
            targetPos.add(new double[]{x, y, z});
            targetVapor.add(encode(vh));
        }
        return targets.isEmpty() ? -1f : range;
    }

    /** Проход маски: перерисовать targets, затем всё накопленное (и в основном проходе) — в маску одним разом. */
    private void drawTargets(float tickDelta) {
        if (!targets.isEmpty()) {
            EntityRenderDispatcher disp = mc.getEntityRenderDispatcher();
            MatrixStack ms = new MatrixStack();
            for (int i = 0; i < targets.size(); i++) {
                double[] pos = targetPos.get(i);
                SilhouetteFx.color(255, targetVapor.get(i), 0);
                disp.render(targets.get(i), pos[0], pos[1], pos[2], tickDelta, ms, SilhouetteFx.consumers(), 0xF000F0);
            }
        }
        SilhouetteFx.consumers().draw();
    }

    /** Только dev (-Dshaytan.devaurachk=true): маска из основного прохода против старой перерисовки — в одном кадре. */
    private static final boolean DEV_CHECK = Boolean.getBoolean("shaytan.devaurachk");
    private int devFrames, devChecks;

    /** dev: проверить маску ещё несколько раз (например, после появления манекена). */
    public void devRecheck() {
        devChecks = 0;
        devFrames = 0;
    }

    private void devCompare(Framebuffer main, Camera camera, float tickDelta, Matrix4f view, Matrix4f proj) {
        if (devChecks >= 4 || ++devFrames % 50 != 0) return;
        devChecks++;
        try (net.minecraft.client.texture.NativeImage a = net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(SilhouetteFx.mask())) {
            collectTargets(camera, tickDelta, view, proj);
            SilhouetteFx.drawMask(main, () -> drawTargets(tickDelta), null, true);
            try (net.minecraft.client.texture.NativeImage b = net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(SilhouetteFx.mask())) {
                int onA = 0, onB = 0, diff = 0, maxD = 0;
                for (int y = 0; y < a.getHeight(); y++) {
                    for (int x = 0; x < a.getWidth(); x++) {
                        int ca = a.getColorArgb(x, y), cb = b.getColorArgb(x, y);
                        int ra = ca >> 16 & 255, rb = cb >> 16 & 255, ga = ca >> 8 & 255, gb = cb >> 8 & 255;
                        if (ra > 127) onA++;
                        if (rb > 127) onB++;
                        int d = Math.max(Math.abs(ra - rb), Math.abs(ga - gb));
                        if (d > 0) diff++;
                        maxD = Math.max(maxD, d);
                    }
                }
                System.out.println("[DevAura] маска: из прохода " + onA + " px, перерисовкой " + onB + " px, отличий " + diff + " px (макс. " + maxD + "), целей перерисовки " + targets.size());
            }
        } catch (Throwable t) {
            System.out.println("[DevAura] сравнение не удалось: " + t);
        }
        main.beginWrite(false);
    }

    // ================================================================ общая сборка

    private int div() {
        return quality.is("Красиво") ? 2 : 4;
    }

    /** Высота пара (доля высоты экрана, до 1) → зелёный канал маски. */
    private static int encode(float vh) {
        return MathHelper.clamp(Math.round(vh * 255f), 5, 255);
    }

    private void compose(Framebuffer main, int w, int h, int div, float range, float fillMul) {
        // размытие ~20 пикселей при 1080p: на нём держится и свечение, и сам пар
        ctr.Shaytan.util.debug.DevGpuProf.begin("aura.blur");
        SilhouetteFx.blur(20f * (h / 1080f) / div);
        ctr.Shaytan.util.debug.DevGpuProf.end("aura.blur");
        float t = ctr.Shaytan.util.debug.DevGpuProf.freezeTime ? 12.345f : (System.currentTimeMillis() % 1_000_000L) / 1000f;
        float aspect = w / (float) h;

        // пар — в свободный уменьшенный буфер
        var vap = SilhouetteFx.spare();
        float vapAmount = vapor.get().floatValue();
        ctr.Shaytan.util.debug.DevGpuProf.begin("aura.vapor");
        if (vapAmount > 0.001f) {
            ShaderProgram vs = RenderSystem.setShader(ResourceProvider.STEAM_VAPOR_KEY);
            if (vs == null) throw new IllegalStateException("steam_vapor shader missing");
            vap.beginWrite(true);
            RenderSystem.setShaderTexture(0, SilhouetteFx.blurred().getColorAttachment());
            SilhouetteFx.set(vs, "Time", t);
            SilhouetteFx.set(vs, "Range", MathHelper.clamp(range, 0.02f, 0.9f));
            SilhouetteFx.set(vs, "Aspect", aspect);
            SilhouetteFx.quad();
        } else {
            vap.setClearColor(0f, 0f, 0f, 0f);
            vap.clear();
        }
        ctr.Shaytan.util.debug.DevGpuProf.end("aura.vapor");
        ctr.Shaytan.util.debug.DevGpuProf.begin("aura.comp");

        main.beginWrite(true);
        ShaderProgram sh = RenderSystem.setShader(ResourceProvider.STEAM_KEY);
        if (sh == null) throw new IllegalStateException("steam shader missing");
        RenderSystem.setShaderTexture(0, SilhouetteFx.blurred().getColorAttachment());
        RenderSystem.setShaderTexture(1, SilhouetteFx.mask().getColorAttachment());
        RenderSystem.setShaderTexture(2, vap.getColorAttachment());
        float[] fog = new float[3], edge = new float[3];
        colors(fog, edge);
        SilhouetteFx.set(sh, "MistColor", fog[0], fog[1], fog[2]);
        SilhouetteFx.set(sh, "EdgeColor", edge[0], edge[1], edge[2]);
        SilhouetteFx.set(sh, "Time", t);
        SilhouetteFx.set(sh, "Fill", fill.get().floatValue() * fillMul);
        SilhouetteFx.set(sh, "Glow", glow.get().floatValue());
        SilhouetteFx.set(sh, "Outline", outline.get().floatValue() * Math.max(1f, h / 1080f));
        SilhouetteFx.set(sh, "Vapor", vapAmount);
        SilhouetteFx.set(sh, "Px", 1f / w, 1f / h);
        SilhouetteFx.set(sh, "Aspect", aspect);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        // предумноженная альфа; альфу кадра не трогаем
        RenderSystem.blendFuncSeparate(GlConst.GL_ONE, GlConst.GL_ONE_MINUS_SRC_ALPHA, GlConst.GL_ZERO, GlConst.GL_ONE);
        SilhouetteFx.quad();
        ctr.Shaytan.util.debug.DevGpuProf.end("aura.comp");
        if (!logged) {
            logged = true;
            System.out.println("[Shaytan] HandAura: пар рисуется");
        }
    }

    /** Туман и пар — светлые, почти белые; контур — насыщеннее. */
    private void colors(float[] fog, float[] edge) {
        int e, f;
        if (colorMode.is("Тема")) {
            e = Manager.STYLE_MANAGER.getFirstColor();
            f = ctr.Shaytan.util.color.ColorUtil.interpolateColor(e, 0xFFFFFFFF, 0.65f);
        } else if (colorMode.is("Свой")) {
            e = customColor.get();
            f = ctr.Shaytan.util.color.ColorUtil.interpolateColor(e, 0xFFFFFFFF, 0.65f);
        } else {
            e = 0xFF9CEBFF;
            f = 0xFFE2F6FF;
        }
        edge[0] = (e >> 16 & 255) / 255f;
        edge[1] = (e >> 8 & 255) / 255f;
        edge[2] = (e & 255) / 255f;
        fog[0] = (f >> 16 & 255) / 255f;
        fog[1] = (f >> 8 & 255) / 255f;
        fog[2] = (f & 255) / 255f;
    }

    private void fail(Throwable e) {
        broken = true;
        System.err.println("[Shaytan] HandAura выключен из-за ошибки: " + e);
        e.printStackTrace();
    }
}
