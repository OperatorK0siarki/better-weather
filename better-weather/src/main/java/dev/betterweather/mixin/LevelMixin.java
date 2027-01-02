package dev.betterweather.mixin;

import dev.betterweather.client.ClientWeather;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Level.class, priority = 2000)
public class LevelMixin {
    /** In light rain the client sees a thinner overcast, so sun and moon show through. */
    @Inject(method = "getRainLevel", at = @At("RETURN"), cancellable = true)
    private void betterweather$thinClouds(float partialTick, CallbackInfoReturnable<Float> cir) {
        Level level = (Level) (Object) this;
        float rain = ClientWeather.rainStrength();
        if (level.isClientSide && rain > 0 && level.dimensionType().hasSkyLight()) {
            cir.setReturnValue(Math.max(cir.getReturnValueF(), rain) * (1f - 0.55f * ClientWeather.light));
        }
    }
}
