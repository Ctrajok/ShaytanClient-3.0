package ctr.Shaytan.modules.combat;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.player.EventAttack;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.world.ItemRestTracker;

import java.util.Locale;
import java.util.UUID;

/**
 * Манекен для тренировки (и обучения NeuroAura). Существует только у тебя в клиенте:
 * сервер о нём не знает, удары по нему никуда не отправляются. Умеет стоять, ходить и стрейфить,
 * прыгать, отлетает от ударов, показывает криты и считает статистику.
 */
@FunctionAnnotation(name = "TrainingDummy", desc = "Манекен для тренировки пвп и обучения NeuroAura (виден только тебе)", type = Type.Combat,
        keywords = {"манекен", "манекин", "тренировка", "dummy", "бот", "цель", "обучение", "пвп"})
public class TrainingDummy extends Function {
    private final ModeSetting behavior = new ModeSetting("Поведение", "Стрейфит", "Стоит", "Ходит", "Стрейфит");
    private final SliderSetting speed = new SliderSetting("Скорость", 0.22, 0.05, 0.4, 0.01, () -> !behavior.is("Стоит"));
    private final SliderSetting distance = new SliderSetting("Держит дистанцию", 3.0, 1.5, 6, 0.5, () -> behavior.is("Стрейфит"));
    private final BooleanSetting jump = new BooleanSetting("Прыгает", true, () -> !behavior.is("Стоит"));
    private final BooleanSetting knockback = new BooleanSetting("Отлетает от ударов", true);
    private final BooleanSetting stats = new BooleanSetting("Статистика над головой", true);

    private static final int DUMMY_ID = -1_337_420;
    private static OtherClientPlayerEntity dummy;

    private double vx, vy, vz;
    private double sx, sy, sz; // собственная позиция манекена (сущность догоняет её плавно)
    private int dirTimer, strafeDir = 1;
    private double wanderYaw;
    private int hits, crits;
    private float lastDamage;
    private boolean lastCrit;
    private long lastHitAt;
    private Object world;

    public TrainingDummy() {
        addSettings(behavior, speed, distance, jump, knockback, stats);
    }

    public static boolean isDummy(Entity e) {
        return e != null && dummy != null && e == dummy;
    }

    @Override
    protected void onEnable() {
        hits = crits = 0;
        spawn();
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        despawn();
        super.onDisable();
    }

    private void spawn() {
        despawn();
        if (mc.player == null || mc.world == null) return;
        Vec3d look = Vec3d.fromPolar(0, mc.player.getYaw());
        Vec3d pos = mc.player.getPos().add(look.multiply(3));
        float top = ItemRestTracker.floorTop(mc.world, pos.x, pos.y + 1.5, pos.z);
        double y = Float.isNaN(top) ? mc.player.getY() : top;

        OtherClientPlayerEntity e = new OtherClientPlayerEntity(mc.world, new GameProfile(UUID.randomUUID(), "Манекен"));
        e.setId(DUMMY_ID);
        float yaw = mc.player.getYaw() + 180;
        e.refreshPositionAndAngles(pos.x, y, pos.z, yaw, 0);
        e.updateTrackedPosition(pos.x, y, pos.z);
        e.setHeadYaw(yaw);
        e.setBodyYaw(yaw);
        mc.world.addEntity(e);
        dummy = e;
        world = mc.world;
        vx = vy = vz = 0;
        sx = pos.x;
        sy = y;
        sz = pos.z;
        wanderYaw = yaw;
    }

    private void despawn() {
        if (dummy != null && mc.world != null && world == mc.world) {
            mc.world.removeEntity(DUMMY_ID, Entity.RemovalReason.DISCARDED);
        }
        dummy = null;
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;
        if (event instanceof EventUpdate) {
            if (dummy == null || world != mc.world || dummy.isRemoved()) spawn();
            if (dummy != null) move();
        } else if (event instanceof EventAttack e && isDummy(e.getTarget()) && e.getAttacker() == mc.player) {
            e.setCancel(true); // на сервер ничего не уходит
            onHit();
        } else if (event instanceof EventRender2D e && stats.get() && dummy != null) {
            renderStats(e);
        }
    }

    // ------------------------------------------------------------------ удар

    private void onHit() {
        float cd = mc.player.getAttackCooldownProgress(0.5f);
        boolean crit = cd > 0.9f && mc.player.fallDistance > 0f && !mc.player.isOnGround() && !mc.player.isClimbing()
                && !mc.player.isTouchingWater() && !mc.player.hasStatusEffect(StatusEffects.BLINDNESS)
                && !mc.player.hasVehicle() && !mc.player.isSprinting();
        double base = mc.player.getAttributeValue(EntityAttributes.ATTACK_DAMAGE);
        float dmg = (float) (base * (0.2 + cd * cd * 0.8) * (crit ? 1.5 : 1.0));

        hits++;
        if (crit) crits++;
        lastDamage = dmg;
        lastCrit = crit;
        lastHitAt = System.currentTimeMillis();

        dummy.animateDamage(mc.player.getYaw());
        if (crit) mc.particleManager.addEmitter(dummy, ParticleTypes.CRIT);
        var sound = crit ? SoundEvents.ENTITY_PLAYER_ATTACK_CRIT : cd > 0.9f ? SoundEvents.ENTITY_PLAYER_ATTACK_STRONG : SoundEvents.ENTITY_PLAYER_ATTACK_WEAK;
        mc.world.playSound(mc.player, dummy.getX(), dummy.getY(), dummy.getZ(), sound, SoundCategory.PLAYERS, 1f, 1f);

        if (knockback.get()) {
            double r = Math.toRadians(mc.player.getYaw());
            double kb = 0.4 + (mc.player.isSprinting() && cd > 0.9f ? 0.4 : 0);
            vx += -Math.sin(r) * kb;
            vz += Math.cos(r) * kb;
            if (isOnGround(sx, sy, sz) || vy <= 0) vy = 0.36;
        }
        mc.player.resetLastAttackedTicks();
    }

