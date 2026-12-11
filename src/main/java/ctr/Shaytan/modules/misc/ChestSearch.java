package ctr.Shaytan.modules.misc;

import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;

import java.util.Locale;

/**
 * Умный поиск в сундуках. Поле над сундуком принимает ввод ТОЛЬКО после клика по нему.
 * Подходит предмет, если каждое слово запроса встречается в названии (начало слова,
 * подстрока или целое слово) или в английском id предмета.
 * Сброс: ESC / Enter, клик мимо поля или когда берёшь предмет из сундука.
 * Клавиша E (русская «у») при активном поле печатает букву, а не закрывает сундук.
 */
@FunctionAnnotation(name = "ChestSearch", desc = "Поиск предметов в сундуках (клик по полю над сундуком)", type = Type.Misc,
        keywords = {"сундук", "поиск", "chest", "search"})
public class ChestSearch extends Function {
    public static String query = "";
    public static boolean focused = false;

    @Override
    public void onEvent(Event event) {
    }

    @Override
    protected void onDisable() {
        reset();
        super.onDisable();
    }

    public static void reset() {
        query = "";
        focused = false;
    }

    /** Показано ли поле поиска над этим окном (сундук/шалкер при включённом модуле). */
    public static boolean fieldShown(Object screen) {
        if (ctr.Shaytan.manager.ClientManager.legitMode || ctr.Shaytan.manager.Manager.FUNCTION_MANAGER == null) return false;
        if (!(screen instanceof net.minecraft.client.gui.screen.ingame.GenericContainerScreen)
                && !(screen instanceof net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen)) return false;
        for (Function f : ctr.Shaytan.manager.Manager.FUNCTION_MANAGER.getFunctions()) {
            if (f instanceof ChestSearch) return f.state;
        }
        return false;
    }

    /** Верх поля поиска относительно верха окна (y окна − 17). */
    public static final int FIELD_TOP_OFFSET = 17;

    public static boolean matches(ItemStack stack) {
        String q = normalize(query.trim());
        if (q.isEmpty()) return true;
        if (stack.isEmpty()) return false;
        String name = normalize(stack.getName().getString());
        String id = Registries.ITEM.getId(stack.getItem()).getPath().replace('_', ' ');
        for (String token : q.split("\\s+")) {
            if (token.isEmpty()) continue;
            if (!name.contains(token) && !id.contains(token)) return false;
        }
        return true;
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }
}
