package ctr.Shaytan.mixin.compat.sodium;

import ctr.Shaytan.util.render.ChunkAnimatorSodium;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ChunkAnimator + Sodium: дописываем в его шейдер чанков массив смещений секций. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader", remap = false)
public abstract class MixinSodiumShaderLoader {

    @Inject(method = "getShaderSource", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void shaytan$patchChunkShader(Identifier name, CallbackInfoReturnable<String> cir) {
        try {
            String src = cir.getReturnValue();
            String patched = ChunkAnimatorSodium.patchShader(src);
            if (patched != src) cir.setReturnValue(patched);
        } catch (Throwable t) {
            System.err.println("[Shaytan] ChunkAnimator: не удалось дополнить шейдер Sodium: " + t);
        }
    }
}
