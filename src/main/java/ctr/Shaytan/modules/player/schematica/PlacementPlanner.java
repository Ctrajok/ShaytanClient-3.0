package ctr.Shaytan.modules.player.schematica;

import ctr.Shaytan.mixin.iface.BlockItemAccessor;
import net.minecraft.block.*;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * Как поставить блок так, чтобы он сразу встал с нужной ориентацией.
 *
 * Правил "для наблюдателя так, для поршня эдак" здесь нет: перебираем, по какой грани соседнего блока
 * кликнуть, в какую точку грани и куда при этом смотреть игроку, и для каждого варианта спрашиваем у самой
 * игры (BlockItem.getPlacementState), каким встанет блок. Берём первый вариант, где совпали все свойства
 * ориентации (facing, axis, half, тип плиты, петли двери, крепление, поворот таблички...). Так одинаково
 * правильно ставятся наблюдатели, поршни, раздатчики, воронки, ступеньки, плиты, люки, рычаги, кнопки,
 * факелы на стене, брёвна, таблички, черепа и т.д.
 */
public final class PlacementPlanner {
    private PlacementPlanner() {
    }

    /** Готовый план: куда кликнуть и с каким поворотом (поворот уходит серверу перед кликом). */
    public record Plan(BlockPos target, BlockHitResult hit, float yaw, float pitch) {
    }

    /** Свойства ориентации, которые задаются при установке (остальные — соединения, питание — игра посчитает сама). */
    @SuppressWarnings("rawtypes")
    public static final Property[] ORIENTATION = {
            Properties.FACING, Properties.HORIZONTAL_FACING, Properties.HOPPER_FACING, Properties.VERTICAL_DIRECTION,
            Properties.AXIS, Properties.HORIZONTAL_AXIS, Properties.BLOCK_HALF, Properties.SLAB_TYPE,
            Properties.DOOR_HINGE, Properties.BLOCK_FACE, Properties.ROTATION, Properties.ORIENTATION, Properties.ATTACHMENT
    };

    public static final double REACH = 4.5;

    /** Совпадает ли блок и его ориентация (свойства из {@link #ORIENTATION}). */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static boolean orientationMatches(BlockState got, BlockState want) {
        if (got == null || got.getBlock() != want.getBlock()) return false;
        for (Property p : ORIENTATION) {
            if (want.contains(p) && got.contains(p) && !got.get(p).equals(want.get(p))) return false;
        }
        return true;
    }

    /**
     * @param want нужное состояние (для двойной плиты сначала ставится нижняя половинка — это решает вызывающий)
     * @return план или null, если сейчас поставить нельзя (нет опоры в досягаемости)
     */
    public static Plan find(ClientPlayerEntity player, World world, BlockPos pos, BlockState want, ItemStack stack) {
        Vec3d eye = player.getEyePos();
        List<BlockHitResult> hits = hitCandidates(world, pos, want, eye);
        if (hits.isEmpty()) return null;

        // вёдра: ориентации нет — просто кликаем по опоре, глядя на неё
        if (stack.getItem() instanceof BucketItem) {
            BlockHitResult h = hits.get(0);
            float[] r = lookAt(eye, h.getPos());
            return new Plan(pos, h, r[0], r[1]);
        }
        if (!(stack.getItem() instanceof BlockItem item)) return null;

        float oldYaw = player.getYaw(), oldPitch = player.getPitch();
        float oldHeadYaw = player.getHeadYaw(), oldBodyYaw = player.getBodyYaw();
        try {
            float[] yaws = want.contains(Properties.ROTATION) ? yaws16() : new float[]{0f, 90f, 180f, 270f};
            float[] pitches = {0f, 80f, -80f};
            // "Естественный" взгляд на точку клика часто лежит у самой границы направлений (45° по yaw/pitch):
            // у нас блок встаёт как надо, а на сервере (округление, другой поворот на долю градуса) — другой
            // стороной. Поэтому берём только устойчивый взгляд: тот же результат и при отклонении на ±2.5°.
            Plan fallback = null;
            for (BlockHitResult hit : hits) {
                float[] natural = lookAt(eye, hit.getPos());
                if (test(player, world, item, stack, hit, pos, want, natural[0], natural[1])) {
                    if (stable(player, world, item, stack, hit, pos, want, natural[0], natural[1])) {
                        return new Plan(pos, hit, natural[0], natural[1]);
                    }
                    if (fallback == null) fallback = new Plan(pos, hit, natural[0], natural[1]);
                }
                for (float pitch : pitches) {
                    for (float yaw : yaws) {
                        float y = oldYaw + MathHelper.wrapDegrees(yaw - oldYaw);
                        if (test(player, world, item, stack, hit, pos, want, y, pitch)) {
                            if (stable(player, world, item, stack, hit, pos, want, y, pitch)) return new Plan(pos, hit, y, pitch);
                            if (fallback == null) fallback = new Plan(pos, hit, y, pitch);
                        }
                    }
                }
            }
            return fallback;
        } finally {
            player.setYaw(oldYaw);
            player.setPitch(oldPitch);
            player.setHeadYaw(oldHeadYaw);
            player.setBodyYaw(oldBodyYaw);
        }
    }

