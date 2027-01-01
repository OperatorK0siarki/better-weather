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
        if (speed < 90 || level.getGameTime() - lastFelled < 8) return;
        float chance = (speed - 90) / 100f;
        if (random.nextFloat() >= chance * chance * 0.15f) return;
        if (!(state.getBlock() instanceof LeavesBlock) && !state.is(BlockTags.LOGS)) return;

        // go down through the crown to the foot of the trunk
        BlockPos at = pos;
        for (int i = 0; i < 16 && !level.getBlockState(at).is(BlockTags.LOGS); i++) at = at.below();
        if (!level.getBlockState(at).is(BlockTags.LOGS)) return;
        while (level.getBlockState(at.below()).is(BlockTags.LOGS)) at = at.below();
        fell(level, at);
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
                    || e instanceof FallenTree || e instanceof LightningBolt
                    || e.isRemoved() || e.isPassenger() || e.noPhysics) continue;
            if (wind.exposed(level, e.position(), time)) e.setDeltaMovement(e.getDeltaMovement().add(push));
        }
    }
}
