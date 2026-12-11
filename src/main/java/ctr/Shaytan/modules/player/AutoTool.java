package ctr.Shaytan.modules.player;

import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

/**
 * AutoTool: пока копаешь блок, в руке самый быстрый инструмент из хотбара.
 * Отпустил ЛКМ — возвращает прежний слот. Почти сломанные инструменты не трогает.
 */
@FunctionAnnotation(name = "AutoTool", desc = "Сам берёт лучший инструмент при копании", type = Type.Player,
        keywords = {"инструмент", "кирка", "tool", "копать"})
public class AutoTool extends Function {
    private final BooleanSetting swapBack = new BooleanSetting("Возвращать слот", true);
    private final BooleanSetting saveTools = new BooleanSetting("Беречь инструменты", true, "Не брать почти сломанные");
    private final SliderSetting minDurability = new SliderSetting("Мин. прочность", 8, 1, 50, 1);

    private int prevSlot = -1;

    public AutoTool() {
        addSettings(swapBack, saveTools, minDurability);
    }

    @Override
    protected void onDisable() {
        restore();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null) return;
        if (AutoEat.eating) return;
        boolean digging = mc.currentScreen == null && mc.options.attackKey.isPressed()
                && mc.crosshairTarget instanceof BlockHitResult && mc.crosshairTarget.getType() == HitResult.Type.BLOCK;
        if (!digging) {
            restore();
            return;
        }
        BlockPos pos = ((BlockHitResult) mc.crosshairTarget).getBlockPos();
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir() || state.getHardness(mc.world, pos) <= 0f) return;

        int cur = mc.player.getInventory().selectedSlot;
        int best = cur;
        float bestSpeed = speed(mc.player.getInventory().getStack(cur), state);
        for (int i = 0; i < 9; i++) {
            float s = speed(mc.player.getInventory().getStack(i), state);
            if (s > bestSpeed + 0.01f) {
                bestSpeed = s;
                best = i;
            }
        }
        if (best != cur) {
            if (prevSlot < 0) prevSlot = cur;
            mc.player.getInventory().selectedSlot = best;
        }
    }

    private float speed(ItemStack s, BlockState state) {
        if (saveTools.get() && s.isDamageable() && s.getMaxDamage() - s.getDamage() <= minDurability.get().intValue()) return 0f;
        float v = s.getMiningSpeedMultiplier(state);
        // предпочитаем инструмент, который вообще может добыть блок (иначе дроп пропадёт)
        if (state.isToolRequired() && !s.isSuitableFor(state)) v *= 0.1f;
        return v;
    }

    private void restore() {
        if (prevSlot >= 0 && swapBack.get() && mc.player != null) mc.player.getInventory().selectedSlot = prevSlot;
        prevSlot = -1;
    }
}
