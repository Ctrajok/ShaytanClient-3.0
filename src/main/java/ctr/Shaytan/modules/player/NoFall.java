package ctr.Shaytan.modules.player;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.SliderSetting;

/**
 * Без урона от падения: пока падаешь, сервер получает "стою на земле",
 * поэтому высота падения у него не копится. Подмена — в MixinClientPlayerEntity#sendMovementPackets.
 * На серверах с античитом может флагать.
 */
@FunctionAnnotation(name = "NoFall", desc = "Нет урона от падения с высоты", type = Type.Player,
        keywords = {"падение", "урон", "высота", "fall", "nofall", "нофолл"})
public class NoFall extends Function {
    private final SliderSetting from = new SliderSetting("С высоты падения", 2.5, 1.5, 3.0, 0.1);

    private static NoFall instance;

    public NoFall() {
        instance = this;
        addSettings(from);
    }

    @Override
    public void onEvent(Event event) {
    }

    /** Что отправить серверу вместо настоящего onGround. */
    public static boolean spoofOnGround(boolean original) {
        if (original || instance == null || !instance.state || ClientManager.legitMode) return original;
        var p = mc.player;
        if (p == null || p.getAbilities().flying || p.isGliding() || p.isTouchingWater() || p.isClimbing() || p.hasVehicle()) return original;
        return p.fallDistance >= instance.from.get().floatValue() && p.getVelocity().y < 0;
    }
}
