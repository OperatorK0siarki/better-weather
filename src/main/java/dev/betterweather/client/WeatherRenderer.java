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
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;

/** Rain streaks, ripples on water and ground mist. Everything is relative to the camera. */
public final class WeatherRenderer {
    private static final ResourceLocation RAIN = ResourceLocation.withDefaultNamespace("textures/environment/rain.png");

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
            mist(level, partialTick, camX, camY, camZ);
        }

        if (kind != Kind.HAIL && replacesVanilla(camX, camY, camZ)) {
            RenderSystem.depthMask(Minecraft.useShaderTransparency());
            lightTexture.turnOnLightLayer();
            if (kind == Kind.NORMAL) {
                streaks(level, partialTick, camX, camY, camZ, rain, 10, 1f, 0.25f, 0.25f, 1f);
            } else if (kind == Kind.LIGHT) {
                streaks(level, partialTick, camX, camY, camZ, rain, 8, 0.3f, 0f, 0f, 1f);
            } else {
                streaks(level, partialTick, camX, camY, camZ, rain, 12, 1f, 0f, 0f, 1.4f);
                streaks(level, partialTick, camX, camY, camZ, rain, 12, 1f, 0.5f, 0.5f, 1.7f);
                streaks(level, partialTick, camX, camY, camZ, rain, 11, 1f, 0.5f, 0f, 2.0f);
                streaks(level, partialTick, camX, camY, camZ, rain, 11, 1f, 0f, 0.5f, 1.55f);
                streaks(level, partialTick, camX, camY, camZ, rain, 9, 1f, 0.25f, 0.75f, 2.2f);
                streaks(level, partialTick, camX, camY, camZ, rain, 9, 1f, 0.75f, 0.25f, 1.85f);
            }
            lightTexture.turnOffLightLayer();
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static int hash(int x, int z) {
        int h = x * 73428767 ^ z * 912931;
        return (h ^ (h >>> 13)) & 0x7fffffff;
    }

    /** Vanilla-style rain columns. density is the share of columns drawn. */
    private static void streaks(ClientLevel level, float partialTick, double camX, double camY, double camZ,
                                float rain, int radius, float density, float shiftX, float shiftZ, float speed) {
        RenderSystem.setShader(GameRenderer::getParticleShader);
        RenderSystem.setShaderTexture(0, RAIN);
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        int cx = Mth.floor(camX), cy = Mth.floor(camY), cz = Mth.floor(camZ);
        float time = (level.getGameTime() % 24000) + partialTick;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = cz - radius; z <= cz + radius; z++) {
            for (int x = cx - radius; x <= cx + radius; x++) {
                int h = hash(x + (int) (shiftX * 400), z + (int) (shiftZ * 400));
                if (h % 100 >= density * 100) continue;
                double dx = x + 0.25 + shiftX - camX;
                double dz = z + 0.25 + shiftZ - camZ;
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > radius || dist < 0.01) continue;
                int top = (int) ClientWeather.heightAt(level, x, z);
                int low = Math.max(cy - radius, top);
                int high = Math.max(cy + radius, top);
                if (low == high) continue;
                pos.set(x, Math.max(top, cy), z);
                if (level.getBiome(pos).value().getPrecipitationAt(pos) != Biome.Precipitation.RAIN) continue;

                float wx = (float) (-dz / dist * 0.5);
                float wz = (float) (dx / dist * 0.5);
                float scroll = -(time * speed * (3f + (h % 100) / 100f) / 32f) % 32f + (h % 32);
                float near = (float) (1.0 - dist * dist / (radius * radius));
                float alpha = Mth.clamp((near * 0.5f + 0.5f) * rain, 0f, 1f);
                int packed = LevelRenderer.getLightColor(level, pos);
                float x0 = (float) dx - wx, x1 = (float) dx + wx;
                float z0 = (float) dz - wz, z1 = (float) dz + wz;
                float yh = (float) (high - camY), yl = (float) (low - camY);
                buffer.addVertex(x0, yh, z0).setUv(0f, low * 0.25f + scroll).setColor(1f, 1f, 1f, alpha).setLight(packed);
                buffer.addVertex(x1, yh, z1).setUv(1f, low * 0.25f + scroll).setColor(1f, 1f, 1f, alpha).setLight(packed);
                buffer.addVertex(x1, yl, z1).setUv(1f, high * 0.25f + scroll).setColor(1f, 1f, 1f, alpha).setLight(packed);
                buffer.addVertex(x0, yl, z0).setUv(0f, high * 0.25f + scroll).setColor(1f, 1f, 1f, alpha).setLight(packed);
            }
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
            float alpha = d.drip ? 0.75f : 0.6f;
            buffer.addVertex(x - rx, y, z - rz).setColor(0.8f, 0.86f, 0.95f, alpha);
            buffer.addVertex(x + rx, y, z + rz).setColor(0.8f, 0.86f, 0.95f, alpha);
            buffer.addVertex(x + tx + rx * 0.4f, y + ty + 0.02f, z + tz + rz * 0.4f).setColor(0.8f, 0.86f, 0.95f, alpha * 0.3f);
            buffer.addVertex(x + tx - rx * 0.4f, y + ty + 0.02f, z + tz - rz * 0.4f).setColor(0.8f, 0.86f, 0.95f, alpha * 0.3f);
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
