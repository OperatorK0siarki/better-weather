package dev.betterweather.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.betterweather.Wind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * A derecho's shelf cloud rolling in from upwind: a long layered wedge with a ragged underside,
 * a rain curtain behind it and a wall of dust and fog along the ground beneath it.
 */
final class ShelfCloud {
    /** Cross-section from high at the back, round the front lips, to the underside: depth, height, shade. */
    private static final float[][] PROFILE = {
            {170, 185, .36f}, {105, 148, .44f}, {55, 112, .60f}, {22, 90, .70f}, {4, 76, .54f}, {0, 69, .30f},
            {11, 65, .22f}, {6, 58, .58f}, {1, 51, .44f}, {4, 46, .21f}, {18, 48, .15f}, {11, 41, .40f},
            {13, 34, .13f}, {32, 32, .07f}, {70, 30, .10f}, {140, 30, .17f}, {230, 30, .25f}};
    private static final int HALF = 38;
    private static final float STEP = 8.5f;

    private static float ground = Float.NaN;
    private static double camX, camY, camZ, upX, upZ, sideX, sideZ;
    private static float reach;

    private ShelfCloud() {}

    private static float smooth(float x, float y) {
        int i = Mth.floor(x), j = Mth.floor(y);
        float u = x - i, v = y - j;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        return Mth.lerp(v, Mth.lerp(u, WeatherRenderer.noise(7, i, j), WeatherRenderer.noise(7, i + 1, j)),
                Mth.lerp(u, WeatherRenderer.noise(7, i, j + 1), WeatherRenderer.noise(7, i + 1, j + 1)));
    }

    /** Camera-relative point "depth" blocks upwind and "across" to the side, pulled inside the view distance. */
    private static float[] place(double depth, double across, double y) {
        double x = upX * depth + sideX * across, z = upZ * depth + sideZ * across, h = y - camY;
        double length = Math.sqrt(x * x + h * h + z * z);
        double k = length > reach ? reach / length : 1;
        return new float[]{(float) (x * k), (float) (h * k), (float) (z * k)};
    }

    static void render(ClientLevel level, float partialTick, double x, double y, double z) {
        Wind wind = Wind.client;
        if (wind.mode() != Wind.DERECHO) {
            ground = Float.NaN;
            return;
        }
        double now = level.getGameTime() + (double) partialTick;
        double age = (now - wind.start()) / 20.0;
        float front = (float) wind.frontDistance(now);
        float fade = Mth.clamp((float) age / 4f, 0f, 1f) * Mth.clamp((front + 210f) / 90f, 0f, 1f);
        if (fade <= 0f) return;

        camX = x;
        camY = y;
        camZ = z;
        Vec3 flow = wind.direction(wind.start() + Wind.ARRIVE * 20L);
        upX = -flow.x;
        upZ = -flow.z;
        sideX = -flow.z;
        sideZ = flow.x;
        reach = Math.max(170f, Minecraft.getInstance().options.getEffectiveRenderDistance() * 16 * 3.2f);
        float here = Math.max(level.getSeaLevel(), ClientWeather.heightAt(level, Mth.floor(x), Mth.floor(z)));
        ground = Float.isNaN(ground) ? here : ground + (here - ground) * 0.01f;
        float light = 0.25f + 0.75f * WeatherRenderer.daylight(level, partialTick);
        float time = (float) (now % 100000);

        RenderSystem.depthMask(true);
        shelf(front, fade, light, time);
        RenderSystem.depthMask(false);
        curtain(front, fade, light, time);
        scud(front, fade, light, time);
        dustWall(level, front, fade, light, time);
        dustAround(level, partialTick, front, light);
        WeatherRenderer.tintR = WeatherRenderer.tintG = 1f;
        WeatherRenderer.tintB = 1.04f;
    }

