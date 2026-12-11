package ctr.Shaytan.modules.combat;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKeyBoard;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;

/**
 * AutoTotem: держит тотем бессмертия в левой руке и сразу кладёт новый, когда прошлый сработал.
 *
 * Анти-флаг: античиты (Grim и др.) ловят клики в инвентаре на ходу/в беге. Перед перекладкой
 * движение и бег на пару тиков отпускаются, клик делается одним пакетом SWAP (как клавиша F в инвентаре),
 * не во время еды/натягивания лука и не чаще заданной задержки.
 */
@FunctionAnnotation(name = "AutoTotem", desc = "Тотем в левую руку сразу, с остановкой против флагов античита", type = Type.Combat,
        keywords = {"тотем", "totem", "autototem", "оффхенд", "offhand", "левая рука", "бессмертие"})
public class AutoTotem extends Function {
    private final ModeSetting when = new ModeSetting("Когда", "Всегда", "Всегда", "При низком HP");
    private final SliderSetting hp = new SliderSetting("HP ниже", 10, 2, 20, 1, () -> when.is("При низком HP"));
    private final BooleanSetting antiFlag = new BooleanSetting("Анти-флаг", true, "Остановиться и отпустить бег перед перекладкой — не флагает за клик на ходу");
    private final SliderSetting stopTicks = new SliderSetting("Тиков остановки", 2, 1, 6, 1, antiFlag::get);
    private final SliderSetting delay = new SliderSetting("Задержка, мс", 50, 0, 500, 10);
    private final BooleanSetting notWhileUsing = new BooleanSetting("Не во время еды", true, "Не перекладывать, пока ешь / пьёшь / натягиваешь лук");
    private final BooleanSetting returnItem = new BooleanSetting("Возвращать предмет", false,
            "Режим «при низком HP»: когда опасность прошла, вернуть в левую руку то, что там было", () -> when.is("При низком HP"));

    private int stopping = 0;      // сколько тиков ещё стоим перед кликом
    private long lastSwap = 0;
    private int returnSlot = -1;   // куда ушёл прежний предмет левой руки (слот обработчика)

    public AutoTotem() {
        addSettings(when, hp, antiFlag, stopTicks, delay, notWhileUsing, returnItem);
    }

    @Override
    protected void onDisable() {
        stopping = 0;
        returnSlot = -1;
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.interactionManager == null) return;
        if (event instanceof EventKeyBoard k) {
            // анти-флаг: на время перекладки стоим и не бежим
            if (stopping > 0) {
                k.setMovementForward(0);
                k.setMovementStrafe(0);
                k.setSprint(false);
                k.setJump(false);
            }
            return;
        }
        if (!(event instanceof EventUpdate)) return;
        if (mc.player.isDead() || mc.player.getAbilities().creativeMode) return;
        // в чужом окне (сундук и т.п.) слоты другие — ждём; в своём инвентаре можно
        if (mc.currentScreen != null && !(mc.currentScreen instanceof InventoryScreen)) return;

        boolean need = when.is("Всегда") || mc.player.getHealth() + mc.player.getAbsorptionAmount() <= hp.get().floatValue();
        ItemStack off = mc.player.getOffHandStack();

        if (!need) {
            stopping = 0;
            if (returnItem.get() && returnSlot >= 0 && off.isOf(Items.TOTEM_OF_UNDYING) && readyToClick()) {
                swapIntoOffhand(returnSlot);
                returnSlot = -1;
            }
            return;
        }
        if (off.isOf(Items.TOTEM_OF_UNDYING)) {
            stopping = 0;
            return;
        }
        int slot = findTotem();
        if (slot < 0) {
            stopping = 0;
            return;
        }
        if (notWhileUsing.get() && mc.player.isUsingItem()) return;
        if (System.currentTimeMillis() - lastSwap < delay.get().longValue()) return;

        if (antiFlag.get()) {
            if (stopping == 0) {
                stopping = stopTicks.get().intValue() + 1;
                mc.player.setSprinting(false);
                return;
            }
            if (--stopping > 1) return;
            // ещё едем по инерции — подождём тик (но не дольше лимита)
            if (mc.player.getVelocity().horizontalLengthSquared() > 0.0064 && stopping > 0) return;
        }
        if (!off.isEmpty()) returnSlot = slot; // прежний предмет окажется на месте тотема
        swapIntoOffhand(slot);
        stopping = 0;
    }

    private boolean readyToClick() {
        if (System.currentTimeMillis() - lastSwap < Math.max(250, delay.get().longValue())) return false;
        if (notWhileUsing.get() && mc.player.isUsingItem()) return false;
        return !mc.player.isSprinting() || !antiFlag.get();
    }

    /** Слот обработчика инвентаря игрока с тотемом (хотбар — в конце, чтобы не трогать горячие слоты). -1 — нет. */
    private int findTotem() {
        var inv = mc.player.getInventory();
        for (int i = 9; i < 36; i++) if (inv.getStack(i).isOf(Items.TOTEM_OF_UNDYING)) return i;
        for (int i = 0; i < 9; i++) if (inv.getStack(i).isOf(Items.TOTEM_OF_UNDYING)) return 36 + i;
        return -1;
    }

    /** Один пакет SWAP: предмет из слота ↔ левая рука (кнопка 40), как клавиша F в инвентаре. */
    private void swapIntoOffhand(int handlerSlot) {
        mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, handlerSlot, 40, SlotActionType.SWAP, mc.player);
        lastSwap = System.currentTimeMillis();
    }
}
