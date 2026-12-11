package ctr.Shaytan.modules.render;

import net.minecraft.client.render.*;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventPacket;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.events.impl.world.EventFog;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

@SuppressWarnings("All")
@FunctionAnnotation(name = "World", desc = "Время суток, погода, небо, северное сияние и звёзды", type = Type.Render,
        keywords = {"небо", "время", "погода", "сияние", "аврора", "звёзды", "туман", "sky", "aurora", "stars"})
public class World extends Function {

    // ---- время и погода
    private final ModeSetting time = new ModeSetting("Время", "Не менять", "Не менять", "День", "Закат", "Ночь", "Своё", "Цикл");
    private final SliderSetting customTime = new SliderSetting("Своё время", 6000, 0, 24000, 100, () -> time.is("Своё"));
    private final SliderSetting cycleSpeed = new SliderSetting("Скорость цикла", 20, 1, 400, 1, () -> time.is("Цикл"));
    private final ModeSetting weather = new ModeSetting("Погода", "Не менять", "Не менять", "Ясно", "Дождь", "Гроза");

    // ---- небо
    public final ModeSetting sky = new ModeSetting("Небо", "Обычное", "Обычное", "Цвет темы", "Свой цвет", "Закат", "Космос", "Аврора");
    public final ColorSetting skyColor = new ColorSetting("Цвет неба", 0xFF5B8CFF, () -> sky.is("Свой цвет"));

    // ---- северное сияние
    public final BooleanSetting aurora = new BooleanSetting("Северное сияние", false);
    public final ModeSetting auroraColor = new ModeSetting(() -> aurora.get() || sky.is("Аврора"), "Цвет сияния", "Классика", "Классика", "Фиолетовое", "Тема", "Свой");
    public final ColorSetting auroraCustom = new ColorSetting("Свой цвет сияния", 0xFF4BFFB0, () -> (aurora.get() || sky.is("Аврора")) && auroraColor.is("Свой"));
    public final SliderSetting auroraBrightness = new SliderSetting("Яркость сияния", 1.0f, 0.2f, 2.0f, 0.05f, () -> aurora.get() || sky.is("Аврора"));
    public final BooleanSetting auroraDay = new BooleanSetting("Сияние днём", false, "Шторы сияния видно и днём (в небе \"Аврора\" — всегда)",
            () -> aurora.get() || sky.is("Аврора"));
    public final BooleanSetting endSky = new BooleanSetting("Небо в Энде", true, "Своё небо и сияние вместо тёмной текстуры Энда");
    // ---- облака
    public final ModeSetting clouds = new ModeSetting("Облака", "Всегда", "Не менять", "Всегда", "Скрыть");
    public final ModeSetting cloudTint = new ModeSetting(() -> !clouds.is("Скрыть"), "Цвет облаков", "Под небо", "Обычный", "Под небо", "Свой");
    public final ColorSetting cloudColor = new ColorSetting("Свой цвет облаков", 0xFFFFB3F0, () -> !clouds.is("Скрыть") && cloudTint.is("Свой"));

    // ---- звёзды
    public final ModeSetting stars = new ModeSetting("Звёзды", "Яркие", "Обычные", "Яркие", "Цветные", "Падающие", "Скрыть");
    public final SliderSetting starDensity = new SliderSetting("Количество звёзд", 1.0f, 0.3f, 2.5f, 0.05f,
            () -> !stars.is("Обычные") && !stars.is("Скрыть"));
    public final BooleanSetting liveStars = new BooleanSetting("Живые звёзды", true,
            "Мерцают, редко вспыхивают, медленно плывут и чуть отстают при повороте камеры — небо объёмное",
            () -> !stars.is("Обычные") && !stars.is("Скрыть") || sky.is("Космос"));
    public final BooleanSetting comets = new BooleanSetting("Кометы", true, "Пролетающие кометы с хвостами и метеоры в небе \"Космос\"",
            () -> sky.is("Космос"));

    // ---- производительность неба
    public final ModeSetting skyQuality = new ModeSetting("Качество неба", "Макс. FPS", "Макс. FPS", "Баланс", "Красиво");

    // ---- туман
    public final BooleanSetting fog = new BooleanSetting("Туман", false);
    public final SliderSetting fogEnd = new SliderSetting("Дальность тумана", 160, 16, 500, 1, fog::get);
    public final ModeSetting fogColorMode = new ModeSetting(fog::get, "Цвет тумана", "Тема", "Тема", "Свой");
    public final ColorSetting fogColor = new ColorSetting("Свой цвет тумана", 0xFF7A4BFF, () -> fog.get() && fogColorMode.is("Свой"));

    private boolean timeOn() {
        return !time.is("Не менять");
    }

