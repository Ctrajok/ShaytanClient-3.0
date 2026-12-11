package ctr.Shaytan.modules.combat;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKeyBoard;
import ctr.Shaytan.events.impl.input.EventMouse;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import org.lwjgl.glfw.GLFW;

/**
 * Перка по колёсику мыши: нажал среднюю кнопку — эндер-жемчуг брошен туда, куда смотришь, оружие снова в руке.
 *
 * Без флагов: всё делается как у живого игрока — по одному действию за тик
 * (выбрать слот → бросить → вернуть слот), бросок идёт с настоящим поворотом камеры.
 * Если перки только в инвентаре — перед перекладкой движение и бег на пару тиков отпускаются
 * (античиты ловят клики в инвентаре на ходу), перекладка одним пакетом, после броска всё возвращается.
 */
@FunctionAnnotation(name = "MiddleClickPearl", desc = "Колёсико мыши — бросить эндер-перку, без смены слота руками", type = Type.Combat,
        keywords = {"перка", "перл", "pearl", "колесо", "колёсико", "middle", "mcp", "эндер"})
public class MiddleClickPearl extends Function {
    private final BooleanSetting fromInventory = new BooleanSetting("Брать из инвентаря", true, "Если в хотбаре перок нет — достать из инвентаря и вернуть обратно");
    private final BooleanSetting antiFlag = new BooleanSetting("Анти-флаг", true, "Остановиться перед перекладкой из инвентаря");
    private final BooleanSetting notWhileUsing = new BooleanSetting("Не во время еды", true);

    private enum Step { IDLE, STOP, SWAP_IN, SELECT, THROW, RESTORE, SWAP_BACK }

    private Step step = Step.IDLE;
    private int wait = 0;
    private int prevSlot = -1, pearlSlot = -1, invSlot = -1;

    public MiddleClickPearl() {
        addSettings(fromInventory, antiFlag, notWhileUsing);
    }

    @Override
    protected void onDisable() {
        step = Step.IDLE;
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.interactionManager == null) return;
        if (event instanceof EventMouse e && e.getButton() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            if (e.isCancel()) return; // колёсико уже забрал MiddleClickFriend (навёлся на игрока)
            if (start()) e.setCancel(true); // и не даём игре "взять блок" колёсиком
            return;
        }
        if (event instanceof EventKeyBoard k && step == Step.STOP) {
            k.setMovementForward(0);
            k.setMovementStrafe(0);
            k.setSprint(false);
            return;
        }
        if (event instanceof EventUpdate) tick();
    }

    private boolean start() {
        if (step != Step.IDLE || mc.currentScreen != null) return false;
        if (notWhileUsing.get() && mc.player.isUsingItem()) return false;
        var inv = mc.player.getInventory();
        prevSlot = inv.selectedSlot;
        invSlot = -1;
        pearlSlot = -1;
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isOf(Items.ENDER_PEARL)) {
                pearlSlot = i;
                break;
            }
        }
        if (pearlSlot >= 0) {
            if (cooling(inv.getStack(pearlSlot))) return true;
            step = pearlSlot == prevSlot ? Step.THROW : Step.SELECT;
            return true;
        }
        if (!fromInventory.get()) return false;
        for (int i = 9; i < 36; i++) {
            if (inv.getStack(i).isOf(Items.ENDER_PEARL)) {
                invSlot = i;
                break;
            }
        }
        if (invSlot < 0 || cooling(inv.getStack(invSlot))) return invSlot >= 0;
        // перкой займём пустой слот хотбара, если есть, иначе соседний с текущим
        pearlSlot = -1;
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isEmpty()) {
                pearlSlot = i;
                break;
            }
        }
        if (pearlSlot < 0) pearlSlot = (prevSlot + 1) % 9;
        step = antiFlag.get() ? Step.STOP : Step.SWAP_IN;
        wait = 2;
        mc.player.setSprinting(false);
        return true;
    }

    private boolean cooling(ItemStack st) {
        return mc.player.getItemCooldownManager().isCoolingDown(st);
    }

    /** Одно действие за тик — как у живого игрока. */
    private void tick() {
        var inv = mc.player.getInventory();
        switch (step) {
            case STOP -> {
                if (--wait <= 0 || mc.player.getVelocity().horizontalLengthSquared() < 0.0025) step = Step.SWAP_IN;
            }
            case SWAP_IN -> {
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, invSlot, pearlSlot, SlotActionType.SWAP, mc.player);
                step = Step.SELECT;
            }
            case SELECT -> {
                inv.selectedSlot = pearlSlot; // interactItem сам отправит смену слота серверу
                step = Step.THROW;
            }
            case THROW -> {
                if (inv.getStack(pearlSlot).isOf(Items.ENDER_PEARL)) mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
                step = pearlSlot == prevSlot && invSlot < 0 ? Step.IDLE : Step.RESTORE;
            }
            case RESTORE -> {
                inv.selectedSlot = prevSlot;
                step = invSlot >= 0 ? Step.SWAP_BACK : Step.IDLE;
            }
            case SWAP_BACK -> {
                // вернуть оставшиеся перки (или то, что было в слоте) на место в инвентаре
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, invSlot, pearlSlot, SlotActionType.SWAP, mc.player);
                step = Step.IDLE;
            }
            default -> {
            }
        }
    }
}
