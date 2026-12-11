package ctr.Shaytan.modules.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.At;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.player.EventAttack;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.animations.impl.EaseInOutQuad;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.math.RayTraceUtil;
import ctr.Shaytan.util.render.ProcFx;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.providers.ResourceProvider;

import java.awt.*;

import static ctr.Shaytan.util.math.MathUtil.interpolate;
import static ctr.Shaytan.util.math.MathUtil.interpolateFloat;
import static ctr.Shaytan.util.render.RenderUtil.*;

@SuppressWarnings("All")
@FunctionAnnotation(name = "TargetESP", desc = "Красивый указатель на вашем противнике", type = Type.Render)
public class TargetESP extends Function {
    private final ModeSetting mode = new ModeSetting("Мод","Сферы","Сферы","Маркер","Маркер2","Призраки","Кружок","Атомы","Спираль","Ромбы 3D","Кометы","Корона","Туманность");
    private final SliderSetting particleCount = new SliderSetting("Частицы", 30.0, 12.0, 60.0, 1.0);
    private final SliderSetting particleSize = new SliderSetting("Размер частиц", 1.0, 0.5, 2.0, 0.05);
    private final SliderSetting particleSpeed = new SliderSetting("Скорость частиц", 1.0, 0.4, 2.5, 0.1);

    private final float[] SCALE_CACHE = new float[101];
    private final EaseInOutQuad animation = new EaseInOutQuad(800, 1);
    private Entity lastTarget = null;
    private double scale = 0.0D;

    private Entity lastHitTarget = null;
    private long lastHitAtMs = 0L;
    private static final long LAST_HIT_TIMEOUT_MS = 1250L;

    private static final long HIT_ANIM_MS = 420L;
    private static final long DEATH_ANIM_MS = 950L;
    private Entity deathTarget = null;
    private long deathStartAtMs = 0L;
    private double deathX = 0.0;
    private double deathY = 0.0;
    private double deathZ = 0.0;
    private float deathWidth = 0.0f;
    private float deathHeight = 0.0f;

    private boolean isValidTarget(Entity e) {
        if (e == null || mc == null || mc.player == null) return false;
        if (e == mc.player) return false;
        // Только живые существа: падающий гравий/песок, предметы, стрелы и стойки — не цели
        if (!(e instanceof net.minecraft.entity.LivingEntity)) return false;
        if (e instanceof net.minecraft.entity.decoration.ArmorStandEntity) return false;
        if (!e.isAlive()) return false;
        return !e.isRemoved();
    }

    private boolean isValidAuraTarget(Entity e) {
        return isValidTarget(e);
    }

    private boolean isValidHitTarget(Entity e) {
        return isValidTarget(e);
    }
    public TargetESP() {
        addSettings(mode, particleCount, particleSize, particleSpeed);
        for (int i = 0; i <= 100; i++) SCALE_CACHE[i] = Math.max(0.28f * (i / 100f), 0.2f);
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventAttack attackEvent) {
            if (mc != null && mc.player != null && attackEvent.getAttacker() == mc.player) {
                Entity t = attackEvent.getTarget();
                if (isValidTarget(t)) {
                    lastHitTarget = t;
                    lastHitAtMs = System.currentTimeMillis();
                }
            }
            return;
        }

        if (!(event instanceof EventRender3D renderEvent)) return;
        long now = System.currentTimeMillis();
        Entity currentTarget = resolveTarget();

        if (currentTarget != null) {
            animation.setDirection(net.minecraft.util.math.Direction.AxisDirection.POSITIVE);
            deathTarget = null;
        } else {
            if (lastTarget != null && !lastTarget.isAlive()) {
                if (deathTarget == null || !deathTarget.equals(lastTarget)) {
                    deathTarget = lastTarget;
                    deathStartAtMs = now;
                    deathX = lastTarget.getX();
                    deathY = lastTarget.getY();
                    deathZ = lastTarget.getZ();
                    deathWidth = lastTarget.getWidth();
                    deathHeight = lastTarget.getHeight();
                    animation.setDirection(net.minecraft.util.math.Direction.AxisDirection.POSITIVE);
                }
            }
            if (deathTarget == null) {
                animation.setDirection(net.minecraft.util.math.Direction.AxisDirection.NEGATIVE);
            }
        }

        updateLife(currentTarget, now);

        Entity renderTarget = currentTarget;
        if (renderTarget == null && deathTarget != null) {
            long dt = now - deathStartAtMs;
            if (dt <= DEATH_ANIM_MS) {
                renderTarget = deathTarget;
            } else {
                deathTarget = null;
                lastTarget = null;
                return;
            }
        }

        if (renderTarget == null && lastTarget != null && lifeA() > 0.01) {
            renderTarget = lastTarget;
        }

        if (renderTarget == null) {
            lastTarget = currentTarget;
            return;
        }

        lastTarget = renderTarget;

