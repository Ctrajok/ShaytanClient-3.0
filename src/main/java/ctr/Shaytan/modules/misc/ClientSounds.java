package ctr.Shaytan.modules.misc;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.player.EventAttack;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.player.AudioUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;

import java.util.Arrays;

/**
 * Звуки клиента. Все звуки свои, синтезированы (tools/sounds/make_sounds.py).
 * Удар/крит — на каждый свой удар (крит определяется как в ванили), убийство — если цель
 * умерла в течение 3 с после твоего удара, тотемы — по статусу 35 от сервера.
 */
@FunctionAnnotation(name = "ClientSounds", desc = "Звуки функций, входа, тотемов, убийства", type = Type.Misc)
public class ClientSounds extends Function {
    public static final String JOIN = "Вход в клиент", TOGGLE = "Вкл/выкл функций",
            KILL = "Убийство", TOTEM_SELF = "Свой тотем", TOTEM_ENEMY = "Тотем врага", LOCK = "Захват цели";

    public final MultiSetting check = new MultiSetting("События",
            Arrays.asList(JOIN, TOGGLE, KILL, TOTEM_SELF, TOTEM_ENEMY, LOCK),
            new String[]{JOIN, TOGGLE, KILL, TOTEM_SELF, TOTEM_ENEMY, LOCK});
    public final ModeSetting toggleSound = new ModeSetting("Звук функций", "Мягкий", "Мягкий", "Щелчок", "Аккорд");
    public final SliderSetting volume = new SliderSetting("Громкость", 70f, 1f, 100f, 1f);

    private LivingEntity lastHit;
    private long lastHitAt;

    public ClientSounds() {
        addSettings(check, toggleSound, volume);
    }

    /** Звук события, если модуль включён и событие выбрано. */
    public static void play(String event, String file) {
        var fm = Manager.FUNCTION_MANAGER;
        if (fm == null || fm.clientSounds == null || !fm.clientSounds.state) return;
        if (!fm.clientSounds.check.get(event)) return;
        AudioUtil.playSound(file);
    }

    public String toggleFile(boolean enable) {
        String id = switch (toggleSound.get()) {
            case "Щелчок" -> "click";
            case "Аккорд" -> "chord";
            default -> "soft";
        };
        return (enable ? "on_" : "off_") + id + ".wav";
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;

        if (event instanceof EventAttack e && e.getAttacker() == mc.player && e.getTarget() instanceof LivingEntity target) {
            // звука удара нет — только запоминаем цель, чтобы услышать убийство
            lastHit = target;
            lastHitAt = System.currentTimeMillis();
        }

        if (event instanceof EventUpdate && lastHit != null) {
            if (System.currentTimeMillis() - lastHitAt > 3000L) {
                lastHit = null;
            } else if (lastHit.isDead() || lastHit.getHealth() <= 0f) {
                if (check.get(KILL)) AudioUtil.playSound("kill.wav");
                lastHit = null;
            }
        }

    }

    /** Из MixinClientPlayNetworkHandler: статус сущности (35 — сработал тотем). */
    public static void onEntityStatus(Entity ent, byte status) {
        if (status != 35 || ent == null) return;
        var mc = net.minecraft.client.MinecraftClient.getInstance();
        if (ent == mc.player) play(TOTEM_SELF, "totem_self.wav");
        else if (ent instanceof PlayerEntity) play(TOTEM_ENEMY, "totem_enemy.wav");
    }

}