    /** Результат тот же при небольшом отклонении взгляда — значит, сервер поставит блок так же. */
    private static boolean stable(ClientPlayerEntity player, World world, BlockItem item, ItemStack stack, BlockHitResult hit,
                                  BlockPos pos, BlockState want, float yaw, float pitch) {
        final float d = 2.5f;
        return test(player, world, item, stack, hit, pos, want, yaw + d, pitch)
                && test(player, world, item, stack, hit, pos, want, yaw - d, pitch)
                && test(player, world, item, stack, hit, pos, want, yaw, MathHelper.clamp(pitch + d, -90f, 90f))
                && test(player, world, item, stack, hit, pos, want, yaw, MathHelper.clamp(pitch - d, -90f, 90f));
    }

    private static boolean test(ClientPlayerEntity player, World world, BlockItem item, ItemStack stack, BlockHitResult hit,
                                BlockPos pos, BlockState want, float yaw, float pitch) {
        player.setYaw(yaw);
        player.setPitch(pitch);
        player.setHeadYaw(yaw);
        player.setBodyYaw(yaw);
        try {
            ItemPlacementContext ctx = new ItemPlacementContext(world, player, Hand.MAIN_HAND, stack, hit);
            if (!ctx.canPlace() || !ctx.getBlockPos().equals(pos)) return false;
            BlockState got = ((BlockItemAccessor) item).shaytan$getPlacementState(ctx);
            return orientationMatches(got, want);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Куда можно кликнуть, чтобы блок встал в pos: грани соседних твёрдых блоков (и сама плита — чтобы сделать двойную). */
    private static List<BlockHitResult> hitCandidates(World world, BlockPos pos, BlockState want, Vec3d eye) {
        List<BlockHitResult> list = new ArrayList<>();
        BlockState here = world.getBlockState(pos);
        // вторая половинка плиты: кликаем по уже стоящей плите той же породы
        if (want.contains(Properties.SLAB_TYPE) && here.getBlock() == want.getBlock() && here.contains(Properties.SLAB_TYPE)
                && here.get(Properties.SLAB_TYPE) != SlabType.DOUBLE) {
            boolean bottom = here.get(Properties.SLAB_TYPE) == SlabType.BOTTOM;
            Direction side = bottom ? Direction.UP : Direction.DOWN;
            Vec3d v = new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            if (eye.squaredDistanceTo(v) <= REACH * REACH) list.add(new BlockHitResult(v, side, pos, false));
            return list;
        }
        for (Direction dir : Direction.values()) {
            BlockPos n = pos.offset(dir);
            BlockState ns = world.getBlockState(n);
            if (ns.isAir() || ns.isReplaceable() || ns.getOutlineShape(world, n).isEmpty()) continue;
            if (isInteractive(ns.getBlock())) continue; // клик откроет сундук/переключит рычаг вместо установки
            Direction side = dir.getOpposite();
            Vec3d c = Vec3d.ofCenter(n).add(side.getOffsetX() * 0.5, side.getOffsetY() * 0.5, side.getOffsetZ() * 0.5);
            if (side.getAxis().isHorizontal()) {
                // верх/низ грани: от этого зависят ступеньки, плиты и люки
                add(list, eye, new BlockHitResult(c.add(0, 0.25, 0), side, n, false));
                add(list, eye, new BlockHitResult(c.add(0, -0.25, 0), side, n, false));
            } else {
                add(list, eye, new BlockHitResult(c, side, n, false));
            }
        }
        // ближайшие клики — первыми
        list.sort((a, b) -> Double.compare(eye.squaredDistanceTo(a.getPos()), eye.squaredDistanceTo(b.getPos())));
        return list;
    }

    private static void add(List<BlockHitResult> list, Vec3d eye, BlockHitResult h) {
        if (eye.squaredDistanceTo(h.getPos()) <= REACH * REACH) list.add(h);
    }

    private static float[] yaws16() {
        float[] y = new float[16];
        for (int i = 0; i < 16; i++) y[i] = i * 22.5f;
        return y;
    }

    public static float[] lookAt(Vec3d eye, Vec3d target) {
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[]{yaw, MathHelper.clamp(pitch, -90f, 90f)};
    }

    /** Блоки, по которым ПКМ открывает интерфейс или что-то переключает — за них не цепляемся. */
    public static boolean isInteractive(Block block) {
        return block instanceof BlockWithEntity
                || block instanceof CraftingTableBlock
                || block instanceof DoorBlock
                || block instanceof TrapdoorBlock
                || block instanceof FenceGateBlock
                || block instanceof ButtonBlock
                || block instanceof LeverBlock
                || block instanceof AnvilBlock
                || block instanceof BedBlock
                || block instanceof NoteBlock
                || block instanceof RepeaterBlock
                || block instanceof ComparatorBlock
                || block instanceof GrindstoneBlock
                || block instanceof StonecutterBlock
                || block instanceof LoomBlock
                || block instanceof CartographyTableBlock
                || block instanceof SmithingTableBlock
                || block instanceof CakeBlock
                || block instanceof DaylightDetectorBlock
                || block instanceof RedstoneOreBlock
                || block instanceof FlowerPotBlock;
    }
}
