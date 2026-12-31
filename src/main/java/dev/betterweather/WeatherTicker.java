package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Server side: wetness, filling holes and dropping hail. */
public final class WeatherTicker {
    private WeatherTicker() {}

    public static void tick(ServerLevel level) {
        WeatherData data = WeatherData.get(level.getServer());
        boolean raining = level.getLevelData().isRaining();
        if (data.raining != raining || level.getGameTime() % 40 == 0) {
            data.raining = raining;
            BetterWeather.sync(level.getServer());
        }
        if (data.kind != Kind.NORMAL && !raining) {
            data.set(Kind.NORMAL);
            BetterWeather.sync(level.getServer());
        }

        float before = data.wetness;
        if (raining && data.kind != Kind.HAIL) {
            float limit = data.kind == Kind.LIGHT ? 0.5f : 1f;
            if (data.wetness < limit) data.wetness = Math.min(limit, data.wetness + (data.kind == Kind.HEAVY ? 1f / 400 : 1f / 1200));
        } else {
            data.wetness = Math.max(0f, data.wetness - 1f / 3600);
        }
        if (before != data.wetness) {
            data.setDirty();
            if (level.getGameTime() % 20 == 0) BetterWeather.sync(level.getServer());
        }
        if (!raining) return;

        RandomSource random = level.random;
        float fillChance = data.kind == Kind.HEAVY ? 0.15f : data.kind == Kind.NORMAL ? 0.05f : 0f;
        for (ServerPlayer player : level.players()) {
            if (fillChance > 0) {
                for (int i = 0; i < 60; i++) {
                    int x = player.getBlockX() + random.nextInt(49) - 24;
                    int z = player.getBlockZ() + random.nextInt(49) - 24;
                    if (random.nextFloat() < fillChance) fill(level, new BlockPos(x, 0, z));
                }
            }
            if (data.kind == Kind.HAIL) {
                int count = Math.max(1, (12 - data.hailSize) / 3);
                for (int i = 0; i < count; i++) {
                    double x = player.getX() + random.nextInt(49) - 24 + random.nextDouble();
                    double z = player.getZ() + random.nextInt(49) - 24 + random.nextDouble();
                    int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
                    double y = Math.max(player.getY(), top) + 20 + random.nextInt(8);
                    HailStone stone = new HailStone(BetterWeather.HAIL.get(), level);
                    stone.setSize(data.hailSize);
                    stone.setPos(x, y, z);
                    stone.setDeltaMovement((random.nextDouble() - 0.5) * 0.15, -1.1, (random.nextDouble() - 0.5) * 0.15);
                    level.addFreshEntity(stone);
                }
            }
        }
    }

    private static void fill(ServerLevel level, BlockPos column) {
        if (!level.hasChunkAt(column)) return;
        BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, column);
        BlockState state = level.getBlockState(pos);
        if (!free(state) || level.getBiome(pos).value().getPrecipitationAt(pos) != Biome.Precipitation.RAIN) return;

        int max;
        if (isSingleHole(level, pos)) max = 8;
        else if (isFourHole(level, pos)) max = 4;
        else return;

        int current = state.is(BetterWeather.RAIN_WATER.get()) ? state.getValue(RainWaterBlock.LEVEL) : 0;
        if (current >= max) return;
        if (current + 1 >= 8) {
            level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
        } else {
            level.setBlock(pos, BetterWeather.RAIN_WATER.get().defaultBlockState().setValue(RainWaterBlock.LEVEL, current + 1), 3);
        }
    }

    private static boolean free(BlockState state) {
        return state.isAir() || state.is(BetterWeather.RAIN_WATER.get());
    }

    private static boolean wall(ServerLevel level, BlockPos pos, Direction face) {
        return level.getBlockState(pos).isFaceSturdy(level, pos, face);
    }

    private static boolean isSingleHole(ServerLevel level, BlockPos pos) {
        if (!wall(level, pos.below(), Direction.UP)) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!wall(level, pos.relative(d), d.getOpposite())) return false;
        }
        return true;
    }

    /** A 2x2 hole that contains pos: four free cells with a floor, walled all round. */
    private static boolean isFourHole(ServerLevel level, BlockPos pos) {
        for (int ox = -1; ox <= 0; ox++) {
            for (int oz = -1; oz <= 0; oz++) {
                if (square(level, pos.offset(ox, 0, oz))) return true;
            }
        }
        return false;
    }

    private static boolean square(ServerLevel level, BlockPos corner) {
        for (int x = 0; x < 2; x++) {
            for (int z = 0; z < 2; z++) {
                BlockPos cell = corner.offset(x, 0, z);
                if (!free(level.getBlockState(cell)) || !wall(level, cell.below(), Direction.UP)) return false;
            }
        }
        for (int i = 0; i < 2; i++) {
            if (!wall(level, corner.offset(-1, 0, i), Direction.EAST)) return false;
            if (!wall(level, corner.offset(2, 0, i), Direction.WEST)) return false;
            if (!wall(level, corner.offset(i, 0, -1), Direction.SOUTH)) return false;
            if (!wall(level, corner.offset(i, 0, 2), Direction.NORTH)) return false;
        }
        return true;
    }
}
