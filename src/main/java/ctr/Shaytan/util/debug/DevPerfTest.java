package ctr.Shaytan.util.debug;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.InactivityFpsLimit;
import net.minecraft.client.option.Perspective;

import java.io.File;
import java.time.Duration;

/**
 * Только для разработки (-Dshaytan.devperf=true, одиночная игра через quickPlay): замер кадра с Chams / HandAura
 * на себе (вид спереди, F5) и на руках. Печатает время кадра и GPU/CPU каждого прохода (см. {@link DevGpuProf}),
 * в отмеченных фазах пишет JFR (run/devperf_*.jfr) — где именно уходит CPU.
 * -Dshaytan.devperf.phases=0,1,3 — только эти фазы (по умолчанию все).
 */
public final class DevPerfTest {
    private DevPerfTest() {
    }

    private static int step = -1;
    private static long t0;
    private static int phase;
    private static jdk.jfr.Recording rec;

    /** Фазы: имя, вид (F5/1), Chams, HandAura, ItemGlow, писать JFR. Базы и эффекты чередуются — шум общий. */
    private static final String[][] PHASES = {
            {"F5 база", "F5", "0", "0", "0", "0"},
            {"F5 Chams+HandAura", "F5", "1", "1", "0", "0"},
            {"F5 база #2", "F5", "0", "0", "0", "1"},
            {"F5 Chams+HandAura #2", "F5", "1", "1", "0", "1"},
            {"F5 HandAura", "F5", "0", "1", "0", "0"},
            {"F5 Chams", "F5", "1", "0", "0", "0"},
            {"F5 база #3", "F5", "0", "0", "0", "0"},
            {"1л база", "1", "0", "0", "0", "0"},
            {"1л ItemGlow", "1", "0", "0", "1", "1"},
            {"1л HandAura", "1", "0", "1", "0", "0"},
            {"1л база #2", "1", "0", "0", "0", "0"},
            {"1л HandAura+ItemGlow", "1", "0", "1", "1", "0"},
    };
    private static final long WARM = 1500, MEASURE = 4000;

