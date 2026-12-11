package ctr.Shaytan.modules.render;

import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

import java.awt.*;

@FunctionAnnotation(name = "ClickGUI", desc = "Меню клиента и его оформление", type = Type.Render, key = GLFW.GLFW_KEY_RIGHT_SHIFT)
public class ClickGUI extends Function {
    public final ModeSetting colorGUI = new ModeSetting("Фон окна", "Графит", "Графит", "Чёрный");
    public final ModeSetting openAnimation = new ModeSetting("Анимация", "Всплытие", "Всплытие", "Перелистывание", "Волна", "Линза", "Шторка");
    public final SliderSetting scale = new SliderSetting("Масштаб", 1.0f, 0.5f, 1.5f, 0.05f);
    public final SliderSetting alpha = new SliderSetting("Прозрачность", 230f, 120f, 255f, 1f);
    public final BooleanSetting blur = new BooleanSetting("Размытие фона", true);
    public final BooleanSetting shadows = new BooleanSetting("Тени", true);
    public final BooleanSetting glow = new BooleanSetting("Свечение активных", true);
    public final BooleanSetting typeToSearch = new BooleanSetting("Поиск при вводе", true, "Начни печатать — и текст сразу уйдёт в поиск");
    public final ModeSetting vignette = new ModeSetting("Виньетка", "Мягкая", "Мягкая", "Сильная", "Выкл");
    public final SliderSetting combatDeprecatedModalShownCount = new SliderSetting("CombatDeprecatedModalShownCount", 0f, 0f, 3f, 1f, () -> false);

    public ClickGUI() {
        addSettings(colorGUI, openAnimation, scale, alpha, blur, glow, typeToSearch, vignette, combatDeprecatedModalShownCount);
    }

    /** Основа окна: цвет и плотность. */
    public Color getGuiColor() {
        int a = alpha.get().intValue();
        if (colorGUI.is("Чёрный")) return new Color(6, 6, 9, a);
        return new Color(14, 13, 22, a);
    }

    @Override
    public void onEvent(Event event) {
    }

    @Override
    public void onEnable() {
        setState(false);
        super.onEnable();
    }
}
