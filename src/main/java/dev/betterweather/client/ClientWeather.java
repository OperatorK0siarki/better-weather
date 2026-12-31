package dev.betterweather.client;

import dev.betterweather.BetterWeather;
import dev.betterweather.Kind;
import dev.betterweather.WeatherPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.util.ArrayList;
import java.util.List;

public final class ClientWeather {
    private static final RandomSource RANDOM = RandomSource.create();
    public static final List<Ripple> RIPPLES = new ArrayList<>();

    public static volatile Kind kind = Kind.NORMAL;
    private static volatile float wetness;
    private static volatile int wetStage;
    /** Smoothed 0..1 weights, so sky and fog change gradually. */
    public static float heavy, light, hail;
    private static float rain, outside;
    private static NoiseLoop noise;

    public static class Ripple {
        public final double x, y, z;
        public int age;

        Ripple(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private ClientWeather() {}

    public static void accept(WeatherPayload payload) {
        kind = Kind.byId(payload.kind());
        wetness = payload.wetness();
    }

    public static int groundTint(BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        if (pos == null || level == null || wetStage == 0) return 0xFFFFFF;
        if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) > pos.getY() + 1) return 0xFFFFFF;
        return wetStage == 1 ? 0xC4C1BE : 0x8E8A87;
    }

    public static float rainStrength() {
        return rain;
    }

    public static float heightAt(ClientLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
    }

    private static float approach(float value, float target) {
        return value + Mth.clamp(target - value, -0.01f, 0.01f);
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            kind = Kind.NORMAL;
            wetness = 0;
            wetStage = 0;
            heavy = light = hail = rain = 0;
            RIPPLES.clear();
            noise = null;
            return;
        }
        if (mc.isPaused()) return;

        int stage = wetness > 0.6f ? 2 : wetness > 0.15f ? 1 : 0;
        if (stage != wetStage) {
            wetStage = stage;
            mc.levelRenderer.allChanged(); // redraw sand, gravel and clay
        }

        boolean overworld = level.dimensionType().hasSkyLight();
        float level01 = overworld ? level.getRainLevel(1f) : 0f;
        if (kind == Kind.LIGHT) level01 = Math.min(1f, level01 / 0.45f);
        rain = level01;
        heavy = approach(heavy, kind == Kind.HEAVY ? 1 : 0);
        light = approach(light, kind == Kind.LIGHT ? 1 : 0);
        hail = approach(hail, kind == Kind.HAIL ? 1 : 0);

        BlockPos eye = mc.gameRenderer.getMainCamera().getBlockPosition();
        float sky = level.getBrightness(LightLayer.SKY, eye) / 15f;
        outside += Mth.clamp(sky - outside, -0.03f, 0.03f);

        RIPPLES.removeIf(r -> ++r.age > 14);
        if (heavy > 0.05f && rain > 0) {
            if (noise == null || noise.isStopped() || !mc.getSoundManager().isActive(noise)) {
                noise = new NoiseLoop();
                mc.getSoundManager().play(noise);
            }
        }
        if (!overworld) return;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean wetWeather = rain > 0.2f && kind != Kind.HAIL;
        if (wetWeather) {
            int splashes = (int) (rain * (kind == Kind.HEAVY ? 220 : kind == Kind.LIGHT ? 15 : 70));
            for (int i = 0; i < splashes; i++) {
                double x = eye.getX() + RANDOM.nextInt(29) - 14 + RANDOM.nextDouble();
                double z = eye.getZ() + RANDOM.nextInt(29) - 14 + RANDOM.nextDouble();
                int top = (int) heightAt(level, Mth.floor(x), Mth.floor(z));
                if (top > eye.getY() + 12 || top < eye.getY() - 14) continue;
                pos.set(Mth.floor(x), top - 1, Mth.floor(z));
                if (level.getBiome(pos).value().getPrecipitationAt(pos) != Biome.Precipitation.RAIN) continue;
                BlockState state = level.getBlockState(pos);
                FluidState fluid = state.getFluidState();
                if (!fluid.isEmpty()) {
                    double y = pos.getY() + fluid.getHeight(level, pos) + 0.01;
                    RIPPLES.add(new Ripple(x, y, z));
                    if (RANDOM.nextInt(3) == 0) level.addParticle(ParticleTypes.SPLASH, x, y, z, 0, 0, 0);
                } else {
                    var shape = state.getCollisionShape(level, pos);
                    double y = pos.getY() + (shape.isEmpty() ? 1.0 : shape.max(Direction.Axis.Y));
                    level.addParticle(RANDOM.nextBoolean() ? ParticleTypes.RAIN : ParticleTypes.SPLASH, x, y + 0.02, z, 0, 0, 0);
                }
            }
            sounds(mc, level, eye, pos);
        }

