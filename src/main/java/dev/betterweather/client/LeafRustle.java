package dev.betterweather.client;

import dev.betterweather.BetterWeather;
import dev.betterweather.Wind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.Heightmap;

/** Rustling that comes from where the leaves are: one voice for each third of the compass. */
final class LeafRustle {
    private static final RandomSource RANDOM = RandomSource.create();
    private static final Voice[] VOICES = new Voice[3];

    private LeafRustle() {}

    static void clear() {
        java.util.Arrays.fill(VOICES, null);
    }

    static void tick(ClientLevel level, LocalPlayer player) {
        if (level.getGameTime() % 10 != 0) return;
        float speed = level.dimensionType().hasSkyLight() ? Wind.client.speedAt(level.getGameTime()) : 0f;
        if (speed < 6) return;
        double[][] sum = new double[3][4];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 400; i++) {
            int dx = RANDOM.nextInt(29) - 14, dz = RANDOM.nextInt(29) - 14;
            int x = player.getBlockX() + dx, z = player.getBlockZ() + dz;
            pos.set(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1 - RANDOM.nextInt(3), z);
            if (!(level.getBlockState(pos).getBlock() instanceof LeavesBlock)) continue;
            int third = (int) ((Math.atan2(dz, dx) + Math.PI) / (Math.PI * 2 / 3)) % 3;
            sum[third][0] += x + 0.5;
            sum[third][1] += pos.getY() + 0.5;
            sum[third][2] += z + 0.5;
            sum[third][3]++;
        }
        var sounds = Minecraft.getInstance().getSoundManager();
        for (int i = 0; i < 3; i++) {
            double n = sum[i][3];
            if (VOICES[i] != null && (VOICES[i].isStopped() || !sounds.isActive(VOICES[i]))) VOICES[i] = null;
            if (n < 1) {
                if (VOICES[i] != null) VOICES[i].wanted = 0;
                continue;
            }
            float wanted = Mth.clamp((speed - 5f) / 60f, 0f, 1f) * Mth.clamp((float) n / 6f, 0.25f, 1f);
            if (VOICES[i] == null) {
                VOICES[i] = new Voice(0.9f + i * 0.09f);
                VOICES[i].place(sum[i][0] / n, sum[i][1] / n, sum[i][2] / n);
                VOICES[i].wanted = wanted;
                sounds.play(VOICES[i]);
            }
            VOICES[i].place(sum[i][0] / n, sum[i][1] / n, sum[i][2] / n);
            VOICES[i].wanted = wanted;
        }
    }

    private static class Voice extends AbstractTickableSoundInstance {
        float wanted;
        private double toX, toY, toZ;
        private boolean placed;

        Voice(float pitch) {
            super(BetterWeather.RUSTLE.get(), SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            this.looping = true;
            this.delay = 0;
            this.volume = 0.01f;
            this.pitch = pitch;
        }

        void place(double px, double py, double pz) {
            toX = px;
            toY = py;
            toZ = pz;
            if (!placed) {
                x = px;
                y = py;
                z = pz;
                placed = true;
            }
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) {
                stop();
                return;
            }
            x += (toX - x) * 0.1;
            y += (toY - y) * 0.1;
            z += (toZ - z) * 0.1;
            float speed = Wind.client.speedAt(level.getGameTime());
            float gust = 0.75f + 0.25f * Mth.sin(level.getGameTime() * 0.09f + pitch * 20f);
            float target = speed < 5 ? 0f : wanted * gust;
            volume += Mth.clamp(target - volume, -0.03f, 0.03f);
            if (speed < 5 && volume <= 0.01f) stop();
        }
    }
}
