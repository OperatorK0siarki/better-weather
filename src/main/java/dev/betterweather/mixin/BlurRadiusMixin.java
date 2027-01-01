package dev.betterweather.mixin;

import dev.betterweather.client.ClientWind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Lets the storm set how strong the game's own blur is while no menu is open. */
@Mixin(GameRenderer.class)
public class BlurRadiusMixin {
    @ModifyVariable(method = "processBlurEffect", at = @At("STORE"), ordinal = 1)
    private float betterweather$radius(float radius) {
        return Minecraft.getInstance().screen == null ? ClientWind.blur() : radius;
    }
}
