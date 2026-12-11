package ctr.Shaytan.modules.movement;

import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

/**
 * Полёт на элитрах.
 *  - Контроль: летишь куда смотришь/жмёшь WASD с заданной скоростью, пробел — вверх, Shift — вниз,
 *    без клавиш — зависаешь в воздухе;
 *  - Ускорение: обычная физика элитр + разгон вдоль взгляда, пока зажат W (без фейерверков), до потолка скорости;
 *  - Планирование: обычная физика, но высота почти не теряется при ровном полёте.
 * Автовзлёт: элитры раскрываются сами, как только начинаешь падать.
 */
@FunctionAnnotation(name = "ElytraFlight", desc = "Управляемый полёт на элитрах: контроль, ускорение, планирование", type = Type.Move,
        keywords = {"элитры", "элитра", "elytra", "fly", "полёт", "полет", "крылья", "глайд"})
public class ElytraFlight extends Function {
    private static ElytraFlight INSTANCE;

    private final ModeSetting mode = new ModeSetting("Режим", "Контроль", "Контроль", "Ускорение", "Фейерверки", "Планирование");
    private final SliderSetting speed = new SliderSetting("Скорость", 1.6, 0.2, 5.0, 0.05, () -> mode.is("Контроль"));
    private final SliderSetting vSpeed = new SliderSetting("Вертикальная скорость", 0.8, 0.1, 3.0, 0.05, () -> mode.is("Контроль"));
    private final SliderSetting accel = new SliderSetting("Разгон", 0.06, 0.01, 0.3, 0.01, () -> mode.is("Ускорение"));
    private final SliderSetting maxSpeed = new SliderSetting("Макс. скорость", 1.6, 0.5, 6.0, 0.05, () -> mode.is("Ускорение"));
    private final SliderSetting rocketBelow = new SliderSetting("Ракета, если скорость ниже", 1.1, 0.3, 2.0, 0.05, () -> mode.is("Фейерверки"));
    private final SliderSetting rocketGap = new SliderSetting("Пауза между ракетами, с", 1.2, 0.3, 4.0, 0.1, () -> mode.is("Фейерверки"));
    private final SliderSetting glideFall = new SliderSetting("Потеря высоты", 0.01, 0.0, 0.2, 0.005, () -> mode.is("Планирование"));
    private final BooleanSetting autoStart = new BooleanSetting("Автовзлёт", true, "Раскрывать элитры, как только начинаешь падать");
    private final BooleanSetting smooth = new BooleanSetting("Плавность", true, "Скорость меняется плавно, без рывков", () -> mode.is("Контроль"));
    private final BooleanSetting antiKick = new BooleanSetting("Анти-кик", true, "Зависая, раз в 2 секунды чуть опускаться", () -> mode.is("Контроль"));

    private int ticks;
    private Vec3d smoothVel = Vec3d.ZERO;
    /** Сила разгона 0..1: после отката от сервера падает вдвое и медленно восстанавливается. */
    private double boostScale = 1.0;
    private long lastRocket = 0L;

    public ElytraFlight() {
        INSTANCE = this;
        addSettings(mode, speed, vSpeed, accel, maxSpeed, rocketBelow, rocketGap, glideFall, autoStart, smooth, antiKick);
    }

    @Override
    protected void onEnable() {
        ticks = 0;
        smoothVel = mc.player != null ? mc.player.getVelocity() : Vec3d.ZERO;
        super.onEnable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        if (event instanceof ctr.Shaytan.events.impl.EventPacket ep && ep.isReceivePacket()
                && ep.getPacket() instanceof net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket && mc.player.isGliding()) {
            // сервер откатил — разгон слишком сильный: вдвое тише, потом плавно вернётся
            boostScale = Math.max(0.15, boostScale * 0.5);
            smoothVel = Vec3d.ZERO;
            return;
        }
        if (!(event instanceof EventUpdate)) return;
        ticks++;
        boostScale = Math.min(1.0, boostScale + 0.004);
        if (mode.is("Фейерверки")) rocketTick();
        if (!mc.player.isGliding()) smoothVel = mc.player.getVelocity();
        // автовзлёт: падаем в элитрах — раскрываем
        if (autoStart.get() && !mc.player.isGliding() && !mc.player.isOnGround() && !mc.player.isTouchingWater()
                && !mc.player.getAbilities().flying && mc.player.getVelocity().y < -0.1 && mc.player.fallDistance > 0.6f
                && mc.currentScreen == null && mc.player.checkGliding()) {
            mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
        }
    }

