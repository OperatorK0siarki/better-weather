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

    /** @return true if vanilla rain should not be drawn */
    public static boolean render(LightTexture lightTexture, float partialTick, double camX, double camY, double camZ) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return false;
        float rain = ClientWeather.rainStrength();
        Kind kind = ClientWeather.kind;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        if (rain > 0.05f) {
            ripples(camX, camY, camZ);
            mist(level, partialTick, camX, camY, camZ, rain);
        }

        boolean rainBiome = false;
        BlockPos cam = BlockPos.containing(camX, camY, camZ);
        if (level.getBiome(cam).value().getPrecipitationAt(cam) == Biome.Precipitation.RAIN) rainBiome = true;
        boolean replace = kind == Kind.HAIL || (rainBiome && (kind == Kind.LIGHT || kind == Kind.HEAVY));
        if (replace && kind != Kind.HAIL && rain > 0) {
            RenderSystem.depthMask(Minecraft.useShaderTransparency());
            lightTexture.turnOnLightLayer();
            if (kind == Kind.LIGHT) {
                streaks(level, partialTick, camX, camY, camZ, rain, 8, 0.3f, 0f, 1f);
            } else {
                streaks(level, partialTick, camX, camY, camZ, rain, 10, 1f, 0f, 1.3f);
                streaks(level, partialTick, camX, camY, camZ, rain, 10, 1f, 0.5f, 1.6f);
                streaks(level, partialTick, camX, camY, camZ, rain, 8, 0.6f, 0.25f, 1.9f);
            }
            lightTexture.turnOffLightLayer();
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        return replace;
    }

    private static int hash(int x, int z) {
        int h = x * 73428767 ^ z * 912931;
        return (h ^ (h >>> 13)) & 0x7fffffff;
    }

    /** Vanilla-style rain columns. density is the share of columns drawn. */
    private static void streaks(ClientLevel level, float partialTick, double camX, double camY, double camZ,
                                float rain, int radius, float density, float shift, float speed) {
        RenderSystem.setShader(GameRenderer::getParticleShader);
        RenderSystem.setShaderTexture(0, RAIN);
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        int cx = Mth.floor(camX), cy = Mth.floor(camY), cz = Mth.floor(camZ);
        float time = (level.getGameTime() % 24000) + partialTick;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = cz - radius; z <= cz + radius; z++) {
            for (int x = cx - radius; x <= cx + radius; x++) {
                int h = hash(x, z);
                if (h % 100 >= density * 100) continue;
                double dx = x + 0.5 + shift - camX;
                double dz = z + 0.5 + shift - camZ;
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

    private static void ripples(double camX, double camY, double camZ) {
        if (ClientWeather.RIPPLES.isEmpty()) return;
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (ClientWeather.Ripple r : ClientWeather.RIPPLES) {
            float t = r.age / 14f;
            float outer = 0.04f + t * 0.22f;
            float inner = outer * 0.75f;
            float alpha = (1f - t) * 0.55f;
            float x = (float) (r.x - camX), y = (float) (r.y - camY), z = (float) (r.z - camZ);
            for (int i = 0; i < 10; i++) {
                float a = i * Mth.TWO_PI / 10, b = (i + 1) * Mth.TWO_PI / 10;
                buffer.addVertex(x + Mth.cos(a) * inner, y, z + Mth.sin(a) * inner).setColor(0.8f, 0.87f, 1f, alpha);
                buffer.addVertex(x + Mth.cos(a) * outer, y, z + Mth.sin(a) * outer).setColor(0.8f, 0.87f, 1f, alpha);
                buffer.addVertex(x + Mth.cos(b) * outer, y, z + Mth.sin(b) * outer).setColor(0.8f, 0.87f, 1f, alpha);
                buffer.addVertex(x + Mth.cos(b) * inner, y, z + Mth.sin(b) * inner).setColor(0.8f, 0.87f, 1f, alpha);
            }
        }
        draw(buffer);
    }

    /** Soft drifting patches of mist just above the ground. */
    private static void mist(ClientLevel level, float partialTick, double camX, double camY, double camZ, float rain) {
        float amount = rain * (ClientWeather.heavy + Math.max(0f, 1f - ClientWeather.heavy - ClientWeather.light - ClientWeather.hail) * 0.35f);
        if (amount < 0.02f) return;
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        int cell = 5;
        int cx = Math.floorDiv(Mth.floor(camX), cell), cz = Math.floorDiv(Mth.floor(camZ), cell);
        float time = (level.getGameTime() % 24000) + partialTick;
        float grey = level.getSunAngle(partialTick) > 1.6f && level.getSunAngle(partialTick) < 4.7f ? 0.22f : 0.62f;
        grey *= 1f - 0.45f * ClientWeather.heavy;
        for (int gz = cz - 7; gz <= cz + 7; gz++) {
            for (int gx = cx - 7; gx <= cx + 7; gx++) {
                int h = hash(gx, gz);
                double x = gx * cell + (h % 50) / 10.0 + Math.sin(time * 0.008 + h % 7) * 2;
                double z = gz * cell + (h / 50 % 50) / 10.0 + Math.cos(time * 0.006 + h % 11) * 2;
                double dx = x - camX, dz = z - camZ;
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > 34 || dist < 0.5) continue;
                float top = ClientWeather.heightAt(level, Mth.floor(x), Mth.floor(z));
                if (top > camY + 10 || top < camY - 16) continue;
                // fade out close to the camera so it never fills the screen
                float fade = Mth.clamp((float) (dist - 3) / 8f, 0f, 1f) * Mth.clamp((float) (34 - dist) / 10f, 0f, 1f);
                float alpha = 0.2f * amount * fade;
                if (alpha < 0.004f) continue;
                float px = (float) dx, py = (float) (top + 0.7 - camY), pz = (float) dz;
                float rx = (float) (-dz / dist), rz = (float) (dx / dist);
                float width = 3.5f + (h % 20) / 10f, height = 1.1f + (h % 9) / 10f;
                for (int i = 0; i < 12; i++) {
                    float a = i * Mth.TWO_PI / 12, b = (i + 1) * Mth.TWO_PI / 12;
                    buffer.addVertex(px, py, pz).setColor(grey, grey, grey * 1.05f, alpha);
                    buffer.addVertex(px + rx * Mth.cos(a) * width, py + Mth.sin(a) * height, pz + rz * Mth.cos(a) * width)
                            .setColor(grey, grey, grey * 1.05f, 0f);
                    buffer.addVertex(px + rx * Mth.cos(b) * width, py + Mth.sin(b) * height, pz + rz * Mth.cos(b) * width)
                            .setColor(grey, grey, grey * 1.05f, 0f);
                }
            }
        }
        draw(buffer);
    }
}