    private boolean weatherOn() {
        return !weather.is("Не менять");
    }

    /*
     * Время суток. Почему небо мигало:
     *  1) переход считался от ПОЛНОГО времени мира (миллионы тиков) к 1000 — за 12 тиков небо
     *     проматывало сотни суток: день-ночь-день вспышками;
     *  2) подменялось только World.getTimeOfDay(), а цвет неба/звёзд берётся из свойств мира
     *     (getLunarTime) — солнце стояло по-нашему, а цвет неба жил по реальному времени;
     *  3) сервер присылает пакеты дождя и вспышки молний — между пакетом и нашим тиком небо
     *     успевало потемнеть/вспыхнуть на кадр.
     * Теперь время 0..24000 с переходом по кратчайшему пути, пишется прямо в мир, дождь и молнии
     * при выбранной погоде подменяются на чтении.
     */
    private String lastTimeMode = null;
    private float lastCustomTime = Float.NaN;
    private double transitionFrom = 0, transitionTo = 0;
    private int transitionStep = 0;
    private static final int TIME_TRANSITION_TICKS = 16;

    private double curTime = -1, prevTime = -1; // 0..24000
    private long dayBase = 0L;
    private net.minecraft.client.world.ClientWorld lastWorld = null;

    public boolean isTimeOverrideActive() {
        return state && timeOn() && curTime >= 0;
    }

    public long getAppliedTimeOfDay() {
        return dayBase + (long) curTime;
    }

    /** Плавное время суток для кадра (между тиками), 0..24000. */
    public double skyTime(float tickDelta) {
        double d = curTime - prevTime;
        if (d < -12000) d += 24000;
        if (d > 12000) d -= 24000;
        return wrap(prevTime + d * tickDelta);
    }

    private static double wrap(double t) {
        t %= 24000.0;
        return t < 0 ? t + 24000.0 : t;
    }

    /** Подмена дождя/грозы на чтении (NaN — не трогаем). */
    public float rainOverride() {
        if (!state || !weatherOn()) return Float.NaN;
        return weather.is("Ясно") ? 0f : 1f;
    }

    public float thunderOverride() {
        if (!state || !weatherOn()) return Float.NaN;
        return weather.is("Гроза") ? 1f : 0f;
    }

    /** Небо полностью рисует наш шейдер (вместо ванильного купола). */
    public boolean isSkyShaderActive() {
        // свой туман тоже рисуем шейдером: небо заливается его цветом, без чёрного купола над туманом
        return state && (!sky.is("Обычное") || fog.get() || aurora.get() || customStars());
    }

    /** Ванильное небо + наши слои поверх (сияние и/или свои звёзды). */
    public boolean isSkyOverlayActive() {
        return false; // всё небо рисует шейдер целиком (надёжнее, чем добавка поверх ванили)
    }

    /** Свои звёзды вместо ванильных (или звёзды скрыты). */
    public boolean customStars() {
        return state && !stars.is("Обычные");
    }

    /** Режим звёзд для шейдера: 0 — ванильные, 1 — яркие, 2 — цветные, 3 — падающие, 4 — скрыты. */
    public int starMode() {
        return switch (stars.get()) {
            case "Яркие" -> 1;
            case "Цветные" -> 2;
            case "Падающие" -> 3;
            case "Скрыть" -> 4;
            default -> 0;
        };
    }

    /** Режим неба для шейдера: 0 — ванильное, 1 — тема, 2 — свой цвет, 3 — закат, 4 — космос. */
    public int skyMode() {
        return switch (sky.get()) {
            case "Цвет темы" -> 1;
            case "Свой цвет" -> 2;
            case "Закат" -> 3;
            case "Космос" -> 4;
            case "Аврора" -> 5;
            default -> 0;
        };
    }

    /** Цвета сияния: два оттенка штор. */
    public int[] auroraColors() {
        if (auroraColor.is("Тема")) {
            return new int[]{Manager.STYLE_MANAGER.getFirstColor(), Manager.STYLE_MANAGER.getSecondColor()};
        }
        if (auroraColor.is("Свой")) {
            int c = auroraCustom.get();
            float[] hsb = Color.RGBtoHSB((c >> 16) & 255, (c >> 8) & 255, c & 255, null);
            int c2 = Color.HSBtoRGB(hsb[0] + 0.12f, Math.min(1f, hsb[1] * 0.9f), Math.min(1f, hsb[2] * 1.05f + 0.05f));
            return new int[]{c, c2};
        }
        if (auroraColor.is("Фиолетовое") || sky.is("Аврора")) {
            return new int[]{0xFFFF4FD8, 0xFF7A4DFF}; // розово-малиновый низ -> фиолетовый верх
        }
        return new int[]{0xFF33FF99, 0xFF8A4DFF}; // классика: зелёный -> фиолетовый
    }

