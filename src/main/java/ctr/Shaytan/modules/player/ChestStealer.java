package ctr.Shaytan.modules.player;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import net.minecraft.block.BlockState;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.AbstractDonkeyEntity;
import net.minecraft.entity.vehicle.VehicleInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.*;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Универсальный ChestStealer: забирает предметы из любого хранилища — сундуки (и двойные), бочки,
 * шалкеры, эндер-сундук, воронки, раздатчики/выбрасыватели, сундуки на вагонетках/лодках/ослах;
 * из печей и варочной стойки — только готовый результат.
 *
 * Анти-кик: первый клик не раньше чем через "реакцию" после открытия, дальше — по одному клику за раз
 * со случайной задержкой (сервера кикают за десятки кликов в тик и флагают "мгновенный" лут), порядок
 * можно перемешать. Окна-меню серверов (магазины, киты, аукционы — там предметы это кнопки!) по умолчанию
 * не трогаем: работаем, только если окно открыто правым кликом по блоку/сущности-хранилищу.
 * Список нужных предметов: .cheststealer add/remove/list.
 */
@FunctionAnnotation(name = "ChestStealer", desc = "Сам забирает предметы из сундуков и любых хранилищ (с анти-киком)", type = Type.Player,
        keywords = {"сундук", "лут", "стилер", "chest", "stealer", "loot", "шалкер", "бочка"})
public class ChestStealer extends Function {
    private final ModeSetting what = new ModeSetting("Что брать", "Всё", "Всё", "Только из списка", "Ценное");
    private final SliderSetting reaction = new SliderSetting("Реакция после открытия, мс", 180, 0, 600, 10);
    private final SliderSetting minDelay = new SliderSetting("Задержка от, мс", 70, 0, 400, 5);
    private final SliderSetting maxDelay = new SliderSetting("Задержка до, мс", 130, 0, 500, 5);
    private final BooleanSetting shuffle = new BooleanSetting("Случайный порядок", true, "Как человек: не строго слева направо");
    private final BooleanSetting autoClose = new BooleanSetting("Закрывать после", true);
    private final BooleanSetting stopFull = new BooleanSetting("Стоп, если инвентарь полон", true);
    private final BooleanSetting serverMenus = new BooleanSetting("Окна-меню серверов", false,
            "Осторожно: в меню магазинов/китов предметы — это кнопки. Включай, только если сервер открывает хранилища командой");

    private int lastSyncId = -1;
    private long openedAt = 0L, nextClickAt = 0L;
    private boolean realStorage = false;
    private final List<Integer> order = new ArrayList<>();
    private int emptyPasses = 0;

    public ChestStealer() {
        addSettings(what, reaction, minDelay, maxDelay, shuffle, autoClose, stopFull, serverMenus);
    }

