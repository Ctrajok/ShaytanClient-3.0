package ctr.Shaytan.util.render;

import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.modules.render.Animations;

/** Общее состояние анимации таба (появление/уход) для миксинов PlayerListHud и InGameHud. */
public final class TabAnimState {
    private TabAnimState() {
    }

    /** Прогресс 0..1. */
    public static float progress = 0f;
    /** true — текущий вызов render сделан нами, чтобы доиграть уход. */
    public static boolean closingCall = false;
    public static boolean renderedThisFrame = false;
    private static long lastNanos = 0L;

    public static void advance(boolean opening) {
        long now = System.nanoTime();
        float dt = lastNanos == 0L ? 0.016f : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        float step = dt * 1000f / Animations.dur(opening ? 300f : 220f);
        progress = MathHelper.clamp(progress + (opening ? step : -step), 0f, 1f);
    }

    /** Таб не рисуется — сброс, чтобы при следующем открытии не было скачка времени. */
    public static void idle() {
        lastNanos = 0L;
        progress = 0f;
    }
}
