package dev.betterweather.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.betterweather.Wind;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Vines, glow berry vines, roots and kelp swing like ropes: still at the end they grow from,
 * more and more towards the loose end, with a ripple running along them. They stir even with
 * no wind, stream with it out of doors, and are pushed aside by whoever walks through.
 */
class VineSway {
    private static final int LIMIT = 2000;

    /**
     * anchor is the height the strand grows from; rising strands (kelp, twisting vines) grow upwards.
     * A vine held by a wall has wall set and only rustles along it.
     */
    private record Part(long strand, int anchor, boolean rising, boolean water, boolean open, Direction wall) {}

    /** A strand that somebody has pushed: offset, speed and how far along it was touched. */
    private static class Knock {
        double x, z, vx, vz, lastX, lastZ, reach = 1;
    }

    private static Map<BlockPos, Part> parts = Map.of();
    private static volatile LongOpenHashSet moving = new LongOpenHashSet();
    private static final Map<Long, Knock> KNOCKS = new HashMap<>();
    private static int timer;

    static boolean isMoving(BlockPos pos) {
        return moving.contains(pos.asLong());
    }

    static boolean handles(Block block) {
        return family(block) != 0;
    }

    private static int family(Block block) {
        if (block == Blocks.CAVE_VINES || block == Blocks.CAVE_VINES_PLANT) return 1;
        if (block == Blocks.WEEPING_VINES || block == Blocks.WEEPING_VINES_PLANT) return 2;
        if (block == Blocks.VINE) return 3;
        if (block == Blocks.HANGING_ROOTS) return 4;
        if (block == Blocks.KELP || block == Blocks.KELP_PLANT) return 5;
        if (block == Blocks.TWISTING_VINES || block == Blocks.TWISTING_VINES_PLANT) return 6;
        return 0;
    }

