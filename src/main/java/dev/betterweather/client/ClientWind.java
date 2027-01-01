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
