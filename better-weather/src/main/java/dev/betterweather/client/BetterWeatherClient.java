package dev.betterweather.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.betterweather.BetterWeather;
import dev.betterweather.FlyingLeaves;
import net.minecraft.world.level.block.entity.BlockEntityType;
import dev.betterweather.HailStone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

import org.joml.Quaternionf;

import java.util.Map;
import java.util.Set;

@Mod(value = BetterWeather.ID, dist = Dist.CLIENT)
public class BetterWeatherClient {
    private static final Set<String> WETTABLE = Set.of("sand", "red_sand", "gravel", "clay");

    public BetterWeatherClient(IEventBus modBus) {
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                {
                    event.registerEntityRenderer(BetterWeather.HAIL.get(), HailRenderer::new);
                    event.registerEntityRenderer(BetterWeather.FALLEN_TREE.get(), FallenTreeRenderer::new);
                    event.registerEntityRenderer(BetterWeather.LEAF_CLUMP.get(), ClumpRenderer::new);
                    event.registerBlockEntityRenderer(BlockEntityType.BANNER, WindBannerRenderer::new);
                });

        modBus.addListener(net.neoforged.neoforge.client.event.RegisterShadersEvent.class, VolumetricClouds::register);

        modBus.addListener((RegisterColorHandlersEvent.Block event) -> {
            event.register((state, level, pos, tint) ->
                            level != null && pos != null ? BiomeColors.getAverageWaterColor(level, pos) : 0x3F76E4,
                    BetterWeather.RAIN_WATER.get());
            event.register((state, level, pos, tint) -> ClientWeather.groundTint(pos),
                    Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.CLAY);
        });

        // everything that can move in the wind gets a model that can be hidden while it is drawn moving
        modBus.addListener((ModelEvent.ModifyBakingResult event) -> {
            for (Block block : BuiltInRegistries.BLOCK) {
                String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
                boolean sways = VineSway.handles(block) || block instanceof BushBlock || block instanceof LeavesBlock || block instanceof LanternBlock
                        || block == Blocks.BAMBOO || block instanceof FenceBlock || block instanceof WallBlock
                        || block == Blocks.CACTUS || block == Blocks.IRON_BARS || block instanceof StairBlock || block instanceof SlabBlock || name.endsWith("_log") || name.endsWith("_wood");
                if (!sways) continue;
                for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                    event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state),
                            (key, model) -> model instanceof SwayModel ? model : new SwayModel(model));
                }
            }
            for (Map.Entry<ModelResourceLocation, BakedModel> entry : event.getModels().entrySet()) {
                ModelResourceLocation key = entry.getKey();
                if (key.id().getNamespace().equals("minecraft") && WETTABLE.contains(key.id().getPath())
                        && !key.variant().equals("inventory")) {
                    entry.setValue(new TintedModel(entry.getValue()));
                }
            }
        });

        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            ClientWind.tick();
            ClientWeather.tick();
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> WindSway.tick(event));
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> WindSway.render(event));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> VineSway.tick(event));
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> VineSway.render(event));
        // drawn from a NeoForge event, so other weather mods that replace vanilla rain cannot switch it off
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
            Vec3 camera = event.getCamera().getPosition();
            VolumetricClouds.render(event.getModelViewMatrix(), event.getProjectionMatrix(), camera,
                    event.getPartialTick().getGameTimeDeltaPartialTick(false));
            WeatherRenderer.render(Minecraft.getInstance().gameRenderer.lightTexture(),
                    event.getPartialTick().getGameTimeDeltaPartialTick(false), camera.x, camera.y, camera.z);
        });
        // drawn before the HUD, so only the world goes blurry
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderGuiEvent.Pre event) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null || ClientWind.blur() < 1) return;
            mc.gameRenderer.processBlurEffect(event.getPartialTick().getGameTimeDeltaPartialTick(false));
            mc.getMainRenderTarget().bindWrite(false);
        });
        NeoForge.EVENT_BUS.addListener((ViewportEvent.ComputeFogColor event) -> Haze.color(event));
        NeoForge.EVENT_BUS.addListener((ViewportEvent.RenderFog event) -> Haze.fog(event));
    }

    private static class ClumpRenderer extends EntityRenderer<FlyingLeaves> {
        ClumpRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public void render(FlyingLeaves clump, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            float turn = (clump.tickCount + partialTick) * 0.17f + clump.getId();
            pose.pushPose();
            pose.translate(0, 0.3, 0);
            pose.mulPose(new Quaternionf().rotationXYZ(turn, turn * 0.6f, turn * 0.8f));
            // two thin, crossed slabs look more like a torn branch than a cube
            for (int i = 0; i < 2; i++) {
                pose.pushPose();
                if (i == 1) pose.mulPose(new Quaternionf().rotationY(1.2f));
                pose.scale(0.75f, 0.28f, 0.5f);
                pose.translate(-0.5, -0.5, -0.5);
                Minecraft.getInstance().getBlockRenderer().renderSingleBlock(
                        clump.state(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
            pose.popPose();
        }

        @Override
        public ResourceLocation getTextureLocation(FlyingLeaves clump) {
            return TextureAtlas.LOCATION_BLOCKS;
        }
    }

    private static class HailRenderer extends EntityRenderer<HailStone> {
        private static final float[][] ROUND = {
                {0.84f, 0.84f, 0.84f}, {1.08f, 0.62f, 0.62f}, {0.64f, 1.08f, 0.64f}, {0.66f, 0.66f, 1.08f}};

        HailRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public void render(HailStone stone, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            float edge = stone.edge();
            pose.pushPose();
            pose.translate(-edge / 2, 0, -edge / 2);
            int id = stone.getId();
            pose.translate(edge / 2, edge / 2, edge / 2);
            if (stone.resting()) {
                pose.mulPose(new Quaternionf().rotateY(id * 1.7f));
            } else {
                float ax = Mth.sin(id * 12.9f), ay = Mth.sin(id * 4.1f), az = Mth.cos(id * 7.3f);
                float length = Mth.sqrt(ax * ax + ay * ay + az * az) + 0.0001f;
                pose.mulPose(new Quaternionf().rotateAxis(stone.spin(partialTick) + id,
                        ax / length, ay / length, az / length));
            }
            pose.translate(-edge / 2, -edge / 2, -edge / 2);
            pose.scale(edge, edge, edge);
            for (float[] box : ROUND) {
                pose.pushPose();
                pose.translate((1 - box[0]) / 2, (1 - box[1]) / 2, (1 - box[2]) / 2);
                pose.scale(box[0], box[1], box[2]);
                Minecraft.getInstance().getBlockRenderer().renderSingleBlock(
                        BetterWeather.WHITE_ICE.get().defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
            pose.popPose();
        }

        @Override
        public ResourceLocation getTextureLocation(HailStone stone) {
            return TextureAtlas.LOCATION_BLOCKS;
        }
    }
}
