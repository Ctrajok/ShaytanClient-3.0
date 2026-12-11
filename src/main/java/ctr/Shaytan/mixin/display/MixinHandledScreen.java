package ctr.Shaytan.mixin.display;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.screen.ingame.ScreenHandlerProvider;
import net.minecraft.client.util.InputUtil;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.util.player.TimerUtil;

@Mixin(HandledScreen.class)
public abstract class MixinHandledScreen<T extends ScreenHandler> extends Screen implements ScreenHandlerProvider<T>,IMinecraft{

    @Unique
    private final TimerUtil timerUtil = new TimerUtil();

    @Shadow
    @Nullable
    protected Slot focusedSlot;

    @Shadow protected int x;
    @Shadow protected int y;
    @Shadow protected int backgroundWidth;
    @Shadow protected int backgroundHeight;

    @Inject(method = "renderBackground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screen/ingame/HandledScreen;drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V"))
    private void shaytan$beforeContainerBackground(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        ctr.Shaytan.modules.render.CustomInventory.tinting = false;
        if (ClientManager.legitMode || Manager.FUNCTION_MANAGER == null) return;
        ctr.Shaytan.modules.render.CustomInventory inv = Manager.FUNCTION_MANAGER.customInventory;
        if (inv != null && inv.state) {
            inv.beforeBackground(context, this.x, this.y, this.backgroundWidth, this.backgroundHeight);
        }
    }

    @Inject(method = "renderBackground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screen/ingame/HandledScreen;drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V", shift = At.Shift.AFTER))
    private void shaytan$afterContainerBackground(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        boolean was = ctr.Shaytan.modules.render.CustomInventory.tinting;
        ctr.Shaytan.modules.render.CustomInventory.tinting = false;
        if (!was || Manager.FUNCTION_MANAGER == null) return;
        ctr.Shaytan.modules.render.CustomInventory inv = Manager.FUNCTION_MANAGER.customInventory;
        if (inv != null && inv.state) {
            T handler = ((ScreenHandlerProvider<T>) this).getScreenHandler();
            inv.afterBackground(context, handler, this.x, this.y);
        }
    }

    /** Заголовки окон ("Сундук", "Инвентарь") — светлым: на тёмном стекле ванильный тёмно-серый не читается. */
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "drawForeground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawText(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;IIIZ)I"), index = 4)
    private int shaytan$titleColor(int color) {
        return ctr.Shaytan.modules.render.CustomInventory.styleActive() && (color & 0xFFFFFF) == 0x404040 ? 0xFFE6E8EE : color;
    }

    protected MixinHandledScreen(Text title) {
        super(title);
    }

    @Shadow
    protected abstract void onMouseClick(Slot slot, int slotId, int button, SlotActionType actionType);

    @Inject(method = "drawMouseoverTooltip", at = @At("HEAD"), cancellable = true)
    private void onDrawMouseoverTooltip(DrawContext context, int x, int y, CallbackInfo ci) {
        if (this.focusedSlot == null || !this.focusedSlot.hasStack()) return;

        // ShulkerPreview: вместо обычной подсказки — содержимое шалкера (только когда ничего не несём курсором)
        if (mc.player != null && mc.player.currentScreenHandler.getCursorStack().isEmpty()
                && ctr.Shaytan.modules.render.ShulkerPreview.tryRender(context, this.focusedSlot.getStack(), x, y)) {
            ci.cancel();
            return;
        }

        long windowHandle = mc.getWindow().getHandle();

        boolean leftMousePressed = GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean shiftPressed = InputUtil.isKeyPressed(windowHandle, GLFW.GLFW_KEY_LEFT_SHIFT) || InputUtil.isKeyPressed(windowHandle, GLFW.GLFW_KEY_RIGHT_SHIFT);
        if (Manager.FUNCTION_MANAGER.itemScroller != null && Manager.FUNCTION_MANAGER.itemScroller.state && leftMousePressed && shiftPressed && client.currentScreen != null) {
            if (timerUtil.hasTimeElapsed(Manager.FUNCTION_MANAGER.itemScroller.scroll.get().longValue()) && this.focusedSlot.hasStack()) {
                this.onMouseClick(this.focusedSlot, this.focusedSlot.id, 0, SlotActionType.QUICK_MOVE);
                timerUtil.reset();
            }
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void renderDropAllButton(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (ClientManager.legitMode) return;
        if (!(((Object) this) instanceof InventoryScreen)) return;

        int buttonWidth = 98;
        int buttonHeight = 20;

        int bx = this.x + (this.backgroundWidth - buttonWidth) / 2;
        int by = this.y - buttonHeight - 4;

        boolean hovered = mouseX >= bx && mouseX <= bx + buttonWidth && mouseY >= by && mouseY <= by + buttonHeight;

        long now = System.nanoTime();
        float dt = shaytan$dropLast == 0L ? 0.016f : Math.min(0.1f, (now - shaytan$dropLast) / 1_000_000_000f);
        shaytan$dropLast = now;
        shaytan$dropHover += ((hovered ? 1f : 0f) - shaytan$dropHover) * (1f - (float) Math.exp(-16f * dt));

        String text = "Выкинуть все";
        if (ctr.Shaytan.screens.mainmenu.MenuStyle.ready()) {
            context.draw();
            ctr.Shaytan.screens.mainmenu.MenuStyle.drawButton(context, bx, by, buttonWidth, buttonHeight, shaytan$dropHover, true, false, 1f);
            ctr.Shaytan.screens.mainmenu.MenuStyle.drawButtonText(context, net.minecraft.text.Text.literal(text), bx, by, buttonWidth, buttonHeight, true, 1f);
            return;
        }
        context.fill(bx, by, bx + buttonWidth, by + buttonHeight, hovered ? 0xCC2A2B33 : 0xCC1A1B22);
        int textWidth = this.textRenderer.getWidth(text);
        context.drawTextWithShadow(this.textRenderer, text, bx + (buttonWidth - textWidth) / 2, by + (buttonHeight - 8) / 2 + 1, 0xFFFFFFFF);
    }

    // ---------------------------------------------------------------- "Взять всё" для сундуков
    @Unique
    private static final int TAKE_W = 84, TAKE_H = 18;
    @Unique
    private final java.util.ArrayDeque<Integer> shaytan$takeQueue = new java.util.ArrayDeque<>();
    @Unique
    private long shaytan$takeNext = 0L;
    @Unique
    private float shaytan$takeHover = 0f, shaytan$takePress = 0f;
    @Unique
    private long shaytan$takeLast = 0L;

    /** Хранилище, из которого можно забрать всё (сундук, бочка, шалкер, воронка, раздатчик, эндер-сундук). */
    @Unique
    private boolean shaytan$isStorage() {
        T handler = ((ScreenHandlerProvider<T>) this).getScreenHandler();
        return handler instanceof net.minecraft.screen.GenericContainerScreenHandler
                || handler instanceof net.minecraft.screen.ShulkerBoxScreenHandler
                || handler instanceof net.minecraft.screen.HopperScreenHandler
                || handler instanceof net.minecraft.screen.Generic3x3ContainerScreenHandler;
    }

    /**
     * Над правым краем окна; если над окном есть поле поиска (ChestSearch) — над полем, чтобы не перекрывать его.
     * Если сверху места нет (большой сундук на маленьком экране) — справа от окна.
     */
    @Unique
    private boolean shaytan$searchAbove() {
        return ctr.Shaytan.modules.misc.ChestSearch.fieldShown(this);
    }

    @Unique
    private int shaytan$takeTopY() {
        return shaytan$searchAbove() ? this.y - ctr.Shaytan.modules.misc.ChestSearch.FIELD_TOP_OFFSET - TAKE_H - 3 : this.y - TAKE_H - 3;
    }

    @Unique
    private boolean shaytan$takeAside() {
        return shaytan$takeTopY() < 2;
    }

    @Unique
    private int shaytan$takeX() {
        if (shaytan$takeAside()) return this.x + this.backgroundWidth + 4;
        // правый край — вровень с полем поиска (оно заканчивается в 4 px от края окна)
        return shaytan$searchAbove() ? this.x + this.backgroundWidth - 4 - TAKE_W : this.x + this.backgroundWidth - TAKE_W;
    }

    @Unique
    private int shaytan$takeY() {
        return shaytan$takeAside() ? this.y + 4 : shaytan$takeTopY();
    }

    /** Сколько стопок осталось в хранилище (для подписи). */
    @Unique
    private int shaytan$storageStacks() {
        T handler = ((ScreenHandlerProvider<T>) this).getScreenHandler();
        int n = 0;
        for (Slot slot : handler.slots) {
            if (slot != null && slot.inventory != mc.player.getInventory() && slot.hasStack()) n++;
        }
        return n;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void shaytan$renderTakeAll(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (ClientManager.legitMode || mc.player == null || !shaytan$isStorage()) return;
        shaytan$processTakeQueue();

        int bx = shaytan$takeX(), by = shaytan$takeY();
        boolean hovered = mouseX >= bx && mouseX <= bx + TAKE_W && mouseY >= by && mouseY <= by + TAKE_H;
        long now = System.nanoTime();
        float dt = shaytan$takeLast == 0L ? 0.016f : Math.min(0.1f, (now - shaytan$takeLast) / 1_000_000_000f);
        shaytan$takeLast = now;
        shaytan$takeHover += ((hovered ? 1f : 0f) - shaytan$takeHover) * (1f - (float) Math.exp(-16f * dt));
        boolean pressing = hovered && ctr.Shaytan.screens.mainmenu.MenuStyle.mouseDown();
        shaytan$takePress += ((pressing ? 1f : 0f) - shaytan$takePress) * (1f - (float) Math.exp(-(pressing ? 30f : 12f) * dt));

        int left = shaytan$storageStacks();
        boolean busy = !shaytan$takeQueue.isEmpty();
        String text = busy ? "Забираю… " + shaytan$takeQueue.size() : left == 0 ? "Пусто" : "Взять всё";
        boolean active = left > 0 || busy;
        if (ctr.Shaytan.screens.mainmenu.MenuStyle.ready()) {
            context.draw();
            ctr.Shaytan.screens.mainmenu.MenuStyle.drawButton(context, bx, by, TAKE_W, TAKE_H, shaytan$takeHover, shaytan$takePress, active, false, 1f);
            ctr.Shaytan.screens.mainmenu.MenuStyle.drawButtonText(context, Text.literal(text), bx, by, TAKE_W, TAKE_H, active, 1f);
            return;
        }
        context.fill(bx, by, bx + TAKE_W, by + TAKE_H, hovered ? 0xCC2A2B33 : 0xCC1A1B22);
        int tw = this.textRenderer.getWidth(text);
        context.drawTextWithShadow(this.textRenderer, text, bx + (TAKE_W - tw) / 2, by + (TAKE_H - 8) / 2, active ? 0xFFFFFFFF : 0xFFA0A0A0);
    }

    /** Ставит в очередь все занятые слоты хранилища — переносятся по одному (Shift+клик), без спама пакетами. */
    @Unique
    private void shaytan$startTakeAll() {
        T handler = ((ScreenHandlerProvider<T>) this).getScreenHandler();
        shaytan$takeQueue.clear();
        for (Slot slot : handler.slots) {
            if (slot != null && slot.inventory != mc.player.getInventory() && slot.hasStack()) shaytan$takeQueue.add(slot.id);
        }
        shaytan$takeNext = 0L;
    }

    @Unique
    private void shaytan$processTakeQueue() {
        if (shaytan$takeQueue.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now < shaytan$takeNext) return;
        T handler = ((ScreenHandlerProvider<T>) this).getScreenHandler();
        // за кадр — не больше двух кликов и не чаще чем раз в ~22 мс: быстро, но без кика за спам
        for (int done = 0; done < 2 && !shaytan$takeQueue.isEmpty(); done++) {
            int id = shaytan$takeQueue.poll();
            if (id < 0 || id >= handler.slots.size()) continue;
            Slot slot = handler.slots.get(id);
            if (!slot.hasStack()) continue;
            if (!shaytan$hasRoomFor(slot.getStack())) { // инвентарь забит — дальше смысла нет
                shaytan$takeQueue.clear();
                break;
            }
            this.onMouseClick(slot, slot.id, 0, SlotActionType.QUICK_MOVE);
        }
        shaytan$takeNext = now + 22L;
    }

    /** Есть ли в инвентаре игрока место для стопки (пустой слот или неполная такая же стопка). */
    @Unique
    private boolean shaytan$hasRoomFor(net.minecraft.item.ItemStack stack) {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) {
            var s = inv.getStack(i);
            if (s.isEmpty()) return true;
            if (net.minecraft.item.ItemStack.areItemsAndComponentsEqual(s, stack) && s.getCount() < s.getMaxCount()) return true;
        }
        return false;
    }

    @Unique
    private float shaytan$dropHover = 0f;
    @Unique
    private long shaytan$dropLast = 0L;

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (ClientManager.legitMode) return;
        if (button == 0 && mc.player != null && shaytan$isStorage()) {
            int bx = shaytan$takeX(), by = shaytan$takeY();
            if (mouseX >= bx && mouseX <= bx + TAKE_W && mouseY >= by && mouseY <= by + TAKE_H) {
                if (shaytan$takeQueue.isEmpty()) shaytan$startTakeAll();
                else shaytan$takeQueue.clear(); // повторный клик — стоп
                cir.setReturnValue(true);
                return;
            }
        }
        if (!(((Object) this) instanceof InventoryScreen)) return;
        if (button != 0) return;

        int buttonWidth = 98;
        int buttonHeight = 20;
        int bx = this.x + (this.backgroundWidth - buttonWidth) / 2;
        int by = this.y - buttonHeight - 4;

        if (mouseX >= bx && mouseX <= bx + buttonWidth && mouseY >= by && mouseY <= by + buttonHeight) {
            dropAllItems();
            cir.setReturnValue(true);
            cir.cancel();
        }
    }

    @Unique
    private void dropAllItems() {
        if (mc == null || mc.player == null) return;

        T handler = ((ScreenHandlerProvider<T>) this).getScreenHandler();
        if (handler == null) return;

        for (Slot slot : handler.slots) {
            if (slot == null || !slot.hasStack()) continue;
            this.onMouseClick(slot, slot.id, 1, SlotActionType.THROW);
        }
    }
}