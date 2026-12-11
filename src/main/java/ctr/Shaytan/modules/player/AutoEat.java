package ctr.Shaytan.modules.player;

import net.minecraft.block.*;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.bot.BotMover;

/**
 * AutoEat: сам ест, когда голод падает ниже порога (или при низком здоровье — золотое яблоко).
 * Берёт лучшую еду из хотбара/инвентаря, не трогает плохую (гнилая плоть, паучий глаз и т.п.),
 * после еды возвращает прежний слот. Боты (AutoFarm, AutoTreeFarm) на время еды ставятся на паузу.
 */
@FunctionAnnotation(name = "AutoEat", desc = "Автоматически ест при голоде", type = Type.Player,
        keywords = {"еда", "голод", "есть", "eat", "food"})
public class AutoEat extends Function {
    private final SliderSetting hunger = new SliderSetting("Есть при голоде ≤", 14, 1, 19, 1);
    private final BooleanSetting gapple = new BooleanSetting("Золотое яблоко при низком HP", true);
    private final SliderSetting gappleHp = new SliderSetting("HP для яблока", 8, 2, 18, 1);
    private final BooleanSetting fromInventory = new BooleanSetting("Брать из инвентаря", true);
    private final BooleanSetting regen = new BooleanSetting("Есть для регенерации", true,
            "Если здоровье не полное, доедать обычной едой до 18 голода — иначе HP не восстанавливается и дело доходит до яблок");

    /** Сейчас едим — боты должны ждать. */
    public static volatile boolean eating = false;

    private int prevSlot = -1;
    private int idleTicks = 0;

    public AutoEat() {
        addSettings(hunger, gapple, gappleHp, fromInventory, regen);
    }

    @Override
    protected void onDisable() {
        stop();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (mc.currentScreen != null || mc.player.isDead() || mc.player.getAbilities().creativeMode) {
            if (eating) stop();
            return;
        }

        boolean lowHp = gapple.get() && mc.player.getHealth() <= gappleHp.get().floatValue();
        int food = mc.player.getHungerManager().getFoodLevel();
        // Раньше при голоде 15–17 обычная еда не елась (порог 14), а HP при голоде < 18 не восстанавливается:
        // в бою/на ферме здоровье падало до порога яблока — и ел только яблоки.
        boolean hungry = food <= hunger.get().intValue()
                || (regen.get() && food < 18 && mc.player.getHealth() < mc.player.getMaxHealth());

        if (eating) {
            if (mc.player.isUsingItem() && isFood(mc.player.getActiveItem())) {
                mc.options.useKey.setPressed(true);
                idleTicks = 0;
                started = true;
                return;
            }
            // сразу отпускаем ПКМ: иначе игра, пока кнопка зажата, сама начинала новую порцию или кликала по блоку
            mc.options.useKey.setPressed(false);
            idleTicks++;
            if (!started && idleTicks <= 3 && retries < 2) {
                // есть так и не начали (сервер не принял / слот ещё не синхронизировался) — пробуем ещё раз,
                // раньше тут модуль сдавался и ел только "через раз"
                retries++;
                if (eatHand != null) {
                    mc.interactionManager.interactItem(mc.player, eatHand);
                    mc.options.useKey.setPressed(true);
                }
                return;
            }
            if (idleTicks > 2) {
                stop();
                cooldown = started ? 20 : 10;
                foodBefore = food;
            }
            return;
        }
        // после еды сытость приходит с сервера с задержкой пинга: без паузы бот видел "всё ещё голоден" и ел снова
        if (cooldown > 0) {
            cooldown--;
            if (food == foodBefore && cooldown > 0) return;
            cooldown = 0;
        }
        if (!hungry && !lowHp) return;
        if (blockedByCrosshair()) return;

        ItemStack off = mc.player.getOffHandStack();
        boolean offGapple = off.isOf(Items.ENCHANTED_GOLDEN_APPLE) || off.isOf(Items.GOLDEN_APPLE);
        boolean offFood = isFood(off) && !isBad(off);
        int before = mc.player.getInventory().selectedSlot;
        if (lowHp) {
            // мало HP: яблоко — из левой руки, иначе из инвентаря
            if (offGapple) {
                startEating(Hand.OFF_HAND, -1);
                return;
            }
            if (select(st -> st.isOf(Items.ENCHANTED_GOLDEN_APPLE) || st.isOf(Items.GOLDEN_APPLE))) {
                startEating(Hand.MAIN_HAND, before);
                return;
            }
            // яблок нет — хотя бы обычная еда, если ещё лезет
            if (food < 20) hungry = true;
        }
        if (!hungry) return;
        // еда уже в левой руке — едим ей, слоты не трогаем
        if (offFood || (offGapple && !gapple.get())) {
            startEating(Hand.OFF_HAND, -1);
            return;
        }
        if (selectBestFood()) startEating(Hand.MAIN_HAND, before);
    }

