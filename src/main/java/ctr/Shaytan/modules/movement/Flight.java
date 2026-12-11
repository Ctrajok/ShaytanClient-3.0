package ctr.Shaytan.modules.movement;

import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.move.MoveUtil;

/**
 * Полёт.
 * Motion — сам задаёт скорость: WASD по горизонтали, пробел вверх, Shift вниз, без клавиш висишь на месте.
 * Vanilla — включает обычный креативный полёт (двойной пробел не нужен).
 * Glide — медленное планирование вниз с управлением по горизонтали.
 */
@FunctionAnnotation(name = "Flight", desc = "Полёт: WASD, пробел — вверх, Shift — вниз", type = Type.Move,
        keywords = {"полёт", "полет", "летать", "fly", "flight", "глайд", "glide"})
public class Flight extends Function {
    private final ModeSetting mode = new ModeSetting("Режим", "Motion", "Motion", "Vanilla", "Glide");
    private final SliderSetting speed = new SliderSetting("Скорость", 1.0, 0.1, 5.0, 0.05);
    private final SliderSetting vSpeed = new SliderSetting("Вертикальная скорость", 0.6, 0.1, 3.0, 0.05, () -> !mode.is("Glide"));
    private final SliderSetting glideFall = new SliderSetting("Скорость спуска", 0.03, 0.0, 0.5, 0.01, () -> mode.is("Glide"));
    private final BooleanSetting antiKick = new BooleanSetting("Анти-кик", true, "Раз в 2 секунды чуть опускаться, чтобы сервер не кикнул за полёт");
    private final BooleanSetting stopOnDisable = new BooleanSetting("Стоп при выключении", true, "Гасить скорость, когда выключаешь полёт");

    private int ticks;

    public Flight() {
        addSettings(mode, speed, vSpeed, glideFall, antiKick, stopOnDisable);
    }

    @Override
    protected void onEnable() {
        ticks = 0;
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        if (mc.player != null) {
            restoreAbilities();
            if (stopOnDisable.get()) {
                mc.player.setVelocity(0, Math.min(0, mc.player.getVelocity().y), 0);
            }
        }
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null) return;
        if (mc.player.isSpectator()) return;
        ticks++;

        boolean up = mc.currentScreen == null && mc.options.jumpKey.isPressed();
        boolean down = mc.currentScreen == null && mc.options.sneakKey.isPressed();
        double h = speed.get().doubleValue();
        double v = vSpeed.get().doubleValue();

        switch (mode.get()) {
            case "Vanilla" -> {
                PlayerAbilities ab = mc.player.getAbilities();
                ab.allowFlying = true;
                ab.flying = true;
                // 0.05 — обычная скорость креатива, ползунок 1.0 ≈ в два раза быстрее
                ab.setFlySpeed((float) (0.05 * h * 2));
                if (antiKick.get() && !up && ticks % 40 == 0) {
                    Vec3d vel = mc.player.getVelocity();
                    mc.player.setVelocity(vel.x, -0.04, vel.z);
                }
            }
            case "Glide" -> {
                restoreAbilities();
                if (mc.player.isOnGround() || mc.player.isTouchingWater() || mc.player.isInLava()) return;
                MoveUtil.setMotion(MoveUtil.isMoving() ? h : 0);
                double fall = -glideFall.get().doubleValue();
                if (antiKick.get() && fall > -0.04 && ticks % 40 == 0) fall = -0.04;
                Vec3d vel = mc.player.getVelocity();
                mc.player.setVelocity(vel.x, fall, vel.z);
                mc.player.fallDistance = 0f;
            }
            default -> { // Motion
                restoreAbilities();
                MoveUtil.setMotion(MoveUtil.isMoving() ? h : 0);
                double y = up && !down ? v : down && !up ? -v : 0;
                if (antiKick.get() && y >= 0 && ticks % 40 == 0) y = -0.04;
                Vec3d vel = mc.player.getVelocity();
                mc.player.setVelocity(vel.x, y, vel.z);
                mc.player.fallDistance = 0f;
            }
        }
    }

    /** Вернуть полёт как было: в креативе/спектаторе он и так разрешён. */
    private void restoreAbilities() {
        if (mc.player == null) return;
        PlayerAbilities ab = mc.player.getAbilities();
        boolean canFly = ab.creativeMode || mc.player.isSpectator();
        if (ab.getFlySpeed() != 0.05f) ab.setFlySpeed(0.05f);
        if (!canFly) {
            ab.allowFlying = false;
            ab.flying = false;
        }
    }
}
