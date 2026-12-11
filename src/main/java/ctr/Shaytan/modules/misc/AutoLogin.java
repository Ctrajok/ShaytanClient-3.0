package ctr.Shaytan.modules.misc;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.c2s.play.ChatCommandSignedC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventPacket;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Автовход: как только зашёл на сервер — пишет /login пароль.
 * Пароли хранятся отдельно от конфигов (files/autologin.ew), по серверу и нику,
 * чтобы не утечь, если кому-то скинешь конфиг. Задаются командой .autologin
 * или запоминаются сами, когда один раз войдёшь руками.
 */
@FunctionAnnotation(name = "AutoLogin", desc = "Сам пишет /login пароль при заходе на сервер (.autologin)", type = Type.Misc,
        keywords = {"логин", "login", "пароль", "авторизация", "вход", "register", "регистрация", "autologin"})
public class AutoLogin extends Function {
    private final SliderSetting delay = new SliderSetting("Задержка, мс", 300, 0, 5000, 50);
    private final BooleanSetting onPrompt = new BooleanSetting("Отвечать на просьбу войти", true, "Если сервер пишет \"/login\" в чат или титры — войти ещё раз");
    private final BooleanSetting autoRegister = new BooleanSetting("Авторегистрация", false, "Если сервер просит /register — зарегистрироваться этим же паролем");
    private final BooleanSetting remember = new BooleanSetting("Запоминать пароль", true, "Когда сам пишешь /login или /register — сохранить пароль для этого сервера");
    private final BooleanSetting notify = new BooleanSetting("Писать в чат", true);

    private static final File FILE = new File(MinecraftClient.getInstance().runDirectory, "files" + File.separator + "autologin.ew");
    private static final String DEFAULT_KEY = "*";
    private static final Map<String, String> passwords = new LinkedHashMap<>();
    private static boolean loaded = false;

    /*
     * Почему раньше писало /login по 2-3 раза:
     *  1) пакеты приходят в сетевом потоке: сервер разом шлёт просьбу войти в чат, в титры и в подзаголовок —
     *     все три проверяли lastSent ДО того, как первый /login успевал уйти (он уходил позже, через mc.execute);
     *  2) на серверах за прокси (Velocity/Bungee) при переходе auth -> лобби -> выживание клиент создаёт НОВЫЙ
     *     ClientPlayNetworkHandler, а соединение то же — модуль считал это новым заходом и входил заново.
     * Теперь: заход определяется по соединению (ClientConnection), отправка "занимается" атомарно сразу в сетевом
     * потоке, после ответа сервера "успешно вошли" больше ничего не шлём, а на "неверный пароль" — замолкаем.
     */
    private ClientConnection connection;
    private ClientPlayNetworkHandler handler;
    private volatile long joinAt = -1;
    private volatile long lastSent = 0;
    private volatile int promptReplies = 0;
    private volatile boolean loggedIn = false;
    private volatile boolean wrongPassword = false;
    private volatile boolean pending = false;
    private boolean sending = false;
    private final Object lock = new Object();

    /** Сколько ждать ответа сервера на свой /login, прежде чем ответить на новую просьбу. */
    private static final long REPLY_COOLDOWN_MS = 7000;
    /** Максимум ответов на просьбы сервера за один заход (вход по таймеру не считается). */
    private static final int MAX_PROMPT_REPLIES = 2;

