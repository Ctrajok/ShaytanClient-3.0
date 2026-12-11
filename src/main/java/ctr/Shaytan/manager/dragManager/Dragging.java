package ctr.Shaytan.manager.dragManager;

import com.google.gson.annotations.Expose;
import com.google.gson.annotations.SerializedName;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.util.Window;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.Scissor;

import static ctr.Shaytan.manager.IMinecraft.mc;

/**
 * Перетаскиваемый HUD-элемент с адаптацией под размер окна.
 *
 * Сохраняется позиция, которую выставил игрок, и размер экрана в тот момент (ref).
 * На другом размере окна элемент привязывается к ближайшему краю/центру и при
 * меньшем экране пропорционально уменьшается. Сохранённая позиция при этом НЕ
 * меняется — вернул прежний размер окна, и элемент встал ровно туда же и в том же размере.
 */
public class Dragging {
    private static final int SNAP_DISTANCE = 10;
    private static final float MIN_SCALE = 0.6f;

    @Expose
    @SerializedName("x")
    private float xPos;
    @Expose
    @SerializedName("y")
    private float yPos;
    @Expose
    @SerializedName("refW")
    private float refW;
    @Expose
    @SerializedName("refH")
    private float refH;

    @Expose
    @SerializedName("name")
    private final String name;
    private final Function function;

    private final int defaultX;
    private final int defaultY;

    /** Размер элемента без масштаба (его сообщает модуль при отрисовке). */
    private float width, height;

    // Текущая раскладка на экране
    private float layoutX, layoutY, scale = 1f;
    // Перетаскивание
    private boolean dragging;
    private float startX, startY;
    private float dragX, dragY;
    public float targetX, targetY;

    private float borderAlpha = 0f;
    private float guideAlpha = 0f;
    private float hoverAlpha = 0f;
    private long lastTime = System.currentTimeMillis();

    public Dragging(Function function, String name, float initialXVal, float initialYVal) {
        this.function = function;
        this.name = name;
        this.xPos = initialXVal;
        this.yPos = initialYVal;
        this.defaultX = (int) initialXVal;
        this.defaultY = (int) initialYVal;
        this.targetX = initialXVal;
        this.targetY = initialYVal;
        DragManager.draggables.put(name, this);
    }

    public int getDefaultX() { return defaultX; }
    public int getDefaultY() { return defaultY; }
    /** Игрок ещё ни разу не двигал элемент (стоит на позиции по умолчанию). */
    public boolean isDefaultPosition() { return xPos == defaultX && yPos == defaultY; }
    public String getName() { return name; }
    public Function getModule() { return function; }
    public float getWidth() { return width; }
    public void setWidth(float width) { this.width = width; }
    public float getHeight() { return height; }
    public void setHeight(float height) { this.height = height; }
    /** Текущий масштаб элемента (меньше 1 на экранах меньше исходного). */
    public float getScale() { layout(); return scale; }
    public float getScaledWidth() { return width * getScale(); }
    public float getScaledHeight() { return height * getScale(); }

    /** Позиция на экране (с учётом адаптации). */
    public float getX() {
        if (dragging) return dragX;
        layout();
        return layoutX;
    }

    public float getY() {
        if (dragging) return dragY;
        layout();
        return layoutY;
    }

    /** Ставит элемент в позицию на текущем экране и запоминает её как исходную. */
    public void setX(float x) {
        captureRef();
        this.xPos = x;
        this.targetX = x;
    }

    public void setY(float y) {
        captureRef();
        this.yPos = y;
        this.targetY = y;
    }

    /** Загрузка из файла: берём сохранённые значения как есть. */
    void copyFrom(Dragging saved) {
        this.xPos = saved.xPos;
        this.yPos = saved.yPos;
        this.refW = saved.refW;
        this.refH = saved.refH;
    }

    private void captureRef() {
        if (mc == null || mc.getWindow() == null) return;
        refW = mc.getWindow().getScaledWidth();
        refH = mc.getWindow().getScaledHeight();
    }

    private void layout() {
        if (mc == null || mc.getWindow() == null) {
            layoutX = xPos;
            layoutY = yPos;
            scale = 1f;
            return;
        }
        float cw = mc.getWindow().getScaledWidth();
        float ch = mc.getWindow().getScaledHeight();
        if (refW <= 0 || refH <= 0) {
            // старый конфиг без размера экрана — считаем, что выставлено под текущее окно
            refW = cw;
            refH = ch;
        }
        scale = MathHelper.clamp(Math.min(cw / refW, ch / refH), MIN_SCALE, 1f);
        float sw = width * scale;
        float sh = height * scale;
        layoutX = place(xPos, width, refW, cw, sw);
        layoutY = place(yPos, height, refH, ch, sh);
    }

    /** Привязка к ближайшей стороне: левая треть — к левому краю, правая — к правому, середина — пропорционально. */
    private float place(float saved, float size, float ref, float cur, float scaledSize) {
        float center = saved + size / 2f;
        float pos;
        if (center < ref / 3f) {
            pos = saved * scale;
        } else if (center > ref * 2f / 3f) {
            float margin = ref - (saved + size);
            pos = cur - margin * scale - scaledSize;
        } else {
            pos = center / ref * cur - scaledSize / 2f;
        }
        return MathHelper.clamp(pos, 0f, Math.max(0f, cur - scaledSize));
    }

