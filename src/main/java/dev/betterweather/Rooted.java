package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;

public final class Rooted {
    private Rooted() {}

    public static boolean carried(LevelReader level, BlockPos pos) {
        return level instanceof Level world && net.neoforged.fml.ModList.get().isLoaded("sable")
                && WindSable.inStructure(world, pos);
    }
}
