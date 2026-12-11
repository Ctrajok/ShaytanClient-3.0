package ctr.Shaytan.modules.render;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.ModeSetting;

@FunctionAnnotation(name = "Cape", desc = "Клиентский плащ", type = Type.Render)
public class Cape extends Function {

    public final ModeSetting mode = new ModeSetting("Кому", "Я+друзья", "Я+друзья", "Только я", "Только друзья");

    public Cape() {
        addSettings(mode);
    }

    @Override
    public void onEvent(Event event) {
        // Рендера нет, логика только в миксине по состоянию модуля
    }
}