    /** На что смотрел игрок в момент открытия окна — это настоящее хранилище? */
    private boolean lookingAtStorage() {
        HitResult hit = mc.crosshairTarget;
        if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
            BlockState st = mc.world.getBlockState(bh.getBlockPos());
            BlockEntity be = mc.world.getBlockEntity(bh.getBlockPos());
            return be instanceof Inventory || st.getBlock() instanceof EnderChestBlock;
        }
        Entity e = mc.targetedEntity;
        return e instanceof VehicleInventory || e instanceof AbstractDonkeyEntity;
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.interactionManager == null) return;
        if (!(mc.currentScreen instanceof HandledScreen<?>)) {
            lastSyncId = -1;
            return;
        }
        ScreenHandler h = mc.player.currentScreenHandler;
        if (h == null || h == mc.player.playerScreenHandler) return;
        long now = System.currentTimeMillis();
        if (h.syncId != lastSyncId) {
            // новое окно
            lastSyncId = h.syncId;
            openedAt = now;
            realStorage = lookingAtStorage();
            nextClickAt = now + Math.max(0, reaction.get().longValue()) + ThreadLocalRandom.current().nextLong(0, 60);
            order.clear();
            emptyPasses = 0;
        }
        if (!realStorage && !serverMenus.get()) return;
        if (!isStorage(h)) return;
        if (!h.getCursorStack().isEmpty()) return; // у игрока что-то "на курсоре" — не мешаем
        if (now < nextClickAt) return;

        // берём только то, что влезет: раньше предмет, которому нет места, щёлкался снова и снова (спам пакетами)
        int slot = nextSlot(h, true);
        if (slot < 0) {
            boolean leftover = nextSlot(h, false) >= 0; // нужное ещё есть, но инвентарь полон
            if (leftover && stopFull.get()) {
                if (autoClose.get()) mc.player.closeHandledScreen();
                return;
            }
            // всё забрали (или больше нечего брать) — закрываем, но не мгновенно
            if (++emptyPasses >= 2 && autoClose.get()) mc.player.closeHandledScreen();
            nextClickAt = now + 120;
            return;
        }
        emptyPasses = 0;
        mc.interactionManager.clickSlot(h.syncId, slot, 0, SlotActionType.QUICK_MOVE, mc.player);
        long lo = Math.min(minDelay.get().longValue(), maxDelay.get().longValue());
        long hi = Math.max(minDelay.get().longValue(), maxDelay.get().longValue());
        // не чаще раза в тик (50 мс) — иначе пакеты пачкой и кик за спам
        nextClickAt = now + Math.max(50L, lo + (hi > lo ? ThreadLocalRandom.current().nextLong(hi - lo + 1) : 0));
    }

    /** Окна-хранилища, из которых берём. */
    private boolean isStorage(ScreenHandler h) {
        return h instanceof GenericContainerScreenHandler || h instanceof ShulkerBoxScreenHandler || h instanceof HopperScreenHandler
                || h instanceof Generic3x3ContainerScreenHandler || h instanceof AbstractFurnaceScreenHandler
                || h instanceof BrewingStandScreenHandler || h instanceof HorseScreenHandler;
    }

    /** Можно ли брать из этого слота окна (не инвентарь игрока; у печей — только результат и т.п.). */
    private boolean takeable(ScreenHandler h, Slot s) {
        if (s.inventory == mc.player.getInventory() || !s.hasStack()) return false;
        if (h instanceof AbstractFurnaceScreenHandler) return s.id == 2;           // результат
        if (h instanceof BrewingStandScreenHandler) return s.id <= 2;             // готовые зелья
        if (h instanceof HorseScreenHandler) return s.id >= 2;                    // не седло/броню, а сундук осла
        return wanted(s.getStack());
    }

    private boolean wanted(ItemStack st) {
        if (what.is("Всё")) return true;
        if (what.is("Только из списка")) return Manager.CHESTSTEALER_MANAGER != null && Manager.CHESTSTEALER_MANAGER.isAllowed(st.getItem());
        // "Ценное": зачарованное, редкое, тотемы, яблоки, перки, алмазное/незеритовое, шалкеры
        String id = net.minecraft.registry.Registries.ITEM.getId(st.getItem()).getPath();
        return st.hasEnchantments() || st.getRarity() != net.minecraft.util.Rarity.COMMON
                || id.contains("diamond") || id.contains("netherite") || id.contains("totem") || id.contains("golden_apple")
                || id.contains("ender_pearl") || id.contains("shulker_box") || id.contains("elytra") || id.contains("emerald")
                || id.contains("experience_bottle") || id.contains("potion") || id.contains("end_crystal");
    }

    private int nextSlot(ScreenHandler h, boolean onlyFitting) {
        // порядок перемешиваем один раз на окно, дальше идём по нему
        if (order.isEmpty()) {
            for (Slot s : h.slots) if (s.inventory != mc.player.getInventory()) order.add(s.id);
            if (shuffle.get()) Collections.shuffle(order);
        }
        for (int id : order) {
            if (id < 0 || id >= h.slots.size()) continue;
            Slot sl = h.slots.get(id);
            if (takeable(h, sl) && (!onlyFitting || hasRoomFor(sl.getStack()))) return id;
        }
        return -1;
    }

    private boolean hasRoomFor(ItemStack st) {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) return true;
            if (ItemStack.areItemsAndComponentsEqual(s, st) && s.getCount() < s.getMaxCount()) return true;
        }
        return false;
    }

    @Override
    protected void onDisable() {
        lastSyncId = -1;
        order.clear();
        super.onDisable();
    }
}