        // water running off edges, during the rain and for a while after it
        boolean drips = (wetWeather && kind != Kind.LIGHT) || (kind != Kind.LIGHT && wetness > 0.15f);
        if (drips) {
            int tries = wetWeather ? 120 : (int) (100 * wetness);
            for (int i = 0; i < tries; i++) {
                int x = eye.getX() + RANDOM.nextInt(25) - 12;
                int z = eye.getZ() + RANDOM.nextInt(25) - 12;
                int y = (int) heightAt(level, x, z) - 1;
                if (y > eye.getY() + 10 || y < eye.getY() - 8) continue;
                pos.set(x, y, z);
                if (!level.getBlockState(pos).getFluidState().isEmpty()) continue;
                Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(RANDOM);
                BlockPos beside = pos.relative(side);
                if (!level.getBlockState(beside).isAir() || !level.getBlockState(beside.below()).isAir()) continue;
                double along = RANDOM.nextDouble() - 0.5;
                double px = x + 0.5 + side.getStepX() * 0.54 + side.getStepZ() * along;
                double pz = z + 0.5 + side.getStepZ() * 0.54 + side.getStepX() * along;
                level.addParticle(ParticleTypes.FALLING_WATER, px, y + 0.05, pz, 0, 0, 0);
            }
        }
    }

    /** Vanilla weather keeps its own sound; this covers light and heavy rain. */
    private static void sounds(Minecraft mc, ClientLevel level, BlockPos eye, BlockPos.MutableBlockPos pos) {
        if (kind != Kind.LIGHT && kind != Kind.HEAVY) return;
        int every = kind == Kind.HEAVY ? 2 : 8;
        if (level.getGameTime() % every != 0) return;
        int x = eye.getX() + RANDOM.nextInt(17) - 8;
        int z = eye.getZ() + RANDOM.nextInt(17) - 8;
        int top = (int) heightAt(level, x, z);
        pos.set(x, Math.min(top, eye.getY() + 8), z);
        boolean above = top > eye.getY() + 1 && heightAt(level, eye.getX(), eye.getZ()) > eye.getY();
        float volume = (kind == Kind.HEAVY ? 0.45f : 0.07f) * (above ? 0.5f : 1f);
        float pitch = (above ? 0.5f : 1f) * (0.85f + RANDOM.nextFloat() * 0.3f);
        level.playLocalSound(x + 0.5, pos.getY(), z + 0.5,
                above ? SoundEvents.WEATHER_RAIN_ABOVE : SoundEvents.WEATHER_RAIN,
                SoundSource.WEATHER, volume, pitch, false);
    }

    private static class NoiseLoop extends AbstractTickableSoundInstance {
        NoiseLoop() {
            super(BetterWeather.HEAVY_RAIN.get(), SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.volume = 0.01f;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (Minecraft.getInstance().level == null || heavy <= 0.01f || rain <= 0) {
                stop();
                return;
            }
            volume = Math.max(0.01f, heavy * rain * (0.25f + 0.65f * outside));
        }
    }

    private static float fogWeight() {
        float normal = Math.max(0f, 1f - heavy - light - hail);
        return Mth.clamp((heavy + normal * 0.45f + light * 0.2f + hail * 0.35f) * rain, 0f, 1f);
    }

    public static void fog(ViewportEvent.RenderFog event) {
        if (event.getType() != FogType.NONE) return;
        float w = fogWeight() * (0.3f + 0.7f * outside);
        if (w <= 0.001f) return;
        float far = event.getFarPlaneDistance();
        float near = event.getNearPlaneDistance();
        float target = Math.min(far, 46f);
        event.setFarPlaneDistance(Mth.lerp(w, far, target));
        event.setNearPlaneDistance(Mth.lerp(w, near, 0f));
        event.setCanceled(true);
    }

    public static void fogColor(ViewportEvent.ComputeFogColor event) {
        if (Minecraft.getInstance().gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) return;
        float keep = 1f - rain * (0.75f * heavy + 0.3f * hail + 0.1f * light);
        event.setRed(event.getRed() * keep);
        event.setGreen(event.getGreen() * keep);
        event.setBlue(event.getBlue() * keep);
    }
}
