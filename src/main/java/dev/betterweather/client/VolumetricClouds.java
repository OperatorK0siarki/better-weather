package dev.betterweather.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.betterweather.Wind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;

import java.io.IOException;

/**
 * Ray-marched clouds. They are worked out at reduced size into their own picture,
 * which is then laid over the world; the world's depth lets hills and houses hide them.
 */
public final class VolumetricClouds {
    private static final ResourceLocation NOISE =
            ResourceLocation.fromNamespaceAndPath("betterweather", "textures/noise.png");
    private static ShaderInstance clouds, blit;
    private static TextureTarget target;
    private static float ground = Float.NaN;

    private VolumetricClouds() {}

    /** False if the shaders did not load; vanilla's clouds are then left alone. */
    public static boolean ready() {
        return clouds != null && blit != null;
    }

    static void register(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath("betterweather", "clouds"), DefaultVertexFormat.POSITION),
                    shader -> clouds = shader);
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath("betterweather", "cloud_blit"), DefaultVertexFormat.POSITION),
                    shader -> blit = shader);
        } catch (IOException e) {
            throw new RuntimeException("Better Weather could not load its cloud shaders", e);
        }
    }

    static void render(Matrix4f modelView, Matrix4f projection, Vec3 camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !ready() || !level.dimensionType().hasSkyLight()
                || mc.gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) {
            ground = Float.NaN;
            return;
        }

        RenderTarget main = mc.getMainRenderTarget();
        int divide = main.width > 2000 ? 3 : 2;
        int width = Math.max(1, main.width / divide), height = Math.max(1, main.height / divide);
        if (target == null) {
            target = new TextureTarget(width, height, false, Minecraft.ON_OSX);
            target.setClearColor(0, 0, 0, 0);
            target.setFilterMode(9729); // linear
        } else if (target.width != width || target.height != height) {
            target.resize(width, height, Minecraft.ON_OSX);
            target.setFilterMode(9729);
        }

        double now = level.getGameTime() + (double) partialTick;
        Wind wind = Wind.client;
        float storm = 0, front = 1000, dust = 0;
        Vec3 flow = new Vec3(0, 0, 1);
        if (wind.mode() == Wind.DERECHO) {
            float age = (float) ((now - wind.start()) / 20.0);
            front = (float) wind.frontDistance(now);
            storm = Mth.clamp(age / 4f, 0f, 1f) * Mth.clamp((front + 240f) / 110f, 0f, 1f);
            dust = Mth.clamp((92f - front) / 14f, 0f, 1f) * Mth.clamp((front + 80f) / 50f, 0f, 1f);
            flow = wind.direction(wind.start() + Wind.ARRIVE * 20L);
        }
        float here = Math.max(level.getSeaLevel(),
                ClientWeather.heightAt(level, Mth.floor(camera.x), Mth.floor(camera.z)));
        ground = Float.isNaN(ground) ? here : ground + (here - ground) * 0.01f;

        float heavy = ClientWeather.heavy, light = ClientWeather.light, hail = ClientWeather.hail;
        float normal = Math.max(0f, 1f - heavy - light - hail);
        float overcast = ClientWeather.rainStrength()
                * Mth.clamp(heavy + normal * 0.75f + light * 0.45f + hail * 0.8f, 0f, 1f);
        float air = Haze.dust();
        float angle = level.getSunAngle(partialTick);
        Vec3 sun = new Vec3(-Mth.sin(angle), Math.max(0.25f, Mth.cos(angle)), 0.35).normalize();
        float[] sky = RenderSystem.getShaderFogColor();
        float time = (float) ((level.getGameTime() % 72000 + partialTick) / 20.0);

        clouds.safeGetUniform("InvViewProj").set(new Matrix4f(projection).mul(modelView).invert());
        clouds.safeGetUniform("CamPos").set((float) (camera.x - Math.floor(camera.x / 25600) * 25600),
                (float) camera.y, (float) (camera.z - Math.floor(camera.z / 25600) * 25600));
        clouds.safeGetUniform("SunDir").set((float) sun.x, (float) sun.y, (float) sun.z);
        clouds.safeGetUniform("SkyColor").set(sky[0], sky[1], sky[2]);
        clouds.safeGetUniform("Time").set(time);
        clouds.safeGetUniform("Daylight").set(WeatherRenderer.daylight(level, partialTick));
        clouds.safeGetUniform("Overcast").set(overcast);
        clouds.safeGetUniform("Storm").set(storm);
        clouds.safeGetUniform("Front").set(front);
        clouds.safeGetUniform("Upwind").set((float) -flow.x, (float) -flow.z);
        clouds.safeGetUniform("Ground").set(ground);
        clouds.safeGetUniform("Dust").set(dust);
        clouds.safeGetUniform("AirDust").set(Math.max(air, Haze.storm() * 0.55f));
        clouds.safeGetUniform("AirBrown").set(air);
        clouds.safeGetUniform("Flash").set(storm > 0 && time % 7f < 0.25f ? 0.35f : 0f);

        int bound = GlStateManager._getInteger(36006); // the framebuffer the game is drawing into
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();

        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        RenderSystem.setShaderTexture(0, NOISE);
        RenderSystem.setShaderTexture(1, main.getDepthTextureId());
        RenderSystem.setShader(() -> clouds);
        screen();

        GlStateManager._glBindFramebuffer(36160, bound);
        RenderSystem.viewport(0, 0, main.width, main.height);
        RenderSystem.setShaderTexture(0, target.getColorTextureId());
        RenderSystem.setShader(() -> blit);
        screen();

        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
    }

    private static void screen() {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        buffer.addVertex(-1, -1, 0);
        buffer.addVertex(1, -1, 0);
        buffer.addVertex(1, 1, 0);
        buffer.addVertex(-1, 1, 0);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }
}
