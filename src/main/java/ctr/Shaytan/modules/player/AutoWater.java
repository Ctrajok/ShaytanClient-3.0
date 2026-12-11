package ctr.Shaytan.modules.player;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidFillable;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.player.ProtocolUtil;

/**
 * AutoWater (MLG): при опасном падении сам ставит воду точно туда, куда приземлишься.
 *
 * Как считается:
 *  1) траектория падения симулируется по тикам (гравитация, сопротивление воздуха, упор в стены) —
 *     так находим блок, на который реально встанет хитбокс, а не "что-то рядом";
 *  2) прицел подбирается лучом ровно так, как его пустит ведро: вода обязана встать в колонку приземления;
 *  3) поворот для сервера отправляется с использованием предмета (на старых версиях через ViaFabricPlus —
 *     отдельным пакетом взгляда), поэтому ставит/забирает воду даже если ты смотришь в другую сторону.
 * Ведро берётся из левой руки, хотбара или инвентаря и потом возвращается на место.
 */
@FunctionAnnotation(name = "AutoWater", desc = "Ставит воду точно под себя при падении (MLG) и забирает обратно", type = Type.Player,
        keywords = {"вода", "ведро", "mlg", "млг", "падение", "water", "bucket", "clutch"})
public class AutoWater extends Function {
    private final SliderSetting minFall = new SliderSetting("Мин. высота падения", 5, 4, 30, 1);
    private final BooleanSetting fromInventory = new BooleanSetting("Брать из инвентаря", true, "Если ведра нет в хотбаре — достать из инвентаря и вернуть после");
    private final BooleanSetting pickup = new BooleanSetting("Забирать воду", true, "После приземления зачерпнуть воду обратно в ведро");
    private final BooleanSetting silent = new BooleanSetting("Тихий поворот", true, "Смотреть вниз только для сервера, камера не дёргается");
    private final BooleanSetting catchUp = new BooleanSetting("Спасать на большой скорости", true,
            "При очень быстром падении земля проскакивает за тик — дотянуться пакетом. На серверах с античитом может флагать");

    private enum State { IDLE, PLACED }

    private static final int SIM_TICKS = 100;

    private State state = State.IDLE;
    private int ticks, pickupTries;
    private Hand hand = Hand.MAIN_HAND;
    private int prevSlot = -1;      // слот хотбара, который был выбран до броска
    private int usedSlot = -1;      // слот хотбара, в котором оказалось ведро
    private int swappedFrom = -1;   // слот инвентаря (9..35), откуда достали ведро
    private BlockPos waterPos;

    public AutoWater() {
        addSettings(minFall, fromInventory, pickup, silent, catchUp);
    }

    @Override
    protected void onDisable() {
        restore();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || mc.interactionManager == null) return;

        if (mc.player.isDead()) {
            reset();
            return;
        }

        if (state == State.PLACED) {
            tickPlaced();
            return;
        }

        if (!shouldClutch() || !hasBucket()) return;
        Landing land = predictLanding();
        if (land == null) return;

        double drop = mc.player.getY() - land.top;
        if (mc.player.fallDistance + drop < minFall.get().floatValue()) return;

