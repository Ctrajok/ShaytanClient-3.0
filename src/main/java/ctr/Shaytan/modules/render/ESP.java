package ctr.Shaytan.modules.render;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.ProcFx;
import ctr.Shaytan.util.render.RenderUtil;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * ESP игроков: видно и тех, кто на виду, и тех, кто за стенами (или только одних из них).
 * Стили: объёмная коробка, 2D-рамка с полоской здоровья, ником и дистанцией, ванильное свечение-контур.
 */
@FunctionAnnotation(name = "ESP", desc = "Подсветка игроков: на виду и сквозь стены, 3D/2D/свечение", type = Type.Render,
        keywords = {"esp", "есп", "игроки", "wallhack", "вх", "сквозь стены", "подсветка", "glow", "свечение"})
public class ESP extends Function {
    public static ESP INSTANCE;

    private final ModeSetting style = new ModeSetting("Стиль", "2D рамка", "3D коробка", "2D рамка", "Свечение");
    private final ctr.Shaytan.modules.setting.MultiSetting who = new ctr.Shaytan.modules.setting.MultiSetting("Кого показывать",
            java.util.Arrays.asList("Игроки"), new String[]{"Игроки", "Враждебные мобы", "Мирные мобы"});
    private final ModeSetting show = new ModeSetting("Показывать", "Всех", "Всех", "Только видимых", "Только за стенами");
    private final ModeSetting colorMode = new ModeSetting("Цвет", "Тема", "Тема", "По здоровью", "Белый");
    private final BooleanSetting wallsDim = new BooleanSetting("Тусклее за стенами", true, "За стеной рамка полупрозрачная — сразу видно, кто открыт");
    private final BooleanSetting friends = new BooleanSetting("Друзья зелёным", true);
    private final BooleanSetting fill = new BooleanSetting("Заливка", true, () -> style.is("3D коробка"));
    private final BooleanSetting health = new BooleanSetting("Полоска здоровья", true, () -> style.is("2D рамка"));
    private final BooleanSetting info = new BooleanSetting("Ник и дистанция", true, () -> !style.is("Свечение"));
    private final SliderSetting range = new SliderSetting("Дистанция", 96.0, 8.0, 256.0, 4.0);
    private final SliderSetting lineWidth = new SliderSetting("Толщина линии", 1.0, 0.5, 3.0, 0.25, () -> !style.is("Свечение"));

    private static final class Target {
        LivingEntity p;
        Box box;
        boolean visible;
        int color;
    }

    private final List<Target> targets = new ArrayList<>();

