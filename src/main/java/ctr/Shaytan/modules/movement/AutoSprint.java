package ctr.Shaytan.modules.movement;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;

@FunctionAnnotation(name = "AutoSprint" ,desc  = "Автоматически включает бег", type = Type.Move)
public class AutoSprint extends Function {

    private final BooleanSetting inventoryMove = new BooleanSetting("Бег в инвентаре", false, "Можно ходить и бегать, пока открыт инвентарь");
    private final BooleanSetting containers = new BooleanSetting("И в контейнерах", true, "Сундуки, печки и другие окна с предметами", inventoryMove::get);
    private final BooleanSetting jumpInInventory = new BooleanSetting("Прыжок в инвентаре", true, inventoryMove::get);
    private final BooleanSetting noRollback = new BooleanSetting("Без отката предметов", true,
            "Клик уходит после сброса спринта (1–2 тика) — предметы не возвращаются", inventoryMove::get);
    private final BooleanSetting fullStop = new BooleanSetting("Полная остановка", false,
            "Для строгих серверов: перед кликом полностью остановиться", () -> inventoryMove.get() && noRollback.get());
    private final ctr.Shaytan.modules.setting.BindSetting swapKey = new ctr.Shaytan.modules.setting.BindSetting("Свап нагрудник/элитры", 0);

    // ---------------- очередь кликов по слотам, пока бежим
    private record Click(int syncId, int slot, int button, net.minecraft.screen.slot.SlotActionType action) {
    }

    private static final java.util.ArrayDeque<Click> queue = new java.util.ArrayDeque<>();
    private static boolean replaying = false;
    private static int stillTicks = 0;
    private static AutoSprint instance;

    /** Двигались ли мы через открытый экран в прошлый тик — чтобы отпустить клавиши при выходе. */
    private boolean movingInScreen = false;

    public AutoSprint() {
        addSettings(inventoryMove, containers, jumpInInventory, noRollback, fullStop, swapKey);
        instance = this;
    }

    /**
     * Из MixinClientPlayerInteractionManager.clickSlot: true — клик отложен (бежим), игра его пока не выполняет.
     */
    public static boolean deferClick(int syncId, int slot, int button, net.minecraft.screen.slot.SlotActionType action) {
        AutoSprint a = instance;
        if (replaying || a == null || !a.state || !a.inventoryMove.get() || !a.noRollback.get()) return false;
        if (a.mc.player == null || !a.isMoveScreen(a.mc.currentScreen)) return false;
        boolean moving = a.mc.player.getVelocity().horizontalLengthSquared() > 0.0004 || a.movingInScreen && anyMoveKey(a);
        if (!moving && queue.isEmpty()) return false;
        if (queue.size() < 64) queue.add(new Click(syncId, slot, button, action));
        return true;
    }

    private static boolean anyMoveKey(AutoSprint a) {
        var o = a.mc.options;
        return o.forwardKey.isPressed() || o.backKey.isPressed() || o.leftKey.isPressed() || o.rightKey.isPressed();
    }

    /** Пока есть отложенные клики — стоим (без бега и прыжка), чтобы сервер увидел остановку. */
    private void flushQueue() {
        if (queue.isEmpty()) {
            stillTicks = 0;
            return;
        }
        var handler = mc.player.currentScreenHandler;
        if (handler == null || mc.currentScreen == null) {
            queue.clear(); // окно закрыли — клики уже не к чему применять
            return;
        }
        boolean ok = fullStop.get() ? mc.player.getVelocity().horizontalLengthSquared() < 0.0004 : !mc.player.isSprinting();
        stillTicks = ok ? stillTicks + 1 : 0;
        // прошлый пакет движения уже "без спринта" (или "стоим") — отправляем все клики разом; бег продолжается по инерции
        if (stillTicks >= (fullStop.get() ? 2 : 1) || ++waitedTicks > 8) {
            replaying = true;
            try {
                while (!queue.isEmpty()) {
                    Click c = queue.poll();
                    if (c.syncId() != handler.syncId) continue;
                    mc.interactionManager.clickSlot(c.syncId(), c.slot(), c.button(), c.action(), mc.player);
                }
            } finally {
                replaying = false;
            }
            stillTicks = 0;
            waitedTicks = 0;
        }
    }

    private int waitedTicks = 0;

