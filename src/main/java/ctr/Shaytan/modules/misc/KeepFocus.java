package ctr.Shaytan.modules.misc;

import net.minecraft.client.option.KeyBinding;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;

/**
 * Игра думает, что окно в фокусе, даже если её свернуть или переключиться на другое окно:
 * меню паузы (Esc) не открывается, автокликер/автоеда/боты продолжают работать.
 * Подмена фокуса — в MixinMinecraftClient#onWindowFocusChanged.
 */
@FunctionAnnotation(name = "KeepFocus", desc = "Игра работает свёрнутой: без меню паузы при потере фокуса", type = Type.Misc,
        keywords = {"фокус", "свернуть", "пауза", "afk", "афк", "фон", "focus", "background", "alt-tab"})
public class KeepFocus extends Function {
    private final BooleanSetting releaseKeys = new BooleanSetting("Отпускать клавиши", true,
            "При сворачивании отпустить зажатые клавиши, чтобы персонаж не шёл сам");

    private static KeepFocus instance;
    private boolean realFocused = true;

    public KeepFocus() {
        instance = this;
        addSettings(releaseKeys);
    }

    /** Вызывается из миксина: подменять ли потерю фокуса. */
    public static boolean active() {
        return instance != null && instance.state && !ClientManager.legitMode;
    }

    @Override
    protected void onEnable() {
        realFocused = isReallyFocused();
        if (mc != null) mc.onWindowFocusChanged(true);
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        // вернуть настоящее состояние окна
        if (mc != null && mc.getWindow() != null) mc.onWindowFocusChanged(isReallyFocused());
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate)) return;
        boolean now = isReallyFocused();
        if (realFocused && !now && releaseKeys.get()) {
            KeyBinding.unpressAll();
        }
        realFocused = now;
    }

    private boolean isReallyFocused() {
        if (mc == null || mc.getWindow() == null) return true;
        return GLFW.glfwGetWindowAttrib(mc.getWindow().getHandle(), GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE;
    }
}
