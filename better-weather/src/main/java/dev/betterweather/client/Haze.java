package dev.betterweather.client;

import dev.betterweather.Kind;
import dev.betterweather.Wind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * The grey-white veil of a rain storm: close things stay clear, distance washes out,
 * and in a gale the whole view whitens in waves as gusts drive sheets of spray past.
 */
public final class Haze {
    private Haze() {}

    /** How thick the rain itself makes the air, 0..1. */
    public static float wet() {
        float normal = Math.max(0f, 1f - ClientWeather.heavy - ClientWeather.light - ClientWeather.hail);
        return ClientWeather.rainStrength()
                * Mth.clamp(ClientWeather.heavy + normal * 0.6f + ClientWeather.light * 0.3f + ClientWeather.hail * 0.5f, 0f, 1f);
    }

    /** 0 in ordinary rain, 1 in a wind-driven downpour. Surges with each gust. */
    public static float storm() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return 0f;
        long time = level.getGameTime();
        float wind = Mth.clamp((Wind.client.speedAt(time) - 35f) / 90f, 0f, 1f);
        float surge = 0.8f + 0.2f * Mth.sin(time * 0.045f) + 0.15f * Mth.sin(time * 0.017f + 1.3f);
        return wet() * Mth.clamp(wind * surge, 0f, 1f);
    }

    /** 0..1: the dust and fog that arrive with a derecho front, before and into the rain. */
    public static float dust() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || Wind.client.mode() != Wind.DERECHO) return 0f;
        float since = (float) (level.getGameTime() - Wind.client.start()) / 20f - Wind.ARRIVE;
        if (since < -2f) return 0f;
        if (since < 1f) return (since + 2f) / 3f;
        return Mth.clamp(1f - (since - 15f) / 12f, 0f, 1f);
    }

    /** 0..1: how far the shelf cloud has closed in and shut out the light. */
    private static float gloom() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || Wind.client.mode() != Wind.DERECHO) return 0f;
        float front = (float) Wind.client.frontDistance(level.getGameTime());
        float since = (float) (level.getGameTime() - Wind.client.start()) / 20f - Wind.ARRIVE;
        return Mth.clamp(1f - front / 270f, 0f, 1f) * Mth.clamp(1f - (since - 25f) / 20f, 0f, 1f);
    }

    /** Brightness of the haze for the time of day. */
    public static float grey() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return 0.6f;
        float day = Mth.clamp(Mth.cos(level.getSunAngle(1f)) * 2f + 0.5f, 0.1f, 1f);
        float dark = 0.25f * ClientWeather.heavy * (1f - storm()); // a still downpour stays gloomier
        return (0.1f + 0.72f * day) * (1f - dark);
    }

    public static void fog(ViewportEvent.RenderFog event) {
        if (event.getType() != FogType.NONE) return;
        float wet = wet(), storm = storm(), dust = dust();
        if (wet <= 0.01f && dust <= 0.01f) return;
        float far = event.getFarPlaneDistance(), near = event.getNearPlaneDistance();
        if (event.getMode() == FogRenderer.FogMode.FOG_SKY) {
            // only a gale hides the sky behind the spray
            float hidden = Math.max(storm, dust * 0.9f);
            if (hidden <= 0.01f) return;
            event.setNearPlaneDistance(0f);
            event.setFarPlaneDistance(Mth.lerp(hidden, far, 10f));
        } else {
            float reach = Mth.lerp(storm, 95f, 38f);
            event.setNearPlaneDistance(Mth.lerp(wet, near, Mth.lerp(storm, 8f, 1f)));
            float end = Mth.lerp(wet, far, Math.min(far, reach));
            if (dust > 0.01f) {
                event.setNearPlaneDistance(Mth.lerp(dust, event.getNearPlaneDistance(), 1f));
                end = Mth.lerp(dust, end, Math.min(end, 24f));
            }
            event.setFarPlaneDistance(end);
        }
        event.setCanceled(true);
    }

    public static void color(ViewportEvent.ComputeFogColor event) {
        if (Minecraft.getInstance().gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) return;
        float mix = Mth.clamp(wet() * 0.75f + storm() * 0.4f, 0f, 1f);
        float grey = grey();
        event.setRed(Mth.lerp(mix, event.getRed(), grey));
        event.setGreen(Mth.lerp(mix, event.getGreen(), grey * 1.02f));
        event.setBlue(Mth.lerp(mix, event.getBlue(), grey * 1.03f));
        float gloom = gloom() * 0.6f, dust = dust() * 0.8f;
        float dark = grey * 0.5f;
        event.setRed(Mth.lerp(dust, Mth.lerp(gloom, event.getRed(), dark), grey * 0.86f));
        event.setGreen(Mth.lerp(dust, Mth.lerp(gloom, event.getGreen(), dark * 1.06f), grey * 0.76f));
        event.setBlue(Mth.lerp(dust, Mth.lerp(gloom, event.getBlue(), dark * 1.08f), grey * 0.6f));
    }
}
