package ctr.Shaytan.modules.misc;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.screens.anvil.AnvilFormatPanel;

/**
 * Кнопка "Aa" у наковальни: цвета, стили (жирный, курсив, магия…) и градиенты для названия предмета.
 * Сама панель — {@link AnvilFormatPanel}.
 */
@FunctionAnnotation(name = "AnvilFormat", desc = "Кнопка у наковальни: цвета, стили и градиенты для названия", type = Type.Misc,
        keywords = {"наковальня", "anvil", "цвет", "название", "переименовать", "градиент", "шрифт", "rename", "color"})
public class AnvilFormat extends Function {

    public AnvilFormat() {
        AnvilFormatPanel.register(() -> state && !ClientManager.legitMode);
    }

    @Override
    public void onEvent(Event event) {
    }
}
