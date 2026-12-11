package ctr.Shaytan.mixin.display;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.modules.misc.ChestSearch;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

/** Поле поиска над сундуком/шалкером и подсветка найденных слотов. */
@Mixin(HandledScreen.class)
public abstract class MixinChestSearch<T extends ScreenHandler> extends Screen {
    @Shadow protected int x;
    @Shadow protected int y;
    @Shadow protected int backgroundWidth;
    @Shadow protected int backgroundHeight;
    @Shadow @org.spongepowered.asm.mixin.Final protected T handler;

    protected MixinChestSearch(Text title) {
        super(title);
    }

    @Unique
    private boolean shaytan$searchable() {
        if (ClientManager.legitMode || Manager.FUNCTION_MANAGER == null) return false;
        Object self = this;
        if (!(self instanceof GenericContainerScreen) && !(self instanceof ShulkerBoxScreen)) return false;
        for (ctr.Shaytan.modules.Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
            if (f instanceof ChestSearch) return f.state;
        }
        return false;
    }

    @Unique
    private int[] shaytan$field() {
        int w = Math.min(160, backgroundWidth - 8);
        return new int[]{x + backgroundWidth - w - 4, y - 17, w, 14};
    }

    @Unique
    private boolean shaytan$isContainerSlot(Slot slot) {
        return client != null && client.player != null && slot.inventory != client.player.getInventory();
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void shaytan$renderSearch(DrawContext ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!shaytan$searchable()) return;
        ctx.draw();
        MatrixStack m = ctx.getMatrices();
        m.push();
        m.translate(0, 0, 350);
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;

        // затемняем неподходящие слоты сундука, подсвечиваем найденные
        if (!ChestSearch.query.isBlank()) {
            for (Slot slot : handler.slots) {
                if (!slot.isEnabled() || !shaytan$isContainerSlot(slot)) continue;
                float sx = x + slot.x, sy = y + slot.y;
                if (slot.hasStack() && ChestSearch.matches(slot.getStack())) {
                    RenderUtil.drawRoundedBorder(m, sx - 1, sy - 1, 18, 18, 3, 0.5f, ColorUtil.applyAlpha(c1, 0.95f));
                } else {
                    RenderUtil.drawRoundedRect(m, sx - 1, sy - 1, 18, 18, 2, 0xB4101015);
                }
            }
        }

        int[] f = shaytan$field();
        boolean focused = ChestSearch.focused;
        RenderUtil.drawRoundedRect(m, f[0], f[1], f[2], f[3], 5, focused ? 0xE0121219 : 0xB0121219);
        RenderUtil.drawRoundedBorder(m, f[0], f[1], f[2], f[3], 5, 0.3f, focused ? ColorUtil.applyAlpha(c1, 0.9f) : 0x30FFFFFF);
        var font = FontUtils.sf_medium[12];
        if (font != null) {
            boolean empty = ChestSearch.query.isEmpty();
            String text = empty ? (focused ? "" : "Поиск в сундуке…") : ChestSearch.query;
            float tx = f[0] + 6, ty = f[1] + (f[3] - font.getHeight()) / 2f + 0.5f;
            font.drawLeftAligned(m, text, tx, ty, empty ? 0x80FFFFFF : 0xFFFFFFFF);
            if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
                float cx = tx + font.getWidth(ChestSearch.query);
                RenderUtil.drawRoundedRect(m, cx + 0.5f, ty - 1, 1f, font.getHeight() + 2, 0.5f, 0xDDFFFFFF);
            }
            if (!empty) {
                int found = 0;
                for (Slot slot : handler.slots) {
                    if (slot.isEnabled() && shaytan$isContainerSlot(slot) && slot.hasStack() && ChestSearch.matches(slot.getStack())) found++;
                }
                String n = String.valueOf(found);
                font.drawLeftAligned(m, n, f[0] + f[2] - 6 - font.getWidth(n), ty, ColorUtil.applyAlpha(c1, 0.95f));
            }
        }
        m.pop();
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void shaytan$searchClick(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (!shaytan$searchable()) return;
        int[] f = shaytan$field();
        if (mouseX >= f[0] && mouseX <= f[0] + f[2] && mouseY >= f[1] && mouseY <= f[1] + f[3]) {
            if (button == 1) ChestSearch.query = "";
            ChestSearch.focused = true;
            cir.setReturnValue(true);
            return;
        }
        // взяли предмет из сундука — фильтр сбрасывается, поле перестаёт принимать ввод
        if (!ChestSearch.query.isEmpty() || ChestSearch.focused) {
            for (Slot slot : handler.slots) {
                if (!slot.isEnabled() || !shaytan$isContainerSlot(slot) || !slot.hasStack()) continue;
                if (mouseX >= x + slot.x - 1 && mouseX < x + slot.x + 17 && mouseY >= y + slot.y - 1 && mouseY < y + slot.y + 17) {
                    ChestSearch.reset();
                    return;
                }
            }
            ChestSearch.focused = false;
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void shaytan$searchKeys(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        if (!shaytan$searchable() || !ChestSearch.focused) return;
        switch (keyCode) {
            // E не сбрасывает поиск: на русской раскладке это буква «у» (булыжник, руда...), её надо печатать
            case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> ChestSearch.reset();
            case GLFW.GLFW_KEY_BACKSPACE -> {
                String q = ChestSearch.query;
                if (!q.isEmpty()) {
                    ChestSearch.query = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0 ? "" : q.substring(0, q.length() - 1);
                }
            }
            default -> {
            }
        }
        // пока поле активно, клавиши не управляют инвентарём (цифры, Q, E и т.п.)
        cir.setReturnValue(true);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void shaytan$searchClose(CallbackInfo ci) {
        ChestSearch.reset();
    }
}
