package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds things the wind treats as trees: log trunks, fence or wall posts carrying leaves,
 * and free-standing pillars of 2 to 6 leaf blocks. Leaves may be natural or hand placed.
 */
public final class TreeShape {
    private TreeShape() {}

    private static final int MAX_LOGS = 64;
    private static final int MAX_BLOCKS = 400;

    public enum Trunk { LOG, POST, LEAVES }

    public static Trunk type(BlockState state) {
        if (state.is(BlockTags.LOGS)) return Trunk.LOG;
        if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)) return Trunk.POST;
        return state.getBlock() instanceof LeavesBlock ? Trunk.LEAVES : null;
    }

    public static boolean isBase(BlockGetter level, BlockPos pos) {
        Trunk type = type(level.getBlockState(pos));
        if (type == null) return false;
        BlockState below = level.getBlockState(pos.below());
        if (type(below) == type) return false;
        return type == Trunk.LOG || below.isFaceSturdy(level, pos.below(), Direction.UP);
    }

    public static boolean inWater(BlockGetter level, BlockPos pos) {
        if (level.getFluidState(pos).is(FluidTags.WATER)) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(side)).is(FluidTags.WATER)) return true;
        }
        return false;
    }

    /** Everything belonging to the tree standing on this base, or an empty list if it is not one. */
    public static List<BlockPos> find(BlockGetter level, BlockPos base) {
        Trunk type = type(level.getBlockState(base));
        if (type == null) return List.of();
        List<BlockPos> trunk = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        trunk.add(base.immutable());
        seen.add(base.immutable());

        if (type == Trunk.LOG) {
            for (int i = 0; i < trunk.size() && trunk.size() < MAX_LOGS; i++) {
                BlockPos from = trunk.get(i);
                for (BlockPos next : BlockPos.betweenClosed(from.offset(-1, 0, -1), from.offset(1, 1, 1))) {
                    if (!seen.contains(next) && level.getBlockState(next).is(BlockTags.LOGS)) {
                        BlockPos found = next.immutable();
                        seen.add(found);
                        trunk.add(found);
                    }
                }
            }
            // a wide foot or long sideways runs of logs is a building, not a tree
            int foot = 0;
            for (BlockPos p : trunk) {
                if (p.getY() == base.getY()) foot++;
                if (Math.abs(p.getX() - base.getX()) > 5 || Math.abs(p.getZ() - base.getZ()) > 5) return List.of();
            }
            if (foot > 4) return List.of();
        } else {
            // posts and leaf pillars are followed straight up only, so fence lines and hedges stay
            BlockPos up = base.above();
            while (trunk.size() <= 8 && type(level.getBlockState(up)) == type) {
                trunk.add(up);
                seen.add(up);
                up = up.above();
            }
            if (type == Trunk.LEAVES) {
                if (trunk.size() < 2 || trunk.size() > 6) return List.of();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (level.getBlockState(base.relative(side)).getBlock() instanceof LeavesBlock) return List.of();
                }
            }
        }

        List<BlockPos> all = new ArrayList<>(trunk);
        List<BlockPos> edge = trunk;
        int steps = type == Trunk.LOG ? 4 : type == Trunk.POST ? 3 : 2;
        for (int step = 0; step < steps; step++) {
            List<BlockPos> grown = new ArrayList<>();
            for (BlockPos from : edge) {
                for (Direction side : Direction.values()) {
                    BlockPos next = from.relative(side);
                    if (next.getY() <= base.getY() || all.size() >= MAX_BLOCKS || !seen.add(next)) continue;
                    if (level.getBlockState(next).getBlock() instanceof LeavesBlock) {
                        grown.add(next);
                        all.add(next);
                    }
                }
            }
            edge = grown;
        }
        int leaves = all.size() - trunk.size();
        if (type == Trunk.LOG && leaves < 3) return List.of();
        if (type == Trunk.POST && leaves < 1) return List.of();
        return all;
    }
}