    private static void shelf(float front, float fade, float light, float time) {
        int rows = (PROFILE.length - 1) * 2 + 1, cols = HALF * 2 + 1;
        float[][][] point = new float[cols][rows][];
        float[][][] colour = new float[cols][rows][];
        // lightning glowing somewhere inside
        int flashSlot = (int) (time / 53);
        float flash = time % 53 < 5 && flashSlot % 3 != 0 ? 0.35f : 0f;
        float flashAt = (WeatherRenderer.noise(3, flashSlot, 5) - 0.5f) * 400f;
        for (int i = 0; i < cols; i++) {
            float across = (i - HALF) * STEP;
            float edge = Mth.clamp((HALF * STEP - Math.abs(across)) / 100f, 0f, 1f);
            float sweep = across * across / (HALF * STEP * HALF * STEP) * 95f;
            for (int j = 0; j < rows; j++) {
                float[] a = PROFILE[j / 2], b = PROFILE[Math.min(j / 2 + 1, PROFILE.length - 1)];
                float t = (j % 2) * 0.5f;
                float broad = smooth(across * 0.022f + time * 0.002f, j * 0.23f) - 0.5f;
                float fine = smooth(across * 0.085f, j * 0.8f - time * 0.012f) - 0.5f;
                float depth = front + sweep + Mth.lerp(t, a[0], b[0]) + broad * 24f + fine * 9f;
                float height = Mth.lerp(t, a[1], b[1]) + broad * 12f + fine * 6f;
                point[i][j] = place(depth, across, ground + height);
                float shade = Mth.lerp(t, a[2], b[2]) * (0.8f + smooth(across * 0.05f + 40, j * 0.6f + time * 0.006f) * 0.45f);
                if (flash > 0) shade += flash * (float) Math.exp(-Math.pow((across - flashAt) / 55f, 2));
                float grey = Math.min(1f, shade * light);
                boolean under = j > 18;
                float back = Mth.clamp(j / 4f, 0f, 1f) * Mth.clamp((rows - 1 - j) / 4f, 0f, 1f);
                colour[i][j] = new float[]{grey * (under ? 0.94f : 0.97f), grey * (under ? 1.05f : 1f),
                        grey * (under ? 1.03f : 1.07f), 0.98f * fade * edge * (0.25f + 0.75f * back)};
            }
        }
        BufferBuilder buffer = WeatherRenderer.quads();
        for (int i = 0; i < cols - 1; i++) {
            for (int j = 0; j < rows - 1; j++) {
                vertex(buffer, point[i][j], colour[i][j]);
                vertex(buffer, point[i + 1][j], colour[i + 1][j]);
                vertex(buffer, point[i + 1][j + 1], colour[i + 1][j + 1]);
                vertex(buffer, point[i][j + 1], colour[i][j + 1]);
            }
        }
        WeatherRenderer.draw(buffer);
    }

    private static void vertex(BufferBuilder buffer, float[] p, float[] c) {
        buffer.addVertex(p[0], p[1], p[2]).setColor(c[0], c[1], c[2], c[3]);
    }

    /** The grey sheet of rain hanging from the back of the shelf. */
    private static void curtain(float front, float fade, float light, float time) {
        BufferBuilder buffer = WeatherRenderer.quads();
        float depth = front + 95f, grey = 0.27f * light;
        for (int i = -HALF; i < HALF; i++) {
            float[][] p = new float[4][];
            float[][] c = new float[4][];
            for (int k = 0; k < 4; k++) {
                float across = (i + (k == 1 || k == 2 ? 1 : 0)) * STEP;
                boolean top = k >= 2;
                float sweep = across * across / (HALF * STEP * HALF * STEP) * 95f;
                float edge = Mth.clamp((HALF * STEP - Math.abs(across)) / 100f, 0f, 1f);
                float streak = 0.35f + smooth(across * 0.06f, time * 0.004f) * 0.6f;
                p[k] = place(depth + sweep, across, ground + (top ? 34 : -6));
                c[k] = new float[]{grey * 0.93f, grey, grey * 1.08f, fade * edge * streak * (top ? 1f : 0.7f)};
            }
            for (int k = 0; k < 4; k++) vertex(buffer, p[k], c[k]);
        }
        WeatherRenderer.draw(buffer);
    }

    /** Torn scraps of cloud churning under the front lip. */
    private static void scud(float front, float fade, float light, float time) {
        BufferBuilder buffer = WeatherRenderer.quads();
        WeatherRenderer.tintR = 0.96f;
        for (int i = 0; i < 150; i++) {
            float across = (WeatherRenderer.noise(11, i, 1) - 0.5f) * 520f;
            float turn = time * 0.03f + i;
            float depth = front + across * across / 104000f * 95f + 4 + WeatherRenderer.noise(11, i, 2) * 40 + Mth.cos(turn) * 3;
            float height = 30 + WeatherRenderer.noise(11, i, 3) * 17 + Mth.sin(turn) * 3;
            float[] p = place(depth, across, ground + height);
            float size = 6 + WeatherRenderer.noise(11, i, 4) * 10;
            WeatherRenderer.blob(buffer, null, camX, camY, camZ, p[0], p[1], p[2], size, size * 0.38f, i, 4,
                    (0.1f + WeatherRenderer.noise(11, i, 5) * 0.22f) * light, 0.75f * fade);
        }
        WeatherRenderer.draw(buffer);
    }