    public AutoLogin() {
        addSettings(delay, onPrompt, autoRegister, remember, notify);
        loadFile();
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventUpdate) {
            tick();
        } else if (event instanceof EventPacket e) {
            if (e.isSendPacket()) onSend(e);
            else onReceive(e);
        }
    }

    private void tick() {
        ClientPlayNetworkHandler h = mc.getNetworkHandler();
        ClientConnection c = h != null ? h.getConnection() : null;
        if (c != connection) {
            // настоящий новый заход на сервер
            synchronized (lock) {
                connection = c;
                handler = h;
                promptReplies = 0;
                lastSent = 0;
                loggedIn = false;
                wrongPassword = false;
                pending = false;
                joinAt = c != null ? System.currentTimeMillis() + delay.get().longValue() : -1;
            }
        } else if (h != handler) {
            // то же соединение, новый обработчик — прокси перекинул на другой сервер (auth -> лобби).
            // Сами не входим: ответим, только если новый сервер прямо попросит, а мы ещё не вошли.
            handler = h;
        }
        if (joinAt > 0 && System.currentTimeMillis() >= joinAt) {
            // в одиночной игре входить некуда — молчим
            if (!mc.isInSingleplayer() && mc.getCurrentServerEntry() != null && claim(false)) login(false);
            joinAt = -1;
        }
    }

    /**
     * Атомарно "занять" отправку: true — можно слать прямо сейчас. Вызывается и из сетевого потока,
     * поэтому три пакета подряд (чат + титры + подзаголовок) не дадут три /login.
     */
    private boolean claim(boolean prompt) {
        synchronized (lock) {
            long now = System.currentTimeMillis();
            if (loggedIn || wrongPassword || pending) return false;
            if (now - lastSent < REPLY_COOLDOWN_MS) return false;
            if (prompt) {
                if (joinAt > 0 || promptReplies >= MAX_PROMPT_REPLIES) return false;
                promptReplies++;
            }
            pending = true;
            lastSent = now;
            return true;
        }
    }

    private void onReceive(EventPacket e) {
        Text text = null;
        if (e.getPacket() instanceof GameMessageS2CPacket p) text = p.content();
        else if (e.getPacket() instanceof TitleS2CPacket p) text = p.text();
        else if (e.getPacket() instanceof SubtitleS2CPacket p) text = p.text();
        if (text == null) return;

        String s = text.getString().toLowerCase(Locale.ROOT);
        // ответ сервера на наш вход
        if (isSuccess(s)) {
            loggedIn = true;
            joinAt = -1;
            return;
        }
        if (isWrongPassword(s)) {
            if (!wrongPassword && lastSent > 0 && System.currentTimeMillis() - lastSent < 15000) {
                wrongPassword = true;
                joinAt = -1;
                if (notify.get()) mc.execute(() -> ClientManager.message(Formatting.RED
                        + "[AutoLogin] Сервер говорит, что пароль неверный — больше не пробую. Обнови: "
                        + Formatting.WHITE + ".autologin set <пароль>"));
            }
            return;
        }
        if (!onPrompt.get()) return;
        boolean wantsRegister = s.contains("/reg");
        boolean wantsLogin = s.contains("/login") || s.contains("/l ") || s.contains("/log ");
        if (!wantsRegister && !wantsLogin) return;
        if (!claim(true)) return;
        boolean register = wantsRegister && !wantsLogin;
        mc.execute(() -> login(register));
    }

    private static boolean isSuccess(String s) {
        return s.contains("успешно вош") || s.contains("успешно авториз") || s.contains("успешный вход")
                || s.contains("вы авторизовались") || s.contains("вы успешно") && (s.contains("вош") || s.contains("авториз") || s.contains("зарегистр"))
                || s.contains("successfully logged") || s.contains("successful login") || s.contains("logged in successfully")
                || s.contains("successfully authenticated") || s.contains("successfully registered") || s.contains("welcome back");
    }

    private static boolean isWrongPassword(String s) {
        return s.contains("неверный пароль") || s.contains("неправильный пароль") || s.contains("пароль неверн")
                || s.contains("wrong password") || s.contains("incorrect password") || s.contains("invalid password");
    }

    /** Свои /login и /register — запоминаем пароль для этого сервера. */
    private void onSend(EventPacket e) {
        if (sending || !remember.get()) return;
        String cmd = null;
        if (e.getPacket() instanceof CommandExecutionC2SPacket p) cmd = p.command();
        else if (e.getPacket() instanceof ChatCommandSignedC2SPacket p) cmd = p.command();
        if (cmd == null) return;

        String[] parts = cmd.trim().split("\\s+");
        if (parts.length < 2) return;
        String c = parts[0].toLowerCase(Locale.ROOT);
        if (!(c.equals("login") || c.equals("l") || c.equals("log") || c.equals("register") || c.equals("reg"))) return;
        String pass = parts[1];
        String key = serverKey();
        if (key == null || pass.equals(passwords.get(key))) return;
        passwords.put(key, pass);
        saveFile();
        if (notify.get()) ClientManager.message(Formatting.GREEN + "[AutoLogin] Запомнил пароль для " + Formatting.WHITE + key);
    }

    private void login(boolean register) {
        try {
            if (mc.player == null || mc.getNetworkHandler() == null) {
                // ещё не в мире — отдаём право на отправку обратно, попробуем по следующей просьбе
                synchronized (lock) {
                    lastSent = 0;
                }
                return;
            }
            String pass = passwordFor(serverKey());
            if (pass == null) {
                if (notify.get() && !register && promptReplies <= 1) {
                    ClientManager.message(Formatting.GRAY + "[AutoLogin] Нет пароля для этого сервера. Задай: "
                            + Formatting.WHITE + ".autologin set <пароль>");
                }
                return;
            }
            if (register && !autoRegister.get()) return;
            sending = true;
            try {
                if (register) mc.getNetworkHandler().sendChatCommand("register " + pass + " " + pass);
                else mc.getNetworkHandler().sendChatCommand("login " + pass);
            } finally {
                sending = false;
            }
            lastSent = System.currentTimeMillis();
            if (notify.get()) ClientManager.message(Formatting.GRAY + "[AutoLogin] " + (register ? "Регистрируюсь" : "Вхожу") + "...");
        } finally {
            pending = false;
        }
    }

    // ------------------------------------------------------------- хранилище

    /** "адрес|ник" текущего сервера; null — одиночная игра. */
    public static String serverKey() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.getCurrentServerEntry() == null) return null;
        String addr = mc.getCurrentServerEntry().address.toLowerCase(Locale.ROOT).trim();
        return addr + "|" + mc.getSession().getUsername();
    }

    public static String passwordFor(String key) {
        loadFile();
        if (key != null && passwords.containsKey(key)) return passwords.get(key);
        return passwords.get(DEFAULT_KEY);
    }

    public static void setPassword(String key, String pass) {
        loadFile();
        passwords.put(key == null ? DEFAULT_KEY : key, pass);
        saveFile();
    }

    public static boolean removePassword(String key) {
        loadFile();
        boolean r = passwords.remove(key == null ? DEFAULT_KEY : key) != null;
        saveFile();
        return r;
    }

    public static Map<String, String> getPasswords() {
        loadFile();
        return Collections.unmodifiableMap(passwords);
    }

    public static String defaultKey() {
        return DEFAULT_KEY;
    }

    private static synchronized void loadFile() {
        if (loaded) return;
        loaded = true;
        if (!FILE.exists()) return;
        try {
            for (String line : Files.readAllLines(FILE.toPath(), StandardCharsets.UTF_8)) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                passwords.put(line.substring(0, tab), line.substring(tab + 1));
            }
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private static synchronized void saveFile() {
        try {
            StringBuilder sb = new StringBuilder();
            passwords.forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
            FILE.getParentFile().mkdirs();
            Files.write(FILE.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }
}
