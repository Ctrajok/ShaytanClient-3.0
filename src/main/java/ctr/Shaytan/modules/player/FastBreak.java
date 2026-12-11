package ctr.Shaytan.modules.player;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.mixin.iface.ClientPlayerInteractionManagerAccessor;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

/**
 * Быстрое копание.
 * 1) Убирает паузу в 5 тиков между блоками (копаешь ряд блоков без "залипания").
 * 2) Ускоряет сам процесс: каждый тик добавляет к прогрессу ломания ещё (скорость − 1) × обычный шаг.
 * Обычный сервер засчитывает блок, если у него самого прогресс ≥ 70%, поэтому до ×1.4 блоки
 * ломаются честно; выше сервер может "вернуть" блок.
 */
@FunctionAnnotation(name = "FastBreak", desc = "Быстрее копаешь блоки", type = Type.Player,
        keywords = {"копать", "копание", "ломать", "быстро", "fastbreak", "fastmine", "speedmine", "шахта"})
public class FastBreak extends Function {
    private final SliderSetting speed = new SliderSetting("Скорость", 1.4, 1.0, 3.0, 0.05);
    private final BooleanSetting noDelay = new BooleanSetting("Без паузы между блоками", true, "Убрать задержку 5 тиков после сломанного блока");

    public FastBreak() {
        addSettings(speed, noDelay);
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (mc.player.getAbilities().creativeMode) return;
        ClientPlayerInteractionManagerAccessor acc = (ClientPlayerInteractionManagerAccessor) mc.interactionManager;

        if (noDelay.get() && acc.shaytan$getBreakingCooldown() > 0) {
            acc.shaytan$setBreakingCooldown(0);
        }

        double mult = speed.get().doubleValue();
        if (mult <= 1.0 || !mc.interactionManager.isBreakingBlock()) return;
        BlockPos pos = acc.shaytan$getBreakingPos();
        if (pos == null) return;
        float progress = acc.shaytan$getBreakingProgress();
        if (progress <= 0f || progress >= 1f) return;
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir()) return;
        float step = state.calcBlockBreakingDelta(mc.player, mc.world, pos);
        acc.shaytan$setBreakingProgress(Math.min(1f, progress + step * (float) (mult - 1.0)));
    }
}
