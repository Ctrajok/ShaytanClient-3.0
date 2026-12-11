package ctr.Shaytan.mixin.world;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Любая смена блока в клиентском мире (сломали, поставили, пакет с сервера) — точечное обновление Xray. */
@Mixin(World.class)
public abstract class MixinWorldBlockChange {
    @Inject(method = "setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;II)Z", at = @At("RETURN"))
    private void shaytan$onSetBlockState(BlockPos pos, BlockState state, int flags, int maxUpdateDepth, CallbackInfoReturnable<Boolean> cir) {
        World self = (World) (Object) this;
        if (!self.isClient() || !cir.getReturnValueZ()) return;
        ctr.Shaytan.modules.render.Xray.onBlockChanged(self, pos, state);
    }
}
