package ctr.Shaytan.modules.movement;

import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

/**
 * Свободная камера. Работает полностью на стороне клиента: двигается только камера,
 * сам игрок стоит на месте и на сервер ничего необычного не отправляется —
 * поэтому работает на любом сервере.
 */
@FunctionAnnotation(name = "Freecam", desc = "Свободная камера: летай и осматривайся, игрок остаётся на месте", type = Type.Move, keywords = {"фрикам", "камера", "freecam"})
public class Freecam extends Function {

    private final SliderSetting speed = new SliderSetting("Скорость", 1.0f, 0.1f, 5.0f, 0.1f);
    private final SliderSetting boost = new SliderSetting("Ускорение (Ctrl)", 2.5f, 1.0f, 6.0f, 0.5f);
    private final BooleanSetting smooth = new BooleanSetting("Плавное движение", true);
    private final BooleanSetting blockActions = new BooleanSetting("Блокировать удары и клики", true, "Пока включён Freecam, игрок не бьёт и не ставит блоки");

    /** Быстрая проверка для миксинов. */
    public static boolean active = false;

    private double x, y, z;
    private double prevX, prevY, prevZ;
    private double velX, velY, velZ;
    private float yaw, pitch;
    private ClientWorld startWorld;
    private boolean previousCulling = true;

    public Freecam() {
        addSettings(speed, boost, smooth, blockActions);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null || mc.world == null) {
            setState(false);
            return;
        }
        Vec3d cam = mc.gameRenderer.getCamera().getPos();
        x = prevX = cam.x;
        y = prevY = cam.y;
        z = prevZ = cam.z;
        velX = velY = velZ = 0;
        yaw = mc.player.getYaw();
        pitch = mc.player.getPitch();
        startWorld = mc.world;
        previousCulling = mc.chunkCullingEnabled;
        // иначе куски мира вокруг камеры не рисуются, когда она улетает от игрока
        mc.chunkCullingEnabled = false;
        active = true;
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        active = false;
        mc.chunkCullingEnabled = previousCulling;
        startWorld = null;
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate)) return;
        if (!active) return;
        if (mc.player == null || mc.world == null || mc.world != startWorld) {
            setState(false);
            return;
        }

        prevX = x;
        prevY = y;
        prevZ = z;

        double forward = 0, strafe = 0, up = 0;
        if (mc.currentScreen == null) {
            if (mc.options.forwardKey.isPressed()) forward += 1;
            if (mc.options.backKey.isPressed()) forward -= 1;
            if (mc.options.leftKey.isPressed()) strafe += 1;
            if (mc.options.rightKey.isPressed()) strafe -= 1;
            if (mc.options.jumpKey.isPressed()) up += 1;
            if (mc.options.sneakKey.isPressed()) up -= 1;
        }

        double len = Math.sqrt(forward * forward + strafe * strafe);
        if (len > 1.0) {
            forward /= len;
            strafe /= len;
        }

        double sp = speed.get().doubleValue() * 0.6;
        if (mc.currentScreen == null && InputUtil.isKeyPressed(mc.getWindow().getHandle(), GLFW.GLFW_KEY_LEFT_CONTROL)) {
            sp *= boost.get().doubleValue();
        }

        double rad = Math.toRadians(yaw);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        double targetX = (-sin * forward + cos * strafe) * sp;
        double targetZ = (cos * forward + sin * strafe) * sp;
        double targetY = up * sp;

        if (smooth.get()) {
            velX += (targetX - velX) * 0.45;
            velY += (targetY - velY) * 0.45;
            velZ += (targetZ - velZ) * 0.45;
        } else {
            velX = targetX;
            velY = targetY;
            velZ = targetZ;
        }

        x += velX;
        y += velY;
        z += velZ;
    }

    /** Поворот камеры мышью (вызывается вместо поворота игрока). */
    public void look(double deltaX, double deltaY) {
        yaw += (float) deltaX * 0.15F;
        pitch = MathHelper.clamp(pitch + (float) deltaY * 0.15F, -90.0F, 90.0F);
    }

    public boolean shouldBlockActions() {
        return active && blockActions.get();
    }

    public double getX(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevX, x);
    }

    public double getY(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevY, y);
    }

    public double getZ(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevZ, z);
    }

    public float getYaw() {
        return yaw;
    }

    public float getPitch() {
        return pitch;
    }
}