    /**
     * Легит-разгон: когда скорость полёта упала (и зажат W), запускаем фейерверк — из левой руки или на миг
     * взяв из хотбара. Это обычная ракета, сервер её всегда принимает: ни откатов, ни остановок.
     */
    private void rocketTick() {
        var p = mc.player;
        if (!p.isGliding() || mc.currentScreen != null || p.input.movementForward <= 0) return;
        long now = System.currentTimeMillis();
        if (now - lastRocket < (long) (rocketGap.get().doubleValue() * 1000)) return;
        if (p.getVelocity().length() >= rocketBelow.get().doubleValue()) return;
        if (p.getOffHandStack().isOf(net.minecraft.item.Items.FIREWORK_ROCKET)) {
            mc.interactionManager.interactItem(p, net.minecraft.util.Hand.OFF_HAND);
            lastRocket = now;
            return;
        }
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (!inv.getStack(i).isOf(net.minecraft.item.Items.FIREWORK_ROCKET)) continue;
            int prev = inv.selectedSlot;
            inv.selectedSlot = i;
            mc.interactionManager.interactItem(p, net.minecraft.util.Hand.MAIN_HAND);
            inv.selectedSlot = prev;
            lastRocket = now;
            return;
        }
    }

    /**
     * Вызывается из LivingEntity#calcGlidingVelocity для нашего игрока.
     * @return новая скорость или null — оставить ванильную физику
     */
    public static Vec3d overrideGliding(Vec3d old, Vec3d vanilla) {
        ElytraFlight f = INSTANCE;
        if (f == null || !f.state || IMinecraft.mc.player == null) return null;
        return f.compute(old, vanilla);
    }

    private Vec3d compute(Vec3d old, Vec3d vanilla) {
        var p = mc.player;
        boolean ui = mc.currentScreen == null;
        float fwd = ui ? p.input.movementForward : 0, side = ui ? p.input.movementSideways : 0;
        boolean up = ui && mc.options.jumpKey.isPressed(), down = ui && mc.options.sneakKey.isPressed();

        switch (mode.get()) {
            case "Ускорение" -> {
                if (fwd <= 0) return null;
                // разгон затухает к потолку (никакого рывка у предела), сила снижается после откатов сервера
                Vec3d look = p.getRotationVector();
                double max = maxSpeed.get().doubleValue();
                double cur = vanilla.length();
                double room = MathHelper.clamp(1.0 - cur / max, 0.0, 1.0);
                Vec3d v = vanilla.add(look.multiply(accel.get().doubleValue() * boostScale * room));
                double len = v.length();
                // не тормозим резко: если ваниль уже быстрее потолка (пике), оставляем как есть
                return len > max && len > cur ? v.multiply(Math.max(max, cur) / len) : v;
            }
            case "Фейерверки" -> {
                return null; // ванильная физика, разгон — ракетами (rocketTick)
            }
            case "Планирование" -> {
                // смотришь вниз — пикируешь как обычно; ровно/вверх — почти не теряешь высоту
                if (p.getPitch() > 20f || vanilla.y >= 0) return null;
                return new Vec3d(vanilla.x, Math.max(vanilla.y, -glideFall.get().doubleValue()), vanilla.z);
            }
            default -> {
                double s = speed.get().doubleValue(), vs = vSpeed.get().doubleValue();
                double yaw = Math.toRadians(p.getYaw());
                double sin = Math.sin(yaw), cos = Math.cos(yaw);
                // WASD относительно взгляда
                double mx = (-sin * fwd + cos * side), mz = (cos * fwd + sin * side);
                double ml = Math.sqrt(mx * mx + mz * mz);
                if (ml > 1e-4) {
                    mx = mx / ml * s;
                    mz = mz / ml * s;
                }
                double my = up ? vs : down ? -vs : 0;
                // W и взгляд вверх/вниз — летим и по высоте, как "куда смотришь"
                if (fwd > 0 && !up && !down && Math.abs(p.getPitch()) > 20f) {
                    my = -Math.sin(Math.toRadians(p.getPitch())) * s;
                    double hk = Math.cos(Math.toRadians(p.getPitch()));
                    mx *= hk;
                    mz *= hk;
                }
                if (antiKick.get() && my == 0 && ml < 1e-4 && ticks % 40 == 0) my = -0.04;
                Vec3d target = new Vec3d(mx, my, mz);
                if (!smooth.get()) return target;
                double k = 0.35;
                smoothVel = smoothVel.add(target.subtract(smoothVel).multiply(k));
                if (smoothVel.lengthSquared() < 1e-6) smoothVel = Vec3d.ZERO;
                return new Vec3d(smoothVel.x, MathHelper.clamp(smoothVel.y, -3.5, 3.5), smoothVel.z);
            }
        }
    }
}
