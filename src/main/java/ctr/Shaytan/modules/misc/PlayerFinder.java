package ctr.Shaytan.modules.misc;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Поиск игроков (.find Ник). Сервер присылает координаты только тех игроков, кто в зоне прорисовки, —
 * поэтому модуль запоминает КАЖДОГО, кого клиент видел: последние координаты, измерение, время, сервер.
 * .find Ник — где он сейчас (если рядом) или где и когда его видели последним; онлайн ли он (по табу).
 * .find track Ник — следить: уведомление, как только он появится в прорисовке, и GPS-стрелка к нему.
 * .find gps Ник — стрелка к последним координатам. .find list — кого видели недавно.
 */
@FunctionAnnotation(name = "PlayerFinder", desc = "Ищет игроков: где сейчас или где видели последним (.find Ник)", type = Type.Misc,
        keywords = {"поиск", "игрок", "найти", "координаты", "find", "player", "tracker", "трекер"})
public class PlayerFinder extends Function {
    private final BooleanSetting notifyTracked = new BooleanSetting("Уведомлять о слежке", true, "Когда отслеживаемый игрок появится рядом");
    private final BooleanSetting gpsTracked = new BooleanSetting("GPS к отслеживаемому", true, "Стрелка ведёт за отслеживаемым, пока он виден");

    public static final class Seen {
        public String name, dim, server;
        public int x, y, z;
        public long time;
    }

    private static final Map<String, Seen> seen = new ConcurrentHashMap<>();
    private static final Set<String> tracked = ConcurrentHashMap.newKeySet();
    private static final Set<String> visibleNow = new HashSet<>();
    private static File file;
    private static boolean loaded = false;
    private int saveTimer = 0;

    public PlayerFinder() {
        addSettings(notifyTracked, gpsTracked);
    }

    private static File file() {
        if (file == null) file = new File(new File(mc.runDirectory, "files"), "playerfinder.csv");
        return file;
    }

    private static String server() {
        var e = mc.getCurrentServerEntry();
        return e != null ? e.address : mc.isInSingleplayer() ? "singleplayer" : "?";
    }

    @Override
    protected void onEnable() {
        loadSeen();
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        saveSeen();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null) return;
        String dim = mc.world.getRegistryKey().getValue().getPath();
        String srv = server();
        Set<String> now = new HashSet<>();
        for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            String name = p.getGameProfile().getName();
            String key = name.toLowerCase(Locale.ROOT);
            now.add(key);
            Seen s = seen.computeIfAbsent(key, k -> new Seen());
            s.name = name;
            s.x = p.getBlockX();
            s.y = p.getBlockY();
            s.z = p.getBlockZ();
            s.dim = dim;
            s.server = srv;
            s.time = System.currentTimeMillis();
            if (tracked.contains(key)) {
                if (!visibleNow.contains(key) && notifyTracked.get()) {
                    Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "Найден " + name,
                            s.x + " " + s.y + " " + s.z + " · " + Math.round(mc.player.distanceTo(p)) + " м", 5);
                }
                if (gpsTracked.get()) ctr.Shaytan.manager.commandManager.impl.GpsCommand.setGpsSilent(s.x, s.z);
            }
        }
        visibleNow.clear();
        visibleNow.addAll(now);
        if (++saveTimer > 20 * 30) {
            saveTimer = 0;
            saveSeen();
        }
    }

    // ------------------------------------------------------------------ для команды .find

    public static String describe(String name) {
        loadSeen();
        if (mc.world != null && mc.player != null) {
            for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
                if (p != mc.player && p.getGameProfile().getName().equalsIgnoreCase(name)) {
                    return "§a" + p.getGameProfile().getName() + " рядом: §f" + p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ()
                            + " §7(" + Math.round(mc.player.distanceTo(p)) + " м, " + side(p.getX(), p.getZ()) + ")";
                }
            }
        }
        boolean online = false;
        if (mc.getNetworkHandler() != null) {
            for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) {
                if (e.getProfile().getName().equalsIgnoreCase(name)) {
                    online = true;
                    break;
                }
            }
        }
        StringBuilder sb = new StringBuilder(online ? "§a" + name + " онлайн, но не в прорисовке" : "§7" + name + " не в табе (оффлайн или скрыт)");
        Seen s = seen.get(name.toLowerCase(Locale.ROOT));
        if (s != null) {
            sb.append("§7. Видели ").append(ago(s.time)).append(": §f").append(s.x).append(" ").append(s.y).append(" ").append(s.z)
                    .append(" §7(").append(s.dim).append(", ").append(s.server).append(")");
        } else {
            sb.append("§7. Рядом ещё не попадался — включи слежку: §f.find track ").append(name);
        }
        return sb.toString();
    }

    public static Seen get(String name) {
        loadSeen();
        return seen.get(name.toLowerCase(Locale.ROOT));
    }

    public static boolean toggleTrack(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (tracked.remove(key)) return false;
        tracked.add(key);
        return true;
    }

    public static List<Seen> recent(int n) {
        loadSeen();
        List<Seen> l = new ArrayList<>(seen.values());
        l.sort((a, b) -> Long.compare(b.time, a.time));
        return l.subList(0, Math.min(n, l.size()));
    }

    public static Collection<String> knownNames() {
        List<String> l = new ArrayList<>();
        for (Seen s : seen.values()) l.add(s.name);
        return l;
    }

    private static String side(double x, double z) {
        double ang = Math.toDegrees(Math.atan2(z - mc.player.getZ(), x - mc.player.getX()));
        String[] dirs = {"восток", "юго-восток", "юг", "юго-запад", "запад", "северо-запад", "север", "северо-восток"};
        int i = (int) Math.round(((ang + 360) % 360) / 45.0) % 8;
        return dirs[i];
    }

    public static String ago(long t) {
        long s = (System.currentTimeMillis() - t) / 1000;
        if (s < 60) return s + " с назад";
        if (s < 3600) return (s / 60) + " мин назад";
        if (s < 86400) return (s / 3600) + " ч назад";
        return (s / 86400) + " дн назад";
    }

    // ------------------------------------------------------------------ файл

    private static synchronized void saveSeen() {
        try {
            file().getParentFile().mkdirs();
            try (Writer w = new OutputStreamWriter(new FileOutputStream(file()), StandardCharsets.UTF_8)) {
                for (Seen s : seen.values()) {
                    w.write(s.name + ";" + s.x + ";" + s.y + ";" + s.z + ";" + s.dim + ";" + s.server + ";" + s.time + "\n");
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static synchronized void loadSeen() {
        if (loaded) return;
        loaded = true;
        if (!file().exists()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file()), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split(";");
                if (p.length < 7) continue;
                Seen s = new Seen();
                s.name = p[0];
                s.x = Integer.parseInt(p[1]);
                s.y = Integer.parseInt(p[2]);
                s.z = Integer.parseInt(p[3]);
                s.dim = p[4];
                s.server = p[5];
                s.time = Long.parseLong(p[6]);
                seen.merge(s.name.toLowerCase(Locale.ROOT), s, (a, b) -> a.time >= b.time ? a : b);
            }
        } catch (Exception ignored) {
        }
    }
}
