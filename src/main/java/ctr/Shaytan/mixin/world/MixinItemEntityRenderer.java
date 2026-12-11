package ctr.Shaytan.mixin.world;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.ItemEntityRenderer;
import net.minecraft.client.render.entity.state.ItemEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.ItemEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.render.ItemPhysic;

import static ctr.Shaytan.manager.IMinecraft.mc;

/**
 * ItemPhysic: предметы лежат на земле плашмя и не "прыгают".
 *
 * Почему прыгали: на клиенте лежащий предмет получает гравитацию каждый тик, а двигается
 * раз в 4 тика, и после удара о землю его скорость умножается на -0.5 — он подскакивает.
 * Если предмет хоть немного сидит в блоке (у стены, на полублоке), сервер выталкивает его
 * вверх, клиент снова роняет — и так по кругу, пока предмет не подобрать.
 *
 * Теперь запоминаем поверхность, на которой предмет лежал, и пока он не сдвинулся по
 * горизонтали, рисуем его на ней, игнорируя подскоки и "телепорты" вверх до 1.6 блока.
 */
@Mixin(ItemEntityRenderer.class)
public abstract class MixinItemEntityRenderer implements IMinecraft {

    @Unique
    private boolean shaytan$resting = false;
    @Unique
    private float shaytan$groundOffset = 0f;
    @Unique
    private float shaytan$age = 0f;
    @Unique
    private float shaytan$seed = 0f;
    @Unique
    private float shaytan$rest = 0f;
    @Unique
    private float shaytan$spin = 0f;
    @Unique
    private float shaytan$tumble = 0f;

    @Inject(method = "updateRenderState", at = @At("HEAD"))
    private void onUpdateRenderState(ItemEntity entity, ItemEntityRenderState state, float tickDelta, CallbackInfo ci) {
        shaytan$age = entity.getItemAge() + tickDelta;
        shaytan$seed = entity.uniqueOffset;
        float off = ctr.Shaytan.util.world.ItemRestTracker.restOffset(entity, tickDelta);
        double y = MathHelper.lerp(tickDelta, entity.lastRenderY, entity.getY());
        var v = ctr.Shaytan.util.world.ItemRestTracker.visual(entity, off, y, shaytan$seed);
        shaytan$rest = v.rest * v.rest * (3f - 2f * v.rest);
        shaytan$resting = shaytan$rest > 0.5f;
        shaytan$groundOffset = v.offset;
        shaytan$spin = v.spin;
        shaytan$tumble = v.tumble;
    }

    @ModifyVariable(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/ItemEntityRenderer;renderStack(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/client/render/entity/state/ItemStackEntityRenderState;Lnet/minecraft/util/math/random/Random;)V"), ordinal = 0)
    private MatrixStack modifyMatrixStack(MatrixStack matrices, ItemEntityRenderState state, MatrixStack original, VertexConsumerProvider vertexConsumers, int light) {
        ItemPhysic itemPhysic = Manager.FUNCTION_MANAGER == null ? null : Manager.FUNCTION_MANAGER.itemPhysic;
        if (itemPhysic == null || !itemPhysic.state) {
            // Анти-подпрыгивание работает ВСЕГДА, даже без ItemPhysic: лежащий предмет рисуем на его полу,
            // ванильное покачивание/вращение сохраняется. Без этого предметы скачут из-за рассинхрона
            // клиентской физики (гравитация каждый тик, отскок ×-0.5) и коррекций позиции от сервера.
            matrices.translate(0.0F, shaytan$groundOffset, 0.0F);
            // ванильное "покачивание" вверх-вниз (sin(age/10)·0.1) убираем: предмет стоит на месте и только крутится
            float bob = net.minecraft.util.math.MathHelper.sin(shaytan$age / 10.0F + shaytan$seed) * 0.1F;
            matrices.translate(0.0F, -bob, 0.0F);
            return matrices;
        }

        if (itemPhysic.mode.is("Обычная")) {
            matrices.pop();
            matrices.push();
            float k = shaytan$rest; // 0 — летит, 1 — лежит (плавный переход, без скачков между позами)
            if (state.itemRenderState.hasDepth()) {
                // объёмные предметы (блоки, шалкеры): стоят ровно, крутятся только вокруг вертикали;
                // на земле вращение плавно останавливается там, где было, а не прыгает в другой угол
                float lift = 0.25F * state.itemRenderState.getTransformation().scale.y();
                matrices.translate(0.0F, shaytan$groundOffset + lift, 0.0F);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(shaytan$spin));
            } else {
                // плоские: в полёте кувыркаются, на земле ложатся плашмя
                matrices.translate(0.0F, shaytan$groundOffset + MathHelper.lerp(k, 0.12F, 0.02F), 0.0F);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(shaytan$spin * k));
                float tumble = shaytan$tumble;
                // к 90° идём по кратчайшему пути
                float target = 90f, diff = MathHelper.wrapDegrees(target - tumble);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(tumble + diff * k));
            }
        } else if (itemPhysic.mode.is("2D")) {
            matrices.pop();
            matrices.push();
            matrices.translate(0.0F, shaytan$groundOffset + 0.10F, 0.0F);
            matrices.multiply(mc.getEntityRenderDispatcher().getRotation());
            matrices.scale(1.1F, 1.1F, 0.0F);
            state.itemRenderState.render(matrices, vertexConsumers, 0xF000F0, OverlayTexture.DEFAULT_UV);
        }
        return matrices;
    }
}