        if (renderTarget != null) {
            if (mode.is("Сферы")) {
                renderOrbs(renderTarget, renderEvent.getDeltatick().getTickDelta(true));
            } else if (mode.is("Маркер") || mode.is("Маркер2")) {
                render(renderTarget);
            } else if (mode.is("Призраки")) {
                renderGhosts(14, 8, 1.8f, 3f, renderTarget);
            } else if (mode.is("Кружок")) {
                cicle(renderTarget, renderEvent.getMatrixStack(), renderEvent.getDeltatick().getTickDelta(true));
            } else if (mode.is("Атомы")) {
                atoms(renderTarget, renderEvent.getMatrixStack(), renderEvent.getDeltatick().getTickDelta(true));
            } else if (mode.is("Спираль")) {
                spiral(renderTarget, renderEvent.getMatrixStack(), renderEvent.getDeltatick().getTickDelta(true));
            } else if (mode.is("Ромбы 3D")) {
                rhombus3d(renderTarget, renderEvent.getMatrixStack(), renderEvent.getDeltatick().getTickDelta(true));
            } else if (mode.is("Кометы")) {
                renderComets(renderTarget, renderEvent.getDeltatick().getTickDelta(true));
            } else if (mode.is("Корона")) {
                renderCrown(renderTarget, renderEvent.getDeltatick().getTickDelta(true));
            } else if (mode.is("Туманность")) {
                renderNebula(renderTarget, renderEvent.getDeltatick().getTickDelta(true));
            }
        }
    }

    // ===================================================================== жизненный цикл цели
    private enum Life {NONE, IN, HOLD, LEAVE, DEATH}

    private Life life = Life.NONE;
    private long lifeStart = 0L;
    private Entity lifeEntity = null;
    private static final long IN_MS = 480L, LEAVE_MS = 380L;

    /** Появление при наведении, отдельная анимация смерти и отдельная — когда просто отвёл прицел. */
    private void updateLife(Entity current, long now) {
        if (current != null) {
            if (life == Life.NONE || life == Life.DEATH || lifeEntity != current) {
                life = Life.IN;
                lifeStart = now;
            } else if (life == Life.LEAVE) {
                // вернулись к той же цели — продолжаем появление с текущей прозрачности
                float a = (float) lifeA();
                life = Life.IN;
                lifeStart = now - (long) (a * IN_MS * 0.6f);
            } else if (life == Life.IN && now - lifeStart >= IN_MS) {
                life = Life.HOLD;
            }
            lifeEntity = current;
            return;
        }
        if (deathTarget != null && life != Life.DEATH && (now - deathStartAtMs) < DEATH_ANIM_MS) {
            life = Life.DEATH;
            lifeStart = deathStartAtMs;
            return;
        }
        if (life == Life.IN || life == Life.HOLD) {
            life = Life.LEAVE;
            lifeStart = now;
        } else if (life == Life.LEAVE && now - lifeStart > LEAVE_MS) {
            life = Life.NONE;
        } else if (life == Life.DEATH && now - lifeStart > DEATH_ANIM_MS) {
            life = Life.NONE;
        }
    }

    private float lifeP(long dur) {
        return MathHelper.clamp((System.currentTimeMillis() - lifeStart) / (float) dur, 0f, 1f);
    }

    /** Общая прозрачность всех режимов. */
    private double lifeA() {
        switch (life) {
            case IN:
                return 1f - (float) Math.pow(1f - lifeP(IN_MS), 3);
            case HOLD:
                return 1f;
            case LEAVE:
                return 1f - lifeP(LEAVE_MS);
            case DEATH: {
                float p = lifeP(DEATH_ANIM_MS);
                return 1f - p * p;
            }
            default:
                return 0f;
        }
    }

    /** Множитель радиуса: из центра с пружинкой / сжатие при уходе / разлёт при смерти. */
    private float lifeRadius() {
        switch (life) {
            case IN: {
                float t = lifeP(IN_MS) - 1f;
                return 0.25f + 0.75f * (1f + 2.70158f * t * t * t + 1.70158f * t * t);
            }
            case LEAVE:
                return 1f - 0.65f * lifeP(LEAVE_MS);
            case DEATH:
                return 1f + 1.8f * (1f - (float) Math.pow(1f - lifeP(DEATH_ANIM_MS), 3));
            default:
                return 1f;
        }
    }

    /** Режим "Сферы": три наклонные орбиты светящихся шаров со шлейфами вокруг цели. Всё рисуется процедурно. */
    private void renderOrbs(Entity target, float tickDelta) {
        Camera camera = mc.gameRenderer.getCamera();
        if (camera == null) return;
        float a = (float) lifeA();
        if (a <= 0.01f) return;

        Vec3d cam = camera.getPos();
        boolean dying = life == Life.DEATH;
        double cx = (dying ? deathX : MathHelper.lerp(tickDelta, target.lastRenderX, target.getX())) - cam.x;
        double cy = (dying ? deathY : MathHelper.lerp(tickDelta, target.lastRenderY, target.getY())) - cam.y;
        double cz = (dying ? deathZ : MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ())) - cam.z;
        float w = dying ? deathWidth : target.getWidth();
        float h = dying ? deathHeight : target.getHeight();
        float deathP = dying ? lifeP(DEATH_ANIM_MS) : 0f;

        float time = (System.currentTimeMillis() % 1_000_000L) / 1000f * particleSpeed.get().floatValue();
        float baseR = Math.max(0.55f, w * 1.15f) * lifeRadius();
        double midY = cy + h * 0.55f + deathP * 0.9f;
        float hit = dying ? 0f : RayTraceUtil.getHitProgress(target);
        float size = particleSize.get().floatValue();
        int orbsPerRing = MathHelper.clamp(particleCount.get().intValue() / 10, 2, 6);
        int tailLen = 12;
        double[][] trail = new double[tailLen][3];

        ProcFx.begin(camera, !dying && mc.player.canSee(target));

        // мягкое ядро в центре
        ProcFx.glow(cx, midY, cz, 0.85f * size * (1f + deathP), applyOpacity(col(60), 0.16f * a));

        for (int ring = 0; ring < 3; ring++) {
            float tilt = (float) Math.toRadians(ring * 60f + 15f);
            float spin = (float) Math.toRadians(ring * 47f);
            float dir = ring % 2 == 0 ? 1f : -1f;
            float speed = 1.15f + ring * 0.22f;
            float ringR = baseR * (1f - ring * 0.08f);
            for (int k = 0; k < orbsPerRing; k++) {
                float phase = (float) (k * Math.PI * 2 / orbsPerRing) + ring * 0.7f;
                int base = col(ring * 90 + k * 35);
                if (hit > 0f) base = ColorUtil.interpolateColor(base, 0xFFFF4040, Math.min(1f, hit)) | 0xFF000000;
                for (int tail = 0; tail < tailLen; tail++) {
                    float ang = time * speed * dir + phase - tail * 0.075f * dir;
                    double px = Math.cos(ang) * ringR, pz = Math.sin(ang) * ringR;
                    double y1 = -pz * Math.sin(tilt);
                    double z1 = pz * Math.cos(tilt);
                    trail[tail][0] = cx + px * Math.cos(spin) + z1 * Math.sin(spin);
                    trail[tail][1] = midY + y1;
                    trail[tail][2] = cz - px * Math.sin(spin) + z1 * Math.cos(spin);
                }
                float s = size * (1f - deathP * 0.5f);
                ProcFx.ribbon(trail, tailLen, 0.045f * s, 0.003f, applyOpacity(base, 0.55f * a), applyOpacity(base, 0f));
                ProcFx.orb(trail[0][0], trail[0][1], trail[0][2], 0.30f * s, applyOpacity(base, a));
            }
        }

        // смерть: расходящаяся ударная волна у ног
        if (dying) {
            float waveR = Math.max(0.55f, w) * (0.6f + 3.2f * deathP);
            int pts = 36;
            for (int i = 0; i < pts; i++) {
                double ang = i * Math.PI * 2 / pts + deathP;
                ProcFx.glow(cx + Math.cos(ang) * waveR, cy + 0.1 + deathP * 0.4, cz + Math.sin(ang) * waveR,
                        0.22f * size, applyOpacity(col(i * 10), (1f - deathP) * 0.85f));
            }
        }

        ProcFx.end();
    }

    private static int col(float index) {
        return ColorUtil.getColorStyle(index) | 0xFF000000;
    }

    private void rhombus3d(Entity target, MatrixStack matrices, float tickDelta) {
        if (mc == null || mc.player == null || mc.gameRenderer == null) return;
        Camera camera = mc.gameRenderer.getCamera();
        if (camera == null) return;

        long now = System.currentTimeMillis();

        float anim = (float) lifeA();
        if (anim <= 0.01f) return;

        boolean death = deathTarget != null && deathTarget.equals(target);
        float deathT = 0f;
        if (death) {
            deathT = MathHelper.clamp((now - deathStartAtMs) / (float) DEATH_ANIM_MS, 0f, 1f);
        }

        Vec3d camPos = camera.getPos();
        double worldX;
        double worldY;
        double worldZ;
        float width;
        float height;

        if (death) {
            worldX = deathX;
            worldY = deathY;
            worldZ = deathZ;
            width = Math.max(0.1f, deathWidth);
            height = Math.max(0.1f, deathHeight);
        } else {
            worldX = MathHelper.lerp(tickDelta, target.lastRenderX, target.getX());
            worldY = MathHelper.lerp(tickDelta, target.lastRenderY, target.getY());
            worldZ = MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ());
            width = target.getWidth();
            height = target.getHeight();
        }

        double x = worldX - camPos.x;
        double y = worldY - camPos.y;
        double z = worldZ - camPos.z;

        boolean canSee = !death && mc.player.canSee(target);

        float pitch = camera.getPitch();
        float yaw = camera.getYaw();

        float baseRadius = Math.max(0.45f, width * 1.05f);
        float time = (System.currentTimeMillis() % 100000L) / 1000.0f;

        float hit = 0f;
        if (lastHitTarget != null && lastHitTarget.equals(target)) {
            long dt = now - lastHitAtMs;
            if (dt >= 0L && dt <= HIT_ANIM_MS) {
                hit = 1f - (dt / (float) HIT_ANIM_MS);
            }
        }
        hit = hit * hit * (3f - 2f * hit);

        float deathEase = deathT * deathT * (3f - 2f * deathT);
        float chainBlend = death ? MathHelper.clamp(deathT / 0.35f, 0f, 1f) : 0f;
        chainBlend = chainBlend * chainBlend * (3f - 2f * chainBlend);
        float deathAlphaMul = death ? (1f - MathHelper.clamp((deathT - 0.70f) / 0.30f, 0f, 1f)) : 1f;

        // мягкое процедурное свечение вокруг каждого ромба
        ProcFx.begin(camera, canSee);

        float radiusMul = 1f + 0.12f * hit;
        if (death) {
            radiusMul *= (1f - 0.65f * chainBlend);
            radiusMul *= (1f - 0.25f * deathEase);
        }

        float baseSizeMul = 1.26f;
        float sizeMul = baseSizeMul * (1f + 0.30f * hit) * (1f - 0.18f * deathEase);

        int rings = 3;
        int perRing = 8;
        int ringCount = rings * perRing;
        int cloud = 2;
        int total = ringCount + cloud;

        for (int idx = 0; idx < total; idx++) {
            boolean isCloud = idx >= ringCount;

            double ox, oy, oz;
            float t;

            if (!isCloud) {
                int r = idx / perRing;
                int i = idx % perRing;
                float ringT = rings <= 1 ? 0.5f : r / (float) (rings - 1);
                float ringY = 0.18f + ringT * 0.80f;
                float ringRadius = baseRadius * (0.84f + 0.22f * ringT) * radiusMul;
                float ringSpin = (r % 2 == 0 ? 1f : -1f);

                t = idx / (float) Math.max(1, (ringCount - 1));
                float baseAng = time * (0.90f + 0.22f * r) * ringSpin + (i / (float) perRing) * (float) (Math.PI * 2.0);

                float radialJitter = 0.07f * (float) Math.sin(time * (1.7f + 0.2f * r) + i * 0.9f);
                float rr = ringRadius * (1.0f + radialJitter);

                ox = x + Math.cos(baseAng) * rr;
                oz = z + Math.sin(baseAng) * rr;
                oy = y + height * ringY + Math.sin(time * 2.2f + i * 0.7f + r) * (0.09f + 0.10f * hit);
            } else {
                int ci = idx - ringCount;
                float seed = ci * 0.77f;
                t = (ringCount + ci) / (float) Math.max(1, (total - 1));

                float baseAng = seed * 6.2831853f + time * (0.55f + 0.35f * (float) Math.sin(seed)) * (ci % 2 == 0 ? 1f : -1f);
                float rr = baseRadius * (0.45f + 0.45f * (0.5f + 0.5f * (float) Math.sin(seed * 3.1f))) * radiusMul;
                float yy = 0.15f + 0.80f * (0.5f + 0.5f * (float) Math.sin(seed * 2.3f));

                ox = x + Math.cos(baseAng) * rr;
                oz = z + Math.sin(baseAng) * rr;
                oy = y + height * yy + Math.sin(time * 2.6f + seed * 5.0f) * 0.12f;
            }

            double cx = ox;
            double cy = oy;
            double cz = oz;

            if (death) {
                float twist = 3.0f;
                float angC = time * 1.35f + t * (float) (Math.PI * 2.0 * twist);
                float rrC = baseRadius * 0.78f * radiusMul;
                float y0 = 0.12f + 0.76f * t;

                float cyf = (float) (y + height * y0);
                float centerY = (float) (y + height * 0.45f);
                cyf = MathHelper.lerp(deathEase * 0.55f, cyf, centerY);

                double tx = x + Math.cos(angC) * rrC;
                double tz = z + Math.sin(angC) * rrC;
                double ty = cyf + Math.sin(time * 3.0f + t * 10f) * (0.02f * (1f - deathEase));

                cx = MathHelper.lerp(chainBlend, ox, tx);
                cy = MathHelper.lerp(chainBlend, oy, ty);
                cz = MathHelper.lerp(chainBlend, oz, tz);
            }

            int baseColor = col((t * 360f + time * 25f) % 360f);
            float a = (0.24f + 0.24f * (1f - Math.abs(0.5f - t) * 2f)) * anim;
            a *= (1f + 0.55f * hit);
            a *= deathAlphaMul;

            float breathe = 0.86f + 0.14f * (float) Math.sin(time * 1.35f + t * 10.0f);
            float size = 0.26f * anim * sizeMul * breathe * (0.78f + 0.22f * (float) Math.sin(time * 3.0f + t * 6.0f));
            if (isCloud) size *= 0.88f;
            if (death) size *= (1f - 0.15f * deathEase);

            ProcFx.glow(cx, cy, cz, size * 2.1f, applyOpacity(baseColor, a * (0.35f + 0.3f * hit)));
            ProcFx.glow(cx, cy, cz, size * 0.9f, applyOpacity(baseColor, a));
        }

        ProcFx.end();

        RenderUtil.enableRender(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
        RenderSystem.disableCull();
        if (canSee) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
        } else {
            RenderSystem.disableDepthTest();
        }

        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        BufferBuilder solidBuf = IMinecraft.tessellator().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
        Matrix4f matrix = matrices.peek().getPositionMatrix();

        for (int idx = 0; idx < total; idx++) {
            boolean isCloud = idx >= ringCount;

            double ox, oy, oz;
            float t;
            float zRot;

            if (!isCloud) {
                int r = idx / perRing;
                int i = idx % perRing;
                float ringT = rings <= 1 ? 0.5f : r / (float) (rings - 1);
                float ringY = 0.18f + ringT * 0.80f;
                float ringRadius = baseRadius * (0.84f + 0.22f * ringT) * radiusMul;
                float ringSpin = (r % 2 == 0 ? 1f : -1f);

                t = idx / (float) Math.max(1, (ringCount - 1));
                float baseAng = time * (0.90f + 0.22f * r) * ringSpin + (i / (float) perRing) * (float) (Math.PI * 2.0);

                float radialJitter = 0.07f * (float) Math.sin(time * (1.7f + 0.2f * r) + i * 0.9f);
                float rr = ringRadius * (1.0f + radialJitter);

                ox = x + Math.cos(baseAng) * rr;
                oz = z + Math.sin(baseAng) * rr;
                oy = y + height * ringY + Math.sin(time * 2.2f + i * 0.7f + r) * (0.09f + 0.10f * hit);

                zRot = time * (140f + 35f * r) + i * (360f / perRing);
            } else {
                int ci = idx - ringCount;
                float seed = ci * 0.77f;
                t = (ringCount + ci) / (float) Math.max(1, (total - 1));

                float baseAng = seed * 6.2831853f + time * (0.55f + 0.35f * (float) Math.sin(seed)) * (ci % 2 == 0 ? 1f : -1f);
                float rr = baseRadius * (0.45f + 0.45f * (0.5f + 0.5f * (float) Math.sin(seed * 3.1f))) * radiusMul;
                float yy = 0.15f + 0.80f * (0.5f + 0.5f * (float) Math.sin(seed * 2.3f));

                ox = x + Math.cos(baseAng) * rr;
                oz = z + Math.sin(baseAng) * rr;
                oy = y + height * yy + Math.sin(time * 2.6f + seed * 5.0f) * 0.12f;

                zRot = time * (170f + 70f * (float) Math.sin(seed)) + ci * 35f;
            }

            double cx = ox;
            double cy = oy;
            double cz = oz;

            if (death) {
                float twist = 3.0f;
                float angC = time * 1.35f + t * (float) (Math.PI * 2.0 * twist);
                float rrC = baseRadius * 0.78f * radiusMul;
                float y0 = 0.12f + 0.76f * t;

                float cyf = (float) (y + height * y0);
                float centerY = (float) (y + height * 0.45f);
                cyf = MathHelper.lerp(deathEase * 0.55f, cyf, centerY);

                double tx = x + Math.cos(angC) * rrC;
                double tz = z + Math.sin(angC) * rrC;
                double ty = cyf + Math.sin(time * 3.0f + t * 10f) * (0.02f * (1f - deathEase));

                cx = MathHelper.lerp(chainBlend, ox, tx);
                cy = MathHelper.lerp(chainBlend, oy, ty);
                cz = MathHelper.lerp(chainBlend, oz, tz);
            }

            int baseColor = ColorUtil.getColorStyle((int) ((t * 360f + time * 25f) % 360f));
            float a = (0.22f + 0.30f * (1f - Math.abs(0.5f - t) * 2f)) * anim;
            a *= (1f + 0.55f * hit);
            a *= deathAlphaMul;

            float breathe = 0.86f + 0.14f * (float) Math.sin(time * 1.35f + t * 10.0f);
            float dSize = 0.18f * anim * sizeMul * breathe * (0.88f + 0.12f * (float) Math.sin(time * 2.0f + t * 6.0f));
            if (isCloud) dSize *= 0.80f;
            if (death) dSize *= (1f - 0.25f * deathEase);

            float rotY = (float) Math.toRadians(zRot) + time * 0.55f + idx * 0.21f;
            float rotX = time * 0.40f + idx * 0.17f;

            int c = applyOpacity(baseColor, a);
            addDiamond(solidBuf, matrix, cx, cy, cz, dSize, 1.55f, rotY, rotX, c);
        }
        RenderUtil.render3D.endBuilding(solidBuf);

        if (canSee) {
            RenderSystem.depthMask(true);
            RenderSystem.disableDepthTest();
        } else {
            RenderSystem.enableDepthTest();
        }
        RenderSystem.disableBlend();
    }

    private static Vec3d rotateOffset(Vec3d v, float rotY, float rotX) {
        double cosY = Math.cos(rotY);
        double sinY = Math.sin(rotY);
        double x1 = v.x * cosY + v.z * sinY;
        double z1 = -v.x * sinY + v.z * cosY;

        double cosX = Math.cos(rotX);
        double sinX = Math.sin(rotX);
        double y2 = v.y * cosX - z1 * sinX;
        double z2 = v.y * sinX + z1 * cosX;

        return new Vec3d(x1, y2, z2);
    }

    private static void addOctahedron(BufferBuilder buffer, Matrix4f matrix, double cx, double cy, double cz, float size, float rotY, float rotX, int color) {
        Vec3d top = rotateOffset(new Vec3d(0, size, 0), rotY, rotX);
        Vec3d bottom = rotateOffset(new Vec3d(0, -size, 0), rotY, rotX);

        Vec3d e = rotateOffset(new Vec3d(size, 0, 0), rotY, rotX);
        Vec3d w = rotateOffset(new Vec3d(-size, 0, 0), rotY, rotX);
        Vec3d s = rotateOffset(new Vec3d(0, 0, size), rotY, rotX);
        Vec3d n = rotateOffset(new Vec3d(0, 0, -size), rotY, rotX);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);
    }

    private static void addDiamond(BufferBuilder buffer, Matrix4f matrix, double cx, double cy, double cz, float size, float stretch, float rotY, float rotX, int color) {
        float ySize = size * stretch;
        float zSize = size * 0.62f;

        Vec3d top = rotateOffset(new Vec3d(0, ySize, 0), rotY, rotX);
        Vec3d bottom = rotateOffset(new Vec3d(0, -ySize, 0), rotY, rotX);

        Vec3d e = rotateOffset(new Vec3d(size, 0, 0), rotY, rotX);
        Vec3d w = rotateOffset(new Vec3d(-size, 0, 0), rotY, rotX);
        Vec3d s = rotateOffset(new Vec3d(0, 0, zSize), rotY, rotX);
        Vec3d n = rotateOffset(new Vec3d(0, 0, -zSize), rotY, rotX);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);

        vertex(buffer, matrix, cx + top.x, cy + top.y, cz + top.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);
        vertex(buffer, matrix, cx + s.x, cy + s.y, cz + s.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);
        vertex(buffer, matrix, cx + w.x, cy + w.y, cz + w.z, color);

        vertex(buffer, matrix, cx + bottom.x, cy + bottom.y, cz + bottom.z, color);
        vertex(buffer, matrix, cx + e.x, cy + e.y, cz + e.z, color);
        vertex(buffer, matrix, cx + n.x, cy + n.y, cz + n.z, color);
    }

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, double x, double y, double z, int color) {
        buffer.vertex(matrix, (float) x, (float) y, (float) z).color(color);
    }

    private void spiral(Entity target, MatrixStack matrices, float tickDelta) {
        if (mc == null || mc.player == null || mc.gameRenderer == null) return;
        Camera camera = mc.gameRenderer.getCamera();
        if (camera == null) return;

        float anim = (float) lifeA();
        if (anim <= 0.01f) return;

        Vec3d camPos = camera.getPos();
        double x = MathHelper.lerp(tickDelta, target.lastRenderX, target.getX()) - camPos.x;
        double y = MathHelper.lerp(tickDelta, target.lastRenderY, target.getY()) - camPos.y;
        double z = MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ()) - camPos.z;

        float height = target.getHeight();
        float radius = Math.max(0.35f, target.getWidth() * 0.90f) * lifeRadius();
        float time = (System.currentTimeMillis() % 100000L) / 1000.0f * particleSpeed.get().floatValue();
        float size = particleSize.get().floatValue();
        int seg = 64;
        int loops = 3;

        ProcFx.begin(camera, life != Life.DEATH && mc.player.canSee(target));

        // две закрученные нити-ленты
        for (int strand = 0; strand < 2; strand++) {
            double[][] pts = new double[seg + 1][3];
            float off = strand * (float) Math.PI;
            for (int i = 0; i <= seg; i++) {
                float t = i / (float) seg;
                float ang = time * 3.2f + off + t * (float) (Math.PI * 2.0 * loops);
                pts[i][0] = x + Math.cos(ang) * radius;
                pts[i][1] = y + t * height + Math.sin(time * 4.0f + t * 8.0f) * 0.03f;
                pts[i][2] = z + Math.sin(ang) * radius;
            }
            int c = col(strand * 180);
            ProcFx.ribbon(pts, seg + 1, 0.035f * size, 0.008f * size, applyOpacity(c, 0.85f * anim), applyOpacity(col(strand * 180 + 120), 0.15f * anim));
            // бусины-огоньки вдоль нити
            for (int i = 0; i <= seg; i += 8) {
                float t = i / (float) seg;
                float pulse = 0.65f + 0.35f * (float) Math.sin(time * 2.2f + t * 6.0f);
                ProcFx.orb(pts[i][0], pts[i][1], pts[i][2], 0.16f * size * pulse,
                        applyOpacity(col(360f * t + strand * 90), (0.25f + 0.75f * (1f - t)) * anim));
            }
        }

        ProcFx.end();
    }

    private void renderComets(Entity target, float tickDelta) {
        Camera camera = mc.gameRenderer == null ? null : mc.gameRenderer.getCamera();
        if (camera == null || mc.player == null) return;

        float animationOutput = (float) lifeA();
        if (animationOutput <= 0.01f) return;

        Vec3d cameraPos = camera.getPos();
        double x = MathHelper.lerp(tickDelta, target.lastRenderX, target.getX()) - cameraPos.x;
        double y = MathHelper.lerp(tickDelta, target.lastRenderY, target.getY()) - cameraPos.y;
        double z = MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ()) - cameraPos.z;
        float time = (System.currentTimeMillis() % 100000L) / 1000.0f * particleSpeed.get().floatValue();
        int tailLength = Math.max(8, particleCount.get().intValue() / 2);
        float radius = Math.max(0.65f, target.getWidth() * 1.35f) * lifeRadius();
        float height = Math.max(0.8f, target.getHeight());
        float size = particleSize.get().floatValue() * animationOutput;
        double[][] trail = new double[tailLength][3];

        ProcFx.begin(camera, life != Life.DEATH && mc.player.canSee(target));

        for (int comet = 0; comet < 3; comet++) {
            float phase = comet * ((float) Math.PI * 2.0f / 3.0f);
            for (int tail = 0; tail < tailLength; tail++) {
                float progress = tail / (float) tailLength;
                float angle = time * 2.6f + phase - progress * 1.6f;
                float orbitRadius = radius * (1.0f + progress * 0.18f);
                trail[tail][0] = x + Math.cos(angle) * orbitRadius;
                trail[tail][2] = z + Math.sin(angle) * orbitRadius;
                trail[tail][1] = y + height * (0.48f + 0.28f * Math.sin(angle * 1.7f + phase))
                        + Math.sin(time * 4.0f + progress * 8.0f) * 0.08f;
            }
            int head = col(comet * 120);
            int tailC = col(comet * 120 + 120);
            ProcFx.ribbon(trail, tailLength, 0.10f * size, 0.004f, applyOpacity(head, 0.75f * animationOutput), applyOpacity(tailC, 0f));
            ProcFx.ribbon(trail, Math.max(2, tailLength / 2), 0.035f * size, 0.002f, applyOpacity(0xFFFFFFFF, 0.55f * animationOutput), applyOpacity(head, 0f));
            ProcFx.orb(trail[0][0], trail[0][1], trail[0][2], 0.32f * size, applyOpacity(head, animationOutput));
            // искры, отлетающие от хвоста
            for (int s = 0; s < 4; s++) {
                float sp = ((time * 1.7f + s * 0.25f + comet * 0.13f) % 1f);
                int ti = Math.min(tailLength - 1, (int) (sp * tailLength));
                double drift = sp * 0.25;
                ProcFx.glow(trail[ti][0], trail[ti][1] - drift + Math.sin(s * 3.1 + time) * 0.05, trail[ti][2],
                        0.07f * size, applyOpacity(head, (1f - sp) * 0.8f * animationOutput));
            }
        }

        ProcFx.end();
    }

    private void renderCrown(Entity target, float tickDelta) {
        Camera camera = mc.gameRenderer == null ? null : mc.gameRenderer.getCamera();
        if (camera == null || mc.player == null) return;

        float animationOutput = (float) lifeA();
        if (animationOutput <= 0.01f) return;

        Vec3d cameraPos = camera.getPos();
        double x = MathHelper.lerp(tickDelta, target.lastRenderX, target.getX()) - cameraPos.x;
        double y = MathHelper.lerp(tickDelta, target.lastRenderY, target.getY()) - cameraPos.y;
        double z = MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ()) - cameraPos.z;
        float time = (System.currentTimeMillis() % 100000L) / 1000.0f * particleSpeed.get().floatValue();
        int sparks = Math.max(10, particleCount.get().intValue() / 2);
        float radius = Math.max(0.55f, target.getWidth() * 1.05f) * lifeRadius();
        float headY = target.getHeight() + 0.10f;
        float size = particleSize.get().floatValue() * animationOutput;

        ProcFx.begin(camera, life != Life.DEATH && mc.player.canSee(target));

        // обод короны — замкнутая лента
        int seg = 48;
        double[][] rim = new double[seg + 1][3];
        for (int i = 0; i <= seg; i++) {
            float a = time * 1.9f + i / (float) seg * (float) (Math.PI * 2.0);
            rim[i][0] = x + Math.cos(a) * radius;
            rim[i][1] = y + headY + Math.sin(a * 5f + time * 2f) * 0.025f;
            rim[i][2] = z + Math.sin(a) * radius;
        }
        ProcFx.ribbon(rim, seg + 1, 0.022f * size, 0.022f * size, applyOpacity(col(55), 0.7f * animationOutput), applyOpacity(col(215), 0.7f * animationOutput));

        // зубцы короны: вертикальные лучи с огоньком на конце
        for (int i = 0; i < sparks; i++) {
            float progress = i / (float) sparks;
            float angle = time * 1.9f + progress * (float) (Math.PI * 2.0);
            double px = x + Math.cos(angle) * radius;
            double pz = z + Math.sin(angle) * radius;
            double baseY = y + headY;
            double tipY = baseY + 0.08 + Math.abs(Math.sin(angle * 2.0f + time)) * 0.23f;
            float pulse = 0.75f + 0.25f * (float) Math.sin(time * 4.0f + progress * 10.0f);
            int c = col(55.0f + progress * 160.0f);
            ProcFx.line(px, baseY, pz, px, tipY, pz, 0.012f * size, applyOpacity(c, 0.6f * animationOutput), applyOpacity(c, 0.05f));
            ProcFx.orb(px, tipY, pz, 0.15f * size * pulse, applyOpacity(c, 0.95f * animationOutput));
        }

        // парящие самоцветы над головой
        for (int i = 0; i < 4; i++) {
            float phase = time * 1.25f + i * ((float) Math.PI / 2.0f);
            double px = x + Math.cos(phase) * radius * 0.55f;
            double pz = z + Math.sin(phase) * radius * 0.55f;
            double py = y + headY + 0.30f + Math.sin(time * 2.8f + i) * 0.14f;
            ProcFx.orb(px, py, pz, 0.22f * size, applyOpacity(col(180.0f + i * 45.0f), animationOutput));
        }

        ProcFx.end();
    }

    private void renderNebula(Entity target, float tickDelta) {
        Camera camera = mc.gameRenderer == null ? null : mc.gameRenderer.getCamera();
        if (camera == null || mc.player == null) return;

        float animationOutput = (float) lifeA();
        if (animationOutput <= 0.01f) return;

        Vec3d cameraPos = camera.getPos();
        double x = MathHelper.lerp(tickDelta, target.lastRenderX, target.getX()) - cameraPos.x;
        double y = MathHelper.lerp(tickDelta, target.lastRenderY, target.getY()) - cameraPos.y;
        double z = MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ()) - cameraPos.z;
        float time = (System.currentTimeMillis() % 100000L) / 1000.0f * particleSpeed.get().floatValue();
        int particlesPerOrbit = Math.max(8, particleCount.get().intValue() / 2);
        float radius = Math.max(0.7f, target.getWidth() * 1.45f) * lifeRadius();
        float height = Math.max(0.9f, target.getHeight());
        float size = particleSize.get().floatValue() * animationOutput;

        ProcFx.begin(camera, life != Life.DEATH && mc.player.canSee(target));

        // облака газа: большие мягкие пятна
        for (int i = 0; i < 6; i++) {
            float a = time * 0.45f * (i % 2 == 0 ? 1 : -1) + i * 1.05f;
            float rr = radius * (0.55f + 0.25f * (float) Math.sin(time * 0.7f + i));
            double py = y + height * (0.25f + 0.12f * i);
            ProcFx.glow(x + Math.cos(a) * rr, py, z + Math.sin(a) * rr, 0.75f * size,
                    applyOpacity(col(i * 60 + time * 20), 0.13f * animationOutput));
        }

        // звёзды на двух орбитах
        for (int orbit = 0; orbit < 2; orbit++) {
            float direction = orbit == 0 ? 1.0f : -1.0f;
            for (int i = 0; i < particlesPerOrbit; i++) {
                float progress = i / (float) particlesPerOrbit;
                float angle = direction * time * 1.65f + progress * (float) (Math.PI * 2.0);
                double px = x + Math.cos(angle) * radius;
                double pz = z + Math.sin(angle) * radius;
                double py = y + height * 0.5f + Math.sin(angle * 1.7f + orbit * 1.4f) * height * 0.34f;
                float wave = 0.70f + 0.30f * (float) Math.sin(time * 3.0f + progress * 12.0f + orbit);
                int c = col(orbit * 180.0f + progress * 220.0f);
                ProcFx.orb(px, py, pz, 0.14f * size * wave, applyOpacity(c, animationOutput * (0.58f + 0.38f * wave)));
                // мерцающий лучик-крестик у ярких звёзд
                if (wave > 0.9f) {
                    float l = 0.12f * size * (wave - 0.9f) * 10f;
                    ProcFx.line(px - l, py, pz, px + l, py, pz, 0.006f, applyOpacity(0xFFFFFFFF, 0.6f * animationOutput), applyOpacity(0xFFFFFFFF, 0.6f * animationOutput));
                    ProcFx.line(px, py - l, pz, px, py + l, pz, 0.006f, applyOpacity(0xFFFFFFFF, 0.6f * animationOutput), applyOpacity(0xFFFFFFFF, 0.6f * animationOutput));
                }
            }
        }

        ProcFx.end();
    }

    private Entity resolveTarget() {
        long now = System.currentTimeMillis();
        if (lastHitTarget != null) {
            if (!isValidHitTarget(lastHitTarget) || (now - lastHitAtMs) > LAST_HIT_TIMEOUT_MS) {
                lastHitTarget = null;
            } else {
                return lastHitTarget;
            }
        }

        if (mc != null && mc.crosshairTarget != null && mc.crosshairTarget.getType() == net.minecraft.util.hit.HitResult.Type.ENTITY) {
            net.minecraft.util.hit.EntityHitResult ehr = (net.minecraft.util.hit.EntityHitResult) mc.crosshairTarget;
            Entity e = ehr.getEntity();
            if (isValidTarget(e)) return e;
        }
        return null;
    }

    @Override
    public void onDisable() {
        super.onDisable();
    }

    public void renderGhosts(int espLength, int factor, float shaking, float amplitude, Entity target) {
        if (target == null) return;

        Camera camera = mc.gameRenderer.getCamera();
        if (camera == null) return;
        float hitProgress = RayTraceUtil.getHitProgress(target);
        float delta = mc.getRenderTickCounter().getTickDelta(true);
        Vec3d camPos = camera.getPos();
        double tX = interpolate(target.prevX, target.getX(), delta) - camPos.x;
        double tY = interpolate(target.prevY, target.getY(), delta) - camPos.y;
        double tZ = interpolate(target.prevZ, target.getZ(), delta) - camPos.z;
        float age = interpolateFloat(target.age - 1, target.age, delta);
        float ghostAlpha = (float) lifeA();
        if (ghostAlpha <= 0.01f) return;

        ProcFx.begin(camera, life != Life.DEATH && mc.player.canSee(target));
        double[][] pts = new double[espLength + 1][3];

        for (int j = 0; j < 3; j++) {
            for (int i = 0; i <= espLength; i++) {
                double radians = Math.toRadians(((i / 1.5f + age) * factor + j * 120) % (factor * 360));
                double sinQuad = Math.sin(Math.toRadians(age * 2.5f + i * (j + 1)) * amplitude) / shaking;
                // голова призрака — последняя точка, хвост — первая
                int k = espLength - i;
                pts[k][0] = tX + Math.cos(radians) * target.getWidth();
                pts[k][1] = tY + 1 + sinQuad;
                pts[k][2] = tZ + Math.sin(radians) * target.getWidth();
            }
            int head = hitProgress > 0 ? 0xFFFF3030 : col(j * 60);
            int tail = hitProgress > 0 ? 0xFFFF3030 : col(j * 60 + 180);
            ProcFx.ribbon(pts, espLength + 1, 0.11f, 0.01f, applyOpacity(head, 0.55f * ghostAlpha), applyOpacity(tail, 0f));
            for (int k = 0; k <= espLength; k += 2) {
                float offset = 1f - k / (float) espLength;
                ProcFx.glow(pts[k][0], pts[k][1], pts[k][2], SCALE_CACHE[Math.min((int) (offset * 100), 100)] * 1.6f,
                        applyOpacity(k == 0 ? head : tail, offset * 0.6f * ghostAlpha));
            }
            ProcFx.orb(pts[0][0], pts[0][1], pts[0][2], 0.30f, applyOpacity(head, ghostAlpha));
        }

        ProcFx.end();
    }

    private void cicle(Entity target, MatrixStack matrices, float tickDelta) {
        Vec3d camPos = mc.gameRenderer.getCamera().getPos();
        double x = MathHelper.lerp(tickDelta, target.lastRenderX, target.getX()) - camPos.x;
        double z = MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ()) - camPos.z;
        double y = MathHelper.lerp(tickDelta, target.lastRenderY, target.getY()) - camPos.y + Math.min(Math.sin(System.currentTimeMillis() / 400.0) + 0.95, target.getHeight());

        disableDepth();
        RenderUtil.enableRender(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);

        int baseColor = ColorUtil.getColorStyle(360);
        float r = ((baseColor >> 16) & 0xFF) / 255f;
        float g = ((baseColor >> 8) & 0xFF) / 255f;
        float b = (baseColor & 0xFF) / 255f;

        float alpha = (float) lifeA();

        float radius = target.getWidth() * 0.8f;

        for (float i = 0; i <= Math.PI * 2 + (Math.PI * 5 / 100); i += Math.PI * 5 / 100) {
            double vecX = x + radius * Math.cos(i);
            double vecZ = z + radius * Math.sin(i);

            buffer.vertex(matrix, (float) vecX, (float) (y - Math.cos(System.currentTimeMillis() / 400.0) / 2), (float) vecZ).color(r, g, b, 0.01f * alpha);
            buffer.vertex(matrix, (float) vecX, (float) y, (float) vecZ).color(r, g, b, 1f * alpha);
        }

        RenderUtil.render3D.endBuilding(buffer);
        endRender();
    }

    private static void disableDepth() {
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
    }

    private static void endRender() {
        RenderUtil.disableRender();
        RenderSystem.enableDepthTest();
        RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    private void atoms(Entity target, MatrixStack matrices, float tickDelta) {
        if (mc == null || mc.gameRenderer == null || mc.gameRenderer.getCamera() == null) return;

        Camera camera = mc.gameRenderer.getCamera();
        Vec3d camPos = camera.getPos();

        double x = MathHelper.lerp(tickDelta, target.lastRenderX, target.getX()) - camPos.x;
        double y = MathHelper.lerp(tickDelta, target.lastRenderY, target.getY()) - camPos.y;
        double z = MathHelper.lerp(tickDelta, target.lastRenderZ, target.getZ()) - camPos.z;

        float height = target.getHeight();
        float time = (System.currentTimeMillis() % 100000L) / 1000.0f;
        float anim = (float) lifeA();
        if (anim <= 0.01f) return;

        float hitProgress = RayTraceUtil.getHitProgress(target);

        int base1 = ColorUtil.getColorHud(0);
        int base2 = ColorUtil.getColorHud(120);

        int hit1 = ColorUtil.multRed(base1, 0.6f);
        int hit2 = ColorUtil.multRed(base2, 0.6f);

        int color1 = hitProgress > 0 ? hit1 : base1;
        int color2 = hitProgress > 0 ? hit2 : base2;

        Vec3d pos = new Vec3d(x, y, z);
        atomsRender(matrices, pos, height, time, anim, color1, color2);
    }

    private void atomsRender(MatrixStack matrices, Vec3d pos, float height, float time, float anim, int color1, int color2) {
        matrices.push();
        matrices.translate(pos.x, pos.y + height / 2.0, pos.z);

        float scale = 0.7f * anim;
        matrices.scale(scale, scale, scale);

        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);

        float radius = 1.0f;
        int segments = 64;

        for (int ring = 0; ring < 3; ring++) {
            matrices.push();

            float ringOffset = ring * 60.0f;
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(ringOffset));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(time * 60.0f + ring * 120.0f));

            BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.DEBUG_LINE_STRIP, VertexFormats.POSITION_COLOR);
            Matrix4f matrix = matrices.peek().getPositionMatrix();

            for (int i = 0; i <= segments; i++) {
                float angle = (float) (2 * Math.PI * i / segments);
                float px = (float) Math.cos(angle) * radius;
                float pz = (float) Math.sin(angle) * radius;

                float progress = (float) i / segments;
                int segColor = ColorUtil.interpolateColor(color1, color2, progress);
                segColor = ColorUtil.reAlphaInt(segColor, (int) (200 * anim));

                buffer.vertex(matrix, px, 0, pz).color(segColor);
            }
            RenderUtil.render3D.endBuilding(buffer);

            for (int p = 0; p < 6; p++) {
                float pAngle = (float) (2 * Math.PI * p / 6.0) + time * 2.0f;
                float sx = (float) Math.cos(pAngle) * radius;
                float sz = (float) Math.sin(pAngle) * radius;

                matrices.push();
                matrices.translate(sx, 0, sz);

                int pColor = ColorUtil.interpolateColor(color1, color2, (float) p / 6.0f);
                pColor = ColorUtil.reAlphaInt(pColor, (int) (255 * anim));

                drawSmallSphere(matrices, 0.08f, pColor);
                matrices.pop();
            }

            matrices.pop();
        }

        // Плоский светящийся квадрат под атомами убран, чтобы не было лишней плоскости

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        matrices.pop();
    }

    private void drawSmallSphere(MatrixStack matrices, float radius, int color) {
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
        float r = radius;
        buffer.vertex(matrix, -r,  r, 0).color(color);
        buffer.vertex(matrix,  r,  r, 0).color(color);
        buffer.vertex(matrix, -r, -r, 0).color(color);
        buffer.vertex(matrix,  r, -r, 0).color(color);
        RenderUtil.render3D.endBuilding(buffer);
    }

    private void renderGlow(MatrixStack matrices, int color, float strength) {
        if (strength <= 0.01f) return;
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        int glowColor = ColorUtil.reAlphaInt(color, (int) (80 * strength));
        float r = 1.4f;
        BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
        buffer.vertex(matrix, -r, 0, -r).color(glowColor);
        buffer.vertex(matrix, -r, 0,  r).color(glowColor);
        buffer.vertex(matrix,  r, 0, -r).color(glowColor);
        buffer.vertex(matrix,  r, 0,  r).color(glowColor);
        RenderUtil.render3D.endBuilding(buffer);
    }
    private void render(Entity target) {
        Camera camera = mc.gameRenderer.getCamera();
        if (camera == null) return;

        scale = lifeA();
        if (scale == 0.0) return;

        float delta = mc.getRenderTickCounter().getTickDelta(true);
        float hitProgress = RayTraceUtil.getHitProgress(target);
        Vec3d camPos = camera.getPos();
        double tX = interpolate(target.prevX, target.getX(), delta) - camPos.x;
        double tY = interpolate(target.prevY, target.getY(), delta) - camPos.y;
        double tZ = interpolate(target.prevZ, target.getZ(), delta) - camPos.z;
        MatrixStack matrices = setupMatrices(camera, target, delta, tX, tY, tZ);
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        disableDepth();
        RenderUtil.enableRender(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
        if (mode.is("Маркер")) {
            RenderSystem.setShaderTexture(0, ResourceProvider.marker);
        }
        if (mode.is("Маркер2")) {
            RenderSystem.setShaderTexture(0, ResourceProvider.marker2);
        }

        RenderSystem.setShader(ShaderProgramKeys.POSITION_TEX_COLOR);
        float alpha = (float) lifeA();
        int[] baseColors = hitProgress > 0 ? new int[]{Color.RED.getRGB(), ColorUtil.getColorStyle(0), Color.RED.getRGB(), ColorUtil.getColorStyle(270)} : new int[]{ColorUtil.getColorStyle(90), ColorUtil.getColorStyle(0), ColorUtil.getColorStyle(180), ColorUtil.getColorStyle(270)};

        drawQuad(matrix, applyAlphaToColors(baseColors, alpha));
        endRender();
    }

    private MatrixStack setupMatrices(Camera camera, Entity target, float delta, double tX, double tY, double tZ) {
        MatrixStack matrices = new MatrixStack();
        float pitch = camera.getPitch();
        float yaw = camera.getYaw();

        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yaw + 180f));
        matrices.translate(tX, tY + target.getEyeHeight(target.getPose()) / 2f, tZ);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yaw));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch));

        float interpolatedAngle = interpolateFloat(1f, 1f, delta);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(interpolatedAngle));

        float radians = (float) Math.toRadians(System.currentTimeMillis() % 3600 / 5f);
        matrices.multiplyPositionMatrix(new Matrix4f().rotate(radians, 0, 0, 1));
        matrices.translate(-0.75, -0.75, -0.01);
        return matrices;
    }

    private int[] applyAlphaToColors(int[] colors, float alpha) {
        int[] out = new int[colors.length];
        for (int i = 0; i < colors.length; i++) {
            Color color = new Color(colors[i]);
            out[i] = new Color(color.getRed(), color.getGreen(), color.getBlue(), (int) (color.getAlpha() * alpha)).getRGB();
        }
        return out;
    }

    private void drawQuad(Matrix4f matrix, int[] colors) {
        BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        buffer.vertex(matrix,0,1.5f,0).texture(0f,1f).color(colors[0]);
        buffer.vertex(matrix,1.5f,1.5f,0).texture(1f,1f).color(colors[1]);
        buffer.vertex(matrix,1.5f,0,0).texture(1f,0).color(colors[2]);
        buffer.vertex(matrix,0,0,0).texture(0f,0).color(colors[3]);
        RenderUtil.render3D.endBuilding(buffer);
    }
}
