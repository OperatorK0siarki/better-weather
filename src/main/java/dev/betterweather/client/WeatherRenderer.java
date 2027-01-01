package dev.betterweather.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.betterweather.Kind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;

/** Rain streaks, ripples on water and ground mist. Everything is relative to the camera. */
public final class WeatherRenderer {
    private WeatherRenderer() {}

    /** Vanilla rain is hidden whenever this mod draws the rain itself. */
    public static boolean replacesVanilla(double camX, double camY, double camZ) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimensionType().hasSkyLight()) return false;
        if (ClientWeather.kind == Kind.HAIL) return true;
        BlockPos cam = BlockPos.containing(camX, camY, camZ);
        return ClientWeather.rainStrength() > 0
                && level.getBiome(cam).value().getPrecipitationAt(cam) == Biome.Precipitation.RAIN;
    }

    public static void render(LightTexture lightTexture, float partialTick, double camX, double camY, double camZ) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        float rain = ClientWeather.rainStrength();
        Kind kind = ClientWeather.kind;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        if (level.dimensionType().hasSkyLight()) {
            clouds(level, partialTick, camX, camY, camZ);
            ripples(partialTick, camX, camY, camZ);
            drops(partialTick, camX, camY, camZ);
            flyers(partialTick, camX, camY, camZ);
            mist(level, partialTick, camX, camY, camZ);
        }

        if (kind != Kind.HAIL && replacesVanilla(camX, camY, camZ)) {
            if (kind == Kind.LIGHT) rainDrops(level, partialTick, camX, camY, camZ, 1400, 0.6f, 0.75f);
            else if (kind == Kind.HEAVY) rainDrops(level, partialTick, camX, camY, camZ, 14000, 1.05f, 1.1f);
            else rainDrops(level, partialTick, camX, camY, camZ, 4500, 0.85f, 0.95f);
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static int hash(int x, int z) {
        int h = x * 73428767 ^ z * 912931;
        return (h ^ (h >>> 13)) & 0x7fffffff;
    }

    /** The colour of rain drops and their splashes. */
    private static final float RAIN_R = 13f / 255, RAIN_G = 95f / 255, RAIN_B = 78f / 255;

    private static float[] seeds;

    private static float[] seeds() {
        if (seeds == null) {
            java.util.Random random = new java.util.Random(91);
            seeds = new float[14000 * 4];
            for (int i = 0; i < seeds.length; i++) seeds[i] = random.nextFloat();
        }
        return seeds;
    }

    private static double wrap(double value, double size) {
        return value - Math.floor(value / size) * size;
    }

    /**
     * Each drop has a fixed place in a box that repeats across the world, so drops stay put
     * while the camera moves and there is no direction with fewer of them.
     */
    private static void rainDrops(ClientLevel level, float partialTick, double camX, double camY, double camZ,
                                  int count, float speed, float length) {
        float[] s = seeds();
        double width = 36, height = 30;
        double time = (level.getGameTime() % 72000) + partialTick;
        float rain = ClientWeather.rainStrength();
        double driftX = Mth.lerp(partialTick, ClientWind.lastX, ClientWind.carriedX);
        double driftZ = Mth.lerp(partialTick, ClientWind.lastZ, ClientWind.carriedZ);
        BufferBuilder buffer = quads();
        for (int i = 0; i < count; i++) {
            float fall = speed * (0.85f + s[i * 4 + 3] * 0.3f);
            double dx = wrap(s[i * 4] * width + driftX - camX, width) - width / 2;
            double dz = wrap(s[i * 4 + 2] * width + driftZ - camZ, width) - width / 2;
            double dy = wrap(s[i * 4 + 1] * height - time * fall - camY, height) - 10;
            double x = camX + dx, y = camY + dy, z = camZ + dz;
            float top = ClientWeather.heightAt(level, Mth.floor(x), Mth.floor(z));
            if (y + length <= top) continue;
            float bottom = (float) (Math.max(y, top) - camY);
            float high = (float) (dy + length);
            // the streak leans with the wind: its upper end is where the drop just was
            float leanX = (float) (-ClientWind.rainX / fall * length), leanZ = (float) (-ClientWind.rainZ / fall * length);
            float flat = (float) Math.sqrt(dx * dx + dz * dz) + 0.0001f;
            float rx = (float) (-dz / flat) * 0.011f, rz = (float) (dx / flat) * 0.011f;
            // fade at the sides of the box and right in front of the eyes
            float alpha = 0.45f * rain * Mth.clamp((18f - flat) / 4f, 0f, 1f) * Mth.clamp(flat / 1.5f, 0.2f, 1f);
            if (alpha <= 0.01f) continue;
            float px = (float) dx, pz = (float) dz;
            buffer.addVertex(px - rx, bottom, pz - rz).setColor(RAIN_R, RAIN_G, RAIN_B, alpha);
            buffer.addVertex(px + rx, bottom, pz + rz).setColor(RAIN_R, RAIN_G, RAIN_B, alpha);
            buffer.addVertex(px + rx + leanX, high, pz + rz + leanZ).setColor(RAIN_R, RAIN_G, RAIN_B, alpha * 0.35f);
            buffer.addVertex(px - rx + leanX, high, pz - rz + leanZ).setColor(RAIN_R, RAIN_G, RAIN_B, alpha * 0.35f);
        }
        draw(buffer);
    }

    private static void draw(BufferBuilder buffer) {
        MeshData mesh = buffer.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    private static BufferBuilder quads() {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
    }

    private static void ring(BufferBuilder buffer, float x, float y, float z, float inner, float outer,
                             float r, float g, float b, float alpha) {
        int segments = 14;
        for (int i = 0; i < segments; i++) {
            float a0 = i * Mth.TWO_PI / segments, a1 = (i + 1) * Mth.TWO_PI / segments;
            buffer.addVertex(x + Mth.cos(a0) * inner, y, z + Mth.sin(a0) * inner).setColor(r, g, b, alpha);
            buffer.addVertex(x + Mth.cos(a0) * outer, y, z + Mth.sin(a0) * outer).setColor(r, g, b, alpha);
            buffer.addVertex(x + Mth.cos(a1) * outer, y, z + Mth.sin(a1) * outer).setColor(r, g, b, alpha);
            buffer.addVertex(x + Mth.cos(a1) * inner, y, z + Mth.sin(a1) * inner).setColor(r, g, b, alpha);
        }
    }

    /** Several thin rings, bright crest beside dark trough, spreading and overlapping; some drops leave a bubble. */
    private static void ripples(float partialTick, double camX, double camY, double camZ) {
        if (Effects.RIPPLES.isEmpty()) return;
        BufferBuilder buffer = quads();
        for (Effects.Ripple r : Effects.RIPPLES) {
            float t = Math.min(1f, (r.age + partialTick) / r.life);
            float x = (float) (r.x - camX), y = (float) (r.y - camY), z = (float) (r.z - camZ);
            for (int i = 0; i < 3; i++) {
                float grow = t * 1.35f - i * 0.17f;
                if (grow <= 0f || grow > 1f) continue;
                float radius = 0.03f + grow * r.size;
                float width = 0.012f + r.size * 0.025f;
                float alpha = (1f - grow) * (1f - t * 0.5f) * (0.85f - i * 0.18f);
                ring(buffer, x, y, z, radius, radius + width, 0.92f, 0.94f, 0.96f, alpha);
                ring(buffer, x, y + 0.001f, z, Math.max(0f, radius - width), radius, 0.05f, 0.06f, 0.07f, alpha * 0.7f);
            }
            if (r.bubble && t < 0.6f) bubble(buffer, x, y, z, 0.035f + r.size * 0.07f);
        }
        draw(buffer);
    }

    private static void bubble(BufferBuilder buffer, float x, float y, float z, float size) {
        int segments = 10, rows = 4;
        for (int row = 0; row < rows; row++) {
            float p0 = row * Mth.HALF_PI / rows, p1 = (row + 1) * Mth.HALF_PI / rows;
            for (int i = 0; i < segments; i++) {
                float a0 = i * Mth.TWO_PI / segments, a1 = (i + 1) * Mth.TWO_PI / segments;
                boolean glint = row == 2 && (i == 1 || i == 2);
                float shade = glint ? 1f : row == 0 ? 0.85f : 0.12f;
                float alpha = glint ? 0.9f : row == 0 ? 0.7f : 0.4f;
                dome(buffer, x, y, z, size, p0, a0, shade, alpha);
                dome(buffer, x, y, z, size, p0, a1, shade, alpha);
                dome(buffer, x, y, z, size, p1, a1, shade, alpha);
                dome(buffer, x, y, z, size, p1, a0, shade, alpha);
            }
        }
    }

    private static void dome(BufferBuilder buffer, float x, float y, float z, float size, float up, float around,
                             float shade, float alpha) {
        float flat = Mth.cos(up) * size;
        buffer.addVertex(x + Mth.cos(around) * flat, y + Mth.sin(up) * size, z + Mth.sin(around) * flat)
                .setColor(shade, shade, shade, alpha);
    }

    /** Thin streaks along the way each droplet is moving. */
    private static void drops(float partialTick, double camX, double camY, double camZ) {
        if (Effects.DROPS.isEmpty()) return;
        BufferBuilder buffer = quads();
        for (Effects.Drop d : Effects.DROPS) {
            float x = (float) (Mth.lerp(partialTick, d.px, d.x) - camX);
            float y = (float) (Mth.lerp(partialTick, d.py, d.y) - camY);
            float z = (float) (Mth.lerp(partialTick, d.pz, d.z) - camZ);
            float flat = Mth.sqrt(x * x + z * z) + 0.0001f;
            float width = d.drip ? 0.014f : 0.009f;
            float rx = -z / flat * width, rz = x / flat * width;
            float stretch = d.drip ? 0.55f : 0.6f;
            float tx = (float) (-d.vx * stretch), ty = (float) (-d.vy * stretch), tz = (float) (-d.vz * stretch);
            float alpha = d.drip ? 0.6f : 0.45f;
            buffer.addVertex(x - rx, y, z - rz).setColor(RAIN_R, RAIN_G, RAIN_B, alpha);
            buffer.addVertex(x + rx, y, z + rz).setColor(RAIN_R, RAIN_G, RAIN_B, alpha);
            buffer.addVertex(x + tx + rx * 0.4f, y + ty + 0.02f, z + tz + rz * 0.4f).setColor(RAIN_R, RAIN_G, RAIN_B, alpha * 0.3f);
            buffer.addVertex(x + tx - rx * 0.4f, y + ty + 0.02f, z + tz - rz * 0.4f).setColor(RAIN_R, RAIN_G, RAIN_B, alpha * 0.3f);
        }
        draw(buffer);
    }

    private static void flyers(float partialTick, double camX, double camY, double camZ) {
        if (Effects.FLYERS.isEmpty()) return;
        BufferBuilder buffer = quads();
        for (Effects.Flyer f : Effects.FLYERS) {
            float x = (float) (Mth.lerp(partialTick, f.px, f.x) - camX);
            float y = (float) (Mth.lerp(partialTick, f.py, f.y) - camY);
            float z = (float) (Mth.lerp(partialTick, f.pz, f.z) - camZ);
            float r = (f.colour >> 16 & 255) / 255f, g = (f.colour >> 8 & 255) / 255f, b = (f.colour & 255) / 255f;
            float ax, ay, az, bx, by, bz, alpha;
            if (f.kind == 0) {
                ax = (float) (f.vx * 0.7); ay = (float) (f.vy * 0.7); az = (float) (f.vz * 0.7);
                bx = 0; by = 0.008f; bz = 0;
                alpha = 0.25f * Mth.clamp((f.life - f.age) / 8f, 0f, 1f);
            } else {
                // tumbling: two directions turning at different rates
                float t = (f.age + partialTick) * 0.45f + f.seed;
                float length = f.kind == 2 ? 0.34f : 0.09f, width = f.kind == 2 ? 0.022f : 0.06f;
                ax = Mth.cos(t) * length; ay = Mth.sin(t * 0.7f) * length; az = Mth.sin(t) * length;
                bx = -Mth.sin(t) * width; by = Mth.cos(t * 1.3f) * width; bz = Mth.cos(t) * width;
                alpha = 1f;
            }
            buffer.addVertex(x - ax - bx, y - ay - by, z - az - bz).setColor(r, g, b, alpha);
            buffer.addVertex(x - ax + bx, y - ay + by, z - az + bz).setColor(r, g, b, alpha);
            buffer.addVertex(x + ax + bx, y + ay + by, z + az + bz).setColor(r, g, b, alpha);
            buffer.addVertex(x + ax - bx, y + ay - by, z + az - bz).setColor(r, g, b, alpha);
        }
        draw(buffer);
    }

    private static float noise(int seed, int i, int j) {
        return (hash(seed + i * 31, j * 17 - seed) % 1000) / 1000f;
    }

    private static float daylight(ClientLevel level, float partialTick) {
        float cos = Mth.cos(level.getSunAngle(partialTick));
        return Mth.clamp(cos * 2f + 0.5f, 0.12f, 1f);
    }

    /**
     * A soft, uneven blob facing the camera, built from a grid so its edge has no hard line.
     * With a level given, it also thins out to nothing where it meets the ground.
     */
    private static void blob(BufferBuilder buffer, ClientLevel ground, double camX, double camY, double camZ,
                             float x, float y, float z, float width, float height, int seed, int grid,
                             float grey, float alpha) {
        float flat = Mth.sqrt(x * x + z * z) + 0.0001f;
        float rx = -z / flat, rz = x / flat;
        float[][] px = new float[grid + 1][grid + 1], py = new float[grid + 1][grid + 1];
        float[][] pz = new float[grid + 1][grid + 1], pa = new float[grid + 1][grid + 1];
        for (int i = 0; i <= grid; i++) {
            for (int j = 0; j <= grid; j++) {
                float u = i * 2f / grid - 1f, v = j * 2f / grid - 1f;
                float fall = Math.max(0f, 1f - (u * u + v * v));
                px[i][j] = x + rx * u * width;
                py[i][j] = y + v * height;
                pz[i][j] = z + rz * u * width;
                float a = alpha * fall * (0.45f + noise(seed, i, j) * 0.9f);
                if (ground != null && a > 0f) {
                    float top = ClientWeather.heightAt(ground, Mth.floor(px[i][j] + camX), Mth.floor(pz[i][j] + camZ));
                    a *= Mth.clamp((float) (py[i][j] + camY - top) / 0.7f, 0f, 1f);
                }
                pa[i][j] = Math.min(1f, a);
            }
        }
        for (int i = 0; i < grid; i++) {
            for (int j = 0; j < grid; j++) {
                buffer.addVertex(px[i][j], py[i][j], pz[i][j]).setColor(grey, grey, grey * 1.04f, pa[i][j]);
                buffer.addVertex(px[i + 1][j], py[i + 1][j], pz[i + 1][j]).setColor(grey, grey, grey * 1.04f, pa[i + 1][j]);
                buffer.addVertex(px[i + 1][j + 1], py[i + 1][j + 1], pz[i + 1][j + 1]).setColor(grey, grey, grey * 1.04f, pa[i + 1][j + 1]);
                buffer.addVertex(px[i][j + 1], py[i][j + 1], pz[i][j + 1]).setColor(grey, grey, grey * 1.04f, pa[i][j + 1]);
            }
        }
    }

    private static void mist(ClientLevel level, float partialTick, double camX, double camY, double camZ) {
        if (Effects.PUFFS.isEmpty()) return;
        BufferBuilder buffer = quads();
        float grey = (0.18f + 0.52f * daylight(level, partialTick)) * (1f - 0.35f * ClientWeather.heavy);
        for (Effects.Puff p : Effects.PUFFS) {
            float x = (float) (Mth.lerp(partialTick, p.px, p.x) - camX);
            float y = (float) (Mth.lerp(partialTick, p.py, p.y) - camY);
            float z = (float) (Mth.lerp(partialTick, p.pz, p.z) - camZ);
            float age = p.age + partialTick;
            // fade in and out, and stay clear of the camera
            float fade = Mth.clamp(age / 60f, 0f, 1f) * Mth.clamp((p.life - age) / 60f, 0f, 1f)
                    * Mth.clamp((Mth.sqrt(x * x + y * y + z * z) - 2f) / 6f, 0f, 1f);
            if (fade <= 0.01f) continue;
            float swell = 1f + age / p.life * 0.5f;
            blob(buffer, level, camX, camY, camZ, x, y, z, p.radius * swell, p.radius * 0.42f * swell,
                    p.seed, 6, grey, 0.2f * fade);
        }
        draw(buffer);
    }

    /** Puffy clouds drifting high up. Only scenery for now. */
    private static void clouds(ClientLevel level, float partialTick, double camX, double camY, double camZ) {
        int cell = 110;
        double drift = (level.getGameTime() % 1000000L + partialTick) * 0.03;
        int cx = Math.floorDiv(Mth.floor(camX - drift), cell), cz = Math.floorDiv(Mth.floor(camZ), cell);
        float grey = (0.12f + 0.8f * daylight(level, partialTick))
                * (1f - ClientWeather.rainStrength() * (0.75f * ClientWeather.heavy + 0.3f));
        BufferBuilder buffer = quads();
        int range = 3;
        for (int gz = cz - range; gz <= cz + range; gz++) {
            for (int gx = cx - range; gx <= cx + range; gx++) {
                int h = hash(gx * 7 + 3, gz * 13 + 5);
                if (h % 100 >= 45) continue;
                double centreX = gx * cell + h % 60 + drift;
                double centreZ = gz * cell + h / 60 % 60;
                double base = 185 + h % 25;
                double away = Math.sqrt((centreX - camX) * (centreX - camX) + (centreZ - camZ) * (centreZ - camZ));
                float fade = Mth.clamp((float) (range * cell - away) / cell, 0f, 1f);
                if (fade <= 0f) continue;
                float spread = 22f + h % 26;
                for (int i = 0; i < 22; i++) {
                    float u = noise(h, i, 1) * 2f - 1f, w = noise(h, i, 2) * 2f - 1f;
                    float up = noise(h, i, 3) * Math.max(0f, 1f - (u * u + w * w) * 0.6f);
                    float size = 9f + noise(h, i, 4) * 11f;
                    float x = (float) (centreX + u * spread - camX);
                    float y = (float) (base + up * 18f - camY);
                    float z = (float) (centreZ + w * spread * 0.7f - camZ);
                    blob(buffer, null, camX, camY, camZ, x, y, z, size, size * 0.6f, h + i, 4,
                            grey * (0.82f + up * 0.25f), 0.55f * fade);
                }
            }
        }
        draw(buffer);
    }
}