    static void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null || client.player == null) {
            parts = Map.of();
            moving = new LongOpenHashSet();
            KNOCKS.clear();
            return;
        }
        if (client.isPaused()) return;
        push(level, client.player);
        if (++timer % 10 != 0) return;

        BlockPos centre = client.player.blockPosition();
        Map<BlockPos, Part> found = new HashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-24, -14, -24), centre.offset(24, 18, 24))) {
            BlockState state = level.getBlockState(pos);
            int family = family(state.getBlock());
            if (family == 0 || movedByWater(pos)) continue;
            boolean rising = family >= 5;
            Direction wall = family == 3 ? support(level, pos, state) : null;

            BlockPos.MutableBlockPos end = pos.mutable();
            for (int i = 0; i < 40; i++) {
                end.move(rising ? Direction.DOWN : Direction.UP);
                BlockState next = level.getBlockState(end);
                if (family(next.getBlock()) != family
                        || (family == 3 && wall == null && support(level, end, next) != null)) break;
            }
            int anchor = rising ? end.getY() + 1 : end.getY();
            long strand = BlockPos.asLong(pos.getX(), anchor, pos.getZ());
            boolean open = family != 5 && level.getBrightness(LightLayer.SKY, pos) >= 9;
            found.put(pos.immutable(), new Part(strand, anchor, rising, family == 5, open, wall));
        }
        if (found.size() > LIMIT) {
            List<BlockPos> order = new ArrayList<>(found.keySet());
            order.sort(Comparator.comparingDouble(p -> p.distSqr(centre)));
            for (int i = LIMIT; i < order.size(); i++) found.remove(order.get(i));
        }

        LongOpenHashSet now = new LongOpenHashSet();
        for (BlockPos pos : found.keySet()) now.add(pos.asLong());
        LongOpenHashSet before = moving;
        parts = found;
        moving = now;
        for (long pos : now) if (!before.contains(pos)) redraw(client, pos);
        for (long pos : before) if (!now.contains(pos)) redraw(client, pos);
    }

    /** The side a vine is clinging to, or null if it hangs free. */
    private static Direction support(ClientLevel level, BlockPos pos, BlockState state) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (state.getValue(VineBlock.getPropertyForFace(side))
                    && level.getBlockState(pos.relative(side)).isFaceSturdy(level, pos.relative(side), side.getOpposite())) {
                return side;
            }
        }
        return null;
    }

    private static Method waterModMoving;
    private static boolean waterModLooked;

    /** The Water Current mod animates kelp in a current itself; drawing it twice would double it. */
    private static boolean movedByWater(BlockPos pos) {
        if (!waterModLooked) {
            waterModLooked = true;
            try {
                waterModMoving = Class.forName("dev.watercurrent.Sway").getDeclaredMethod("isMoving", BlockPos.class);
                waterModMoving.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                waterModMoving = null;
            }
        }
        if (waterModMoving == null) return false;
        try {
            return (boolean) waterModMoving.invoke(null, pos);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static void push(ClientLevel level, LocalPlayer player) {
        for (Knock k : KNOCKS.values()) {
            k.lastX = k.x;
            k.lastZ = k.z;
        }
        Map<Long, double[]> touched = new HashMap<>();
        AABB body = player.getBoundingBox();
        if (!player.isSpectator()) {
            for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(body.minX), Mth.floor(body.minY), Mth.floor(body.minZ),
                    Mth.floor(body.maxX), Mth.floor(body.maxY), Mth.floor(body.maxZ))) {
                Part part = parts.get(pos);
                if (part == null || part.wall() != null) continue;
                double dx = pos.getX() + 0.5 - player.getX(), dz = pos.getZ() + 0.5 - player.getZ();
                double away = Math.sqrt(dx * dx + dz * dz);
                if (away > 0.8) continue;
                if (away < 0.05) {
                    dx = player.getLookAngle().x;
                    dz = player.getLookAngle().z;
                    away = Math.sqrt(dx * dx + dz * dz) + 0.001;
                }
                double along = part.rising() ? pos.getY() - part.anchor() + 0.5 : part.anchor() - pos.getY() - 0.5;
                touched.put(part.strand(), new double[]{dx / away * 0.7, dz / away * 0.7, Math.max(0.8, along)});
            }
        }
        for (Map.Entry<Long, double[]> t : touched.entrySet()) {
            Knock k = KNOCKS.computeIfAbsent(t.getKey(), key -> new Knock());
            k.reach = t.getValue()[2];
        }
        KNOCKS.entrySet().removeIf(entry -> {
            Knock k = entry.getValue();
            double[] target = touched.get(entry.getKey());
            double tx = target == null ? 0 : target[0], tz = target == null ? 0 : target[1];
            // a loosely damped pendulum: it swings back past the middle a few times
            k.vx += (tx - k.x) * 0.045 - k.vx * 0.05;
            k.vz += (tz - k.z) * 0.045 - k.vz * 0.05;
            k.x += k.vx;
            k.z += k.vz;
            return target == null && Math.abs(k.x) + Math.abs(k.z) + Math.abs(k.vx) + Math.abs(k.vz) < 0.01;
        });
    }

    private static void redraw(Minecraft client, long packed) {
        BlockPos pos = BlockPos.of(packed);
        client.levelRenderer.setSectionDirty(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || parts.isEmpty()) return;
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null) return;

        BlockRenderDispatcher blocks = client.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = client.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double time = (level.getGameTime() % 72000 + partial) / 20.0;
        double wind = Math.min(Wind.client.speedAt(level.getGameTime()) / 60.0, 2.2);
        Vec3 flow = Wind.client.direction(level.getGameTime());
        RandomSource random = RandomSource.create();
        PoseStack pose = event.getPoseStack();
        double[] near = new double[2], far = new double[2];

        for (Map.Entry<BlockPos, Part> entry : parts.entrySet()) {
            BlockPos pos = entry.getKey();
            Part part = entry.getValue();
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;

            // distance along the strand of the bottom and top faces of this block
            double bottom = part.rising() ? pos.getY() - part.anchor() : part.anchor() - pos.getY();
            double top = part.rising() ? bottom + 1 : bottom - 1;
            double gale = part.open() ? wind : 0;
            offset(part, pos, bottom, time, gale, flow, partial, near);
            offset(part, pos, top, time, gale, flow, partial, far);

            pose.pushPose();
            pose.translate(pos.getX() - camera.x + near[0], pos.getY() - camera.y, pos.getZ() - camera.z + near[1]);
            pose.last().pose().mul(new Matrix4f(
                    1, 0, 0, 0,
                    (float) (far[0] - near[0]), 1, (float) (far[1] - near[1]), 0,
                    0, 0, 1, 0,
                    0, 0, 0, 1));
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

    /** Where the point this far along the strand has swung to. Depends only on the strand, so blocks stay joined. */
    private static void offset(Part part, BlockPos pos, double d, double time, double wind, Vec3 flow,
                               float partial, double[] out) {
        d = Math.max(0, d);
        double phase = pos.getX() * 0.9 + pos.getZ() * 1.7;
        if (part.wall() != null) {
            double slide = Math.sin(time * 2.2 + d * 0.9 + phase) * (0.012 + 0.03 * wind);
            out[0] = part.wall().getAxis() == Direction.Axis.Z ? slide : 0;
            out[1] = part.wall().getAxis() == Direction.Axis.X ? slide : 0;
            return;
        }
        double loose = 1.4 * (1 - Math.exp(-d / 5));
        double pace = part.water() ? 0.7 : 1;
        double size = loose * (part.water() ? 1.25 : 1 + wind);
        double x = size * (0.17 * Math.sin(time * 1.2 * pace - d * 0.42 + phase)
                + 0.07 * Math.sin(time * 2.5 * pace - d * 0.85 + phase * 1.7));
        double z = size * (0.15 * Math.cos(time * 0.95 * pace - d * 0.37 + phase * 1.3)
                + 0.06 * Math.sin(time * 2.1 * pace - d * 0.75 + phase * 0.6));
        double lean = loose * wind * 0.6 * (1 + 0.28 * Math.sin(time * 2.0 - d * 0.5 + phase));
        x += flow.x * lean;
        z += flow.z * lean;
        Knock k = KNOCKS.get(part.strand());
        if (k != null) {
            double share = Math.min(1.3, d / k.reach);
            x += Mth.lerp(partial, k.lastX, k.x) * share;
            z += Mth.lerp(partial, k.lastZ, k.z) * share;
        }
        out[0] = x;
        out[1] = z;
    }
}
