package dev.betterweather.mixin;

import dev.betterweather.client.ClientWeather;
import dev.betterweather.client.Haze;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.class)
public class ClientLevelMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void betterweather$sky(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        float keep = 1f - ClientWeather.rainStrength()
                * (0.92f * ClientWeather.heavy + 0.5f * ClientWeather.hail + 0.1f * ClientWeather.light);
        Vec3 sky = cir.getReturnValue().scale(keep);
        float storm = Haze.storm();
        if (storm > 0) {
            float grey = Haze.grey();
            sky = sky.lerp(new Vec3(grey, grey * 1.02, grey * 1.03), storm);
        }
        cir.setReturnValue(sky);
    }

    @Inject(method = "getCloudColor", at = @At("RETURN"), cancellable = true)
    private void betterweather$clouds(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        float keep = 1f - ClientWeather.rainStrength()
                * (0.8f * ClientWeather.heavy + 0.4f * ClientWeather.hail + 0.1f * ClientWeather.light);
        cir.setReturnValue(cir.getReturnValue().scale(keep));
    }

    /** Daylight on the ground. */
    @Inject(method = "getSkyDarken", at = @At("RETURN"), cancellable = true)
    private void betterweather$light(float partialTick, CallbackInfoReturnable<Float> cir) {
        float keep = 1f - ClientWeather.rainStrength() * (0.7f * ClientWeather.heavy + 0.3f * ClientWeather.hail);
        cir.setReturnValue(cir.getReturnValueF() * keep);
    }
}