        Aim aim = findPlaceAim(land, mc.player.getEyePos());
        if (aim == null) {
            // ещё далеко — подождём. Но если земля уже в этом тике, а досягаемость проскакивается — догоняем
            if (land.ticks > 1 || !catchUp.get()) return;
            double newY = land.top + 0.35; // ноги окажутся внутри будущей воды
            if (newY >= mc.player.getY()) return;
            Box moved = mc.player.getBoundingBox().offset(0, newY - mc.player.getY(), 0);
            if (!mc.world.isSpaceEmpty(mc.player, moved)) return;
            mc.player.setPosition(mc.player.getX(), newY, mc.player.getZ());
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                    mc.player.getX(), newY, mc.player.getZ(), false, mc.player.horizontalCollision));
            aim = findPlaceAim(land, mc.player.getEyePos());
            if (aim == null) return;
        }

        if (!takeBucket()) return;
        if (useWithRotation(aim.yaw, aim.pitch) && mc.player.getStackInHand(hand).isOf(Items.BUCKET)) {
            state = State.PLACED;
            ticks = 0;
            pickupTries = 0;
            waterPos = aim.place;
        } else {
            restore();
        }
    }

    private boolean shouldClutch() {
        if (mc.currentScreen != null) return false;
        if (mc.player.getAbilities().creativeMode || mc.player.getAbilities().flying || mc.player.isSpectator()) return false;
        if (mc.player.isOnGround() || mc.player.isTouchingWater() || mc.player.isInLava() || mc.player.isClimbing()) return false;
        if (mc.player.isGliding() || mc.player.hasVehicle()) return false;
        if (mc.player.getVelocity().y > -0.3) return false;
        // в аду вода испаряется
        return !mc.world.getDimension().ultrawarm();
    }

    private boolean hasBucket() {
        var inv = mc.player.getInventory();
        if (mc.player.getOffHandStack().isOf(Items.WATER_BUCKET)) return true;
        int to = fromInventory.get() ? 36 : 9;
        for (int i = 0; i < to; i++) if (inv.getStack(i).isOf(Items.WATER_BUCKET)) return true;
        return false;
    }

    // =========================================================== где приземлимся

    /** Блок, на который встанет хитбокс; top — верх его коллизии; ticks — через сколько тиков удар о землю. */
    private record Landing(BlockPos pos, double top, int ticks) {}

    /**
     * Пошаговая симуляция падения как в ванилле: сначала вертикаль, потом горизонталь с упором в стены,
     * гравитация 0.08 и сопротивление 0.98 / 0.91. null — внизу вода/лава/мягкий блок или опоры нет.
     */
    private Landing predictLanding() {
        Box b = mc.player.getBoundingBox();
        Vec3d v = mc.player.getVelocity();
        double vx = v.x, vy = v.y, vz = v.z;
        int bottom = mc.world.getBottomY();
        for (int t = 1; t <= SIM_TICKS; t++) {
            Box vb = b.offset(0, vy, 0);
            Box swept = b.union(vb);
            if (mc.world.containsFluid(swept)) return null; // и так упадём в воду (или в лаву — туда воду ставить нельзя)
            if (!mc.world.isSpaceEmpty(mc.player, vb)) {
                return supportUnder(b, vy, t);
            }
            b = vb;
            if (vx != 0 || vz != 0) {
                Box hb = b.offset(vx, 0, vz);
                if (mc.world.isSpaceEmpty(mc.player, hb)) {
                    b = hb;
                } else {
                    Box bx = b.offset(vx, 0, 0), bz = b.offset(0, 0, vz);
                    if (mc.world.isSpaceEmpty(mc.player, bx)) {
                        b = bx;
                        vz = 0;
                    } else if (mc.world.isSpaceEmpty(mc.player, bz)) {
                        b = bz;
                        vx = 0;
                    } else {
                        vx = vz = 0;
                    }
                }
            }
            vy = (vy - 0.08) * 0.98;
            vx *= 0.91;
            vz *= 0.91;
            if (b.minY < bottom) return null;
        }
        return null;
    }

    /** Под коробкой b (которая за этот тик сдвинется на dy вниз) — самая высокая опора; при равной высоте — та, что под центром. */
    private Landing supportUnder(Box b, double dy, int t) {
        double feet = b.minY, reachDown = feet + dy - 1.0E-3;
        int minX = MathHelper.floor(b.minX + 1.0E-4), maxX = MathHelper.floor(b.maxX - 1.0E-4);
        int minZ = MathHelper.floor(b.minZ + 1.0E-4), maxZ = MathHelper.floor(b.maxZ - 1.0E-4);
        int fromY = MathHelper.floor(feet + 1.0E-4), toY = MathHelper.floor(reachDown) - 1;
        double cx = (b.minX + b.maxX) / 2, cz = (b.minZ + b.maxZ) / 2;

        BlockPos best = null;
        double bestTop = Double.NEGATIVE_INFINITY, bestDist = Double.MAX_VALUE;
        BlockState bestState = null;
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = fromY; y >= toY; y--) {
                    p.set(x, y, z);
                    BlockState st = mc.world.getBlockState(p);
                    VoxelShape shape = st.getCollisionShape(mc.world, p);
                    if (shape.isEmpty()) continue;
                    // верх только тех частей формы, что реально под хитбоксом
                    double top = Double.NEGATIVE_INFINITY;
                    for (Box part : shape.getBoundingBoxes()) {
                        Box w = part.offset(x, y, z);
                        if (w.maxX <= b.minX || w.minX >= b.maxX || w.maxZ <= b.minZ || w.minZ >= b.maxZ) continue;
                        if (w.maxY > feet + 1.0E-3 || w.maxY < reachDown) continue;
                        top = Math.max(top, w.maxY);
                    }
                    if (top == Double.NEGATIVE_INFINITY) continue;
                    double dist = Math.abs(x + 0.5 - cx) + Math.abs(z + 0.5 - cz);
                    if (top > bestTop + 1.0E-4 || (Math.abs(top - bestTop) <= 1.0E-4 && dist < bestDist)) {
                        bestTop = top;
                        bestDist = dist;
                        best = p.toImmutable();
                        bestState = st;
                    }
                    break;
                }
            }
        }
        if (best == null) return null;
        if (bestState.isOf(Blocks.SLIME_BLOCK) || bestState.isOf(Blocks.HONEY_BLOCK) || bestState.isOf(Blocks.POWDER_SNOW)
                || bestState.isOf(Blocks.COBWEB) || bestState.isOf(Blocks.HAY_BLOCK)) return null;
        if (mc.world.getFluidState(best.up()).isIn(FluidTags.WATER)) return null;
        return new Landing(best, bestTop, t);
    }

    // ============================================================== прицел ведра

    private record Aim(float yaw, float pitch, BlockPos place) {}

    /**
     * Ищет поворот, при котором ведро поставит воду в колонку приземления (на опору или в неё, если она
     * заливаемая). Проверяется тем же лучом, что пускает ведро, — промахов "на соседний блок" нет.
     */
    private Aim findPlaceAim(Landing land, Vec3d eye) {
        double reach = mc.player.getBlockInteractionRange() - 0.05;
        BlockPos pos = land.pos;
        double cx = MathHelper.clamp(eye.x, pos.getX() + 0.12, pos.getX() + 0.88);
        double cz = MathHelper.clamp(eye.z, pos.getZ() + 0.12, pos.getZ() + 0.88);
        double[][] pts = {
                {cx, cz}, {pos.getX() + 0.5, pos.getZ() + 0.5},
                {pos.getX() + 0.25, pos.getZ() + 0.25}, {pos.getX() + 0.75, pos.getZ() + 0.25},
                {pos.getX() + 0.25, pos.getZ() + 0.75}, {pos.getX() + 0.75, pos.getZ() + 0.75}
        };
        for (double[] pt : pts) {
            Vec3d target = new Vec3d(pt[0], land.top - 0.02, pt[1]);
            if (eye.distanceTo(target) > reach) continue;
            float[] rot = rotationTo(eye, target);
            BlockPos place = placementFor(eye, rot, reach);
            if (place != null && place.getX() == pos.getX() && place.getZ() == pos.getZ()
                    && place.getY() >= pos.getY() && place.getY() <= pos.getY() + 2) {
                return new Aim(rot[0], rot[1], place);
            }
        }
        return null;
    }

    /** Куда ведро поставит воду при таком повороте (повторяет логику BucketItem). */
    private BlockPos placementFor(Vec3d eye, float[] rot, double reach) {
        Vec3d end = eye.add(Vec3d.fromPolar(rot[1], rot[0]).multiply(reach));
        BlockHitResult hit = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, mc.player));
        if (hit == null || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos hp = hit.getBlockPos();
        BlockState hs = mc.world.getBlockState(hp);
        BlockPos place = hs.getBlock() instanceof FluidFillable ? hp : hp.offset(hit.getSide());
        BlockState ps = mc.world.getBlockState(place);
        if (!(ps.isAir() || ps.isReplaceable() || ps.getBlock() instanceof FluidFillable)) return null;
        return place;
    }

    /** Поворот, при котором луч ведра зачерпнёт именно наш источник воды. */
    private float[] findPickupAim(BlockPos water, Vec3d eye) {
        double reach = mc.player.getBlockInteractionRange() - 0.05;
        double cx = MathHelper.clamp(eye.x, water.getX() + 0.15, water.getX() + 0.85);
        double cz = MathHelper.clamp(eye.z, water.getZ() + 0.15, water.getZ() + 0.85);
        double[][] pts = {
                {cx, water.getY() + 0.8, cz}, {water.getX() + 0.5, water.getY() + 0.5, water.getZ() + 0.5},
                {water.getX() + 0.5, water.getY() + 0.85, water.getZ() + 0.5}, {cx, water.getY() + 0.3, cz}
        };
        for (double[] pt : pts) {
            Vec3d target = new Vec3d(pt[0], pt[1], pt[2]);
            if (eye.distanceTo(target) > reach) continue;
            float[] rot = rotationTo(eye, target);
            Vec3d end = eye.add(Vec3d.fromPolar(rot[1], rot[0]).multiply(reach));
            BlockHitResult hit = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.SOURCE_ONLY, mc.player));
            if (hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(water)) return rot;
        }
        return null;
    }

    private float[] rotationTo(Vec3d eye, Vec3d target) {
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        float pitch = (float) MathHelper.clamp(-Math.toDegrees(Math.atan2(dy, h)), -90, 90);
        float yaw = h < 1.0E-4 ? mc.player.getYaw() : (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        // держим yaw рядом с текущим, чтобы не было "прокрута" на 360
        yaw = mc.player.getYaw() + MathHelper.wrapDegrees(yaw - mc.player.getYaw());
        return new float[]{yaw, pitch};
    }

    /**
     * ПКМ рукой {@link #hand} с поворотом. На 1.21.2+ поворот едет внутри пакета использования,
     * на старых версиях (ViaFabricPlus) сервер берёт последний взгляд — поэтому сначала шлём пакет взгляда.
     */
    private boolean useWithRotation(float yaw, float pitch) {
        float oldYaw = mc.player.getYaw(), oldPitch = mc.player.getPitch();
        mc.player.setYaw(yaw);
        mc.player.setPitch(pitch);
        boolean ok;
        try {
            if (ProtocolUtil.useItemNeedsLookPacket()) {
                mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(yaw, pitch,
                        mc.player.isOnGround(), mc.player.horizontalCollision));
            }
            ok = mc.interactionManager.interactItem(mc.player, hand).isAccepted();
        } finally {
            if (silent.get()) {
                mc.player.setYaw(oldYaw);
                mc.player.setPitch(oldPitch);
            } else {
                mc.player.setYaw(oldYaw);
            }
        }
        return ok;
    }

    // ===================================================================== ведро

    /** Взять ведро воды в руку. Порядок: левая рука → хотбар → инвентарь. */
    private boolean takeBucket() {
        prevSlot = -1;
        usedSlot = -1;
        swappedFrom = -1;
        var inv = mc.player.getInventory();

        if (mc.player.getOffHandStack().isOf(Items.WATER_BUCKET)) {
            hand = Hand.OFF_HAND;
            return true;
        }
        hand = Hand.MAIN_HAND;
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isOf(Items.WATER_BUCKET)) {
                if (i != inv.selectedSlot) prevSlot = inv.selectedSlot;
                inv.selectedSlot = i;
                usedSlot = i;
                return true;
            }
        }
        if (!fromInventory.get()) return false;
        for (int i = 9; i < 36; i++) {
            if (inv.getStack(i).isOf(Items.WATER_BUCKET)) {
                // предпочитаем пустой слот хотбара, чтобы не уносить предмет из руки
                int hb = inv.selectedSlot;
                for (int k = 0; k < 9; k++) {
                    if (inv.getStack(k).isEmpty()) {
                        hb = k;
                        break;
                    }
                }
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i, hb, SlotActionType.SWAP, mc.player);
                if (hb != inv.selectedSlot) prevSlot = inv.selectedSlot;
                inv.selectedSlot = hb;
                usedSlot = hb;
                swappedFrom = i;
                return inv.getStack(hb).isOf(Items.WATER_BUCKET);
            }
        }
        return false;
    }

    private void tickPlaced() {
        ticks++;
        boolean landed = mc.player.isOnGround() || mc.player.isTouchingWater();
        if (ticks > 80 || (!landed && ticks > 30)) {
            restore();
            return;
        }
        if (!landed || ticks < 2) return;

        ItemStack held = mc.player.getStackInHand(hand);
        if (!pickup.get() || waterPos == null || !held.isOf(Items.BUCKET)) {
            restore();
            return;
        }
        var fluid = mc.world.getFluidState(waterPos);
        if (!fluid.isIn(FluidTags.WATER) || !fluid.isStill()) {
            // источника уже нет (кто-то забрал / растеклось) — ждём ещё чуть-чуть и сдаёмся
            if (ticks > 10) restore();
            return;
        }
        if (mc.player.getVelocity().y < -0.25 || mc.currentScreen != null) return; // ещё скользим/тонем

        float[] rot = findPickupAim(waterPos, mc.player.getEyePos());
        if (rot == null) {
            if (ticks > 40) restore(); // отошли слишком далеко
            return;
        }
        useWithRotation(rot[0], rot[1]);
        // ждём, что ведро наполнилось; если сервер не дал — пробуем ещё пару раз
        if (mc.player.getStackInHand(hand).isOf(Items.WATER_BUCKET) || ++pickupTries >= 4) restore();
    }

    /** Вернуть всё как было: ведро — в инвентарь, слот — прежний. */
    private void restore() {
        if (mc.player != null && mc.interactionManager != null) {
            var inv = mc.player.getInventory();
            if (swappedFrom >= 9 && usedSlot >= 0 && mc.currentScreen == null) {
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, swappedFrom, usedSlot, SlotActionType.SWAP, mc.player);
            }
            if (prevSlot >= 0 && prevSlot < 9) inv.selectedSlot = prevSlot;
        }
        reset();
    }

    private void reset() {
        state = State.IDLE;
        ticks = 0;
        pickupTries = 0;
        prevSlot = -1;
        usedSlot = -1;
        swappedFrom = -1;
        waterPos = null;
        hand = Hand.MAIN_HAND;
    }
}
