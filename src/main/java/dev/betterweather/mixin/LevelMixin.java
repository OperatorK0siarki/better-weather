package dev.betterweather.mixin;

import dev.betterweather.client.ClientWeather;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public class LevelMixin {
    /** In light rain the client sees a thinner overcast, so sun and moon show through. */
    @Inject(method = "getRainLevel", at = @At("RETURN"), cancellable = true)
    private void betterweather$thinClouds(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (((Level) (Object) this).isClientSide && ClientWeather.light > 0) {
            cir.setReturnValue(cir.getReturnValueF() * (1f - 0.55f * ClientWeather.light));
        }
    }
}
