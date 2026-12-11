package ctr.Shaytan.mixin.perf;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.modules.misc.Optimizer;

/** Таблички, сундуки, баннеры и головы дальше заданной дистанции не рисуются. */
@Mixin(BlockEntityRenderDispatcher.class)
public class MixinBlockEntityCull {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private <E extends BlockEntity> void shaytan$cullFar(E blockEntity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, CallbackInfo ci) {
        if (Optimizer.cullBlockEntity(blockEntity)) ci.cancel();
    }
}
