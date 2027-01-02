package dev.betterweather.mixin;

import dev.betterweather.Kind;
import dev.betterweather.client.ClientWeather;
import dev.betterweather.client.WeatherRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
    @Inject(method = "renderSnowAndRain", at = @At("HEAD"), cancellable = true)
    private void betterweather$rain(LightTexture light, float partialTick, double x, double y, double z, CallbackInfo ci) {
        if (WeatherRenderer.replacesVanilla(x, y, z)) ci.cancel();
    }

    /** Vanilla rain sound and splashes are replaced during this mod's weather. */
    @Inject(method = "tickRain", at = @At("HEAD"), cancellable = true)
    private void betterweather$sound(Camera camera, CallbackInfo ci) {
        if (ClientWeather.kind != Kind.NORMAL || ClientWeather.rainStrength() > 0) ci.cancel();
    }

    /** This mod's volumetric clouds take the place of the flat vanilla ones. */
    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void betterweather$noFlatClouds(CallbackInfo ci) {
        if (dev.betterweather.client.VolumetricClouds.ready()) ci.cancel();
    }
}
