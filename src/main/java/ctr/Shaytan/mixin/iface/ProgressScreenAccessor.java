package ctr.Shaytan.mixin.iface;

import net.minecraft.client.gui.screen.ProgressScreen;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ProgressScreen.class)
public interface ProgressScreenAccessor {
    @Accessor("title")
    Text shaytan$getTitle();

    @Accessor("task")
    Text shaytan$getTask();

    @Accessor("progress")
    int shaytan$getProgress();
}
