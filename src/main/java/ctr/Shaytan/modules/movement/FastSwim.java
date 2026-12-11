package ctr.Shaytan.modules.movement;

import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.move.MoveUtil;

/**
 * Быстрое плавание: поднимает скорость в воде до заданной.
 * Обычный ход по воде ≈ 0.1 бл/тик, спринт-плавание ≈ 0.2 бл/тик.
 */
@FunctionAnnotation(name = "FastSwim", desc = "Быстрее плаваешь в воде", type = Type.Move,
        keywords = {"плавание", "вода", "плавать", "swim", "water", "speed", "скорость"})
public class FastSwim extends Function {
    private final SliderSetting speed = new SliderSetting("Скорость", 0.35, 0.1, 1.5, 0.05);
    private final SliderSetting upSpeed = new SliderSetting("Скорость всплытия", 0.2, 0.04, 0.8, 0.02);
    private final BooleanSetting lava = new BooleanSetting("В лаве тоже", false);

    public FastSwim() {
        addSettings(speed, upSpeed, lava);
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null) return;
        boolean inFluid = mc.player.isTouchingWater() || (lava.get() && mc.player.isInLava());
        if (!inFluid || mc.player.getAbilities().flying || mc.player.hasVehicle()) return;

        double target = speed.get().doubleValue();
        Vec3d vel = mc.player.getVelocity();

        if (mc.player.isSwimming()) {
            // спринт-плавание: тянем вектор движения (вместе с наклоном взгляда) до нужной длины
            double len = vel.length();
            if (len > 0.01 && len < target) {
                mc.player.setVelocity(vel.multiply(target / len));
            }
            return;
        }

        if (MoveUtil.isMoving() && MoveUtil.getSpeed() < target) {
            MoveUtil.setMotion(target);
        }
        boolean up = mc.currentScreen == null && mc.options.jumpKey.isPressed();
        boolean down = mc.currentScreen == null && mc.options.sneakKey.isPressed();
        double vy = mc.player.getVelocity().y;
        double u = upSpeed.get().doubleValue();
        if (up && !down && vy < u) vy = u;
        else if (down && !up && vy > -u) vy = -u;
        Vec3d v = mc.player.getVelocity();
        mc.player.setVelocity(v.x, vy, v.z);
    }
}
