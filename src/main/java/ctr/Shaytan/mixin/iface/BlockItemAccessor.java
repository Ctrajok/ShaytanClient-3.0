package ctr.Shaytan.mixin.iface;

import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Доступ к BlockItem.getPlacementState — AutoSchematica заранее "примеряет", каким встанет блок. */
@Mixin(BlockItem.class)
public interface BlockItemAccessor {
    @Invoker("getPlacementState")
    BlockState shaytan$getPlacementState(ItemPlacementContext context);
}