    private int cooldown = 0, foodBefore = -1;

    private Hand eatHand = null;
    private boolean started = false;
    private int retries = 0;

    private void startEating(Hand hand, int restoreSlot) {
        prevSlot = restoreSlot;
        eating = true;
        idleTicks = 0;
        eatHand = hand;
        started = false;
        retries = 0;
        if (!mc.player.isUsingItem()) mc.interactionManager.interactItem(mc.player, hand);
        mc.options.useKey.setPressed(true);
    }

    private void stop() {
        if (eating) {
            mc.options.useKey.setPressed(false);
            if (mc.player != null && mc.player.isUsingItem() && mc.interactionManager != null) {
                mc.interactionManager.stopUsingItem(mc.player);
            }
            if (mc.player != null && prevSlot >= 0 && prevSlot < 9) mc.player.getInventory().selectedSlot = prevSlot;
        }
        prevSlot = -1;
        eating = false;
    }

    /** Не жмём ПКМ, если прицел на сундуке/двери/кнопке — иначе вместо еды откроется блок. */
    private boolean blockedByCrosshair() {
        if (!(mc.crosshairTarget instanceof BlockHitResult hit) || mc.crosshairTarget.getType() != HitResult.Type.BLOCK) return false;
        BlockState st = mc.world.getBlockState(hit.getBlockPos());
        Block b = st.getBlock();
        return st.createScreenHandlerFactory(mc.world, hit.getBlockPos()) != null
                || b instanceof BlockWithEntity || b instanceof DoorBlock || b instanceof TrapdoorBlock
                || b instanceof ButtonBlock || b instanceof LeverBlock || b instanceof BedBlock
                || b instanceof FenceGateBlock || b instanceof NoteBlock || b instanceof RepeaterBlock
                || b instanceof ComparatorBlock || b instanceof CakeBlock || b instanceof CraftingTableBlock
                || b instanceof AnvilBlock || b instanceof DaylightDetectorBlock;
    }

    private boolean select(java.util.function.Predicate<ItemStack> f) {
        if (fromInventory.get()) return BotMover.select(f);
        for (int i = 0; i < 9; i++) {
            if (f.test(mc.player.getInventory().getStack(i))) {
                mc.player.getInventory().selectedSlot = i;
                return true;
            }
        }
        return false;
    }

    private static boolean isBad(ItemStack s) {
        return s.isOf(Items.ROTTEN_FLESH) || s.isOf(Items.SPIDER_EYE) || s.isOf(Items.POISONOUS_POTATO)
                || s.isOf(Items.PUFFERFISH) || s.isOf(Items.CHORUS_FRUIT) || s.isOf(Items.SUSPICIOUS_STEW)
                || s.isOf(Items.GOLDEN_APPLE) || s.isOf(Items.ENCHANTED_GOLDEN_APPLE) || s.isOf(Items.CHICKEN);
    }

    private static boolean isFood(ItemStack s) {
        return !s.isEmpty() && s.get(DataComponentTypes.FOOD) != null;
    }

    /** Лучшая еда: больше сытости/насыщения, но без сильного перебора по голоду. */
    private boolean selectBestFood() {
        int missing = 20 - mc.player.getHungerManager().getFoodLevel();
        int bestSlot = -1;
        double bestScore = -1;
        int limit = fromInventory.get() ? 36 : 9;
        for (int i = 0; i < limit; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (!isFood(s) || isBad(s)) continue;
            FoodComponent food = s.get(DataComponentTypes.FOOD);
            double score = food.nutrition() + food.saturation() * 1.5 - Math.max(0, food.nutrition() - missing) * 1.2;
            if (i < 9) score += 0.5; // из хотбара — без перекладывания
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        if (bestSlot < 0) return false;
        ItemStack want = mc.player.getInventory().getStack(bestSlot);
        return select(s -> ItemStack.areItemsAndComponentsEqual(s, want));
    }
}