    // -------------------------------------------------------------- движение

    private void move() {
        double x = sx, y = sy, z = sz;
        Vec3d me = mc.player.getPos();
        double dx = me.x - x, dz = me.z - z;
        double dist = Math.max(1e-4, Math.sqrt(dx * dx + dz * dz));
        float faceYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);

        double s = speed.get().doubleValue();
        double mx = 0, mz = 0;
        if (--dirTimer <= 0) {
            dirTimer = 20 + (int) (Math.random() * 40);
            strafeDir = Math.random() < 0.5 ? -1 : 1;
            wanderYaw += (Math.random() - 0.5) * 160;
        }
        switch (behavior.get()) {
            case "Ходит" -> {
                double r = Math.toRadians(wanderYaw);
                mx = -Math.sin(r) * s;
                mz = Math.cos(r) * s;
                faceYaw = (float) wanderYaw;
            }
            case "Стрейфит" -> {
                // вбок вокруг тебя + держит дистанцию
                double fx = dx / dist, fz = dz / dist;
                double keep = MathHelper.clamp((dist - distance.get().doubleValue()) * 0.5, -1, 1);
                mx = (-fz * strafeDir) * s + fx * keep * s;
                mz = (fx * strafeDir) * s + fz * keep * s;
            }
            default -> {
            }
        }

        boolean onGround = isOnGround(x, y, z);
        if (!behavior.is("Стоит") && jump.get() && onGround && Math.random() < 0.03) vy = 0.42;

        // гравитация и затухание отлёта
        vy -= 0.08;
        vy *= 0.98;
        vx *= onGround ? 0.55 : 0.91;
        vz *= onGround ? 0.55 : 0.91;

        double nx = x + mx + vx, nz = z + mz + vz;
        double ny = y + vy;
        // пол под новой точкой: на него и встаём, в стену не лезем
        // стена: хитбокс на новом месте (с запасом на полублок-ступеньку) во что-то упирается — стоим
        if (!mc.world.isSpaceEmpty(new Box(nx - 0.3, y + 0.55, nz - 0.3, nx + 0.3, y + 1.8, nz + 0.3))) {
            nx = x;
            nz = z;
            vx = vz = 0;
        }
        float floor = ItemRestTracker.floorTop(mc.world, nx, Math.max(y, ny) + 0.55, nz);
        if (!Float.isNaN(floor) && ny <= floor) {
            ny = floor;
            vy = 0;
        }
        if (ny < mc.world.getBottomY() - 10) { // упал в бездну — вернём к тебе
            spawn();
            return;
        }
        sx = nx;
        sy = ny;
        sz = nz;
        dummy.updateTrackedPositionAndAngles(nx, ny, nz, faceYaw, 0, 3);
        dummy.updateTrackedHeadRotation(faceYaw, 3);
    }

    private boolean isOnGround(double x, double y, double z) {
        float floor = ItemRestTracker.floorTop(mc.world, x, y + 0.05, z);
        return !Float.isNaN(floor) && y - floor < 0.05;
    }

    // ----------------------------------------------------------- статистика

    private void renderStats(EventRender2D e) {
        RenderFonts font = FontUtils.sf_medium[12];
        if (font == null) return;
        float td = e.getDeltatick().getTickDelta(true);
        Vec3d pos = dummy.getLerpedPos(td).add(0, dummy.getHeight() + 0.75, 0);
        Vec3d sp = RenderUtil.render3D.worldSpaceToScreenSpace(pos);
        if (sp.z <= 0 || sp.z >= 1) return;

        String line1 = "Манекен · ударов " + hits + " · критов " + crits + (hits > 0 ? " (" + Math.round(crits * 100f / hits) + "%)" : "");
        boolean recent = System.currentTimeMillis() - lastHitAt < 1500;
        String line2 = recent ? (lastCrit ? "КРИТ " : "") + String.format(Locale.US, "%.1f", lastDamage) + " урона" : "";

        MatrixStack m = e.getDrawContext().getMatrices();
        e.getDrawContext().draw();
        float w = Math.max(font.getWidth(line1), font.getWidth(line2)) + 10;
        float h = recent ? 22 : 12;
        float x = (float) sp.x - w / 2f, y = (float) sp.y - h;
        RenderUtil.drawRoundedRect(m, x, y, w, h, 3f, ColorUtil.applyAlpha(0xFF0B0C11, 0.7f));
        font.drawLeftAligned(m, line1, x + 5, y + 2.5f, 0xFFE6E6EE);
        if (recent) font.drawLeftAligned(m, line2, x + 5, y + 12.5f, lastCrit ? 0xFFFFC14D : 0xFFBFC3D0);
    }
}
