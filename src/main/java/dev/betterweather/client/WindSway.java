package dev.betterweather.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.betterweather.TreeShape;
import dev.betterweather.Wind;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws plants, bamboo, leaves, lanterns and trees near the player as moving in the wind.
 * This is visual only: the real blocks and their hitboxes stay where they are.
 */
class WindSway {
    private static final int LIMIT = 2200;

    private enum Kind { PLANT, COLUMN, LEAVES, LANTERN, TREE, ROD }

    /** baseY and height describe the whole column or tree this block belongs to. */
    private record Part(Kind kind, int baseY, int height) {}

    private static Map<BlockPos, Part> parts = Map.of();
    /** Read by chunk-building threads; replaced, never edited. */
    private static volatile LongOpenHashSet moving = new LongOpenHashSet();
    private static int timer;

    static boolean isMoving(BlockPos pos) {
        return moving.contains(pos.asLong());
    }

    static void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) {
            parts = Map.of();
            moving = new LongOpenHashSet();
            return;
        }
        if (++timer % 10 != 0) return;

        Map<BlockPos, Part> found = new LinkedHashMap<>();
        if (Wind.client.speedAt(client.level.getGameTime()) > 8 && client.level.dimensionType().hasSkyLight()) {
            scan(client.level, client.player.blockPosition(), found);
        }

        LongOpenHashSet now = new LongOpenHashSet();
        for (BlockPos pos : found.keySet()) now.add(pos.asLong());
        LongOpenHashSet before = moving;
        parts = found;
        moving = now;
        for (long pos : now) if (!before.contains(pos)) redraw(client, pos);
        for (long pos : before) if (!now.contains(pos)) redraw(client, pos);
    }

    private static void redraw(Minecraft client, long packed) {
        BlockPos pos = BlockPos.of(packed);
        client.levelRenderer.setSectionDirty(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    private static void scan(ClientLevel level, BlockPos center, Map<BlockPos, Part> found) {
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-20, -10, -20), center.offset(20, 12, 20))) {
            if (found.size() >= LIMIT) return;
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;
            boolean column = state.is(Blocks.BAMBOO) || state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT)
                    || state.is(Blocks.CACTUS) || (state.is(Blocks.IRON_BARS) && rod(level, pos));

            List<BlockPos> tree = TreeShape.isBase(level, pos) ? TreeShape.find(level, pos) : List.<BlockPos>of();
            if (!tree.isEmpty()) {
                int height = 1;
                BlockPos crown = pos;
                for (BlockPos part : tree) {
                    height = Math.max(height, part.getY() - pos.getY() + 1);
                    if (part.getY() > crown.getY()) crown = part;
                }
                // open to the sky above the crown, not down inside the trunk
                if (level.getBrightness(LightLayer.SKY, crown.above()) < 9) continue;
                for (BlockPos part : tree) found.put(part, new Part(Kind.TREE, pos.getY(), height));
            } else if (column) {
                BlockPos base = pos.immutable();
                while (level.getBlockState(base.below()).is(state.getBlock())
                        || level.getBlockState(base.below()).is(Blocks.KELP_PLANT)) base = base.below();
                if (!disturbed(level, base)) continue;
                BlockPos top = pos.immutable();
                while (level.getBlockState(top.above()).is(state.getBlock())
                        || level.getBlockState(top.above()).is(Blocks.KELP)) top = top.above();
                found.putIfAbsent(pos.immutable(), new Part(state.is(Blocks.IRON_BARS) ? Kind.ROD : Kind.COLUMN, base.getY(),
                        top.getY() - base.getY() + 1));
            } else if (state.getBlock() instanceof BushBlock) {
                boolean upper = state.getBlock() instanceof DoublePlantBlock
                        && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
                BlockPos base = upper ? pos.below() : pos.immutable();
                if (!disturbed(level, base)) continue;
                int height = state.getBlock() instanceof DoublePlantBlock ? 2 : 1;
                found.putIfAbsent(pos.immutable(), new Part(Kind.PLANT, base.getY(), height));
            } else if (state.getBlock() instanceof LeavesBlock && disturbed(level, pos)) {
                found.putIfAbsent(pos.immutable(), new Part(Kind.LEAVES, pos.getY(), 1));
            } else if (state.getBlock() instanceof LanternBlock && state.getValue(LanternBlock.HANGING)
                    && disturbed(level, pos)) {
                found.put(pos.immutable(), new Part(Kind.LANTERN, pos.getY(), 1));
            }
        }
    }

    private static boolean rod(ClientLevel level, BlockPos pos) {
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(pos.relative(side)).is(Blocks.IRON_BARS)) return false;
        }
        return true;
    }

    /** Outdoors and not under water. */
    private static boolean disturbed(ClientLevel level, BlockPos pos) {
        if (TreeShape.inWater(level, pos)) return false;
        return level.getBrightness(LightLayer.SKY, pos) >= 9 || level.getBrightness(LightLayer.SKY, pos.above()) >= 9;
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || parts.isEmpty()) return;
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null) return;

        BlockRenderDispatcher blocks = client.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = client.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        double time = level.getGameTime() % 24000 + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        RandomSource random = RandomSource.create();
        PoseStack pose = event.getPoseStack();
        Wind wind = Wind.client;
        // the same units the swaying was tuned for: 150 km/h is about 10
        double speed = wind.speedAt(level.getGameTime()) / 15.0;
        Vec3 flow = wind.direction(level.getGameTime());

        for (Map.Entry<BlockPos, Part> entry : parts.entrySet()) {
            BlockPos pos = entry.getKey();
            Part part = entry.getValue();
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;

            pose.pushPose();
            pose.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
            Vec3 lean = flow;
            if (part.kind() == Kind.TREE) {
                // now and then a tree twists a degree or two off the wind
                double phase = part.baseY() + pos.getX() / 12 + pos.getZ() / 12;
                double turn = Math.toRadians(Mth.clamp(
                        3 * Math.sin(time * 0.011 + phase * 1.7) * Math.sin(time * 0.0043 + phase), -2, 2));
                lean = flow.yRot((float) turn);
            }
            transform(pose, pos, part, lean, speed, time);
            var model = blocks.getBlockModel(state);
            random.setSeed(state.getSeed(pos));
            for (RenderType type : model.getRenderTypes(state, random, ModelData.EMPTY)) {
                blocks.renderBatched(state, pos, level, pose,
                        buffers.getBuffer(RenderTypeHelper.getMovingBlockRenderType(type)),
                        false, random, ModelData.EMPTY, type);
            }
            pose.popPose();
        }
        buffers.endBatch();
    }

    /** Stronger wind bends further. The rhythm stays fixed so gusts do not make it jump. */
    private static void transform(PoseStack pose, BlockPos pos, Part part, Vec3 flow, double speed, double time) {
        // One phase per column or tree, so its pieces stay joined.
        double phase = part.kind() == Kind.TREE ? part.baseY() : (pos.getX() * 0.7 + pos.getZ() * 1.3);
        double wave = Math.sin(time * 0.17 + phase);
        int low = pos.getY() - part.baseY();

        switch (part.kind()) {
            case PLANT -> {
                // bent well over, and whipping about on top of that
                double top = Math.min(speed * 0.17, 1.15) * (1 + 0.4 * wave + 0.2 * Math.sin(time * 0.41 + phase * 2.3));
                shear(pose, flow, top * low / part.height(), top * (low + 1) / part.height());
            }
            case COLUMN, TREE -> {
                double limit = part.kind() == Kind.TREE ? 0.34 : 0.48;
                // a tree leans downwind and heaves slowly with the gusts
                double heave = part.kind() == Kind.TREE
                        ? 1 + 0.32 * Math.sin(time * 0.07 + phase) + 0.12 * wave : 1 + 0.3 * wave;
                double top = Math.min(speed * limit, part.height() * 0.6) * heave;
                double a = (double) low / part.height();
                double b = (double) (low + 1) / part.height();
                shear(pose, flow, top * a * a, top * b * b);
            }
            case ROD -> {
                // iron hardly gives: a slight, steady bow with a faint tremble
                double top = Math.min(speed * 0.045, part.height() * 0.1) * (1 + 0.07 * Math.sin(time * 0.5 + phase));
                double a = (double) low / part.height();
                double b = (double) (low + 1) / part.height();
                shear(pose, flow, top * a * a, top * b * b);
            }
            case LEAVES -> {
                // gusts roll through the crown downwind; each clump also twists on its twig
                double along = pos.getX() * flow.x + pos.getZ() * flow.z;
                double gust = 0.5 + 0.5 * Math.sin(along * 0.45 - time * 0.22 + pos.getY() * 0.3);
                double own = pos.getX() * 2.1 + pos.getY() * 3.7 + pos.getZ() * 5.3;
                double push = Math.min(speed * 0.04, 0.4) * (0.35 + gust);
                double twist = Math.toRadians(Math.min(speed * 2.8, 28)) * (0.4 + gust);
                pose.translate(flow.x * push, Math.sin(time * 0.31 + own) * Math.min(speed, 12) * 0.009, flow.z * push);
                pose.translate(0.5, 0.5, 0.5);
                pose.mulPose(new Quaternionf().rotationXYZ((float) (Math.sin(time * 0.43 + own) * twist),
                        (float) (Math.sin(time * 0.29 + own * 1.7) * twist * 0.6),
                        (float) (Math.cos(time * 0.37 + own * 0.6) * twist)));
                pose.translate(-0.5, -0.5, -0.5);
            }
            case LANTERN -> {
                double angle = Math.toRadians(Math.min(speed * 6, 55) * (1 + 0.2 * wave));
                pose.translate(0.5, 1, 0.5);
                // Swings downstream around the point it hangs from.
                pose.mulPose(new Quaternionf().rotationAxis((float) angle, (float) -flow.z, 0, (float) flow.x));
                pose.translate(-0.5, -1, -0.5);
            }
        }
    }

    /** Slides the bottom of the block by "bottom" and its top by "top" along the flow. */
    private static void shear(PoseStack pose, Vec3 flow, double bottom, double top) {
        pose.translate(flow.x * bottom, 0, flow.z * bottom);
        pose.last().pose().mul(new Matrix4f(
                1, 0, 0, 0,
                (float) (flow.x * (top - bottom)), 1, (float) (flow.z * (top - bottom)), 0,
                0, 0, 1, 0,
                0, 0, 0, 1));
    }
}
