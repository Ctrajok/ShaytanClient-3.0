package ctr.Shaytan.util.bot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.io.File;
import java.util.*;

/**
 * Запись того, как копает игрок (режим "Обучение" у NeuroMiner), в files/neurominer_logs/player_<дата>.log.
 *
 * Что пишется:
 *  T  — состояние: клетка, поворот головы, нажатые клавиши (W A S D, j — прыжок, s — присед, r — бег,
 *       L — ЛКМ, R — ПКМ), слот и предмет в руке, во что смотрит прицел (блок + где он относительно тебя:
 *       f — вперёд, r — вправо, u — вверх, грань). Пишется при любом изменении и раз в секунду.
 *  BR — сломан блок (сколько тиков ломал, с какого расстояния); для руд — сколько прошёл и что сломал
 *       с прошлой руды, через сколько после того, как она стала видна.
 *  BX — бросил ломать, не доломав.
 *  OS — увидел руду (открытая грань, видно из глаз).
 *  PL — поставил блок, PU — подобрал, HURT — получил урон.
 * В конце — сводка: руды в минуту, с какого расстояния ты их бьёшь, сколько ходишь и т.д.
 */
public final class MinerRecorder {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final MinerLog log = new MinerLog();
    private final MinerStyle style;

    private int tick, lastWrite;
    private String lastKeys = "", lastCross = "", lastHeld = "";
    private BlockPos lastFeet;
    private Vec3d lastPos;
    private boolean lastJump;
    private float lastHp = -1;
    private boolean freecam = false;

    // ломание
    private BlockPos breakPos;
    private BlockState breakState;
    private int breakStart;
    private double breakDist;
    private String breakFace = "";

    // руды
    private final Map<Long, Integer> seenOres = new HashMap<>();
    private int lastOreTick = -1;
    private String lastOreName = null;
    private double walkedSinceOre;
    private int brokeSinceOre;

    // установка
    private BlockPos placeCand;
    private Block placeBlock;
    private String placeFace = "";

    // инвентарь
    private Map<Item, Integer> inv = new HashMap<>();

    // сводка
    private final Map<String, Integer> broken = new TreeMap<>(), ores = new TreeMap<>();
    private double oreDistSum, walked;
    private int oreCount, oreFar, jumps, sneakTicks, sprintTicks, moveTicks, places, attackTicks;
    private long oreGapSum, seenToBreakSum;
    private int oreGaps, seenToBreakN;

    public MinerRecorder(MinerStyle style) {
        this.style = style;
    }

    public boolean active() {
        return log.isOpen();
    }

    public File file() {
        return log.file();
    }

    public void start(String dim) {
        if (!log.open("player")) return;
        tick = 0;
        lastWrite = -100;
        lastKeys = lastCross = lastHeld = "";
        lastFeet = null;
        lastPos = null;
        lastHp = -1;
        breakPos = null;
        placeCand = null;
        seenOres.clear();
        lastOreTick = -1;
        lastOreName = null;
        walkedSinceOre = 0;
        brokeSinceOre = 0;
        inv = invCounts();
        broken.clear();
        ores.clear();
        oreDistSum = walked = 0;
        oreCount = oreFar = jumps = sneakTicks = sprintTicks = moveTicks = places = attackTicks = 0;
        oreGapSum = seenToBreakSum = 0;
        oreGaps = seenToBreakN = 0;
        log.line("REC start · измерение " + dim + " · формат: T x y z yaw pitch клавиши(WASD j=прыжок s=присед r=бег L=ЛКМ R=ПКМ) слот:предмет -> прицел");
    }

    public void stop() {
        if (!log.isOpen()) return;
        log.close(summary());
    }

