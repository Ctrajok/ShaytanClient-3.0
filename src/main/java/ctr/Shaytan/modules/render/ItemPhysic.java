package ctr.Shaytan.modules.render;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.ModeSetting;

@FunctionAnnotation(name = "ItemPhysic", desc = "Красиво лежат предметы на земле", type = Type.Render,
        keywords = {"предметы", "items", "физика"})
public class ItemPhysic extends Function {

    public final ModeSetting mode = new ModeSetting("Физика", "Обычная", "Обычная", "2D");

    public ItemPhysic() {
        addSettings(mode);
    }

    @Override
    public void onEvent(Event event) {
    }
}
