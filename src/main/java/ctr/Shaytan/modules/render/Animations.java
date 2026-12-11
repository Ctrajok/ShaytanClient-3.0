package ctr.Shaytan.modules.render;

import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

/**
 * Анимации интерфейса: таб (появление и уход), открытие чата, печать/удаление букв,
 * появление новых сообщений. У каждого — несколько вариантов и общая скорость.
 * Сами анимации — в миксинах (MixinPlayerListAnimation, MixinChatAnimation, MixinChatHudAnimation).
 */
@FunctionAnnotation(name = "Animations", desc = "Анимации таба, чата, печати и сообщений", type = Type.Render,
        keywords = {"анимации", "таб", "чат", "tab", "chat", "animation"})
public class Animations extends Function {
    public static Animations INSTANCE;

    public final ModeSetting tab = new ModeSetting("Таб", "Выезд", "Выезд", "Масштаб", "Шторка", "Проявление", "Нет");
    public final ModeSetting chatOpen = new ModeSetting("Открытие чата", "Снизу", "Снизу", "Масштаб", "Проявление", "Нет");
    public final ModeSetting typing = new ModeSetting("Печать букв", "Прыжок", "Прыжок", "Волна", "Неон", "Нет");
    public final ModeSetting deleting = new ModeSetting("Удаление букв", "Падение", "Падение", "Растворение", "Взрыв", "Нет");
    public final BooleanSetting caret = new BooleanSetting("Плавный курсор", true);
    public final ModeSetting messages = new ModeSetting("Новые сообщения", "Слева", "Слева", "Снизу", "Печать", "Проявление", "Нет");
    public final SliderSetting speed = new SliderSetting("Скорость", 1.0f, 0.4f, 2.5f, 0.1f);

    public Animations() {
        INSTANCE = this;
        state = true;
        addSettings(tab, chatOpen, typing, deleting, caret, messages, speed);
    }

    @Override
    public void onEvent(Event event) {
    }

    /** Текущий вариант для настройки, "Нет", если модуль выключен или включён legit-режим. */
    public static String mode(ModeSetting s) {
        Animations a = INSTANCE;
        if (a == null || !a.state || ClientManager.legitMode) return "Нет";
        return s.get();
    }

    public static boolean on(ModeSetting s) {
        return !"Нет".equals(mode(s));
    }

    /** Длительность с учётом скорости. */
    public static float dur(float ms) {
        Animations a = INSTANCE;
        float k = a == null ? 1f : a.speed.get().floatValue();
        return ms / MathHelper.clamp(k, 0.1f, 5f);
    }

    public static float easeOutCubic(float t) {
        float u = 1f - MathHelper.clamp(t, 0f, 1f);
        return 1f - u * u * u;
    }

    public static float easeOutBack(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        float c = 1.5f, u = t - 1f;
        return 1f + (c + 1f) * u * u * u + c * u * u;
    }
}