    /** Каждый тик, пока включено обучение и игрок копает сам. */
    public void tick(String dim) {
        ClientPlayerEntity p = mc.player;
        if (!log.isOpen() || p == null || mc.world == null) return;
        // Freecam: игрок стоит, а прицел и камера — у свободной камеры. Такие тики не пишем
        var fm = ctr.Shaytan.manager.Manager.FUNCTION_MANAGER;
        boolean free = fm != null && fm.freecam != null && fm.freecam.state;
        if (free != freecam) {
            freecam = free;
            log.line(free ? "FREECAM вкл — пока не пишу" : "FREECAM выкл");
            breakPos = null;
            placeCand = null;
            lastPos = null;
        }
        if (free) return;
        tick++;
        BlockPos feet = BlockPos.ofFloored(p.getX(), p.getY() + 0.25, p.getZ());
        Direction fwd = p.getHorizontalFacing();

        // --- движение
        Vec3d pos = p.getPos();
        if (lastPos != null) {
            double d = Math.hypot(pos.x - lastPos.x, pos.z - lastPos.z);
            if (d < 2) { // телепорт не считаем
                walked += d;
                walkedSinceOre += d;
                if (d > 0.02) moveTicks++;
            }
        }
        lastPos = pos;
        boolean jump = mc.options.jumpKey.isPressed();
        if (jump && !lastJump && p.isOnGround()) jumps++;
        lastJump = jump;
        if (mc.options.sneakKey.isPressed()) sneakTicks++;
        if (p.isSprinting()) sprintTicks++;
        if (mc.options.attackKey.isPressed()) attackTicks++;

        // --- блок, который ломали в прошлом тике, сломан?
        if (breakPos != null) {
            BlockState now = mc.world.getBlockState(breakPos);
            if (now.getBlock() != breakState.getBlock()) {
                onBroken(feet, fwd);
                breakPos = null;
            }
        }

        // --- поставленный в прошлом тике блок
        if (placeCand != null) {
            if (mc.world.getBlockState(placeCand).isOf(placeBlock)) {
                places++;
                log.line("PL " + name(placeBlock) + " " + rel(placeCand, feet, fwd) + " клик по грани " + placeFace);
            }
            placeCand = null;
        }

        // --- куда смотрим
        HitResult hr = mc.crosshairTarget;
        String cross = "-";
        BlockHitResult bh = hr instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK ? b : null;
        if (bh != null) {
            BlockState s = mc.world.getBlockState(bh.getBlockPos());
            cross = name(s.getBlock()) + " " + rel(bh.getBlockPos(), feet, fwd) + " " + face(bh.getSide(), fwd);
        } else if (hr instanceof EntityHitResult eh) {
            cross = "моб:" + Registries.ENTITY_TYPE.getId(eh.getEntity().getType()).getPath();
        }

        // --- начали/бросили ломать
        if (mc.options.attackKey.isPressed() && bh != null && !mc.world.getBlockState(bh.getBlockPos()).isAir()) {
            BlockPos bp = bh.getBlockPos();
            if (!bp.equals(breakPos)) {
                abortBreak();
                breakPos = bp;
                breakState = mc.world.getBlockState(bp);
                breakStart = tick;
                breakDist = p.getEyePos().distanceTo(bh.getPos());
                breakFace = face(bh.getSide(), fwd);
            }
        } else {
            abortBreak();
        }

        // --- ставим блок
        ItemStack held = p.getMainHandStack();
        if (mc.options.useKey.isPressed() && bh != null && held.getItem() instanceof BlockItem bi) {
            BlockPos at = mc.world.getBlockState(bh.getBlockPos()).isReplaceable() ? bh.getBlockPos() : bh.getBlockPos().offset(bh.getSide());
            if (!mc.world.getBlockState(at).isOf(bi.getBlock())) {
                placeCand = at;
                placeBlock = bi.getBlock();
                placeFace = face(bh.getSide(), fwd);
            }
        }

        // --- руды в поле зрения
        if (tick % 10 == 0) scanOres(feet, fwd);

        // --- подбор
        if (tick % 5 == 0) {
            Map<Item, Integer> now = invCounts();
            for (Map.Entry<Item, Integer> e : now.entrySet()) {
                int was = inv.getOrDefault(e.getKey(), 0);
                if (e.getValue() > was) log.line("PU +" + (e.getValue() - was) + " " + Registries.ITEM.getId(e.getKey()).getPath());
            }
            inv = now;
        }

        // --- урон
        float hp = p.getHealth();
        if (lastHp >= 0 && hp < lastHp - 0.01f) {
            String why = p.isInLava() ? "в лаве" : p.isOnFire() ? "горю" : p.fallDistance > 2 ? "падение" : "моб/другое";
            log.line(String.format(Locale.ROOT, "HURT -%.1f hp (%s), осталось %.1f", lastHp - hp, why, hp));
        }
        lastHp = hp;

        // --- строка состояния: при изменении клавиш/прицела/клетки/предмета или раз в секунду
        String keys = keys(p);
        String heldName = p.getInventory().selectedSlot + ":" + (held.isEmpty() ? "пусто" : Registries.ITEM.getId(held.getItem()).getPath());
        boolean changed = !keys.equals(lastKeys) || !cross.equals(lastCross) || !feet.equals(lastFeet) || !heldName.equals(lastHeld);
        if (changed || tick - lastWrite >= 20) {
            log.line(String.format(Locale.ROOT, "T %d %d %d yaw=%d pitch=%d %s %s -> %s%s",
                    feet.getX(), feet.getY(), feet.getZ(), Math.round(MathHelper.wrapDegrees(p.getYaw())), Math.round(p.getPitch()),
                    keys, heldName, cross, p.isOnGround() ? "" : " (в воздухе)"));
            lastWrite = tick;
        }
        lastKeys = keys;
        lastCross = cross;
        lastFeet = feet;
        lastHeld = heldName;
    }