    /** Яркость сияния для шейдера: включено — по ползунку; небо "Аврора" — сияние всегда есть. */
    public float auroraStrength() {
        if (aurora.get()) return auroraBrightness.get().floatValue();
        return sky.is("Аврора") ? auroraBrightness.get().floatValue() : 0f;
    }

    /** 0..1: насколько сияние видно днём. */
    public float auroraDayValue() {
        if (sky.is("Аврора")) return auroraDay.get() ? 1f : 0.65f;
        return auroraDay.get() ? 1f : 0f;
    }

    /** Небо Энда рисуем своим шейдером. */
    public boolean isEndSkyActive() {
        return state && endSky.get() && (!sky.is("Обычное") || aurora.get() || customStars());
    }

    /** Облака должны быть видны (модуль Optimizer их не выключает). */
    public boolean forcesClouds() {
        return state && clouds.is("Всегда");
    }

    /** Цвет облаков (ARGB): подмешиваем цвета неба — облака в тон небу, как на закате. */
    public int tintClouds(int vanilla) {
        if (!state || clouds.is("Скрыть") || cloudTint.is("Обычный")) return vanilla;
        int target;
        float k;
        if (cloudTint.is("Свой")) {
            target = cloudColor.get();
            k = 0.65f;
        } else {
            int[] au = auroraColors();
            switch (skyMode()) {
                case 1 -> target = ColorUtil.interpolateColor(Manager.STYLE_MANAGER.getFirstColor(), 0xFFFFFFFF, 0.45f);
                case 2 -> target = ColorUtil.interpolateColor(skyColor.get(), 0xFFFFFFFF, 0.45f);
                case 3 -> target = 0xFFFFB38A;
                case 4 -> target = ColorUtil.interpolateColor(Manager.STYLE_MANAGER.getSecondColor(), 0xFFFFFFFF, 0.35f);
                case 5 -> target = ColorUtil.interpolateColor(au[0], au[1], 0.35f);
                default -> {
                    if (!aurora.get()) return vanilla;
                    target = ColorUtil.interpolateColor(au[0], 0xFFFFFFFF, 0.5f);
                }
            }
            k = skyMode() == 5 ? 0.55f : 0.35f;
        }
        int a = vanilla >>> 24;
        int vr = (vanilla >> 16) & 255, vg = (vanilla >> 8) & 255, vb = vanilla & 255;
        float lum = (vr * 0.299f + vg * 0.587f + vb * 0.114f) / 255f; // ночью облака тёмные — сохраняем яркость
        int tr = (int) (((target >> 16) & 255) * lum), tg = (int) (((target >> 8) & 255) * lum), tb = (int) ((target & 255) * lum);
        int r = (int) (vr + (tr - vr) * k), g = (int) (vg + (tg - vg) * k), b = (int) (vb + (tb - vb) * k);
        return (a << 24) | (MathHelper.clamp(r, 0, 255) << 16) | (MathHelper.clamp(g, 0, 255) << 8) | MathHelper.clamp(b, 0, 255);
    }

    public World() {
        addSettings(time, customTime, cycleSpeed, weather,
                sky, skyColor,
                aurora, auroraColor, auroraCustom, auroraBrightness, auroraDay, endSky,
                clouds, cloudTint, cloudColor,
                stars, starDensity, liveStars, comets,
                skyQuality,
                fog, fogEnd, fogColorMode, fogColor);
    }

    /**
     * Качество неба: 0 — макс. FPS, 1 — баланс, 2 — красиво.
     * Сияние и туманности рисуются в уменьшенную текстуру (они плавные), звёзды — всегда в полном разрешении.
     */
    public int skyQualityLevel() {
        return skyQuality.is("Красиво") ? 2 : skyQuality.is("Баланс") ? 1 : 0;
    }

    /** Доля разрешения экрана, в которой считается плавное небо (сияние, туманности, градиенты). */
    public float skyScale() {
        return switch (skyQualityLevel()) {
            case 2 -> 1f;
            case 1 -> 0.5f;
            default -> 0.4f;
        };
    }

    /** Слоёв сияния на пиксель (раньше всегда 32 — отсюда 50 FPS). */
    public int auroraSteps() {
        return switch (skyQualityLevel()) {
            case 2 -> 28;
            case 1 -> 18;
            default -> 12;
        };
    }

    @Override
    protected void onDisable() {
        lastTimeMode = null;
        lastCustomTime = Float.NaN;
        transitionStep = 0;
        curTime = prevTime = -1;
        lastWorld = null;
    }

