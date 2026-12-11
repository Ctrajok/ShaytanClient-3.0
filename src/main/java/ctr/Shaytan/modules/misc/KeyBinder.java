package ctr.Shaytan.modules.misc;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.screens.keybinder.KeyBinderScreen;

/**
 * Открывает меню биндов: кнопка → команда или слово в чат.
 * Сам модуль не остаётся включённым — как ClickGUI, он только открывает окно.
 */
@FunctionAnnotation(name = "KeyBinder", desc = "Меню биндов: кнопка отправляет команду или текст в чат", type = Type.Misc,
        keywords = {"бинд", "бинды", "макрос", "macro", "bind", "кнопка", "чат"})
public class KeyBinder extends Function {

    @Override
    public void onEvent(Event event) {
    }

    @Override
    protected void onEnable() {
        setState(false);
        if (mc != null) {
            mc.execute(() -> mc.setScreen(new KeyBinderScreen(mc.currentScreen)));
        }
        super.onEnable();
    }
}
