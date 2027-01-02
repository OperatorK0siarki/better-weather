package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Server side of the wind: storm timeline, damage and pushing things around. */
public final class WindTicker {
    private static long lastFelled;

    private WindTicker() {}

    static void weather(MinecraftServer server, boolean storm) {
        WeatherData data = WeatherData.get(server);
        server.overworld().setWeatherParameters(storm ? 0 : 12000, storm ? 12000 : 0, storm, false);
        data.raining = storm;
        data.set(storm ? Kind.HEAVY : Kind.NORMAL);
        BetterWeather.sync(server);
    }

    public static void tick(ServerLevel level) {
        WeatherData data = WeatherData.get(level.getServer());
        Wind wind = data.wind;
        Wind.server = wind;
        long time = level.getGameTime();
        long age = time - wind.start();
        if (time % 100 == 0) BetterWeather.syncWind(level.getServer());

        if (wind.mode() == Wind.DERECHO) {
            if (age == (Wind.ARRIVE + 15) * 20) weather(level.getServer(), true);
            if (age >= 235 * 20) end(level.getServer(), data);
        } else if (wind.mode() == Wind.HURRICANE) {
            if (age == 196 * 20) weather(level.getServer(), false); // the eye
            if (age == 232 * 20) weather(level.getServer(), true);
            if (age >= 420 * 20) end(level.getServer(), data);
        }

        float speed = data.wind.speedAt(time);
        if (speed < 20) return;
        RandomSource random = level.random;
        for (ServerPlayer player : level.players()) {
            if (data.wind.mode() != Wind.STEADY && level.isRaining() && random.nextInt(160) == 0) {
                lightning(level, player, random);
            }
            int samples = speed > 300 ? 350 : 24;
            for (int i = 0; i < samples; i++) {
                int x = player.getBlockX() + random.nextInt(65) - 32;
                int z = player.getBlockZ() + random.nextInt(65) - 32;
                if (level.hasChunkAt(new BlockPos(x, 0, z))) damage(level, x, z, speed, random);
            }
            if (speed > 150) glass(level, player, data.wind.direction(time), random);
            if (speed > 50) tear(level, player, speed, random);
            if (speed > 100) lanterns(level, player, random);
        }
        push(level, data.wind, speed);
    }

    private static void end(MinecraftServer server, WeatherData data) {
        data.wind = Wind.CALM;
        data.setDirty();
        Wind.server = Wind.CALM;
        BetterWeather.syncWind(server);
        weather(server, false);
    }

