package ctr.Shaytan.modules.setting;

import java.util.function.Supplier;

public class ColorSetting extends Setting {

    private int color;
    private float cursorX = 0.5f;
    private float cursorY = 0.5f;
    private boolean dragging;
    public boolean expanded;

    public ColorSetting(String name, int color) {
        this.name = name;
        this.color = color;
        setVisible(() -> true);
    }

    public ColorSetting(String name, int color, Supplier<Boolean> visible) {
        this.name = name;
        this.color = color;
        setVisible(visible);
    }

    public int get() {
        return color;
    }

    public void set(int color) {
        this.color = color;
    }

    public float getCursorX() {
        return cursorX;
    }

    public void setCursorX(float cursorX) {
        this.cursorX = cursorX;
    }

    public float getCursorY() {
        return cursorY;
    }

    public void setCursorY(float cursorY) {
        this.cursorY = cursorY;
    }

    public boolean isDragging() {
        return dragging;
    }

    public void setDragging(boolean dragging) {
        this.dragging = dragging;
    }
}
