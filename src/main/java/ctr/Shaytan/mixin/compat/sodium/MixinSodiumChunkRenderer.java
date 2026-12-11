package ctr.Shaytan.mixin.compat.sodium;

import ctr.Shaytan.util.render.ChunkAnimatorSodium;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ChunkAnimator + Sodium: перед отрисовкой каждого региона передаём смещения его секций. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class MixinSodiumChunkRenderer {

    @Inject(method = "setModelMatrixUniforms", at = @At("HEAD"), remap = false, require = 0)
    private static void shaytan$chunkAnim(@Coerce Object shader, @Coerce Object region, @Coerce Object camera, CallbackInfo ci) {
        ChunkAnimatorSodium.upload(region);
    }
}