    private static void lightning(ServerLevel level, ServerPlayer player, RandomSource random) {
        double angle = random.nextDouble() * Math.PI * 2, distance = 40 + random.nextInt(60);
        BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, BlockPos.containing(
                player.getX() + Math.cos(angle) * distance, 0, player.getZ() + Math.sin(angle) * distance));
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt == null) return;
        bolt.moveTo(Vec3.atBottomCenterOf(at));
        bolt.setVisualOnly(true); // no fire, no damage
        level.addFreshEntity(bolt);
    }

    private static void damage(ServerLevel level, int x, int z, float speed, RandomSource random) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos above = new BlockPos(x, top, z);
        BlockState plant = level.getBlockState(above);
        if (speed > 140 && plant.getBlock() instanceof BushBlock && random.nextInt(150) == 0) {
            level.destroyBlock(above, false);
            return;
        }
        BlockPos pos = above.below();
        if (level.getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.SeaPickleBlock) pos = pos.below();
        BlockState state = level.getBlockState(pos);
        if (pole(level, pos)) {
            if (speed > 65 && random.nextFloat() < (speed - 60) / 200f) snapPole(level, pos, random);
            return;
        }
        if (speed < 65 || (speed <= 300 && level.getGameTime() - lastFelled < 8)) return;
        float chance = (speed - 60) / 100f;
        if (speed <= 300 && random.nextFloat() >= chance * chance * 0.18f) return;
        if (TreeShape.type(state) == null) return;

        // go down through the crown to the foot of the trunk
        BlockPos at = trunk(level, pos);
        if (at == null) return;
        stress(level, at, speed, random);
    }

    /** Bamboo, cactus, or an upright rod of iron bars (bars joined sideways are a fence or window). */
    private static boolean pole(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.BAMBOO) || state.is(Blocks.CACTUS)) return true;
        if (!state.is(Blocks.IRON_BARS)) return false;
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(pos.relative(side)).is(Blocks.IRON_BARS)) return false;
        }
        return true;
    }

    private static void snapPole(ServerLevel level, BlockPos top, RandomSource random) {
        Block block = level.getBlockState(top).getBlock();
        BlockPos base = top;
        while (level.getBlockState(base.below()).is(block)) base = base.below();
        int height = top.getY() - base.getY() + 1;
        if (height < 2) return;
        // at least the lowest block stays as a stump
        int cut = 1 + random.nextInt(Math.max(1, height - 2));
        List<BlockPos> upper = new ArrayList<>();
        for (int y = cut; y < height; y++) upper.add(base.above(y));
        BlockPos at = base.above(cut);
        level.playSound(null, at, level.getBlockState(at).getSoundType().getBreakSound(),
                net.minecraft.sounds.SoundSource.BLOCKS, 1.5f, 0.7f);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                net.minecraft.core.particles.ParticleTypes.BLOCK, level.getBlockState(at)),
                at.getX() + 0.5, at.getY() + 0.2, at.getZ() + 0.5, 20, 0.2, 0.2, 0.2, 0.1);
        if (net.neoforged.fml.ModList.get().isLoaded("sable")) {
            WindSable.assemble(level, upper);
        } else {
            for (int i = upper.size() - 1; i >= 0; i--) level.destroyBlock(upper.get(i), true);
        }
    }

    private static void lanterns(ServerLevel level, ServerPlayer player, RandomSource random) {
        for (int i = 0; i < 250; i++) {
            BlockPos pos = player.blockPosition().offset(random.nextInt(41) - 20, random.nextInt(13) - 3, random.nextInt(41) - 20);
            BlockState state = level.getBlockState(pos);
            boolean soul = state.is(Blocks.SOUL_LANTERN);
            if (!soul && !state.is(Blocks.LANTERN)) continue;
            // out of doors, and only now and then
            if (level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos) < 10 || random.nextInt(9) != 0) continue;
            Block broken = soul ? BetterWeather.BROKEN_SOUL_LANTERN.get() : BetterWeather.BROKEN_LANTERN.get();
            level.setBlock(pos, broken.withPropertiesOf(state), 3);
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.LANTERN_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1.4f, 1f);
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.GLASS_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1.2f, 1.2f);
            double x = pos.getX() + 0.5, y = pos.getY() + 0.3, z = pos.getZ() + 0.5;
            for (BlockState bits : new BlockState[]{state, Blocks.GLASS.defaultBlockState()}) {
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, bits), x, y, z, 18, 0.15, 0.15, 0.15, 0.08);
            }
        }
    }

    private static BlockPos foot(ServerLevel level, BlockPos pos) {
        boolean wood = TreeShape.wood(TreeShape.type(level.getBlockState(pos)));
        while (true) {
            TreeShape.Trunk under = TreeShape.type(level.getBlockState(pos.below()));
            if (wood ? !TreeShape.wood(under) : under != TreeShape.Trunk.LEAVES) return pos;
            pos = pos.below();
        }
    }

    /** The foot of the trunk or bush that this block belongs to, or null. */
    private static BlockPos trunk(ServerLevel level, BlockPos from) {
        // nearest log or post under this part of the crown
        for (int down = 0; down < 14; down++) {
            for (int r = 0; r <= 3; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        BlockPos at = from.offset(dx, -down, dz);
                        if (!TreeShape.wood(TreeShape.type(level.getBlockState(at)))) continue;
                        BlockPos foot = foot(level, at);
                        if (TreeShape.isBase(level, foot) && !TreeShape.find(level, foot).isEmpty()) return foot;
                    }
                }
            }
        }
        if (TreeShape.type(level.getBlockState(from)) != TreeShape.Trunk.LEAVES) return null;
        BlockPos foot = foot(level, from);
        return TreeShape.isBase(level, foot) && !TreeShape.find(level, foot).isEmpty() ? foot : null;
    }

    /** Removes the leaves a felled tree leaves behind, without stripping its neighbours. */
    private static void sweep(ServerLevel level, BlockPos base, List<BlockPos> felled) {
        java.util.ArrayDeque<BlockPos> open = new java.util.ArrayDeque<>(felled);
        java.util.Set<BlockPos> seen = new java.util.HashSet<>(felled);
        int removed = 0;
        while (!open.isEmpty() && removed < 500) {
            BlockPos from = open.poll();
            for (BlockPos next : BlockPos.betweenClosed(from.offset(-1, -1, -1), from.offset(1, 1, 1))) {
                if (Math.abs(next.getX() - base.getX()) > 7 || Math.abs(next.getZ() - base.getZ()) > 7
                        || next.getY() <= base.getY() || seen.contains(next)) continue;
                BlockPos at = next.immutable();
                seen.add(at);
                if (!(level.getBlockState(at).getBlock() instanceof LeavesBlock) || held(level, at)) continue;
                level.setBlock(at, Blocks.AIR.defaultBlockState(), 18);
                open.add(at);
                removed++;
            }
        }
    }

    /** True if another log or post is close enough to be carrying this leaf. */
    private static boolean held(ServerLevel level, BlockPos leaf) {
        for (BlockPos near : BlockPos.betweenClosed(leaf.offset(-2, -2, -2), leaf.offset(2, 1, 2))) {
            TreeShape.Trunk type = TreeShape.type(level.getBlockState(near));
            if (type == TreeShape.Trunk.LOG || type == TreeShape.Trunk.POST) return true;
        }
        return false;
    }

    /** Starts a tree creaking. It leans in jerks, then snaps above its stump or stays leaning. */
    private static void stress(ServerLevel level, BlockPos base, float speed, RandomSource random) {
        List<BlockPos> tree = TreeShape.find(level, base);
        if (tree.isEmpty()) return;
        WeatherData data = WeatherData.get(level.getServer());
        boolean bush = !TreeShape.wood(TreeShape.type(level.getBlockState(base)));
        // the bottom layer of trunk (or of a bush) stays in the ground as the stump
        List<BlockPos> stump = new ArrayList<>();
        List<BlockPos> above = new ArrayList<>();
        int height = 1;
        for (BlockPos p : tree) {
            TreeShape.Trunk type = TreeShape.type(level.getBlockState(p));
            if (p.getY() == base.getY() && (bush || TreeShape.wood(type))) stump.add(p);
            else above.add(p);
            height = Math.max(height, p.getY() - base.getY());
        }
        if (above.isEmpty()) return;
        for (BlockPos p : stump) if (data.strained.contains(p.asLong())) return;
        for (BlockPos p : stump) data.strained.add(p.asLong());
        data.setDirty();
        lastFelled = level.getGameTime();

        boolean violent = speed > 300;
        float odds = violent ? 1f : speed < 90 ? 0.2f : speed < 130 ? 0.45f : speed < 200 ? 0.75f : 0.95f;
        boolean falls = random.nextFloat() < odds;
        int steps = violent ? 1 : 1 + random.nextInt(3);
        int warning = violent ? 8 + random.nextInt(8) : 60 + random.nextInt(141); // 3 to 10 seconds
        int[] creaks = new int[steps];
        int[] angles = new int[steps];
        int lean = 5 + random.nextInt(9);
        for (int i = 0; i < steps; i++) {
            creaks[i] = 2 + i * warning / steps;
            angles[i] = Math.min(25, lean);
            lean += 4 + random.nextInt(8);
        }
        // enough that the top really ends up a block over, so a leaning tree stays visibly leaning
        int visible = (int) Math.ceil(Math.toDegrees(Math.atan(0.8 / height)));
        angles[steps - 1] = Math.max(angles[steps - 1], Math.min(35, visible));

        int[] offsets = new int[above.size() * 3];
        int[] states = new int[above.size()];
        // logs first, so the splinters take the colour of the trunk
        above.sort(java.util.Comparator.comparingInt(p -> TreeShape.wood(TreeShape.type(level.getBlockState(p))) ? p.getY() : 10000));
        for (int i = 0; i < above.size(); i++) {
            BlockPos p = above.get(i);
            offsets[i * 3] = p.getX() - base.getX();
            offsets[i * 3 + 1] = p.getY() - base.getY() - 1;
            offsets[i * 3 + 2] = p.getZ() - base.getZ();
            states[i] = Block.getId(level.getBlockState(p));
        }
        for (BlockPos p : above) level.setBlock(p, Blocks.AIR.defaultBlockState(), 18);
        sweep(level, base, tree);

        FallenTree strained = new FallenTree(BetterWeather.FALLEN_TREE.get(), level);
        // no two trees go over in exactly the same direction
        float heading = Wind.server.headingAt(level.getGameTime()) + random.nextFloat() * 4 - 2;
        strained.setTree(offsets, states, heading, creaks, angles,
                falls ? 2 + warning : -1);
        strained.setPos(base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
        level.addFreshEntity(strained);
    }

    /** A clump of leaves rips away from an exposed part of a crown. */
    private static void tear(ServerLevel level, ServerPlayer player, float speed, RandomSource random) {
        for (int i = 0; i < 30; i++) {
            int x = player.getBlockX() + random.nextInt(49) - 24;
            int z = player.getBlockZ() + random.nextInt(49) - 24;
            if (!level.hasChunkAt(new BlockPos(x, 0, z))) continue;
            BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z);
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof LeavesBlock)) continue;
            if (random.nextFloat() >= (speed - 50) / 250f) return;
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
            FlyingLeaves clump = new FlyingLeaves(BetterWeather.LEAF_CLUMP.get(), level);
            clump.setState(state);
            clump.setPos(x + 0.5, pos.getY() + 0.2, z + 0.5);
            Vec3 air = Wind.server.perTick(level.getGameTime());
            clump.setDeltaMovement(air.x * 0.35, 0.08 + random.nextDouble() * 0.12, air.z * 0.35);
            level.addFreshEntity(clump);
            return;
        }
    }

    private static void glass(ServerLevel level, ServerPlayer player, Vec3 direction, RandomSource random) {
        for (int i = 0; i < 40; i++) {
            BlockPos pos = player.blockPosition().offset(random.nextInt(49) - 24, random.nextInt(12) - 3, random.nextInt(49) - 24);
            if (!BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getPath().contains("glass")) continue;
            BlockPos upwind = BlockPos.containing(Vec3.atCenterOf(pos).subtract(direction));
            if (level.getBlockState(upwind).isAir() && level.canSeeSky(upwind) && random.nextInt(60) == 0) {
                level.destroyBlock(pos, false);
            }
        }
    }

    /** Players move themselves (see the client); this is for everything else. */
    private static void push(ServerLevel level, Wind wind, float speed) {
        if (speed < 35) return;
        long time = level.getGameTime();
        Vec3 push = wind.direction(time).scale((Math.min(speed, 300) - 35) * 0.0004);
        List<Entity> entities = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e != null) entities.add(e);
        }
        for (Entity e : entities) {
            if (e instanceof net.minecraft.world.entity.player.Player || e instanceof HailStone
                    || e instanceof FallenTree || e instanceof FlyingLeaves || e instanceof LightningBolt
                    || e.isRemoved() || e.isPassenger() || e.noPhysics) continue;
            if (wind.exposed(level, e.position(), time)) e.setDeltaMovement(e.getDeltaMovement().add(push));
        }
    }
}
