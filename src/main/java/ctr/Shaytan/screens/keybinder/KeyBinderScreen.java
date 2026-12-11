package ctr.Shaytan.screens.keybinder;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.macroManager.Macro;
import ctr.Shaytan.util.KeyMappings;
import ctr.Shaytan.util.render.PanelStyle;

import java.util.List;

/**
 * Меню биндов: выбираешь кнопку (клавиатура или мышь) и что отправить в чат.
 * Текст, начинающийся с "/", уходит командой, остальное — обычным сообщением.
 * Бинды общие с командой .macro (files/macros.ew).
 */
public class KeyBinderScreen extends Screen implements IMinecraft {
    private static final int UNSET = Integer.MIN_VALUE;
    private static final int W = 340, H = 262, ROW = 20;

    private final Screen parent;

    private TextFieldWidget messageField;
    private ButtonWidget keyButton, saveButton, cancelButton, closeButton;

    private int pendingKey = UNSET;
    private boolean capturing = false;
    private Macro editing = null;
    private float scroll = 0f;
    private String error = null;
    private long errorUntil = 0L;

    public KeyBinderScreen(Screen parent) {
        super(Text.literal("KeyBinder"));
        this.parent = parent;
    }

    private int px() { return (width - W) / 2; }
    private int py() { return (height - H) / 2; }
    private int listTop() { return py() + 36; }
    private int listBottom() { return py() + H - 84; }

    @Override
    protected void init() {
        int px = px(), py = py();
        int ey = py + H - 76;

        String oldText = messageField != null ? messageField.getText() : "";
        keyButton = ButtonWidget.builder(Text.literal(keyLabel()), b -> {
            capturing = !capturing;
            updateLabels();
        }).dimensions(px + 10, ey, 96, 20).build();

        messageField = new TextFieldWidget(textRenderer, px + 112, ey, W - 122, 20, Text.literal("Сообщение"));
        messageField.setMaxLength(256);
        messageField.setPlaceholder(Text.literal("/команда или слово для чата"));
        messageField.setText(oldText);

        saveButton = ButtonWidget.builder(Text.literal("Добавить"), b -> save())
                .dimensions(px + 10, ey + 26, 158, 20).build();
        cancelButton = ButtonWidget.builder(Text.literal("Отмена"), b -> resetEditor())
                .dimensions(px + 172, ey + 26, 158, 20).build();
        closeButton = ButtonWidget.builder(Text.literal("Готово"), b -> close())
                .dimensions(px + 172, ey + 26, 158, 20).build();

        addDrawableChild(keyButton);
        addDrawableChild(messageField);
        addDrawableChild(saveButton);
        addDrawableChild(cancelButton);
        addDrawableChild(closeButton);
        updateLabels();
    }

    private String keyLabel() {
        if (capturing) return "> Нажми кнопку <";
        if (pendingKey == UNSET) return "Кнопка: —";
        return "Кнопка: " + keyName(pendingKey);
    }

    private static String keyName(int key) {
        String n = KeyMappings.keyMappings(key);
        return n == null ? String.valueOf(key) : n;
    }

    private void updateLabels() {
        if (keyButton == null) return;
        keyButton.setMessage(Text.literal(keyLabel()));
        saveButton.setMessage(Text.literal(editing != null ? "Сохранить" : "Добавить"));
        cancelButton.visible = editing != null;
        closeButton.visible = editing == null;
    }

    private void save() {
        String msg = messageField.getText().trim();
        if (pendingKey == UNSET) {
            showError("Сначала выбери кнопку");
            return;
        }
        if (msg.isEmpty()) {
            showError("Напиши, что отправлять");
            return;
        }
        if (editing != null) {
            editing.setKey(pendingKey);
            editing.setMessage(msg);
            Manager.MACROS_MANAGER.updateFile();
        } else {
            Manager.MACROS_MANAGER.addMacros(new Macro(msg, pendingKey));
            // прокрутить к новому бинду
            scroll = Float.MAX_VALUE;
        }
        resetEditor();
    }

    private void resetEditor() {
        editing = null;
        capturing = false;
        pendingKey = UNSET;
        messageField.setText("");
        updateLabels();
    }

    private void showError(String text) {
        error = text;
        errorUntil = System.currentTimeMillis() + 2500L;
    }

