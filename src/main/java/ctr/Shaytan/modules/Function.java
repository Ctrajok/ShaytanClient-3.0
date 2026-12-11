package ctr.Shaytan.modules;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import ctr.Shaytan.modules.misc.ClientSounds;
import ctr.Shaytan.modules.setting.*;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.util.player.AudioUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@SuppressWarnings("All")
public abstract class Function implements IMinecraft {
    private final FunctionAnnotation initerFunctions = this.getClass().getAnnotation(FunctionAnnotation.class);

    public String name;
    public String keywords;
    private Type category;
    public int bind;
    public String desc;
    public boolean state;
    public boolean expanded;
    private final ArrayList<Setting> settings = new ArrayList<>();

    public Function() {
        initializeProperties();
    }

    public Function(String name, Type category) {
        this.name = name;
        this.category = category;
        this.state = false;
        this.bind = 0;
    }

    private void initializeProperties() {
        name = initerFunctions.name();
        desc = initerFunctions.desc();
        category = initerFunctions.type();
        keywords = Arrays.toString(initerFunctions.keywords());
        state = false;
        bind = initerFunctions.key();
    }

    public abstract void onEvent(final Event event);

    public final void setState(final boolean enabled) {
        if (state == enabled) return;

        state = enabled;
        try {
            if (state) onEnable();
            else onDisable();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    protected void onEnable() {}
    protected void onDisable() {}

    public void addSettings(Setting... options) {
        settings.addAll(Arrays.asList(options));
    }

    public void toggle() {
        state = !state;
        try {
            if (state) {
                onEnable();
                playSound(true);
            } else {
                onDisable();
                playSound(false);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        Manager.NOTIFICATION_MANAGER.add(state ? NotificationType.SUCCESS : NotificationType.REMOVED, name, "Модуль " + (state ? "включен!" : "выключен!"), 2);
    }

    private void playSound(boolean enable) {
        ClientSounds clientSounds = Manager.FUNCTION_MANAGER.clientSounds;
        if (!clientSounds.state) return;
        ctr.Shaytan.modules.misc.ClientSounds.play(ctr.Shaytan.modules.misc.ClientSounds.TOGGLE, clientSounds.toggleFile(enable));
    }

    public Type getCategory() {
        return category;
    }

    public boolean isState() {
        return state;
    }

    public List<Setting> getSettings() {
        return settings;
    }

    public int getBindCode() {
        return bind;
    }

    public void setBindCode(int key) {
        bind = key;
    }

    public JsonObject save() {
        JsonObject object = new JsonObject();
        object.addProperty("state", state);
        object.addProperty("keyIndex", bind);

        JsonObject propertiesObject = new JsonObject();
        for (Setting set : settings) {
            if (set instanceof BindBooleanSetting bbs) {
                JsonObject bbsObject = new JsonObject();
                bbsObject.addProperty("state", bbs.get());
                bbsObject.addProperty("bindKey", bbs.getBindKey());
                propertiesObject.add(bbs.getName(), bbsObject);
            } else if (set instanceof ColorSetting cs) {
                JsonObject csObject = new JsonObject();
                csObject.addProperty("color", cs.get());
                csObject.addProperty("x", cs.getCursorX());
                csObject.addProperty("y", cs.getCursorY());
                propertiesObject.add(cs.getName(), csObject);
            } else if (set instanceof BooleanSetting bs) {
                propertiesObject.addProperty(set.getName(), bs.get());
            } else if (set instanceof MultiSetting ms) {
                propertiesObject.addProperty(set.getName(), ms.getConfigValue());
            } else if (set instanceof ModeSetting ms) {
                propertiesObject.addProperty(set.getName(), ms.get());
            } else if (set instanceof SliderSetting ss) {
                propertiesObject.addProperty(set.getName(), ss.get());
            } else if (set instanceof BindSetting bs) {
                propertiesObject.addProperty(set.getName(), bs.getKey());
            } else if (set instanceof TextSetting ts) {
                propertiesObject.addProperty(set.getName(), ts.getValue());
            }
        }

        object.add("Settings", propertiesObject);
        return object;
    }

    public void load(JsonObject object) {
        if (object == null) return;

        if (object.has("state")) {
            setState(object.get("state").getAsBoolean());
        }
        if (object.has("keyIndex")) {
            setBindCode(object.get("keyIndex").getAsInt());
        }

        JsonElement settingsElement = object.get("Settings");
        if (settingsElement == null || !settingsElement.isJsonObject()) return;

        JsonObject propertiesObject = settingsElement.getAsJsonObject();

        for (Setting set : settings) {
            String name = set.getName();
            if (!propertiesObject.has(name)) continue;

            if (set instanceof BindBooleanSetting bbs && propertiesObject.get(name).isJsonObject()) {
                JsonObject bbsObject = propertiesObject.getAsJsonObject(name);
                if (bbsObject.has("state")) bbs.set(bbsObject.get("state").getAsBoolean());
                if (bbsObject.has("bindKey")) bbs.setKey(bbsObject.get("bindKey").getAsInt());
            } else if (set instanceof ColorSetting cs && propertiesObject.get(name).isJsonObject()) {
                JsonObject csObject = propertiesObject.getAsJsonObject(name);
                if (csObject.has("color")) cs.set(csObject.get("color").getAsInt());
                if (csObject.has("x")) cs.setCursorX(csObject.get("x").getAsFloat());
                if (csObject.has("y")) cs.setCursorY(csObject.get("y").getAsFloat());
            } else {
                if (set instanceof BooleanSetting bs) {
                    bs.set(propertiesObject.get(name).getAsBoolean());
                } else if (set instanceof MultiSetting ms) {
                    ms.setConfigValue(propertiesObject.get(name).getAsString());
                } else if (set instanceof ModeSetting ms) {
                    // режим из старого конфига, которого больше нет, — оставляем значение по умолчанию
                    String mode = propertiesObject.get(name).getAsString();
                    if (ms.getModes().contains(mode)) ms.set(mode);
                } else if (set instanceof SliderSetting ss) {
                    ss.set(propertiesObject.get(name).getAsFloat());
                } else if (set instanceof BindSetting bs) {
                    bs.setKey(propertiesObject.get(name).getAsInt());
                } else if (set instanceof TextSetting ts) {
                    ts.setValue(propertiesObject.get(name).getAsString());
                }
            }
        }
    }
}
