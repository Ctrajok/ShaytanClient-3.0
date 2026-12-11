package ctr.Shaytan.mixin.iface;

import net.minecraft.client.gui.widget.TextFieldWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TextFieldWidget.class)
public interface TextFieldWidgetAccessor {
    /** С какого символа начинается видимая часть текста (поле прокручивается при длинном вводе). */
    @Accessor("firstCharacterIndex")
    int shaytan$getFirstCharacterIndex();
}
