package ctr.Shaytan.modules.setting;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class ModeSetting extends Setting {

    public boolean expanded;
    private List<String> modes;
    private String name;
    private String selected;
    private Supplier<Boolean> visible;
    public int modeOffset;

    public void resetModeOffset() {
        this.modeOffset = 0;
    }

    public void incrementModeOffset(int value) {
        this.modeOffset += value;
    }

    public int getModeOffset() {
        return this.expanded ? this.modeOffset : 0;
    }


    public ModeSetting(String name, String selected, String... modes) {
        this.name = name;
        this.selected = selected;
        this.modes = Arrays.asList(modes);
        if (!this.modes.contains(this.selected) && !this.modes.isEmpty()) {
            this.selected = this.modes.get(0);
        }
        setVisible(() -> true);
    }

    public ModeSetting(Supplier<Boolean> visible, String name, String selected,  String... modes) {
        this.name = name;
        this.selected = selected;
        this.modes = Arrays.asList(modes);
        if (!this.modes.contains(this.selected) && !this.modes.isEmpty()) {
            this.selected = this.modes.get(0);
        }
        setVisible(visible);
    }

    public void setModes(String... modes) {
        this.modes = Arrays.asList(modes);
        if (!this.modes.contains(this.selected) && !this.modes.isEmpty()) {
            this.selected = this.modes.get(0);
        }
    }

    public boolean isVisible() {
        return visible.get();
    }

    public void setVisible(Supplier<Boolean> visible) {
        this.visible = visible;
    }

    public String getName() {
        return this.name;
    }

    public String get() {
        return this.selected;
    }

    public boolean is(String name) {
        return selected.contains(name);
    }

    public void set(String in) {
        // значение из старого конфига, которого больше нет (например, удалённая косметика) — оставляем текущее
        if (in == null || (!modes.isEmpty() && !modes.contains(in))) return;
        this.selected = in;
    }

    public int getIndex() {
        return modes.indexOf(selected);
    }

    public int getIndex(String mode) {
        return modes.indexOf(mode);
    }

    public List<String> getModes() {
        return this.modes;
    }
}