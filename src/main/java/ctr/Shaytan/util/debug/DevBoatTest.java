package ctr.Shaytan.util.debug;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.Locale;
import java.util.UUID;

/**
 * Только для разработки (-Dshaytan.devboat=true, одиночная игра): сажает игрока в лодку и по очереди "жмёт"
 * пробел, W и Shift, печатая в лог, что стало с лодкой. Так BoatFly проверяется без рук.
 */
public final class DevBoatTest {
    private DevBoatTest() {
    }

    private static int step = -1;
    private static long t0;
    private static double y0, x0, z0;

    public static void tick(MinecraftClient mc) {
        if (!Boolean.getBoolean("shaytan.devboat")) return;
        if (mc.player == null || mc.world == null || mc.getServer() == null || step >= 9) return;
        long now = System.currentTimeMillis();
        if (step == -1) {
            step = 0;
            t0 = now;
            return;
        }
        if (mc.currentScreen != null) mc.setScreen(null);
        mc.options.pauseOnLostFocus = false;
        long el = now - t0;
        switch (step) {
            case 0 -> {
                if (el < 4000) return;
                spawnAndMount(mc);
                next(now);
            }
            case 1 -> {
                if (el < 1500) return;
                boolean in = mc.player.getVehicle() instanceof AbstractBoatEntity;
                say("в лодке=" + in + " pos=" + pos(mc));
                mark(mc);
                mc.options.jumpKey.setPressed(true);
                next(now);
            }
            case 2 -> {
                if (el < 2000) return;
                mc.options.jumpKey.setPressed(false);
                say(String.format(Locale.ROOT, "пробел 2с: подъём %.2f блоков, в лодке=%s", mc.player.getY() - y0, inBoat(mc)));
                mark(mc);
                next(now);
            }
            case 3 -> {
                if (el < 1500) return;
                say(String.format(Locale.ROOT, "без клавиш 1.5с: по высоте %.2f (должна висеть), в лодке=%s", mc.player.getY() - y0, inBoat(mc)));
                mark(mc);
                mc.options.forwardKey.setPressed(true);
                next(now);
            }
            case 4 -> {
                if (el < 2000) return;
                mc.options.forwardKey.setPressed(false);
                double dx = mc.player.getX() - x0, dz = mc.player.getZ() - z0;
                say(String.format(Locale.ROOT, "W 2с: пролетел %.1f блоков по горизонтали, по высоте %.2f, в лодке=%s",
                        Math.sqrt(dx * dx + dz * dz), mc.player.getY() - y0, inBoat(mc)));
                mark(mc);
                mc.options.sneakKey.setPressed(true);
                next(now);
            }
            case 5 -> {
                if (el < 1500) return;
                mc.options.sneakKey.setPressed(false);
                say(String.format(Locale.ROOT, "Shift 1.5с в воздухе: спуск %.2f, в лодке=%s (должен остаться)", mc.player.getY() - y0, inBoat(mc)));
                next(now);
            }
            default -> {
                if (el < 500) return;
                say("готово");
                step = 9;
            }
        }
    }

    private static void next(long now) {
        step++;
        t0 = now;
    }

    private static void mark(MinecraftClient mc) {
        x0 = mc.player.getX();
        y0 = mc.player.getY();
        z0 = mc.player.getZ();
    }

    private static boolean inBoat(MinecraftClient mc) {
        return mc.player.getVehicle() instanceof AbstractBoatEntity;
    }

    private static String pos(MinecraftClient mc) {
        return String.format(Locale.ROOT, "%.1f,%.1f,%.1f", mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    private static void say(String s) {
        System.out.println("[DevBoat] " + s);
    }

    private static void spawnAndMount(MinecraftClient mc) {
        MinecraftServer srv = mc.getServer();
        UUID id = mc.player.getUuid();
        srv.execute(() -> {
            ServerPlayerEntity sp = srv.getPlayerManager().getPlayer(id);
            if (sp == null) return;
            ServerWorld sw = sp.getServerWorld();
            var boat = EntityType.OAK_BOAT.create(sw, SpawnReason.COMMAND);
            if (boat == null) return;
            boat.refreshPositionAndAngles(sp.getX(), sp.getY(), sp.getZ(), sp.getYaw(), 0f);
            sw.spawnEntity(boat);
            boolean ok = sp.startRiding(boat, true);
            System.out.println("[DevBoat] лодка на сервере, посадка=" + ok);
        });
    }
}
