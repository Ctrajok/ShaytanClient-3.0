package ctr.Shaytan.mixin.display;

import ctr.Shaytan.modules.render.Cosmetics;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Рука от первого лица: после неё рисуем перчатку/нож косметики в системе этой же кости. */
@Mixin(PlayerEntityRenderer.class)
public abstract class MixinPlayerArm {

    @Inject(method = "renderArm", at = @At("TAIL"))
    private void shaytan$gloveOnArm(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, Identifier skinTexture,
                                    ModelPart arm, boolean sleeveVisible, CallbackInfo ci) {
        if (!Cosmetics.firstPersonArm || Cosmetics.INSTANCE == null) return;
        matrices.push();
        arm.rotate(matrices);
        try {
            Cosmetics.INSTANCE.drawArmFirstPerson(matrices, vertexConsumers, Cosmetics.firstPersonLeft);
        } catch (Throwable ignored) {
        }
        matrices.pop();
    }
}