    public ESP() {
        INSTANCE = this;
        addSettings(style, who, show, colorMode, wallsDim, friends, fill, health, info, range, lineWidth);
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null || mc.gameRenderer == null) return;
        if (event instanceof EventRender3D r) {
            collect(r.getDeltatick().getTickDelta(true));
            if (style.is("3D коробка")) render3D();
        } else if (event instanceof EventRender2D e) {
            if (style.is("2D рамка")) render2D(e, true);
            else if (info.get() && style.is("3D коробка")) render2D(e, false);
        }
    }

    // ================================================================= цели

    private void collect(float tickDelta) {
        targets.clear();
        double max = range.get().doubleValue();
        for (Entity en : mc.world.getEntities()) {
            if (!(en instanceof LivingEntity p) || !valid(p) || mc.player.squaredDistanceTo(p) > max * max) continue;
            boolean visible = mc.player.canSee(p);
            if (!passesShow(visible)) continue;
            Target t = new Target();
            t.p = p;
            t.visible = visible;
            t.box = lerpBox(p, tickDelta);
            t.color = colorFor(p);
            targets.add(t);
        }
    }

    private boolean valid(LivingEntity p) {
        if (p == null || p == mc.player || !p.isAlive() || p.isRemoved() || p.isSpectator()) return false;
        if (p instanceof PlayerEntity) return who.get("Игроки");
        if (p instanceof net.minecraft.entity.decoration.ArmorStandEntity) return false;
        if (isHostile(p)) return who.get("Враждебные мобы");
        return who.get("Мирные мобы");
    }

    private static boolean isHostile(LivingEntity e) {
        return e instanceof net.minecraft.entity.mob.Monster || e instanceof net.minecraft.entity.mob.HostileEntity
                || e instanceof net.minecraft.entity.boss.WitherEntity || e instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity;
    }

    private boolean passesShow(boolean visible) {
        if (show.is("Только видимых")) return visible;
        if (show.is("Только за стенами")) return !visible;
        return true;
    }

    private int colorFor(LivingEntity p) {
        if (p instanceof PlayerEntity && friends.get() && Manager.FRIEND_MANAGER != null && Manager.FRIEND_MANAGER.isFriend(p.getName().getString())) return 0xFF4CE08A;
        return switch (colorMode.get()) {
            case "По здоровью" -> healthColor(p);
            case "Белый" -> 0xFFFFFFFF;
            // игроки — цветом темы, враждебные мобы — красным, мирные — зелёным
            default -> p instanceof PlayerEntity ? ColorUtil.getColorStyle(30) | 0xFF000000 : isHostile(p) ? 0xFFFF5B5B : 0xFF6BE38E;
        };
    }

    private static int healthColor(LivingEntity p) {
        float k = MathHelper.clamp((p.getHealth() + p.getAbsorptionAmount()) / Math.max(1f, p.getMaxHealth()), 0f, 1f);
        return k > 0.5f ? ColorUtil.interpolateColor(0xFFFFD84A, 0xFF4CE08A, (k - 0.5f) * 2f) | 0xFF000000
                : ColorUtil.interpolateColor(0xFFFF4B4B, 0xFFFFD84A, k * 2f) | 0xFF000000;
    }

    private static Box lerpBox(LivingEntity p, float td) {
        double x = MathHelper.lerp(td, p.lastRenderX, p.getX());
        double y = MathHelper.lerp(td, p.lastRenderY, p.getY());
        double z = MathHelper.lerp(td, p.lastRenderZ, p.getZ());
        return p.getBoundingBox().offset(x - p.getX(), y - p.getY(), z - p.getZ()).expand(0.05, 0.03, 0.05);
    }

    private float alphaFor(Target t) {
        return !t.visible && wallsDim.get() ? 0.5f : 1f;
    }

    // ============================================================ 3D коробка

    private void render3D() {
        if (targets.isEmpty()) return;
        Camera cam = mc.gameRenderer.getCamera();
        Vec3d c = cam.getPos();
        float w = 0.012f * lineWidth.get().floatValue();
        ProcFx.begin(cam, false); // без теста глубины: и видимых, и за стенами (фильтр уже применён)
        for (Target t : targets) {
            Box b = t.box;
            double x0 = b.minX - c.x, y0 = b.minY - c.y, z0 = b.minZ - c.z, x1 = b.maxX - c.x, y1 = b.maxY - c.y, z1 = b.maxZ - c.z;
            float a = alphaFor(t);
            double dist = Math.sqrt(b.getCenter().squaredDistanceTo(c));
            float lw = w * (float) (1 + dist * 0.04);
            int line = ColorUtil.applyAlpha(t.color, 0.95f * a);
            if (fill.get()) {
                int f = ColorUtil.applyAlpha(t.color, 0.10f * a);
                ProcFx.quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, f);
                ProcFx.quad(x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, f);
                ProcFx.quad(x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, f);
                ProcFx.quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, f);
                ProcFx.quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, f);
                ProcFx.quad(x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, f);
            }
            double[][] e = {{x0, y0, z0, x1, y0, z0}, {x0, y0, z1, x1, y0, z1}, {x0, y1, z0, x1, y1, z0}, {x0, y1, z1, x1, y1, z1},
                    {x0, y0, z0, x0, y0, z1}, {x1, y0, z0, x1, y0, z1}, {x0, y1, z0, x0, y1, z1}, {x1, y1, z0, x1, y1, z1},
                    {x0, y0, z0, x0, y1, z0}, {x1, y0, z0, x1, y1, z0}, {x0, y0, z1, x0, y1, z1}, {x1, y0, z1, x1, y1, z1}};
            for (double[] l : e) ProcFx.edge(l[0], l[1], l[2], l[3], l[4], l[5], lw, line);
        }
        ProcFx.end();
    }

    // ============================================================== 2D рамка

    /** Прямоугольник на экране вокруг хитбокса; null — игрок за камерой. */
    private static float[] screenRect(Box b) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            Vec3d corner = new Vec3d((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
            Vec3d s = RenderUtil.render3D.worldSpaceToScreenSpace(corner);
            if (s.z <= 0 || s.z >= 1) return null;
            minX = Math.min(minX, (float) s.x);
            minY = Math.min(minY, (float) s.y);
            maxX = Math.max(maxX, (float) s.x);
            maxY = Math.max(maxY, (float) s.y);
        }
        return new float[]{minX, minY, maxX, maxY};
    }

    private void render2D(EventRender2D e, boolean frame) {
        if (targets.isEmpty()) return;
        MatrixStack m = e.getDrawContext().getMatrices();
        RenderFonts font = FontUtils.sf_medium[11];
        e.getDrawContext().draw();
        float th = 0.5f * lineWidth.get().floatValue();
        for (Target t : targets) {
            float[] r = screenRect(t.box);
            if (r == null) continue;
            float x = r[0], y = r[1], w = r[2] - r[0], h = r[3] - r[1];
            if (w < 1 || h < 1 || w > 2000) continue;
            float a = alphaFor(t);
            int col = ColorUtil.applyAlpha(t.color, a);
            if (frame) {
                // чёрная обводка + цветная рамка уголками
                float cl = Math.max(4f, Math.min(w, h) * 0.28f);
                int shadow = ColorUtil.applyAlpha(0xFF000000, 0.65f * a);
                corners(m, x, y, w, h, cl, th + 1f, shadow);
                corners(m, x, y, w, h, cl, th, col);
                if (health.get()) {
                    float k = MathHelper.clamp((t.p.getHealth() + t.p.getAbsorptionAmount()) / Math.max(1f, t.p.getMaxHealth()), 0f, 1f);
                    float bx = x - 4f, bw = 2f;
                    RenderUtil.drawRoundedRect(m, bx - 0.5f, y - 0.5f, bw + 1, h + 1, 1f, ColorUtil.applyAlpha(0xFF000000, 0.6f * a));
                    int hc = healthColor(t.p);
                    RenderUtil.rectRGB(m, bx, y + h * (1 - k), bw, h * k, 0.8f, ColorUtil.applyAlpha(hc, a), ColorUtil.applyAlpha(hc, a),
                            ColorUtil.applyAlpha(hc, a), ColorUtil.applyAlpha(hc, a));
                }
            }
            if (info.get() && font != null) {
                String name = t.p.getName().getString();
                String dist = Math.round(mc.player.distanceTo(t.p)) + "м";
                String text = name + "  " + dist;
                float tw = font.getWidth(text) + 8, tx = x + w / 2f - tw / 2f, ty = frame ? y + h + 2f : y - 12f;
                ctr.Shaytan.util.render.GlassUI.pill(m, tx, ty, tw, 10, 0.7f, a);
                font.drawLeftAligned(m, name, tx + 4, ty + (10 - font.getHeight()) / 2f + 0.5f, ColorUtil.applyAlpha(0xFFF2F3F6, a));
                font.drawLeftAligned(m, dist, tx + 4 + font.getWidth(name + "  "), ty + (10 - font.getHeight()) / 2f + 0.5f,
                        ColorUtil.applyAlpha(t.visible ? 0xFF9AA0AE : 0xFFFF8A5C, a));
            }
        }
    }

    private static void corners(MatrixStack m, float x, float y, float w, float h, float l, float t, int c) {
        RenderUtil.drawRoundedRect(m, x, y, l, t, 0, c);
        RenderUtil.drawRoundedRect(m, x, y, t, l, 0, c);
        RenderUtil.drawRoundedRect(m, x + w - l, y, l, t, 0, c);
        RenderUtil.drawRoundedRect(m, x + w - t, y, t, l, 0, c);
        RenderUtil.drawRoundedRect(m, x, y + h - t, l, t, 0, c);
        RenderUtil.drawRoundedRect(m, x, y + h - l, t, l, 0, c);
        RenderUtil.drawRoundedRect(m, x + w - l, y + h - t, l, t, 0, c);
        RenderUtil.drawRoundedRect(m, x + w - t, y + h - l, t, l, 0, c);
    }

    // ============================================================= свечение

    /**
     * Цвет контура-свечения для сущности (ванильный outline-шейдер, виден сквозь стены).
     * -1 — этого игрока не подсвечиваем. Вызывается из миксинов MinecraftClient#hasOutline / Entity#getTeamColorValue.
     */
    public static int glowColor(Entity e) {
        ESP esp = INSTANCE;
        if (esp == null || !esp.state || !esp.style.is("Свечение") || !(e instanceof LivingEntity p) || mc.player == null) return -1;
        if (!p.getWorld().isClient()) return -1; // встроенный сервер одиночки — не наше дело
        if (!esp.valid(p)) return -1;
        double max = esp.range.get().doubleValue();
        if (mc.player.squaredDistanceTo(p) > max * max) return -1;
        if (!esp.show.is("Всех") && !esp.passesShow(mc.player.canSee(p))) return -1;
        return esp.colorFor(p) & 0xFFFFFF;
    }
}
