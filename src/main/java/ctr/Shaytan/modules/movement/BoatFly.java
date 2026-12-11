package ctr.Shaytan.modules.movement;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventPacket;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKeyBoard;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.util.bot.MinerLog;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.network.packet.s2c.play.EntityPassengersSetS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.VehicleMoveS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

/**
 * Полёт на лодке.
 *
 * Скорость лодки задаётся прямо в её физике (миксин в AbstractBoatEntity после расчёта вёсел и перед move):
 * ванильные трение и гравитация уже посчитаны, мы их заменяем своей скоростью — поэтому лодка летит ровно,
 * одинаково над водой, сушей и в воздухе, без "дёрганья" от того, что игра каждый тик гасит скорость.
 *
 *  - WASD — по горизонтали относительно камеры (лодка сама разворачивается носом туда, куда смотришь);
 *  - пробел — вверх, Shift — вниз. Shift в полёте НЕ высаживает: сервер не видит приседания, пока лодка
 *    в воздухе. Выйти — приземлиться (земля/вода) и нажать Shift ещё раз;
 *  - клавиша бега тоже опускает, но читается напрямую с клавиатуры: AutoSprint держит её "нажатой" всегда,
 *    из-за этого раньше лодка всё время тянулась вниз, а пробел только останавливал её;
 *  - плавный разгон и торможение, чтобы со стороны это выглядело как полёт, а не телепорт;
 *  - анти-кик: раз в ~2 секунды лодка на один тик чуть опускается — ванильный сервер кикает транспорт,
 *    который висит в воздухе дольше 4 секунд без снижения.
 */
@FunctionAnnotation(name = "BoatFly", desc = "Полёт на лодке: WASD, пробел — вверх, Shift — вниз (не выкидывает)", type = Type.Move,
        keywords = {"лодка", "лодкафлай", "boat", "boatfly", "полёт", "полет", "fly", "транспорт"})
public class BoatFly extends Function {
    public static BoatFly INSTANCE;

    private final ModeSetting mode = new ModeSetting("Режим", "Полёт", "Полёт", "Планирование", "Прыжки");
    private final SliderSetting speed = new SliderSetting("Скорость", 1.2, 0.1, 5.0, 0.05);
    private final SliderSetting vSpeed = new SliderSetting("Вертикальная скорость", 0.5, 0.05, 3.0, 0.05, () -> !mode.is("Прыжки"));
    private final SliderSetting glideFall = new SliderSetting("Скорость спуска", 0.04, 0.0, 0.5, 0.01, () -> mode.is("Планирование"));
    private final SliderSetting jumpPower = new SliderSetting("Сила прыжка", 0.9, 0.2, 3.0, 0.05, () -> mode.is("Прыжки"));
    private final SliderSetting accel = new SliderSetting("Разгон", 0.35, 0.05, 1.0, 0.05);
    private final BooleanSetting followCamera = new BooleanSetting("Нос за камерой", true, "Лодка разворачивается туда, куда смотришь");
    private final SliderSetting turnRate = new SliderSetting("Скорость поворота, °/тик", 10, 1, 180, 1, followCamera::get);
    private final BooleanSetting noDismount = new BooleanSetting("Не выкидывать на Shift", true,
            "Shift опускает лодку и не высаживает. Выйти: приземлиться и нажать Shift ещё раз");
    private final BooleanSetting antiKick = new BooleanSetting("Анти-кик", true, "Раз в 2 секунды чуть опускаться, чтобы сервер не кикнул за полёт");
    private final BooleanSetting noRollback = new BooleanSetting("Без отката", false,
            "Игнорировать, когда сервер возвращает лодку назад (может рассинхронизировать позицию)");
    private final BooleanSetting yieldSetback = new BooleanSetting("Уступать откату", true,
            "Сервер вернул лодку — полсекунды не управляем, чтобы не копить нарушения у античита", () -> !noRollback.get());
    private final BooleanSetting journal = new BooleanSetting("Журнал", true,
            "files/neurominer_logs/boatfly_*.log: скорость, откаты и высадка сервером — чтобы подобрать настройки под античит");
    private final BooleanSetting stopOnDisable = new BooleanSetting("Стоп при выключении", true, "Гасить скорость лодки, когда выключаешь модуль");

