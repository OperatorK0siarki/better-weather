package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;

/** A tree blown over. It tips downwind, then lies there as logs. */
public class FallenTree extends Entity implements IEntityWithComplexSpawn {
    public static final int FALL_TIME = 55;
    private int[] offsets = new int[0];
    private int[] states = new int[0];
    private float heading;

    public FallenTree(EntityType<? extends FallenTree> type, Level level) {
        super(type, level);
        noCulling = true;
    }

    public void setTree(int[] offsets, int[] states, float heading) {
        this.offsets = offsets;
        this.states = states;
        this.heading = heading;
    }

    public int[] offsets() { return offsets; }
    public int[] states() { return states; }
    public float heading() { return heading; }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        if (tickCount == FALL_TIME - 10) {
            level().playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.GENERIC_BIG_FALL,
                    net.minecraft.sounds.SoundSource.BLOCKS, 2f, 0.5f);
            level().playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.AZALEA_LEAVES_BREAK,
                    net.minecraft.sounds.SoundSource.BLOCKS, 2f, 0.7f);
        }
        if (tickCount < FALL_TIME) return;
        lie((ServerLevel) level());
        discard();
    }

    private void lie(ServerLevel level) {
        double r = Math.toRadians(heading);
        double dx = Math.sin(r), dz = -Math.cos(r);
        Direction.Axis axis = Math.abs(dx) > Math.abs(dz) ? Direction.Axis.X : Direction.Axis.Z;
        for (int i = 0; i < states.length; i++) {
            BlockState state = Block.stateById(states[i]);
            double height = offsets[i * 3 + 1] + 1;
            BlockPos pos = BlockPos.containing(getX() + offsets[i * 3] + dx * height, getY() + 1,
                    getZ() + offsets[i * 3 + 2] + dz * height);
            if (state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock) {
                if (i % 4 == 0) {
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                            pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 6, 0.5, 0.5, 0.5, 0.05);
                }
                continue;
            }
            for (int k = 0; k < 6 && level.getBlockState(pos.below()).canBeReplaced(); k++) pos = pos.below();
            for (int k = 0; k < 4 && !level.getBlockState(pos).canBeReplaced(); k++) pos = pos.above();
            if (level.getBlockState(pos).canBeReplaced()) {
                BlockState laid = state.hasProperty(RotatedPillarBlock.AXIS)
                        ? state.setValue(RotatedPillarBlock.AXIS, axis) : state;
                level.setBlockAndUpdate(pos, laid);
            } else {
                Block.popResource(level, pos, new ItemStack(state.getBlock()));
            }
        }
    }

    @Override
    public void writeSpawnData(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarIntArray(offsets);
        buffer.writeVarIntArray(states);
        buffer.writeFloat(heading);
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf buffer) {
        offsets = buffer.readVarIntArray();
        states = buffer.readVarIntArray();
        heading = buffer.readFloat();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        setTree(tag.getIntArray("offsets"), tag.getIntArray("states"), tag.getFloat("heading"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putIntArray("offsets", offsets);
        tag.putIntArray("states", states);
        tag.putFloat("heading", heading);
    }
}
