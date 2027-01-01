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
            if (age == 18 * 20) weather(level.getServer(), true);
            if (age >= 210 * 20) end(level.getServer(), data);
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
            for (int i = 0; i < 24; i++) {
                int x = player.getBlockX() + random.nextInt(65) - 32;
                int z = player.getBlockZ() + random.nextInt(65) - 32;
                if (level.hasChunkAt(new BlockPos(x, 0, z))) damage(level, x, z, speed, random);
            }
            if (speed > 150) glass(level, player, data.wind.direction(time), random);
            if (speed > 50) tear(level, player, speed, random);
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
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.BAMBOO)) {
            if (speed > 80 && random.nextFloat() < (speed - 80) / 600f) {
                BlockPos at = pos;
                int down = random.nextInt(5);
                while (down-- > 0 && level.getBlockState(at.below()).is(Blocks.BAMBOO)) at = at.below();
                level.destroyBlock(at, true);
            }
            return;
        }
        if (speed < 65 || level.getGameTime() - lastFelled < 8) return;
        float chance = (speed - 60) / 100f;
        if (random.nextFloat() >= chance * chance * 0.18f) return;
        if (TreeShape.type(state) == null) return;

        // go down through the crown to the foot of the trunk
        BlockPos at = trunk(level, pos);
        if (at == null) return;
        // gales bend trees; only the strongest winds mostly bring them down
        if (random.nextFloat() < (speed < 110 ? 0.15f : 0.7f)) fell(level, at);
        else bend(level, at, speed > 130 ? 3 : 2);
    }

    private static BlockPos foot(ServerLevel level, BlockPos pos) {
        TreeShape.Trunk type = TreeShape.type(level.getBlockState(pos));
        while (TreeShape.type(level.getBlockState(pos.below())) == type) pos = pos.below();
        return pos;
    }

    /** The foot of the log, post or leaf pillar that this block belongs to, or null. */
    private static BlockPos trunk(ServerLevel level, BlockPos from) {
        // nearest log or post under this part of the crown
        for (int down = 0; down < 14; down++) {
            for (int r = 0; r <= 3; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        BlockPos at = from.offset(dx, -down, dz);
                        TreeShape.Trunk type = TreeShape.type(level.getBlockState(at));
                        if (type != TreeShape.Trunk.LOG && type != TreeShape.Trunk.POST) continue;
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

    private static final java.util.Set<BlockPos> BENT = new java.util.HashSet<>();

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

    /** Pushes the upper part of a tree downwind for good. */
    private static void bend(ServerLevel level, BlockPos base, int lean) {
        List<BlockPos> tree = TreeShape.find(level, base);
        if (tree.isEmpty() || BENT.contains(base)) return;
        TreeShape.Trunk type = TreeShape.type(level.getBlockState(base));
        int height = 1;
        BlockPos top = base;
        for (BlockPos p : tree) {
            height = Math.max(height, p.getY() - base.getY());
            if (type != TreeShape.Trunk.LEAVES && TreeShape.type(level.getBlockState(p)) == type && p.getY() > top.getY()) top = p;
        }
        // already leaning
        if (Math.abs(top.getX() - base.getX()) >= 2 || Math.abs(top.getZ() - base.getZ()) >= 2) return;
        lastFelled = level.getGameTime();
        BENT.add(base.immutable());
        Vec3 d = Wind.server.direction(level.getGameTime());
        List<BlockState> states = new ArrayList<>();
        for (BlockPos p : tree) states.add(level.getBlockState(p));
        // 2 = tell clients, 16 = no neighbour updates, so nothing decays or pops off half way
        for (BlockPos p : tree) level.setBlock(p, Blocks.AIR.defaultBlockState(), 18);
        for (int i = 0; i < tree.size(); i++) {
            BlockPos p = tree.get(i);
            double share = (double) (p.getY() - base.getY()) / height;
            double shift = lean * share * share;
            BlockPos to = p.offset((int) Math.round(d.x * shift), 0, (int) Math.round(d.z * shift));
            if (!level.getBlockState(to).canBeReplaced()) to = p;
            BlockState state = states.get(i);
            if (state.getBlock() instanceof LeavesBlock) state = state.setValue(LeavesBlock.PERSISTENT, true);
            if (level.getBlockState(to).canBeReplaced()) level.setBlock(to, state, 18);
        }
        level.playSound(null, base, net.minecraft.sounds.SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 0.5f);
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

    private static void fell(ServerLevel level, BlockPos base) {
        List<BlockPos> tree = TreeShape.find(level, base);
        if (tree.isEmpty()) return;
        lastFelled = level.getGameTime();
        int[] offsets = new int[tree.size() * 3];
        int[] states = new int[tree.size()];
        for (int i = 0; i < tree.size(); i++) {
            BlockPos p = tree.get(i);
            offsets[i * 3] = p.getX() - base.getX();
            offsets[i * 3 + 1] = p.getY() - base.getY();
            offsets[i * 3 + 2] = p.getZ() - base.getZ();
            states[i] = Block.getId(level.getBlockState(p));
        }
        for (BlockPos p : new ArrayList<>(tree)) level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        sweep(level, base, tree);
        FallenTree falling = new FallenTree(BetterWeather.FALLEN_TREE.get(), level);
        falling.setTree(offsets, states, Wind.server.headingAt(level.getGameTime()));
        falling.setPos(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
        level.addFreshEntity(falling);
        level.playSound(null, base, net.minecraft.sounds.SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR,
                net.minecraft.sounds.SoundSource.BLOCKS, 1.2f, 0.6f);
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
        Vec3 push = wind.direction(time).scale((speed - 35) * 0.0004);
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