    public static void tick(MinecraftClient mc) {
        if (!DevGpuProf.ON) return;
        if (mc.player == null || mc.world == null || mc.getServer() == null || step >= 99) return;
        long now = System.currentTimeMillis();
        if (step == -1) {
            step = 0;
            t0 = now;
            return;
        }
        mc.options.pauseOnLostFocus = false;
        long el = now - t0;
        switch (step) {
            case 0 -> {
                if (el < 5000) return;
                if (mc.currentScreen != null) mc.setScreen(null);
                mc.options.getEnableVsync().setValue(false);
                mc.options.getMaxFps().setValue(260);
                mc.options.getInactivityFpsLimit().setValue(InactivityFpsLimit.MINIMIZED);
                DevVisualTest.setupWorld(mc);
                // как в игре у пользователя
                DevVisualTest.setting("Chams", "Стиль", "Шёлк");
                DevVisualTest.setting("Chams", "Цвет", "Тема");
                DevVisualTest.setting("Chams", "Кому", "Игроки,Друзья,Я");
                DevVisualTest.setting("Chams", "Сквозь стены", true);
                DevVisualTest.setting("Chams", "Скрыть скин", false);
                DevVisualTest.setting("Chams", "Прозрачность", 1.0);
                DevVisualTest.setting("Chams", "Скорость", 2.35);
                DevVisualTest.setting("Chams", "Контур", 1.25);
                DevVisualTest.setting("HandAura", "Где", "Руки,Я");
                DevVisualTest.setting("HandAura", "Цвет", "Тема");
                DevVisualTest.setting("HandAura", "Туман", 0.6);
                DevVisualTest.setting("HandAura", "Свечение", 1.9);
                DevVisualTest.setting("HandAura", "Контур", 1.5);
                DevVisualTest.setting("HandAura", "Пар сверху", 1.0);
                DevVisualTest.setting("HandAura", "Высота пара", 1.0);
                DevVisualTest.setting("HandAura", "Качество", "Быстро");
                DevVisualTest.setting("ItemGlow", "Качество", "Красиво");
                DevVisualTest.setting("ItemGlow", "Радиус", 12.0);
                // прогрев: чанки вокруг догружаются, JIT и частоты видеокарты устаканиваются
                DevVisualTest.enable("Chams", true);
                DevVisualTest.enable("HandAura", true);
                DevVisualTest.enable("ItemGlow", true);
                mc.options.setPerspective(Perspective.THIRD_PERSON_FRONT);
                System.out.println("[DevPerf] прогрев 25 с");
                step = 1;
                t0 = now;
            }
            case 1 -> {
                if (el < 25000) return;
                mc.player.getInventory().selectedSlot = 0;
                if (Boolean.getBoolean("shaytan.devaurachk")) {
                    // манекен рядом — проверка пара на других игроках
                    var dummy = new net.minecraft.client.network.OtherClientPlayerEntity(mc.world,
                            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "DevDummy"));
                    dummy.refreshPositionAndAngles(mc.player.getX() + 1.4, mc.player.getY(), mc.player.getZ() + 0.4, 0f, 0f);
                    dummy.setHeadYaw(0f);
                    dummy.setBodyYaw(0f);
                    for (var slot : new net.minecraft.entity.EquipmentSlot[]{net.minecraft.entity.EquipmentSlot.HEAD, net.minecraft.entity.EquipmentSlot.CHEST,
                            net.minecraft.entity.EquipmentSlot.LEGS, net.minecraft.entity.EquipmentSlot.MAINHAND})
                        dummy.equipStack(slot, mc.player.getEquippedStack(slot).copy());
                    mc.world.addEntity(dummy);
                    DevVisualTest.setting("HandAura", "Где", "Руки,Я,Игроки");
                    if (ctr.Shaytan.modules.render.HandAura.INSTANCE != null) ctr.Shaytan.modules.render.HandAura.INSTANCE.devRecheck();
                }
                skipFiltered();
                if (phase >= PHASES.length) {
                    finish(mc);
                    return;
                }
                apply(mc, PHASES[phase]);
                step = 2;
                t0 = now;
            }
            case 2 -> {
                if (el < WARM) return;
                DevGpuProf.reset();
                if (PHASES[phase][5].equals("1") && Boolean.getBoolean("shaytan.devperf.jfr")) startJfr();
                step = 3;
                t0 = now;
            }
            case 3 -> {
                if (el < MEASURE) return;
                String[] p = PHASES[phase];
                System.out.println(DevGpuProf.report(p[0]));
                stopJfr(mc, p[0]);
                if (p[0].equals("F5 Chams+HandAura")) {
                    DevGpuProf.freezeTime = true;
                    step = 4;
                    t0 = now;
                    return;
                }
                nextPhase(mc, now);
            }
            case 4 -> {
                if (el < 300) return;
                DevVisualTest.shot(mc, "devperf_both");
                DevGpuProf.freezeTime = false;
                nextPhase(mc, now);
            }
            default -> {
            }
        }
    }

    /** -Dshaytan.devperf.phases=0,1,3 — только эти фазы (номера в PHASES). */
    private static void skipFiltered() {
        String only = System.getProperty("shaytan.devperf.phases");
        if (only == null || only.isBlank()) return;
        java.util.Set<Integer> keep = new java.util.HashSet<>();
        for (String part : only.split(",")) {
            try {
                keep.add(Integer.parseInt(part.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        while (phase < PHASES.length && !keep.contains(phase)) phase++;
    }

    private static void startJfr() {
        try {
            rec = new jdk.jfr.Recording();
            rec.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(1));
            rec.start();
        } catch (Throwable t) {
            rec = null;
            System.out.println("[DevPerf] JFR не запустился: " + t);
        }
    }

    private static void stopJfr(MinecraftClient mc, String name) {
        if (rec == null) return;
        try {
            rec.stop();
            File f = new File(mc.runDirectory, "devperf_" + name.replaceAll("[^A-Za-z0-9а-яА-Я]+", "_") + ".jfr");
            rec.dump(f.toPath());
            System.out.println("[DevPerf] JFR: " + f.getAbsolutePath());
        } catch (Throwable t) {
            System.out.println("[DevPerf] JFR не сохранился: " + t);
        } finally {
            rec.close();
            rec = null;
        }
    }

    private static void nextPhase(MinecraftClient mc, long now) {
        phase++;
        skipFiltered();
        if (phase >= PHASES.length) {
            finish(mc);
            return;
        }
        apply(mc, PHASES[phase]);
        step = 2;
        t0 = now;
    }

    private static void finish(MinecraftClient mc) {
        DevVisualTest.enable("Chams", false);
        DevVisualTest.enable("HandAura", false);
        DevVisualTest.enable("ItemGlow", false);
        mc.options.setPerspective(Perspective.FIRST_PERSON);
        System.out.println("[DevPerf] готово");
        step = 99;
    }

    private static void apply(MinecraftClient mc, String[] p) {
        boolean f5 = p[1].equals("F5");
        mc.options.setPerspective(f5 ? Perspective.THIRD_PERSON_FRONT : Perspective.FIRST_PERSON);
        mc.player.setYaw(0f);
        mc.player.setPitch(f5 ? 10f : 12f);
        DevVisualTest.enable("Chams", p[2].equals("1"));
        DevVisualTest.enable("HandAura", p[3].equals("1"));
        DevVisualTest.enable("ItemGlow", p[4].equals("1"));
        System.out.println("[DevPerf] фаза: " + p[0]);
    }
}
