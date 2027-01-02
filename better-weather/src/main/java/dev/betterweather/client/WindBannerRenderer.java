package dev.betterweather.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.betterweather.Wind;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BannerRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.LivingEntity;

import java.util.Map;
import java.util.WeakHashMap;

/** Banners drawn as cloth in ten strips, so they billow and ripple. Soaked ones hang darker and heavier. */
public class WindBannerRenderer extends BannerRenderer {
    private static final int STRIPS = 10;
    private final ModelPart pole, bar, cloth;
    private final ModelPart[] strips = new ModelPart[STRIPS];

    /** How far each banner has been knocked aside, and how fast it is swinging. */
    private final Map<BannerBlockEntity, float[]> knocks = new WeakHashMap<>();

    public WindBannerRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
        ModelPart vanilla = context.bakeLayer(ModelLayers.BANNER);
        pole = vanilla.getChild("pole");
        bar = vanilla.getChild("bar");
        MeshDefinition mesh = new MeshDefinition();
        for (int i = 0; i < STRIPS; i++) {
            // each strip takes its own 4 rows of the banner texture
            mesh.getRoot().addOrReplaceChild("s" + i,
                    CubeListBuilder.create().texOffs(0, i * 4).addBox(-10f, 0f, -2f, 20f, 4f, 1f), PartPose.ZERO);
        }
        cloth = LayerDefinition.create(mesh, 64, 64).bakeRoot();
        for (int i = 0; i < STRIPS; i++) strips[i] = cloth.getChild("s" + i);
    }

    @Override
    public void render(BannerBlockEntity banner, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        Level level = banner.getLevel();
        if (level == null) {
            super.render(banner, partialTick, pose, buffers, light, overlay);
            return;
        }
        BlockState state = banner.getBlockState();
        BlockPos pos = banner.getBlockPos();
        boolean standing = state.getBlock() instanceof BannerBlock;
        boolean open = level.canSeeSky(pos.above());
        float wet = open ? ClientWeather.wetness() : 0f;
        float speed = open ? Wind.client.speedAt(level.getGameTime()) : 0f;

        pose.pushPose();
        float degrees;
        if (standing) {
            pose.translate(0.5f, 0.5f, 0.5f);
            degrees = -RotationSegment.convertToDegrees(state.getValue(BannerBlock.ROTATION));
            pose.mulPose(Axis.YP.rotationDegrees(degrees));
        } else {
            pose.translate(0.5f, -0.16666667f, 0.5f);
            degrees = -state.getValue(WallBannerBlock.FACING).toYRot();
            pose.mulPose(Axis.YP.rotationDegrees(degrees));
            pose.translate(0f, -0.3125f, -0.4375f);
        }
        pose.scale(0.6666667f, -0.6666667f, -0.6666667f);
        MultiBufferSource tinted = wet > 0.05f ? darker(buffers, 1f - 0.42f * wet) : buffers;
        VertexConsumer wood = ModelBakery.BANNER_BASE.buffer(buffers, RenderType::entitySolid);
        if (standing) pole.render(pose, wood, light, overlay);
        bar.render(pose, wood, light, overlay);

        // how much of the wind blows through the cloth, front to back
        Vec3 wind = Wind.client.direction(level.getGameTime());
        double angle = Math.toRadians(degrees);
        float through = (float) (-wind.x * Math.sin(angle) - wind.z * Math.cos(angle));
        float heavy = 1f - 0.55f * wet;
        float force = Math.min(speed / 60f, 2.2f) * heavy;
        float time = (level.getGameTime() % 24000) + partialTick + (pos.getX() * 7 + pos.getZ() * 13) % 100;
        float lift = (float) Math.atan(force * through * 1.6f);
        float knock = knock(level, banner, degrees, standing, level.getGameTime() + partialTick);
        float y = -32f, z = 0f;
        for (int i = 0; i < STRIPS; i++) {
            float down = (i + 1f) / STRIPS;
            float ripple = Mth.sin(time * (0.18f + 0.16f * force) - i * 0.85f)
                    * (0.04f + 0.3f * Math.min(force, 1.4f)) * down;
            float bend = lift * (0.45f + 0.55f * down) + ripple + knock * (0.3f + 0.7f * down);
            if (!standing) bend = Math.min(bend, 0.02f); // there is a wall behind
            strips[i].y = y;
            strips[i].z = z;
            strips[i].xRot = bend;
            y += 4f * Mth.cos(bend);
            z += 4f * Mth.sin(bend);
        }
        BannerRenderer.renderPatterns(pose, tinted, light, overlay, cloth, ModelBakery.BANNER_BASE, true,
                banner.getBaseColor(), banner.getPatterns());
        pose.popPose();
    }

    /** A damped swing, pushed by anyone standing in the cloth. */
    private float knock(Level level, BannerBlockEntity banner, float degrees, boolean standing, float now) {
        float[] swing = knocks.computeIfAbsent(banner, b -> new float[]{0f, 0f, now});
        double angle = Math.toRadians(degrees);
        Vec3 front = new Vec3(-Math.sin(angle), 0, -Math.cos(angle)); // the cloth's own z axis
        Vec3 side = new Vec3(front.z, 0, -front.x);
        BlockPos pos = banner.getBlockPos();
        Vec3 middle = Vec3.atBottomCenterOf(pos);
        if (!standing) middle = middle.add(front.scale(0.4375)); // a wall banner hangs by the wall
        AABB reach = new AABB(pos).inflate(0.4).expandTowards(0, standing ? 1 : -1, 0);

        float target = 0f, kick = 0f;
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, reach)) {
            Vec3 offset = entity.position().subtract(middle);
            double across = offset.dot(side), depth = offset.dot(front);
            if (Math.abs(across) > 0.75 || Math.abs(depth) > 0.65) continue;
            float pressed = (float) (1 - Math.abs(depth) / 0.65);
            // pushed away from whoever walks in; against a wall it can only be dragged outwards
            float away = !standing || depth >= 0 ? -1f : 1f;
            target = away * (0.35f + 0.9f * pressed);
            double moving = Math.hypot(entity.getX() - entity.xo, entity.getZ() - entity.zo);
            kick = away * (float) Math.min(0.5, moving * 2);
        }

        float step = Mth.clamp(now - swing[2], 0f, 2f);
        swing[2] = now;
        swing[1] += ((target - swing[0]) * 0.09f + kick * 0.08f - swing[1] * 0.09f) * step;
        swing[0] = Mth.clamp(swing[0] + swing[1] * step, -1.5f, 1.5f);
        return swing[0];
    }

    private static MultiBufferSource darker(MultiBufferSource source, float keep) {
        return type -> new Darker(source.getBuffer(type), keep);
    }

    private record Darker(VertexConsumer to, float keep) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor((int) (r * keep), (int) (g * keep), (int) (b * keep), a);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }
}
