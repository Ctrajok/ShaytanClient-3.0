package ctr.Shaytan.modules.combat;

import ctr.Shaytan.manager.IMinecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Дневник боя NeuroAura: каждый тик боя — строка CSV (где цель, куда смотришь, как повёл мышью, кулдаун,
 * прыжки, движение), плюс события (удар прошёл, крит, пропуск и почему). Файл: files/neuroaura_log.csv.
 * Его можно открыть в Excel или прислать — по нему видно, как ты дерёшься, и что делает аура.
 */
public final class NeuroDiary implements IMinecraft {
    private static final long MAX_BYTES = 25L * 1024 * 1024;
    private static final String HEADER = "time,tick,mode,target,dist,err_yaw,err_pitch,d_yaw,d_pitch,cooldown,on_ground,fall,vel_y,"
            + "hspeed,forward,side,jump,sprint,attack_key,target_hurt,target_toward,target_strafe,event";

    private BufferedWriter out;
    private File file;
    private long written;
    private long lastFlush;
    private float prevYaw = Float.NaN, prevPitch;

    private boolean open(NeuroAura aura) {
        if (!aura.writeDiary.get()) {
            close();
            return false;
        }
        if (out != null) return true;
        try {
            file = new File(mc.runDirectory, "files" + File.separator + "neuroaura_log.csv");
            file.getParentFile().mkdirs();
            if (file.exists() && file.length() > MAX_BYTES) {
                File old = new File(file.getParentFile(), "neuroaura_log_old.csv");
                old.delete();
                file.renameTo(old);
            }
            boolean fresh = !file.exists() || file.length() == 0;
            out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8));
            written = file.length();
            if (fresh) line(HEADER);
            return true;
        } catch (IOException e) {
            out = null;
            return false;
        }
    }

    /** Один тик боя/обучения. */
    void tick(NeuroAura aura, String mode, Entity target, float errYaw, float errPitch) {
        if (mc.player == null || !open(aura)) return;
        var p = mc.player;
        float yaw = p.getYaw(), pitch = p.getPitch();
        float dYaw = Float.isNaN(prevYaw) ? 0 : MathHelper.wrapDegrees(yaw - prevYaw), dPitch = Float.isNaN(prevYaw) ? 0 : pitch - prevPitch;
        prevYaw = yaw;
        prevPitch = pitch;
        double tx = target.getX() - p.getX(), tz = target.getZ() - p.getZ();
        double tl = Math.max(1e-4, Math.sqrt(tx * tx + tz * tz));
        double tvx = target.getX() - target.prevX, tvz = target.getZ() - target.prevZ;
        double toward = -(tvx * tx + tvz * tz) / tl, strafe = (tvx * -tz + tvz * tx) / tl;
        String name = target.getName().getString().replace(',', ' ');
        line(String.format(Locale.US, "%d,%d,%s,%s,%.2f,%.1f,%.1f,%.2f,%.2f,%.2f,%d,%.2f,%.3f,%.3f,%.0f,%.0f,%d,%d,%d,%d,%.3f,%.3f,",
                System.currentTimeMillis(), aura.tickCount(), mode, name, p.distanceTo(target), errYaw, errPitch, dYaw, dPitch,
                p.getAttackCooldownProgress(0.5f), p.isOnGround() ? 1 : 0, p.fallDistance, p.getVelocity().y,
                p.getVelocity().horizontalLength(), p.input.movementForward, p.input.movementSideways,
                p.input.playerInput.jump() ? 1 : 0, p.isSprinting() ? 1 : 0, mc.options.attackKey.isPressed() ? 1 : 0,
                target instanceof LivingEntity l ? l.hurtTime : 0, toward, strafe));
    }

    /** Событие (удар, крит, пропуск...). */
    void event(int tick, String text) {
        if (out == null) return;
        line(System.currentTimeMillis() + "," + tick + ",event,,,,,,,,,,,,,,,,,,,," + text.replace(',', ';'));
    }

    private void line(String s) {
        try {
            out.write(s);
            out.write('\n');
            written += s.length() + 1;
            long now = System.currentTimeMillis();
            if (now - lastFlush > 2000) {
                out.flush();
                lastFlush = now;
            }
            if (written > MAX_BYTES) close(); // следующий open переименует в _old и начнёт заново
        } catch (IOException e) {
            close();
        }
    }

    void close() {
        if (out == null) return;
        try {
            out.close();
        } catch (IOException ignored) {
        }
        out = null;
        prevYaw = Float.NaN;
    }
}