    /** Rolling dust and fog along the ground, seen once the shelf is within 80 blocks. */
    private static void dustWall(ClientLevel level, float front, float fade, float light, float time) {
        float seen = Mth.clamp((92f - front) / 14f, 0f, 1f) * Mth.clamp((front + 70f) / 40f, 0f, 1f) * fade;
        if (seen <= 0f) return;
        BufferBuilder buffer = WeatherRenderer.quads();
        // furthest rows first, so nearer billows lie over them
        for (int row = 3; row >= 0; row--) {
            for (int i = -14; i <= 14; i++) {
                int seed = (i + 20) * 7 + row * 101;
                float across = i * 9f + (WeatherRenderer.noise(seed, 1, 1) - 0.5f) * 8f;
                float turn = time * (0.07f + WeatherRenderer.noise(seed, 2, 2) * 0.04f) + seed;
                float depth = front + row * 7f - 5 + Mth.cos(turn) * 3.5f
                        + (smooth(across * 0.05f, time * 0.01f) - 0.5f) * 16f;
                double wx = camX + upX * depth + sideX * across, wz = camZ + upZ * depth + sideZ * across;
                float floor = ClientWeather.heightAt(level, Mth.floor(wx), Mth.floor(wz));
                if (floor < ground - 30) floor = ground;
                int tiers = row == 0 ? 2 : 3;
                for (int tier = 0; tier < tiers; tier++) {
                    float height = floor + 2.5f + tier * 7.5f + Mth.sin(turn + tier * 2f) * 2.5f;
                    float size = 6.5f + WeatherRenderer.noise(seed, tier, 3) * 5f + row;
                    // brown at the bottom, fading to grey fog above
                    WeatherRenderer.tintR = 1.14f - tier * 0.07f;
                    WeatherRenderer.tintG = 0.98f;
                    WeatherRenderer.tintB = 0.76f + tier * 0.13f;
                    WeatherRenderer.blob(buffer, level, camX, camY, camZ, (float) (wx - camX),
                            (float) (height - camY), (float) (wz - camZ), size, size * 0.72f, seed + tier, 5,
                            (0.5f - tier * 0.04f) * light, (0.72f - tier * 0.13f) * seen);
                }
            }
        }
        WeatherRenderer.draw(buffer);
    }

    /** Once the front has hit, dust and fog race past on every side. */
    private static void dustAround(ClientLevel level, float partialTick, float front, float light) {
        float thick = Haze.dust();
        if (thick <= 0.02f) return;
        double driftX = Mth.lerp(partialTick, ClientWind.lastX, ClientWind.carriedX) * 2.4;
        double driftZ = Mth.lerp(partialTick, ClientWind.lastZ, ClientWind.carriedZ) * 2.4;
        BufferBuilder buffer = WeatherRenderer.quads();
        WeatherRenderer.tintR = 1.08f;
        WeatherRenderer.tintG = 0.99f;
        WeatherRenderer.tintB = 0.84f;
        double width = 56;
        for (int i = 0; i < 90; i++) {
            double ox = WeatherRenderer.noise(23, i, 1) * width + driftX - camX;
            double oz = WeatherRenderer.noise(23, i, 2) * width + driftZ - camZ;
            float dx = (float) (ox - Math.floor(ox / width) * width - width / 2);
            float dz = (float) (oz - Math.floor(oz / width) * width - width / 2);
            float floor = ClientWeather.heightAt(level, Mth.floor(camX + dx), Mth.floor(camZ + dz));
            if (floor > camY + 10) continue;
            float dy = (float) (floor + 0.8 + WeatherRenderer.noise(23, i, 3) * 6 - camY);
            float near = Mth.clamp((Mth.sqrt(dx * dx + dz * dz) - 2.5f) / 6f, 0f, 1f);
            float side = Mth.clamp((28f - Math.max(Math.abs(dx), Math.abs(dz))) / 7f, 0f, 1f);
            float size = 3f + WeatherRenderer.noise(23, i, 4) * 4f;
            WeatherRenderer.blob(buffer, level, camX, camY, camZ, dx, dy, dz, size * 1.5f, size * 0.55f, i, 4,
                    0.55f * light, 0.4f * thick * near * side);
        }
        WeatherRenderer.draw(buffer);
    }
}
