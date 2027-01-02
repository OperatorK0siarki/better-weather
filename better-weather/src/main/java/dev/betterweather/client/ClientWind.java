package dev.betterweather.client;

import dev.betterweather.BetterWeather;
import dev.betterweather.Wind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Wind as the player sees, hears and feels it. */
public final class ClientWind {
    private static final RandomSource RANDOM = RandomSource.create();
    /** How far rain has been carried so far, for this tick and the one before. */
    public static double carriedX, carriedZ, lastX, lastZ;
    /** Sideways movement of rain per tick. */
    public static double rainX, rainZ;
    private static float outside;
    private static Howl howl;
    private static Roar roar;

    private ClientWind() {}

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) {
            Wind.client = Wind.CALM;
            howl = null;
            LeafRustle.clear();
            rainX = rainZ = 0;
            return;
        }
        if (mc.isPaused()) return;
        LeafRustle.tick(level, player);
        if (roarVolume(level) > 0 && (roar == null || roar.isStopped() || !mc.getSoundManager().isActive(roar))) {
            roar = new Roar();
            mc.getSoundManager().play(roar);
        }
        boolean sky = level.dimensionType().hasSkyLight();
        long time = level.getGameTime();
        float speed = sky ? Wind.client.speedAt(time) : 0;
        Vec3 air = sky ? Wind.client.perTick(time) : Vec3.ZERO;

        lastX = carriedX;
        lastZ = carriedZ;
        rainX = air.x * 0.45;
        rainZ = air.z * 0.45;
        carriedX += rainX;
        carriedZ += rainZ;

        BlockPos eye = mc.gameRenderer.getMainCamera().getBlockPosition();
        outside += Mth.clamp(level.getBrightness(LightLayer.SKY, eye) / 15f - outside, -0.04f, 0.04f);
        if (speed < 5) {
            if (sky) leaves(level, eye, air, 2);
            return;
        }

        if (howl == null || howl.isStopped() || !mc.getSoundManager().isActive(howl)) {
            howl = new Howl();
            mc.getSoundManager().play(howl);
        }

        if (speed > 35 && !player.isSpectator() && !player.getAbilities().flying && !player.isPassenger()
                && Wind.client.exposed(level, player.position(), time)) {
            double strength = (Math.min(speed, 350) - 35) * 0.0002 * (player.isCrouching() ? 0.25 : 1);
            player.setDeltaMovement(player.getDeltaMovement().add(Wind.client.direction(time).scale(strength)));
        }

        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        // a derecho fills the air with grit, leaves and broken twigs
        if (Wind.client.mode() == Wind.DERECHO && Wind.client.frontDistance(time) < 70 && outside > 0.4f) {
            int amount = Haze.dust() > 0.3f ? 45 : 14;
            Vec3 drift = Wind.client.direction(time).scale(Math.max(air.lengthSqr() > 0.2 ? air.length() : 0.5, 0.5));
            for (int i = 0; i < amount; i++) {
                double x = camera.x + RANDOM.nextInt(37) - 18 - drift.x * 10;
                double z = camera.z + RANDOM.nextInt(37) - 18 - drift.z * 10;
                double y = camera.y + RANDOM.nextInt(12) - 3;
                if (y < level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z))) continue;
                int pick = RANDOM.nextInt(12);
                if (pick == 0) Effects.flyer(x, y, z, drift, 1, 0x5F7A34);
                else if (pick == 1) Effects.flyer(x, y, z, drift, 2, 0x6B4A2B);
                else Effects.flyer(x, y, z, drift, 0, pick < 7 ? 0x9C865F : 0xB9B2A2);
            }
        }

        // streaks of dust showing which way the air goes
        for (int i = 0; i < (int) (speed / 25) && outside > 0.4f; i++) {
            double x = camera.x + RANDOM.nextInt(41) - 20 - air.x * 12;
            double z = camera.z + RANDOM.nextInt(41) - 20 - air.z * 12;
            double y = camera.y + RANDOM.nextInt(14) - 4;
            if (y > level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z))) {
                Effects.flyer(x, y, z, air, 0, 0xC8C4B8);
            }
        }
        // leaves, and now and then a twig, torn from the trees
        leaves(level, eye, air, Math.min(600, 6 + (int) (speed * speed / 40)));
    }

    private static void leaves(ClientLevel level, BlockPos eye, Vec3 air, int tries) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < tries; i++) {
            int x = eye.getX() + RANDOM.nextInt(49) - 24;
            int z = eye.getZ() + RANDOM.nextInt(49) - 24;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            pos.set(x, top - 1 - RANDOM.nextInt(3), z);
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof LeavesBlock) || RANDOM.nextFloat() > 0.2f) continue;
            double px = x + RANDOM.nextDouble(), py = pos.getY() + RANDOM.nextDouble(), pz = z + RANDOM.nextDouble();
            if (RANDOM.nextInt(30) == 0) Effects.flyer(px, py, pz, air, 2, 0x6B4A2B);
            else Effects.flyer(px, py, pz, air, 1, BiomeColors.getAverageFoliageColor(level, pos));
        }
    }

    /** Grows from 80 blocks out, peaks as the front hits, then hands over to the howl. */
    private static float roarVolume(ClientLevel level) {
        if (level == null || Wind.client.mode() != Wind.DERECHO || !level.dimensionType().hasSkyLight()) return 0;
        float front = (float) Wind.client.frontDistance(level.getGameTime());
        if (front > 80) return 0;
        if (front >= 0) return 0.08f + 0.92f * (float) Math.pow(1 - front / 80f, 1.6);
        return Math.max(0, 1 + front / 60f);
    }

    /** How strongly sight is blurred: hard as the front hits, clearing over the next quarter minute. */
    public static float blur() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || Wind.client.mode() != Wind.DERECHO || outside < 0.4f) return 0;
        float since = (level.getGameTime() - Wind.client.start()) / 20f - Wind.ARRIVE;
        if (since < -0.5f || since > 16) return 0;
        float strength = since < 1 ? (since + 0.5f) / 1.5f : 1 - (since - 1) / 15f;
        return 7f * strength * (0.8f + 0.2f * Mth.sin(since * 7));
    }

    private static class Roar extends AbstractTickableSoundInstance {
        Roar() {
            super(BetterWeather.ROAR.get(), SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.volume = 0.05f;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            float wanted = roarVolume(Minecraft.getInstance().level);
            if (wanted <= 0) {
                stop();
                return;
            }
            volume = wanted * (0.5f + 0.5f * Math.max(outside, 0.2f));
            pitch = 0.85f + wanted * 0.25f;
        }
    }

    private static class Howl extends AbstractTickableSoundInstance {
        Howl() {
            super(BetterWeather.WIND.get(), SoundSource.WEATHER, SoundInstance.createUnseededRandom());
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
            ClientLevel level = Minecraft.getInstance().level;
            float speed = level == null ? 0 : Wind.client.speedAt(level.getGameTime());
            if (speed < 4) {
                stop();
                return;
            }
            volume = Math.max(0.01f, Mth.clamp(speed / 140f, 0f, 1.3f) * (0.35f + 0.65f * outside));
            pitch = 0.75f + Math.min(speed, 220f) / 450f;
        }
    }
}
