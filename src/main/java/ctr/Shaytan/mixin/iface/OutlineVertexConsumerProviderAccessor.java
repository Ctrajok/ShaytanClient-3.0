package ctr.Shaytan.mixin.iface;

import net.minecraft.client.render.OutlineVertexConsumerProvider;
import net.minecraft.client.render.VertexConsumerProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * SilhouetteFx: свой "рисовальщик" контуров у своего OutlineVertexConsumerProvider — силуэты копятся за весь проход
 * сущностей и рисуются в маску одним разом в конце мира (ванильный рисует каждый слой сразу при смене текстуры).
 */
@Mixin(OutlineVertexConsumerProvider.class)
public interface OutlineVertexConsumerProviderAccessor {
    @Mutable
    @Accessor("plainDrawer")
    void shaytan$setPlainDrawer(VertexConsumerProvider.Immediate drawer);
}
