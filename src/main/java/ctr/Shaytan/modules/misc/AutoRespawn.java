package ctr.Shaytan.modules.misc;

import net.minecraft.client.gui.screen.DeathScreen;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.SliderSetting;

/** AutoRespawn: возрождает после смерти через заданную задержку. */
@FunctionAnnotation(name = "AutoRespawn", desc = "Автоматическое возрождение после смерти", type = Type.Misc,
        keywords = {"респавн", "смерть", "respawn"})
public class AutoRespawn extends Function {
    private final SliderSetting delay = new SliderSetting("Задержка (сек)", 1.0, 0.0, 5.0, 0.1);
    private long diedAt = 0L;

    public AutoRespawn() {
        addSettings(delay);
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null) return;
        if (!(mc.currentScreen instanceof DeathScreen)) {
            diedAt = 0L;
            return;
        }
        long now = System.currentTimeMillis();
        if (diedAt == 0L) diedAt = now;
        if (now - diedAt >= (long) (delay.get().doubleValue() * 1000)) {
            mc.player.requestRespawn();
            mc.setScreen(null);
            diedAt = 0L;
        }
    }
}