    /** Обернуть отрисовку элемента: масштаб вокруг его левого верхнего угла (и для ножниц тоже). */
    public void begin(MatrixStack m) {
        float s = getScale();
        float x = getX();
        float y = getY();
        m.push();
        if (s != 1f) {
            m.translate(x, y, 0f);
            m.scale(s, s, 1f);
            m.translate(-x, -y, 0f);
            Scissor.setPivot(x, y, s);
        }
    }

    public void end(MatrixStack m) {
        Scissor.setPivot(0f, 0f, 1f);
        m.pop();
    }

    public void onDraw(double mouseX, double mouseY, Window window) {
        int cw = window.getScaledWidth();
        int ch = window.getScaledHeight();
        long now = System.currentTimeMillis();
        float dt = Math.min(0.1f, (now - lastTime) / 1000f);
        lastTime = now;

        float sw = getScaledWidth();
        float sh = getScaledHeight();
        boolean shift = GLFW.glfwGetKey(mc.getWindow().getHandle(), GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS;

        if (dragging) {
            float nx = (float) (mouseX - startX);
            float ny = (float) (mouseY - startY);
            if (shift) {
                if (Math.abs(nx + sw / 2 - cw / 2f) <= SNAP_DISTANCE) nx = cw / 2f - sw / 2;
                if (Math.abs(ny + sh / 2 - ch / 2f) <= SNAP_DISTANCE) ny = ch / 2f - sh / 2;
                for (Dragging other : DragManager.draggables.values()) {
                    if (other == this || other.getModule() == null || !other.getModule().state) continue;
                    float ocx = other.getX() + other.getScaledWidth() / 2;
                    float ocy = other.getY() + other.getScaledHeight() / 2;
                    if (Math.abs((nx + sw / 2) - ocx) <= SNAP_DISTANCE) nx = ocx - sw / 2;
                    if (Math.abs((ny + sh / 2) - ocy) <= SNAP_DISTANCE) ny = ocy - sh / 2;
                }
            }
            targetX = MathHelper.clamp(nx, 0, Math.max(0, cw - sw));
            targetY = MathHelper.clamp(ny, 0, Math.max(0, ch - sh));
            float k = 1f - (float) Math.exp(-22f * dt);
            dragX += (targetX - dragX) * k;
            dragY += (targetY - dragY) * k;
        }

        boolean hovered = RenderUtil.isInRegion(mouseX, mouseY, getX(), getY(), sw, sh);
        borderAlpha += ((dragging ? 1f : 0f) - borderAlpha) * Math.min(1f, dt * 12f);
        hoverAlpha += ((hovered || dragging ? 1f : 0f) - hoverAlpha) * Math.min(1f, dt * 12f);

        if (hoverAlpha > 0.01f) {
            MatrixStack m = new MatrixStack();
            float x = getX(), y = getY();
            int accent = ColorUtil.getColorStyle(30) | 0xFF000000;
            RenderUtil.drawRoundedBorder(m, x - 2f, y - 2f, sw + 4f, sh + 4f, 5f, 0.35f,
                    ColorUtil.applyAlpha(ColorUtil.interpolateColor(0xFFFFFFFF, accent, borderAlpha), 0.25f + 0.55f * hoverAlpha));
            if (borderAlpha > 0.01f && FontUtils.sf_medium[12] != null) {
                String tip = "Shift — примагнитить";
                FontUtils.sf_medium[12].centeredDraw(m, tip, x + sw / 2f, y + sh + 5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.8f * borderAlpha));
            }
        }
    }

    public void renderGuides(Window window) {
        guideAlpha += ((dragging ? 1f : 0f) - guideAlpha) * 0.25f;
        guideAlpha = MathHelper.clamp(guideAlpha, 0f, 1f);
        if (guideAlpha <= 0.01f) return;

        float w = window.getScaledWidth();
        float h = window.getScaledHeight();
        int col = ColorUtil.applyAlpha(0xFFFFFFFF, 0.35f * guideAlpha);
        RenderUtil.drawLine(w / 2f, 0, w / 2f, h, col);
        RenderUtil.drawLine(0, h / 2f, w, h / 2f, col);
    }

    public boolean onClick(double mouseX, double mouseY, int button) {
        if (!(mc.currentScreen instanceof ChatScreen)) return false;
        if (button == 0 && RenderUtil.isInRegion(mouseX, mouseY, getX(), getY(), getScaledWidth(), getScaledHeight())) {
            dragX = getX();
            dragY = getY();
            targetX = dragX;
            targetY = dragY;
            startX = (float) mouseX - dragX;
            startY = (float) mouseY - dragY;
            dragging = true;
            return true;
        }
        return false;
    }

    public void onRelease(int button) {
        if (button != 0 || !dragging) return;
        dragging = false;
        // отпущенная позиция становится исходной для текущего размера окна
        captureRef();
        float s = getScale(); // = 1 для текущего окна
        xPos = targetX;
        yPos = targetY;
        if (s != 1f) layout();
    }
}