    private Vec3d current = Vec3d.ZERO;
    private int airTicks;
    private boolean wasJump;
    /** Shift зажат с полёта — после посадки не высаживаем, пока его не отпустят и не нажмут заново. */
    private boolean shiftFromFlight;
    /** Shift на земле отдан серверу — значит, вышел сам, а не высадили. */
    private boolean exitByShift;

    // журнал и реакция на сервер
    private final MinerLog log = new MinerLog();
    private boolean riding;
    private int boatId = -1;
    private int tick, rideStartTick, moveStartTick = -1, pauseTicks;
    private int setbacks, recentSetbacks, lastSetbackTick = -1000;
    private boolean warnedSetbacks;
    private double maxH, maxUp;
    /** Первый тик поездки, когда зажали клавишу движения (от него считаем, как быстро высадили). */
    private int keyStartTick = -1;
    // строгий античит: сервер сверяет физику лодки каждый тик и высаживает за 1-2 тика отклонения
    private String quickEjectServer;
    private int quickEjects;
    /** Сервер, где лететь бесполезно: там лодка остаётся обычной, пока модуль не включат заново. */
    private String strictServer;

    public BoatFly() {
        INSTANCE = this;
        addSettings(mode, speed, vSpeed, glideFall, jumpPower, accel, followCamera, turnRate, noDismount, antiKick, noRollback,
                yieldSetback, journal, stopOnDisable);
    }

