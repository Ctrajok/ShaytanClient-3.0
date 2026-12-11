package ctr.Shaytan.mixin.display;

import ctr.Shaytan.util.render.ChamsState;
import ctr.Shaytan.util.render.HurtColorState;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LivingEntityRenderState.class)
public class MixinLivingEntityRenderState implements HurtColorState, ChamsState {
    @Unique
    private boolean shaytan$customHurt;

    @Override
    public boolean shaytan$customHurt() {
        return shaytan$customHurt;
    }

    @Override
    public void shaytan$setCustomHurt(boolean value) {
        shaytan$customHurt = value;
    }

    @Unique
    private boolean shaytan$chams;
    @Unique
    private int shaytan$chamsSeed;

    @Override
    public boolean shaytan$chams() {
        return shaytan$chams;
    }

    @Override
    public int shaytan$chamsSeed() {
        return shaytan$chamsSeed;
    }

    @Override
    public void shaytan$setChams(boolean value, int seed) {
        shaytan$chams = value;
        shaytan$chamsSeed = seed;
    }
}
