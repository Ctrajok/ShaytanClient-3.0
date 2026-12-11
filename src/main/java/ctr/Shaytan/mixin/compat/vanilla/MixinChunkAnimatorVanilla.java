package ctr.Shaytan.mixin.compat.vanilla;

import ctr.Shaytan.modules.render.ChunkAnimator;
import net.minecraft.client.gl.GlUniform;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.chunk.ChunkBuilder;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * ChunkAnimator без Sodium: в WorldRenderer.renderLayer для каждой секции ставится uniform ModelOffset
 * (позиция секции относительно камеры) — подмешиваем к нему вертикальный сдвиг анимации.
 */
@Mixin(WorldRenderer.class)
public abstract class MixinChunkAnimatorVanilla {
    @Unique
    private static BlockPos shaytan$origin;

    @Redirect(method = "renderLayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/chunk/ChunkBuilder$BuiltChunk;getOrigin()Lnet/minecraft/util/math/BlockPos;"), require = 0)
    private BlockPos shaytan$captureOrigin(ChunkBuilder.BuiltChunk chunk) {
        BlockPos o = chunk.getOrigin();
        shaytan$origin = o;
        return o;
    }

    @Redirect(method = "renderLayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gl/GlUniform;set(FFF)V", ordinal = 0), require = 0)
    private void shaytan$animateOffset(GlUniform uniform, float x, float y, float z) {
        BlockPos o = shaytan$origin;
        if (o != null && ChunkAnimator.hasActive()) {
            y += ChunkAnimator.offsetY(o.getX() >> 4, o.getY() >> 4, o.getZ() >> 4);
        }
        uniform.set(x, y, z);
    }
}
