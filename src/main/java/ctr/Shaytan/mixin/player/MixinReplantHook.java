package ctr.Shaytan.mixin.player;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.modules.player.AutoReplant;

/** Хуки для AutoReplant: что ломаем (чтобы посадить то же) и защита недозревших растений. */
@Mixin(ClientPlayerInteractionManager.class)
public class MixinReplantHook {
    @Inject(method = "breakBlock", at = @At("HEAD"))
    private void shaytan$rememberCrop(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        AutoReplant.onBreak(pos);
    }

    @Inject(method = "attackBlock", at = @At("HEAD"), cancellable = true)
    private void shaytan$protectUnripe(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (!AutoReplant.allowAttack(pos)) cir.setReturnValue(false);
    }
}
