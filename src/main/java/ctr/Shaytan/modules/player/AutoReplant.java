package ctr.Shaytan.modules.player;

import net.minecraft.block.*;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.util.bot.BotMover;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * AutoReplant: собрал урожай — на это же место сразу садится то же самое
 * (пшеница, морковь, картофель, свёкла, адский нарост, какао).
 * Семена берутся из хотбара или инвентаря, после посадки возвращается прежний слот.
 * Опция "Только спелое" не даёт случайно сломать недозревшее растение.
 */
@FunctionAnnotation(name = "AutoReplant", desc = "Автозасев: выкопал урожай — тут же посадил то же самое", type = Type.Player,
        keywords = {"засев", "посадка", "ферма", "урожай", "семена", "replant", "farm"})
public class AutoReplant extends Function {
    public static AutoReplant INSTANCE;

    private final BooleanSetting onlyMature = new BooleanSetting("Только спелое", true, "Не ломать недозревшие растения");
    private final BooleanSetting fromInventory = new BooleanSetting("Брать семена из инвентаря", true);
    private final BooleanSetting returnSlot = new BooleanSetting("Возвращать слот", true);

    /** Ожидающие посадки: позиция растения, что сажать, когда сломали. */
    private final List<Object[]> pending = new ArrayList<>();
    private int restoreSlot = -1;
    private int restoreTicks = 0;

    public AutoReplant() {
        INSTANCE = this;
        addSettings(onlyMature, fromInventory, returnSlot);
    }

    @Override
    protected void onDisable() {
        pending.clear();
        super.onDisable();
    }

    // ------------------------------------------------------------------ вызывается из миксина

    /** Перед ударом по блоку: false — удар отменить (недозревшее растение). */
    public static boolean allowAttack(BlockPos pos) {
        AutoReplant a = INSTANCE;
        if (a == null || !a.state || !a.onlyMature.get() || mc.world == null || mc.player == null || mc.player.isSneaking()) return true;
        BlockState st = mc.world.getBlockState(pos);
        return seedFor(st) == null || isMature(st);
    }

    /** Блок вот-вот сломается — запоминаем, что тут росло. */
    public static void onBreak(BlockPos pos) {
        AutoReplant a = INSTANCE;
        if (a == null || !a.state || mc.world == null) return;
        BlockState st = mc.world.getBlockState(pos);
        Item seed = seedFor(st);
        if (seed == null) return;
        Direction cocoaFace = st.getBlock() instanceof CocoaBlock ? st.get(CocoaBlock.FACING) : null;
        a.pending.add(new Object[]{pos.toImmutable(), seed, System.currentTimeMillis(), cocoaFace});
    }

    // ------------------------------------------------------------------ растения

    private static Item seedFor(BlockState st) {
        Block b = st.getBlock();
        if (b == Blocks.WHEAT) return Items.WHEAT_SEEDS;
        if (b == Blocks.CARROTS) return Items.CARROT;
        if (b == Blocks.POTATOES) return Items.POTATO;
        if (b == Blocks.BEETROOTS) return Items.BEETROOT_SEEDS;
        if (b == Blocks.NETHER_WART) return Items.NETHER_WART;
        if (b == Blocks.COCOA) return Items.COCOA_BEANS;
        return null;
    }

    private static boolean isMature(BlockState st) {
        Block b = st.getBlock();
        if (b instanceof CropBlock crop) return crop.isMature(st);
        if (b == Blocks.NETHER_WART) return st.get(NetherWartBlock.AGE) >= 3;
        if (b == Blocks.COCOA) return st.get(CocoaBlock.AGE) >= 2;
        for (var prop : st.getProperties()) {
            if (prop instanceof IntProperty ip && ip.getName().equals("age")) return st.get(ip) >= ip.getValues().stream().mapToInt(Integer::intValue).max().orElse(0);
        }
        return true;
    }

    // ------------------------------------------------------------------ посадка

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (restoreSlot >= 0 && --restoreTicks <= 0) {
            if (returnSlot.get()) mc.player.getInventory().selectedSlot = restoreSlot;
            restoreSlot = -1;
        }
        if (pending.isEmpty() || mc.currentScreen != null) return;
        long now = System.currentTimeMillis();
        Iterator<Object[]> it = pending.iterator();
        while (it.hasNext()) {
            Object[] p = it.next();
            BlockPos pos = (BlockPos) p[0];
            Item seed = (Item) p[1];
            long at = (long) p[2];
            Direction cocoaFace = (Direction) p[3];
            if (now - at > 1500L || BotMover.reachSq(pos) > 4.8 * 4.8) {
                it.remove();
                continue;
            }
            BlockState here = mc.world.getBlockState(pos);
            if (!here.isAir()) {
                // ещё не сломалось (или уже посажено) — ждём, если растение то же, иначе бросаем
                if (seedFor(here) != seed) it.remove();
                continue;
            }
            // земля под ним должна подходить: грядка / песок душ / бревно джунглей для какао
            BlockPos support;
            Direction face;
            if (seed == Items.COCOA_BEANS) {
                if (cocoaFace == null) {
                    it.remove();
                    continue;
                }
                support = pos.offset(cocoaFace);
                face = cocoaFace.getOpposite();
                if (!mc.world.getBlockState(support).isIn(net.minecraft.registry.tag.BlockTags.JUNGLE_LOGS)) {
                    it.remove();
                    continue;
                }
            } else {
                support = pos.down();
                face = Direction.UP;
                BlockState ground = mc.world.getBlockState(support);
                boolean ok = seed == Items.NETHER_WART ? ground.isOf(Blocks.SOUL_SAND) : ground.isOf(Blocks.FARMLAND);
                if (!ok) {
                    it.remove();
                    continue;
                }
            }
            int prev = mc.player.getInventory().selectedSlot;
            boolean picked = fromInventory.get() ? BotMover.select(s -> s.isOf(seed)) : selectHotbar(seed);
            if (!picked) {
                it.remove();
                continue;
            }
            if (BotMover.useOn(support, face)) {
                if (restoreSlot < 0) restoreSlot = prev;
                restoreTicks = 4;
                it.remove();
            }
        }
    }

    private boolean selectHotbar(Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.isOf(item)) {
                mc.player.getInventory().selectedSlot = i;
                return true;
            }
        }
        return false;
    }
}
