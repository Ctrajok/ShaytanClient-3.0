package ctr.Shaytan.mixin.iface;

import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.texture.NativeImageBackedTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Текстура "вспышки" сущностей (красная при уроне, белая у крипера) — HitColor перекрашивает в ней свою строку. */
@Mixin(OverlayTexture.class)
public interface OverlayTextureAccessor {
    @Accessor("texture")
    NativeImageBackedTexture shaytan$getTexture();
}
