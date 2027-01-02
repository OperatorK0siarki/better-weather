package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds things the wind treats as trees: trunks and branches made of any mix of logs, fences
 * and walls that carry leaves, and small free-standing bushes of leaf blocks.
 */
public final class TreeShape {
    private TreeShape() {}

    private static final int MAX_WOOD = 80;
    private static final int MAX_BLOCKS = 600;

    public enum Trunk { LOG, POST, LEAVES }

    public static Trunk type(BlockState state) {
        if (state.is(BlockTags.LOGS)) return Trunk.LOG;
        if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)) return Trunk.POST;
        return state.getBlock() instanceof LeavesBlock ? Trunk.LEAVES : null;
    }

    public static boolean wood(Trunk type) {
        return type == Trunk.LOG || type == Trunk.POST;
    }

    /** A trunk or bush block resting on the ground. */
    public static boolean isBase(BlockGetter level, BlockPos pos) {
        Trunk type = type(level.getBlockState(pos));
        if (type == null) return false;
        BlockState below = level.getBlockState(pos.below());
        Trunk under = type(below);
        if (wood(under) || (type == Trunk.LEAVES && under == Trunk.LEAVES)) return false;
        return below.isFaceSturdy(level, pos.below(), Direction.UP);
    }

    public static boolean inWater(BlockGetter level, BlockPos pos) {
        if (level.getFluidState(pos).is(FluidTags.WATER)) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(side)).is(FluidTags.WATER)) return true;
        }
        return false;
    }

    /** Everything belonging to the tree or bush on this base, or an empty list if it is neither. */
    public static List<BlockPos> find(BlockGetter level, BlockPos base) {
        Trunk type = type(level.getBlockState(base));
        if (type == null) return List.of();
        return wood(type) ? tree(level, base.immutable()) : bush(level, base.immutable());
    }

    private static List<BlockPos> tree(BlockGetter level, BlockPos base) {
        List<BlockPos> trunk = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        trunk.add(base);
        seen.add(base);
        for (int i = 0; i < trunk.size(); i++) {
            BlockPos from = trunk.get(i);
            for (BlockPos next : BlockPos.betweenClosed(from.offset(-1, 0, -1), from.offset(1, 1, 1))) {
                if (seen.contains(next) || !wood(type(level.getBlockState(next)))) continue;
                int dx = Math.abs(next.getX() - base.getX()), dz = Math.abs(next.getZ() - base.getZ());
                int dy = next.getY() - base.getY();
                if (dx > 4 || dz > 4 || dy > 20) continue;
                // sideways near the ground only around the foot, so fence lines are not swallowed
                if (next.getY() == from.getY() && dy < 2 && (dx > 1 || dz > 1)) continue;
                BlockPos found = next.immutable();
                seen.add(found);
                trunk.add(found);
                if (trunk.size() >= MAX_WOOD) return List.of(); // that is a building
            }
        }

        List<BlockPos> all = new ArrayList<>(trunk);
        List<BlockPos> edge = trunk;
        int leaves = 0;
        for (int step = 0; step < 5; step++) {
            List<BlockPos> grown = new ArrayList<>();
            for (BlockPos from : edge) {
                for (Direction side : Direction.values()) {
                    BlockPos next = from.relative(side);
                    if (next.getY() < base.getY() || all.size() >= MAX_BLOCKS || seen.contains(next)) continue;
                    if (Math.abs(next.getX() - base.getX()) > 5 || Math.abs(next.getZ() - base.getZ()) > 5) continue;
                    if (!(level.getBlockState(next).getBlock() instanceof LeavesBlock) || touchesOther(level, next, seen)) continue;
                    seen.add(next);
                    grown.add(next);
                    all.add(next);
                    leaves++;
                }
            }
            edge = grown;
        }
        int needed = trunk.size() <= 3 ? 1 : Math.max(3, trunk.size() / 2);
        if (leaves < needed) return List.of();

        // stairs and slabs built onto the trunk, and things sitting on the leaves, go with it
        List<BlockPos> extra = new ArrayList<>();
        for (BlockPos p : all) {
            if (wood(type(level.getBlockState(p)))) {
                for (Direction side : Direction.values()) {
                    BlockPos next = p.relative(side);
                    var block = level.getBlockState(next).getBlock();
                    if (next.getY() > base.getY() && (block instanceof StairBlock || block instanceof SlabBlock)
                            && seen.add(next)) extra.add(next);
                }
            } else {
                BlockPos next = p.above();
                var block = level.getBlockState(next).getBlock();
                if ((block instanceof SeaPickleBlock || block instanceof CactusBlock || block instanceof BambooStalkBlock
                        || block instanceof BushBlock) && seen.add(next)) extra.add(next);
            }
        }
        all.addAll(extra);
        return all;
    }

    private static boolean touchesOther(BlockGetter level, BlockPos leaf, Set<BlockPos> mine) {
        for (Direction side : Direction.values()) {
            BlockPos next = leaf.relative(side);
            if (!mine.contains(next) && wood(type(level.getBlockState(next)))) return true;
        }
        return false;
    }

    /** A small clump of leaves standing on its own; hedges and big masses are left alone. */
    private static List<BlockPos> bush(BlockGetter level, BlockPos base) {
        List<BlockPos> all = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        all.add(base);
        seen.add(base);
        int height = 0;
        for (int i = 0; i < all.size(); i++) {
            for (Direction side : Direction.values()) {
                BlockPos next = all.get(i).relative(side);
                Trunk type = type(level.getBlockState(next));
                if (wood(type)) return List.of(); // part of a tree
                if (type != Trunk.LEAVES || next.getY() < base.getY() || !seen.add(next)) continue;
                if (Math.abs(next.getX() - base.getX()) > 2 || Math.abs(next.getZ() - base.getZ()) > 2
                        || next.getY() - base.getY() > 5 || all.size() >= 40) return List.of();
                height = Math.max(height, next.getY() - base.getY());
                all.add(next);
            }
        }
        return height >= 1 ? all : List.of();
    }
}