    @Override
    public void onEvent(Event event) {
        if (mc.world == null) return;
        if (event instanceof EventPacket packet && packet.isReceivePacket()) {
            if (timeOn() && packet.getPacket() instanceof WorldTimeUpdateS2CPacket) packet.setCancel(true);
            if (weatherOn() && packet.getPacket() instanceof net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket gs) {
                var r = gs.getReason();
                if (r == net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket.RAIN_STARTED
                        || r == net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket.RAIN_STOPPED
                        || r == net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket.RAIN_GRADIENT_CHANGED
                        || r == net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket.THUNDER_GRADIENT_CHANGED) {
                    packet.setCancel(true);
                }
            }
        }

        if (event instanceof EventUpdate) {
            // облака: "Всегда" — включаем, если выключены (в т.ч. модулем Optimizer), "Скрыть" — выключаем
            var cm = mc.options.getCloudRenderMode();
            if (clouds.is("Всегда") && cm.getValue() == net.minecraft.client.option.CloudRenderMode.OFF) {
                cm.setValue(net.minecraft.client.option.CloudRenderMode.FANCY);
            } else if (clouds.is("Скрыть") && cm.getValue() != net.minecraft.client.option.CloudRenderMode.OFF) {
                cm.setValue(net.minecraft.client.option.CloudRenderMode.OFF);
            }
            if (mc.world != lastWorld) {
                // новый мир/сервер: заново берём его "сутки", без перехода
                lastWorld = mc.world;
                curTime = prevTime = -1;
                lastTimeMode = null;
            }
            if (!timeOn()) {
                lastTimeMode = null;
                lastCustomTime = Float.NaN;
                transitionStep = 0;
                curTime = prevTime = -1;
            } else {
                if (curTime < 0) {
                    long real = mc.world.getTimeOfDay(); // подмена ещё не активна — это реальное время
                    dayBase = Math.floorDiv(real, 24000L) * 24000L;
                    curTime = prevTime = wrap(real);
                }
                prevTime = curTime;
                String mode = time.get();
                float custom = customTime.get().floatValue();

                if (time.is("Цикл")) {
                    curTime = wrap(curTime + cycleSpeed.get().doubleValue());
                    lastTimeMode = mode;
                } else {
                    if (lastTimeMode == null || !lastTimeMode.equals(mode) || (time.is("Своё") && custom != lastCustomTime)) {
                        lastTimeMode = mode;
                        lastCustomTime = custom;
                        double d = resolveTime() - curTime;
                        if (d < -12000) d += 24000;
                        if (d > 12000) d -= 24000;
                        transitionFrom = curTime;
                        transitionTo = curTime + d;
                        transitionStep = 0;
                    }
                    transitionStep = Math.min(TIME_TRANSITION_TICKS, transitionStep + 1);
                    float t = transitionStep / (float) TIME_TRANSITION_TICKS;
                    t = t * t * (3f - 2f * t);
                    curTime = wrap(transitionFrom + (transitionTo - transitionFrom) * t);
                }
                // в сам мир: тогда и цвет неба, и звёзды, и луна считаются от одного и того же времени
                mc.world.setTime(mc.world.getTime(), dayBase + (long) curTime, false);
            }

            if (weatherOn()) {
                float rain = rainOverride(), thunder = thunderOverride();
                mc.world.setRainGradient(rain);
                mc.world.setThunderGradient(thunder);
                // вспышки молний красят небо в белый — при "Ясно"/"Дождь" их быть не должно
                if (thunder < 0.5f) mc.world.setLightningTicksLeft(0);
            }
        }

        if (event instanceof EventFog fogEvent && fog.get()) {
            int themeColor = fogColorMode.is("Свой") ? fogColor.get()
                    : ColorUtil.gradient(15, 360, Manager.STYLE_MANAGER.getFirstColor(), Manager.STYLE_MANAGER.getSecondColor());
            fogEvent.r = ((themeColor >> 16) & 0xFF) / 255.0f;
            fogEvent.g = ((themeColor >> 8) & 0xFF) / 255.0f;
            fogEvent.b = (themeColor & 0xFF) / 255.0f;
            fogEvent.alpha = 1.0f;
            fogEvent.start = fogEnd.get().floatValue() * 0.12f;
            fogEvent.end = fogEnd.get().floatValue();
            fogEvent.shape = FogShape.SPHERE;
            fogEvent.modified = true;
        }
    }

    private long resolveTime() {
        return switch (time.get()) {
            case "День" -> 1000L;
            case "Закат" -> 12500L;
            case "Ночь" -> 18000L;
            case "Своё" -> (long) customTime.get().floatValue();
            default -> 6000L;
        };
    }
}