    private void bindKey(int key) {
        pendingKey = key;
        capturing = false;
        updateLabels();
        setFocused(messageField);
        messageField.setFocused(true);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (capturing) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                capturing = false;
                updateLabels();
            } else {
                bindKey(keyCode);
            }
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && messageField.isFocused()) {
            save();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (capturing) {
            // кнопки мыши кодируются так же, как в биндах модулей: -(button + 2)
            bindKey(-(button + 2));
            return true;
        }
        if (clickList(mouseX, mouseY, button)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean clickList(double mx, double my, int button) {
        if (button != 0) return false;
        int top = listTop(), bottom = listBottom();
        if (my < top || my > bottom || mx < px() + 8 || mx > px() + W - 8) return false;
        List<Macro> list = Manager.MACROS_MANAGER.getMacros();
        int x2 = px() + W - 12;
        for (int i = 0; i < list.size(); i++) {
            int ry = top + 2 + i * ROW - Math.round(scroll);
            if (my < ry || my >= ry + ROW - 2) continue;
            Macro macro = list.get(i);
            if (mx >= x2 - 14 && mx <= x2) {
                Manager.MACROS_MANAGER.removeMacro(macro);
                if (editing == macro) resetEditor();
                return true;
            }
            // клик по строке (или по ✎) — редактировать
            editing = macro;
            pendingKey = macro.getKey();
            capturing = false;
            messageField.setText(macro.getMessage());
            setFocused(messageField);
            messageField.setFocused(true);
            updateLabels();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        scroll -= (float) verticalAmount * ROW;
        return true;
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        ctx.draw();
        PanelStyle.draw(ctx.getMatrices(), px(), py(), W, H, 8f, PanelStyle.GLASS, 1f, false, true);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int px = px(), py = py();

        ctx.drawTextWithShadow(textRenderer, "KeyBinder", px + 10, py + 9, 0xFFFFFFFF);
        ctx.drawText(textRenderer, "Кнопка → сообщение в чат. \"/\" в начале — команда", px + 10, py + 21, 0xFF8A8A99, false);

        renderList(ctx, mouseX, mouseY);

        int hy = py + H - 22;
        if (error != null && System.currentTimeMillis() < errorUntil) {
            ctx.drawText(textRenderer, error, px + 10, hy, 0xFFFF6B6B, false);
        } else if (capturing) {
            ctx.drawText(textRenderer, "Нажми клавишу или кнопку мыши (Esc — отмена)", px + 10, hy, 0xFFFFD36B, false);
        } else if (editing != null) {
            ctx.drawText(textRenderer, "Редактирование бинда", px + 10, hy, 0xFF8AB4FF, false);
        } else {
            ctx.drawText(textRenderer, "Клик по бинду — изменить, × — удалить", px + 10, hy, 0xFF6E6E7A, false);
        }
    }

    private void renderList(DrawContext ctx, int mouseX, int mouseY) {
        List<Macro> list = Manager.MACROS_MANAGER.getMacros();
        int top = listTop(), bottom = listBottom();
        int x1 = px() + 10, x2 = px() + W - 12;

        float maxScroll = Math.max(0, list.size() * ROW + 4 - (bottom - top));
        scroll = MathHelper.clamp(scroll, 0f, maxScroll);

        ctx.fill(x1 - 2, top, x2 + 2, bottom, 0x40000000);
        if (list.isEmpty()) {
            String t = "Биндов пока нет — выбери кнопку и текст ниже";
            ctx.drawText(textRenderer, t, (x1 + x2 - textRenderer.getWidth(t)) / 2, (top + bottom) / 2 - 4, 0xFF6E6E7A, false);
            return;
        }

        ctx.enableScissor(x1 - 2, top, x2 + 2, bottom);
        for (int i = 0; i < list.size(); i++) {
            Macro macro = list.get(i);
            int ry = top + 2 + i * ROW - Math.round(scroll);
            if (ry + ROW < top || ry > bottom) continue;

            boolean hover = mouseY >= ry && mouseY < ry + ROW - 2 && mouseX >= x1 && mouseX <= x2 && mouseY >= top && mouseY <= bottom;
            int bg = macro == editing ? 0x403C6DD8 : hover ? 0x30FFFFFF : 0x18FFFFFF;
            ctx.fill(x1, ry, x2, ry + ROW - 2, bg);

            String key = keyName(macro.getKey());
            int kw = Math.max(28, textRenderer.getWidth(key) + 8);
            ctx.fill(x1 + 3, ry + 3, x1 + 3 + kw, ry + ROW - 5, 0xFF2A2A3A);
            ctx.drawText(textRenderer, key, x1 + 3 + (kw - textRenderer.getWidth(key)) / 2, ry + 5, 0xFFFFD36B, false);

            boolean cmd = macro.getMessage().trim().startsWith("/");
            String tag = cmd ? "CMD" : "CHAT";
            int tagX = x2 - 20 - textRenderer.getWidth(tag);
            ctx.drawText(textRenderer, tag, tagX, ry + 5, cmd ? 0xFF7FD8A6 : 0xFF8AB4FF, false);

            int textX = x1 + 3 + kw + 6;
            String msg = textRenderer.trimToWidth(macro.getMessage(), tagX - textX - 6);
            ctx.drawText(textRenderer, msg, textX, ry + 5, 0xFFE6E6EE, false);

            boolean delHover = hover && mouseX >= x2 - 14;
            ctx.drawText(textRenderer, "×", x2 - 10, ry + 5, delHover ? 0xFFFF6B6B : 0xFF8A8A99, false);
        }
        ctx.disableScissor();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
