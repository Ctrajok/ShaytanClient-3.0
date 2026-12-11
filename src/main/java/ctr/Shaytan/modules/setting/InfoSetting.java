package ctr.Shaytan.modules.setting;

import java.util.function.Supplier;

public class InfoSetting extends Setting {

    private final String name;
    private String desc;
    private final Supplier<String> descSupplier;
    private Supplier<Boolean> visible;

    public InfoSetting(String name, String desc) {
        this.name = name;
        this.desc = desc;
        this.descSupplier = null;
        setVisible(() -> true);
    }

    public InfoSetting(String name, Supplier<String> descSupplier) {
        this.name = name;
        this.descSupplier = descSupplier;
        setVisible(() -> true);
    }

    public InfoSetting(String name, String desc, Supplier<Boolean> visible) {
        this.name = name;
        this.desc = desc;
        this.descSupplier = null;
        setVisible(visible);
    }

    public InfoSetting(String name, Supplier<String> descSupplier, Supplier<Boolean> visible) {
        this.name = name;
        this.descSupplier = descSupplier;
        setVisible(visible);
    }

    public boolean isVisible() {
        return visible.get();
    }

    public void setVisible(Supplier<Boolean> visible) {
        this.visible = visible;
    }

    public String getName() {
        return name;
    }

    public String getDesc() {
        if (descSupplier != null) {
            return descSupplier.get();
        }
        return desc;
    }

    public void setDesc(String desc) {
        this.desc = desc;
    }
}
