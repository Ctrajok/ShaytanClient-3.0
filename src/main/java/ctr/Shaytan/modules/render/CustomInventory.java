package ctr.Shaytan.modules.render;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.util.render.ContainerStyle;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.math.MatrixStack;

/**
 * Все игровые окна (инвентарь, креатив, сундуки, печи, зельеварки, верстак, наковальня...) — в едином
 * стиле клиента: тёмное гладкое стекло, тонкая кромка темы, углублённые слоты, свои векторные иконки и
 * плавные индикаторы. Вся отрисовка — в {@link ContainerStyle}, сюда приходят вызовы из миксинов.
 */
@FunctionAnnotation(name = "Inventory", desc = "Инвентарь и все контейнеры в стиле клиента", type = Type.Render, keywords = {"инвентарь", "inventory", "сундук", "контейнер", "печь", "зельеварка"})
public class CustomInventory extends Function {
    private final ModeSetting style = new ModeSetting("Фон окна", "Стекло", "Стекло", "Тёмный");
    private final BooleanSetting tooltips = new BooleanSetting("Свои подсказки", true, "Подсказки предметов и плашки эффектов в том же стекле");

    /** true только на время отрисовки ванильного фона контейнера — в этот момент текстуры окна подменяются. */
    public static boolean tinting = false;

    public CustomInventory() {
        addSettings(style, tooltips);
    }

    /** Активен ли стиль контейнеров. */
    public static boolean styleActive() {
        if (ClientManager.legitMode || Manager.FUNCTION_MANAGER == null) return false;
        CustomInventory inv = Manager.FUNCTION_MANAGER.customInventory;
        return inv != null && inv.state;
    }

    /** Свои подсказки и плашки эффектов (вне фона окна). */
    public static boolean tooltipsActive() {
        return styleActive() && Manager.FUNCTION_MANAGER.customInventory.tooltips.get();
    }

    @Override
    public void onEvent(Event event) {
        // вся работа идёт через MixinHandledScreen / MixinDrawContext
    }

    /** Перед ванильным drawBackground: стекло окна (и ниша под игрока в инвентаре). */
    public void beforeBackground(DrawContext ctx, int x, int y, int w, int h) {
        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        ContainerStyle.panel(m, x, y, w, h, 9f, style.is("Стекло"));
        if (mc.currentScreen instanceof InventoryScreen) ContainerStyle.niche(m, x + 26, y + 8, 49, 70);
        tinting = true;
    }

    /** Сразу после ванильного drawBackground: слоты, стрелки, огонь, шкалы. */
    public void afterBackground(DrawContext ctx, net.minecraft.screen.ScreenHandler handler, int x, int y) {
        tinting = false;
        ctx.draw();
        ContainerStyle.slots(ctx.getMatrices(), handler, x, y);
        ContainerStyle.overlays(ctx, mc.currentScreen, handler, x, y);
    }

    @Override
    protected void onDisable() {
        tinting = false;
        super.onDisable();
    }
}
