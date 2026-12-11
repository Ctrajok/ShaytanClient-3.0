package ctr.Shaytan.mixin.display;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.Manager;

@Mixin(HeldItemRenderer.class)
public abstract class MixinHeldItemRenderer {
    @org.spongepowered.asm.mixin.gen.Invoker("renderArmHoldingItem")
    protected abstract void shaytan$renderArmHoldingItem(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
                                                          float equipProgress, float swingProgress, net.minecraft.util.Arm arm);

    @Inject(method = "renderFirstPersonItem", at = @At(value = "HEAD"), cancellable = true)
    private void onRenderItemHook(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand, float swingProgress, ItemStack item, float equipProgress, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        // проход маски (ItemGlow, HandAura): силуэтом рисуем только те руки, что выбрал эффект
        if (ctr.Shaytan.util.render.SilhouetteFx.maskPass) {
            var filter = ctr.Shaytan.util.render.SilhouetteFx.handFilter;
            if (filter == null || !filter.test(hand, item) || item.getItem() instanceof FilledMapItem) {
                ci.cancel();
                return;
            }
        }
        // косметика "Вместо оружия": вместо меча рисуем саму руку (как пустую), перчатку на неё надевает MixinPlayerArm
        var cos = ctr.Shaytan.modules.render.Cosmetics.INSTANCE;
        if (cos != null && hand == Hand.MAIN_HAND && cos.replacesFirstPerson(item, true) && !player.isInvisible() && !player.isUsingSpyglass()) {
            ci.cancel();
            net.minecraft.util.Arm arm = player.getMainArm();
            matrices.push();
            ctr.Shaytan.modules.render.Cosmetics.firstPersonArm = true;
            ctr.Shaytan.modules.render.Cosmetics.firstPersonLeft = arm == net.minecraft.util.Arm.LEFT;
            try {
                shaytan$renderArmHoldingItem(matrices, vertexConsumers, light, equipProgress, swingProgress, arm);
            } finally {
                ctr.Shaytan.modules.render.Cosmetics.firstPersonArm = false;
                matrices.pop();
            }
            return;
        }
        if (!(item.isEmpty()) && !(item.getItem() instanceof FilledMapItem)) {
            ci.cancel();
            Manager.FUNCTION_MANAGER.swingAnimations.renderFirstPersonItem(player, tickDelta, pitch, hand, swingProgress, item, equipProgress, matrices, vertexConsumers, light);
        }
    }
}