    /**
     * Нагрудник ⇄ элитры на бегу, без инвентаря и без остановки: предмет на миг берётся в руку и "надевается"
     * правым кликом (так сервер принимает смену брони в движении), прежний слот возвращается.
     */
    private void swapChest() {
        var p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        boolean wearingElytra = p.getEquippedStack(net.minecraft.entity.EquipmentSlot.CHEST).isOf(net.minecraft.item.Items.ELYTRA);
        java.util.function.Predicate<net.minecraft.item.ItemStack> want = wearingElytra ? AutoSprint::isChestplate
                : st -> st.isOf(net.minecraft.item.Items.ELYTRA);
        var inv = p.getInventory();
        int prev = inv.selectedSlot;
        int best = -1, bestScore = -1;
        for (int i = 0; i < 36; i++) {
            var st = inv.getStack(i);
            if (!want.test(st)) continue;
            int score = chestScore(st) + (i < 9 ? 1 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best < 0) {
            ctr.Shaytan.manager.Manager.NOTIFICATION_MANAGER.add(ctr.Shaytan.manager.notificationManager.NotificationType.INFO, "Свап",
                    wearingElytra ? "Нет нагрудника в инвентаре" : "Нет элитр в инвентаре", 2);
            return;
        }
        if (best < 9) {
            inv.selectedSlot = best;
            mc.interactionManager.interactItem(p, net.minecraft.util.Hand.MAIN_HAND);
            inv.selectedSlot = prev;
        } else {
            // из инвентаря: поменять местами с текущим слотом хотбара, надеть, вернуть обратно
            int sync = p.playerScreenHandler.syncId;
            replaying = true;
            try {
                mc.interactionManager.clickSlot(sync, best, prev, net.minecraft.screen.slot.SlotActionType.SWAP, p);
                mc.interactionManager.interactItem(p, net.minecraft.util.Hand.MAIN_HAND);
                mc.interactionManager.clickSlot(sync, best, prev, net.minecraft.screen.slot.SlotActionType.SWAP, p);
            } finally {
                replaying = false;
            }
        }
        // в воздухе надели элитры — сразу раскрыть
        if (!wearingElytra && !p.isOnGround() && !p.isTouchingWater()) {
            mc.getNetworkHandler().sendPacket(new net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket(p,
                    net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket.Mode.START_FALL_FLYING));
        }
    }

    private static boolean isChestplate(net.minecraft.item.ItemStack st) {
        if (st.isEmpty() || st.isOf(net.minecraft.item.Items.ELYTRA)) return false;
        var eq = st.get(net.minecraft.component.DataComponentTypes.EQUIPPABLE);
        return eq != null && eq.slot() == net.minecraft.entity.EquipmentSlot.CHEST;
    }

    private static int chestScore(net.minecraft.item.ItemStack st) {
        String id = net.minecraft.registry.Registries.ITEM.getId(st.getItem()).getPath();
        int s = id.contains("netherite") ? 50 : id.contains("diamond") ? 40 : id.contains("iron") ? 30 : id.contains("chain") ? 20 : id.contains("gold") ? 15 : 10;
        return s + (st.hasEnchantments() ? 5 : 0);
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof ctr.Shaytan.events.impl.input.EventKeyBoard k && !queue.isEmpty()) {
            if (fullStop.get()) {
                k.setMovementForward(0);
                k.setMovementStrafe(0);
                k.setJump(false);
            } else if (mc.player.isSprinting() && k.getMovementForward() > 0) {
                // на тик отпускаем "вперёд" — клиент сам перестаёт бежать и сообщает серверу (W-tap), скорость не теряется
                k.setMovementForward(0);
            }
            k.setSprint(false);
            return;
        }
        if (event instanceof ctr.Shaytan.events.impl.input.EventKey key) {
            int kk = swapKey.getKey();
            if (kk != 0 && kk != -1 && key.key == kk && mc.currentScreen == null) swapChest();
            return;
        }
        if (event instanceof EventUpdate) {
            flushQueue();
            mc.options.sprintKey.setPressed(queue.isEmpty());

            if (inventoryMove.get() && isMoveScreen(mc.currentScreen)) {
                // При открытом экране игра отпускает все клавиши — возвращаем движение по реальному состоянию клавиатуры
                sync(mc.options.forwardKey);
                sync(mc.options.backKey);
                sync(mc.options.leftKey);
                sync(mc.options.rightKey);
                if (jumpInInventory.get()) sync(mc.options.jumpKey);
                movingInScreen = true;
            } else if (movingInScreen) {
                movingInScreen = false;
                if (mc.currentScreen != null) {
                    // перешли в экран, где двигаться нельзя (чат, наковальня и т.п.) — отпускаем
                    mc.options.forwardKey.setPressed(false);
                    mc.options.backKey.setPressed(false);
                    mc.options.leftKey.setPressed(false);
                    mc.options.rightKey.setPressed(false);
                    mc.options.jumpKey.setPressed(false);
                }
            }
        }
    }

    private boolean isMoveScreen(Screen screen) {
        if (screen == null) return false;
        // В этих окнах есть ввод текста — WASD должны печататься, а не двигать игрока
        if (screen instanceof AnvilScreen || screen instanceof CreativeInventoryScreen) return false;
        if (screen instanceof InventoryScreen) return true;
        return containers.get() && screen instanceof HandledScreen<?>;
    }

    private void sync(KeyBinding binding) {
        binding.setPressed(isPhysicallyDown(binding));
    }

    private boolean isPhysicallyDown(KeyBinding binding) {
        InputUtil.Key key = InputUtil.fromTranslationKey(binding.getBoundKeyTranslationKey());
        long handle = mc.getWindow().getHandle();
        int code = key.getCode();
        if (code < 0) return false;
        if (key.getCategory() == InputUtil.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(handle, code) == GLFW.GLFW_PRESS;
        }
        if (key.getCategory() == InputUtil.Type.KEYSYM) {
            return InputUtil.isKeyPressed(handle, code);
        }
        return false;
    }

    @Override
    protected void onDisable() {
        // отложенные клики не теряем
        if (!queue.isEmpty() && mc.player != null && mc.interactionManager != null) {
            replaying = true;
            try {
                while (!queue.isEmpty()) {
                    Click c = queue.poll();
                    if (mc.player.currentScreenHandler != null && c.syncId() == mc.player.currentScreenHandler.syncId)
                        mc.interactionManager.clickSlot(c.syncId(), c.slot(), c.button(), c.action(), mc.player);
                }
            } finally {
                replaying = false;
            }
        }
        mc.options.sprintKey.setPressed(false);
        movingInScreen = false;
        super.onDisable();
    }
}