    @Override
    protected void onEnable() {
        current = Vec3d.ZERO;
        airTicks = 0;
        wasJump = false;
        AbstractBoatEntity boat = boat();
        if (boat != null) current = boat.getVelocity();
        // повторное включение = "попробовать ещё раз" на сервере, где раньше сдались
        strictServer = null;
        quickEjects = 0;
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        AbstractBoatEntity boat = boat();
        if (boat != null && stopOnDisable.get()) {
            Vec3d v = boat.getVelocity();
            boat.setVelocity(v.x * 0.2, Math.min(0, v.y), v.z * 0.2);
        }
        current = Vec3d.ZERO;
        endRide("STOP модуль выключен");
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventKeyBoard k) {
            AbstractBoatEntity boat = boat();
            if (boat == null || !noDismount.get() || onStrictServer()) {
                shiftFromFlight = false;
                return;
            }
            boolean landed = boat.isOnGround() || boat.isTouchingWater();
            if (!k.isSneak()) {
                shiftFromFlight = false;
            } else if (!landed || shiftFromFlight) {
                // в воздухе Shift = вниз: серверу приседание не отдаём — он бы высадил из лодки
                shiftFromFlight = true;
                k.setSneak(false);
            } else {
                // на земле/воде свежее нажатие Shift проходит как обычно — выходишь из лодки
                exitByShift = true;
            }
            return;
        }
        if (event instanceof EventUpdate) {
            tick++;
            AbstractBoatEntity b = boat();
            if (b != null && !riding) startRide(b);
            else if (b == null && riding) {
                boolean self = exitByShift || (!noDismount.get() && mc.options.sneakKey.isPressed());
                if (self) endRide("EXIT вышел сам (Shift)");
                else onEjected();
            }
            if (b == null) {
                current = Vec3d.ZERO;
                airTicks = 0;
                exitByShift = false;
            }
            return;
        }
        if (event instanceof EventPacket e && e.isReceivePacket()) onServerPacket(e);
    }

    // ================================================================ сервер: откаты, высадка, журнал

    private void onServerPacket(EventPacket e) {
        Object pk = e.getPacket();
        if (pk instanceof VehicleMoveS2CPacket vm) {
            if (!riding) return;
            if (noRollback.get()) {
                e.setCancel(true);
                mc.execute(() -> log("SETBACK проигнорирован to=" + fmt(vm.position())));
                return;
            }
            mc.execute(() -> onSetback(vm.position()));
        } else if (pk instanceof EntityPassengersSetS2CPacket ps) {
            if (!riding || ps.getEntityId() != boatId || mc.player == null) return;
            int me = mc.player.getId();
            boolean still = false;
            for (int id : ps.getPassengerIds()) if (id == me) still = true;
            if (!still) {
                boolean self = exitByShift;
                mc.execute(() -> log("PASSENGERS сервер убрал меня из лодки" + (self ? " (после моего Shift)" : "")));
            }
        } else if (pk instanceof PlayerPositionLookS2CPacket pp) {
            if (riding) mc.execute(() -> log("TELEPORT игрока to=" + fmt(pp.change().position()) + " flags=" + pp.relatives()));
        } else if (riding && (pk instanceof GameMessageS2CPacket || pk instanceof OverlayMessageS2CPacket)) {
            Text t = pk instanceof GameMessageS2CPacket g ? g.content() : ((OverlayMessageS2CPacket) pk).text();
            String str = t == null ? "" : t.getString().replace('\n', ' ');
            if (!str.isBlank()) mc.execute(() -> log("CHAT " + str));
        }
    }

    private void onSetback(Vec3d to) {
        AbstractBoatEntity b = boat();
        double d = b == null ? -1 : b.getPos().distanceTo(to);
        setbacks++;
        if (tick - lastSetbackTick > 40) recentSetbacks = 0;
        recentSetbacks++;
        lastSetbackTick = tick;
        log(String.format(java.util.Locale.ROOT, "SETBACK to=%s from=%s d=%.2f v=%s", fmt(to), b == null ? "-" : fmt(b.getPos()), d, fmt(current)));
        if (yieldSetback.get()) {
            // отпускаем управление: лодка ведёт себя по ванильной физике, античит "успокаивается"
            pauseTicks = 10;
            current = Vec3d.ZERO;
        }
        if (recentSetbacks >= 3 && !warnedSetbacks) {
            warnedSetbacks = true;
            ClientManager.message(Formatting.GOLD + "[BoatFly] Сервер откатывает лодку — сбавь скорость или высоту полёта");
        }
    }

    private void startRide(AbstractBoatEntity b) {
        riding = true;
        boatId = b.getId();
        rideStartTick = tick;
        moveStartTick = -1;
        keyStartTick = -1;
        setbacks = 0;
        recentSetbacks = 0;
        warnedSetbacks = false;
        pauseTicks = 0;
        exitByShift = false;
        maxH = maxUp = 0;
        if (journal.get() && !log.isOpen()) log.open("boatfly");
        String server = mc.getCurrentServerEntry() != null ? mc.getCurrentServerEntry().address : "одиночная";
        log(String.format(java.util.Locale.ROOT, "START сервер=%s режим=%s скорость=%.2f верт=%.2f разгон=%.2f нос=%s поворот=%.0f откат=%s лодка=%s pos=%s",
                server, mode.get(), speed.get().floatValue(), vSpeed.get().floatValue(), accel.get().floatValue(), followCamera.get(),
                turnRate.get().floatValue(), noRollback.get() ? "игнор" : yieldSetback.get() ? "уступаю" : "как есть",
                b.getType().getUntranslatedName(), fmt(b.getPos())));
    }

    private void onEjected() {
        float flew = moveStartTick < 0 ? 0f : (tick - moveStartTick) / 20f;
        String msg = String.format(java.util.Locale.ROOT, "EJECT высадили через %.1f с полёта: макс. скорость %.1f б/с, вверх %.2f б/тик, откатов %d",
                flew, maxH * 20, maxUp, setbacks);
        endRide(msg);
        ClientManager.message(Formatting.RED + "[BoatFly] Сервер высадил из лодки" + Formatting.GRAY
                + String.format(java.util.Locale.ROOT, " (%.1f с, до %.1f б/с, вверх %.2f, откатов %d)", flew, maxH * 20, maxUp, setbacks)
                + (log.file() != null && journal.get() ? Formatting.DARK_GRAY + " журнал: " + log.file().getName() : ""));
        noteQuickEject(keyStartTick < 0 ? -1 : tick - keyStartTick);
    }

    /**
     * Высадили почти сразу после первого нажатия (до 1.5 с) — так делает античит с покадровой симуляцией лодки
     * (Grim и подобные): даже +0.005 б/тик к ванильной скорости = высадка. Два таких раза подряд на одном
     * сервере — дальше не мучаем игрока: лодка там обычная, пока модуль не включат заново.
     */
    private void noteQuickEject(int ticksAfterKeys) {
        String server = serverAddress();
        if (server == null) return;
        if (!server.equals(quickEjectServer)) {
            quickEjectServer = server;
            quickEjects = 0;
        }
        if (ticksAfterKeys < 0 || ticksAfterKeys > 30) {
            quickEjects = 0;
            return;
        }
        if (++quickEjects < 2 || server.equals(strictServer)) return;
        strictServer = server;
        log("STRICT сервер высаживает за " + ticksAfterKeys + " тик. после нажатия — управление лодкой на нём выключено");
        ClientManager.message(Formatting.GOLD + "[BoatFly] " + Formatting.WHITE + "Этот сервер сверяет физику лодки каждый тик и высаживает "
                + "за 1-2 тика любого отклонения - тут не полетит. Лодка на этом сервере теперь обычная; "
                + Formatting.GRAY + "включи модуль заново, чтобы попробовать ещё раз.");
    }

    private String serverAddress() {
        return mc.getCurrentServerEntry() != null && !mc.isInSingleplayer() ? mc.getCurrentServerEntry().address : null;
    }

    private boolean onStrictServer() {
        String s = serverAddress();
        return s != null && s.equals(strictServer);
    }

    private void endRide(String why) {
        if (!riding) return;
        riding = false;
        log(why);
        boatId = -1;
        current = Vec3d.ZERO;
        pauseTicks = 0;
        if (log.isOpen()) log.close("END поездка " + String.format(java.util.Locale.ROOT, "%.1f с", (tick - rideStartTick) / 20f));
    }

    private void log(String line) {
        if (journal.get() && log.isOpen()) log.line(line);
    }

    private static String fmt(Vec3d v) {
        return v == null ? "-" : String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", v.x, v.y, v.z);
    }

    /** Лодка, которой мы сейчас управляем (или null). */
    private AbstractBoatEntity boat() {
        if (mc.player == null) return null;
        Entity v = mc.player.getVehicle();
        if (v instanceof AbstractBoatEntity b && b.getControllingPassenger() == mc.player) return b;
        return null;
    }

    /**
     * Из миксина: лодка уже посчитала трение, гравитацию и вёсла — подменяем скорость перед move().
     */
    public void applyToBoat(AbstractBoatEntity boat) {
        if (mc.player == null || boat != boat() || onStrictServer()) return;
        if (pauseTicks > 0) {
            // уступаем откату: эти тики лодка живёт по ванильной физике
            pauseTicks--;
            current = Vec3d.ZERO;
            if (pauseTicks == 0) log("RESUME управление вернул");
            return;
        }
        boolean gui = mc.currentScreen != null;
        boolean fwd = !gui && mc.options.forwardKey.isPressed();
        boolean back = !gui && mc.options.backKey.isPressed();
        boolean left = !gui && mc.options.leftKey.isPressed();
        boolean right = !gui && mc.options.rightKey.isPressed();
        boolean up = !gui && mc.options.jumpKey.isPressed();
        // бег читаем с клавиатуры напрямую: AutoSprint держит sprintKey "нажатым" постоянно
        boolean down = !gui && (mc.options.sneakKey.isPressed() || physicallyDown(mc.options.sprintKey));
        if (keyStartTick < 0 && (fwd || back || left || right || up || down)) keyStartTick = tick;

        float yaw = mc.player.getYaw();
        boolean steer = followCamera.get();
        if (steer) {
            // нос поворачивается к камере не мгновенно, а с ограниченной скоростью — как у настоящей лодки
            // (мгновенный разворот на 180° за тик — первое, на что смотрят античиты)
            float by = boat.getYaw();
            float diff = MathHelper.wrapDegrees(yaw - by);
            float rate = turnRate.get().floatValue();
            boat.setYaw(by + MathHelper.clamp(diff, -rate, rate));
            yaw = boat.getYaw(); // едем туда, куда смотрит нос, а не боком
        }

        // желаемая горизонтальная скорость: с поворотом за камерой — только вперёд/назад по носу,
        // без него — WASD относительно камеры
        double f = (fwd ? 1 : 0) - (back ? 1 : 0);
        double s = steer ? 0 : (left ? 1 : 0) - (right ? 1 : 0);
        double tx = 0, tz = 0;
        if (f != 0 || s != 0) {
            double len = Math.sqrt(f * f + s * s);
            f /= len;
            s /= len;
            double rad = Math.toRadians(yaw);
            double sin = Math.sin(rad), cos = Math.cos(rad);
            double h = speed.get().doubleValue();
            tx = (-sin * f + cos * s) * h;
            tz = (cos * f + sin * s) * h;
        }

        double v = vSpeed.get().doubleValue();
        double ty;
        boolean onGroundOrWater = boat.isOnGround() || boat.isTouchingWater();
        switch (mode.get()) {
            case "Планирование" -> ty = up && !down ? v : down && !up ? -v : -glideFall.get().doubleValue();
            case "Прыжки" -> {
                // обычная физика, но с прыжком с воды/земли и мягким спуском
                ty = boat.getVelocity().y;
                if (up && !wasJump && onGroundOrWater) ty = jumpPower.get().doubleValue();
                if (!onGroundOrWater && ty < -0.08) ty = Math.max(ty, -0.6);
            }
            default -> ty = up && !down ? v : down && !up ? -v : 0;
        }
        wasJump = up;

        // плавный разгон/торможение (по горизонтали), вертикаль — сразу
        double k = MathHelper.clamp(accel.get().doubleValue(), 0.05, 1.0);
        double cx = current.x + (tx - current.x) * k;
        double cz = current.z + (tz - current.z) * k;
        if (Math.abs(cx) < 1e-3 && tx == 0) cx = 0;
        if (Math.abs(cz) < 1e-3 && tz == 0) cz = 0;

        // анти-кик: в воздухе раз в 40 тиков один тик заметного снижения
        if (!onGroundOrWater) airTicks++;
        else airTicks = 0;
        if (antiKick.get() && !mode.is("Прыжки") && airTicks > 0 && airTicks % 40 == 0 && ty > -0.04) ty = -0.04;

        current = new Vec3d(cx, ty, cz);
        boat.setVelocity(current);
        boat.fallDistance = 0f;
        mc.player.fallDistance = 0f;

        // журнал: каждый тик, пока что-то нажато или лодка движется
        double hs = Math.sqrt(cx * cx + cz * cz);
        boolean moving = hs > 0.001 || Math.abs(ty) > 0.001;
        if (moving && moveStartTick < 0) moveStartTick = tick;
        if (!moving) moveStartTick = -1;
        maxH = Math.max(maxH, hs);
        maxUp = Math.max(maxUp, ty);
        if (moving || fwd || back || left || right || up || down) {
            log(String.format(java.util.Locale.ROOT, "T p=%s v=%.3f,%.3f,%.3f h=%.1fb/s k=%s%s%s%s%s%s g=%d w=%d yaw=%.0f/%.0f",
                    fmt(boat.getPos()), cx, ty, cz, hs * 20,
                    fwd ? "W" : "", back ? "S" : "", left ? "A" : "", right ? "D" : "", up ? "^" : "", down ? "v" : "",
                    boat.isOnGround() ? 1 : 0, boat.isTouchingWater() ? 1 : 0, boat.getYaw(), mc.player.getYaw()));
        }
    }

    /** Реально ли зажата клавиша (минуя программные setPressed других модулей). */
    private static boolean physicallyDown(KeyBinding kb) {
        try {
            InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(kb);
            if (key == null || key.getCode() == InputUtil.UNKNOWN_KEY.getCode()) return false;
            long win = mc.getWindow().getHandle();
            if (key.getCategory() == InputUtil.Type.MOUSE) return GLFW.glfwGetMouseButton(win, key.getCode()) == GLFW.GLFW_PRESS;
            if (key.getCategory() == InputUtil.Type.KEYSYM) return InputUtil.isKeyPressed(win, key.getCode());
            return false;
        } catch (Throwable t) {
            return false;
        }
    }
}