    private void abortBreak() {
        if (breakPos == null) return;
        int t = tick - breakStart;
        if (t > 3 && mc.world.getBlockState(breakPos).getBlock() == breakState.getBlock()) {
            log.line("BX " + name(breakState.getBlock()) + " бросил через " + t + " тиков");
        }
        breakPos = null;
    }

    private void onBroken(BlockPos feet, Direction fwd) {
        int t = tick - breakStart;
        String n = name(breakState.getBlock());
        broken.merge(n, 1, Integer::sum);
        brokeSinceOre++;
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "BR %s @ %d %d %d %s грань %s за %d тиков, дистанция %.2f",
                n, breakPos.getX(), breakPos.getY(), breakPos.getZ(), rel(breakPos, feet, fwd), breakFace, t, breakDist));
        if (isOre(breakState)) {
            ores.merge(n, 1, Integer::sum);
            oreCount++;
            oreDistSum += breakDist;
            if (breakDist > 2.5) oreFar++;
            style.noteOreDist(breakDist);
            sb.append(" [РУДА]");
            Integer seen = seenOres.remove(breakPos.asLong());
            if (seen != null) {
                sb.append(String.format(Locale.ROOT, " увидел %.1fс назад", (tick - seen) / 20.0));
                seenToBreakSum += tick - seen;
                seenToBreakN++;
            }
            if (lastOreTick >= 0) {
                sb.append(String.format(Locale.ROOT, " · с прошлой руды (%s): %.1fс, прошёл %.1f бл., сломал %d бл.",
                        lastOreName, (tick - lastOreTick) / 20.0, walkedSinceOre, brokeSinceOre - 1));
                oreGapSum += tick - lastOreTick;
                oreGaps++;
            }
            lastOreTick = tick;
            lastOreName = n;
            walkedSinceOre = 0;
            brokeSinceOre = 0;
        }
        log.line(sb.toString());
    }

    private void scanOres(BlockPos feet, Direction fwd) {
        seenOres.keySet().removeIf(k -> !isOre(mc.world.getBlockState(BlockPos.fromLong(k))));
        BlockPos eye = BlockPos.ofFloored(mc.player.getEyePos());
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int dx = -6; dx <= 6; dx++) {
            for (int dy = -4; dy <= 5; dy++) {
                for (int dz = -6; dz <= 6; dz++) {
                    m.set(eye.getX() + dx, eye.getY() + dy, eye.getZ() + dz);
                    if (seenOres.containsKey(m.asLong())) continue;
                    BlockState s = mc.world.getBlockState(m);
                    if (!isOre(s)) continue;
                    BlockPos b = m.toImmutable();
                    if (BotMover.bestAimPoint(b) == null && !exposed(b)) continue;
                    seenOres.put(b.asLong(), tick);
                    log.line(String.format(Locale.ROOT, "OS %s @ %d %d %d %s дистанция %.1f%s", name(s.getBlock()), b.getX(), b.getY(), b.getZ(),
                            rel(b, feet, fwd), Math.sqrt(BotMover.reachSq(b)), BotMover.bestAimPoint(b) != null ? " (достаю)" : " (видно)"));
                }
            }
        }
    }

    private boolean exposed(BlockPos b) {
        for (Direction d : Direction.values()) {
            if (mc.world.getBlockState(b.offset(d)).isAir()) return true;
        }
        return false;
    }

    private String summary() {
        double min = Math.max(tick / 20.0 / 60.0, 1e-3);
        StringBuilder sb = new StringBuilder();
        sb.append("===== СВОДКА =====\n");
        sb.append(String.format(Locale.ROOT, "Время: %.1f мин, прошёл %.0f бл. (%.1f бл/мин), прыжков %d, присед %.0f%%, бег %.0f%%, ЛКМ зажата %.0f%%\n",
                min, walked, walked / min, jumps, 100.0 * sneakTicks / Math.max(tick, 1), 100.0 * sprintTicks / Math.max(tick, 1),
                100.0 * attackTicks / Math.max(tick, 1)));
        sb.append(String.format(Locale.ROOT, "Руд: %d (%.2f в мин), средняя дистанция удара по руде %.2f, издалека (>2.5) %d%%\n",
                oreCount, oreCount / min, oreCount > 0 ? oreDistSum / oreCount : 0, oreCount > 0 ? 100 * oreFar / oreCount : 0));
        if (oreGaps > 0) sb.append(String.format(Locale.ROOT, "Между рудами в среднем %.1f с\n", oreGapSum / 20.0 / oreGaps));
        if (seenToBreakN > 0) sb.append(String.format(Locale.ROOT, "От \"увидел руду\" до \"сломал\" в среднем %.1f с\n", seenToBreakSum / 20.0 / seenToBreakN));
        sb.append("Поставил блоков: ").append(places).append('\n');
        sb.append("Руды: ").append(ores).append('\n');
        List<Map.Entry<String, Integer>> top = new ArrayList<>(broken.entrySet());
        top.sort((a, b) -> b.getValue() - a.getValue());
        sb.append("Сломано всего (топ): ");
        for (int i = 0; i < Math.min(15, top.size()); i++) sb.append(top.get(i).getKey()).append('=').append(top.get(i).getValue()).append(' ');
        return sb.toString();
    }

    // ---------------------------------------------------------------- утилиты

    private Map<Item, Integer> invCounts() {
        Map<Item, Integer> m = new HashMap<>();
        if (mc.player == null) return m;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty()) m.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        return m;
    }

    private String keys(ClientPlayerEntity p) {
        var o = mc.options;
        return "" + (o.forwardKey.isPressed() ? 'W' : '.') + (o.leftKey.isPressed() ? 'A' : '.') + (o.backKey.isPressed() ? 'S' : '.')
                + (o.rightKey.isPressed() ? 'D' : '.') + (o.jumpKey.isPressed() ? 'j' : '.') + (o.sneakKey.isPressed() ? 's' : '.')
                + (p.isSprinting() ? 'r' : '.') + (o.attackKey.isPressed() ? 'L' : '.') + (o.useKey.isPressed() ? 'R' : '.');
    }

    /** Где блок относительно игрока: f — вперёд по взгляду, r — вправо, u — вверх от ног. */
    private static String rel(BlockPos b, BlockPos feet, Direction fwd) {
        int dx = b.getX() - feet.getX(), dy = b.getY() - feet.getY(), dz = b.getZ() - feet.getZ();
        Direction right = fwd.rotateYClockwise();
        int f = dx * fwd.getOffsetX() + dz * fwd.getOffsetZ();
        int r = dx * right.getOffsetX() + dz * right.getOffsetZ();
        return "f" + sgn(f) + " r" + sgn(r) + " u" + sgn(dy);
    }

    private static String sgn(int v) {
        return v > 0 ? "+" + v : String.valueOf(v);
    }

    private static String face(Direction side, Direction fwd) {
        if (side == Direction.UP) return "верх";
        if (side == Direction.DOWN) return "низ";
        if (side == fwd.getOpposite()) return "к_себе";
        if (side == fwd) return "от_себя";
        return side == fwd.rotateYClockwise() ? "правая" : "левая";
    }

    private static String name(Block b) {
        return Registries.BLOCK.getId(b).getPath();
    }

    /** Любая руда (для записи — независимо от того, что выбрано в "Что копать"). */
    public static boolean isOre(BlockState s) {
        return s.isOf(Blocks.ANCIENT_DEBRIS) || s.isOf(Blocks.NETHER_QUARTZ_ORE)
                || s.isIn(BlockTags.COAL_ORES) || s.isIn(BlockTags.IRON_ORES) || s.isIn(BlockTags.COPPER_ORES)
                || s.isIn(BlockTags.GOLD_ORES) || s.isIn(BlockTags.DIAMOND_ORES) || s.isIn(BlockTags.EMERALD_ORES)
                || s.isIn(BlockTags.REDSTONE_ORES) || s.isIn(BlockTags.LAPIS_ORES);
    }
}
