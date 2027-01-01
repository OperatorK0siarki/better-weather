package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;

/**
 * A tree under strain, from the first creak on. It jerks over in up to three steps, then either
 * snaps and falls, or stays leaning and turns back into blocks. It stands on its stump.
 */
public class FallenTree extends Entity implements IEntityWithComplexSpawn {
    public static final int FALL_TIME = 50;
    /** Block positions relative to the break point (x, y, z triples) and their block state ids. */
    private int[] offsets = new int[0];
    private int[] states = new int[0];
    private float heading;
    /** When each creak happens, and the lean in degrees it leaves the tree at. */
    private int[] creaks = new int[0];
    private int[] angles = new int[0];
    /** Tick the trunk snaps, or -1 if this tree only leans. */
    private int fallAt = -1;
    private int startAge;

    public FallenTree(EntityType<? extends FallenTree> type, Level level) {
        super(type, level);
        noCulling = true;
    }

    public void setTree(int[] offsets, int[] states, float heading, int[] creaks, int[] angles, int fallAt) {
        this.offsets = offsets;
        this.states = states;
        this.heading = heading;
        this.creaks = creaks;
        this.angles = angles;
        this.fallAt = fallAt;
    }

    public int[] offsets() { return offsets; }
    public int[] states() { return states; }
    public float heading() { return heading; }

    /** Lean from upright, in degrees, as drawn. */
    public float lean(float partialTick) {
        float age = tickCount + startAge + partialTick;
        float lean = 0;
        for (int i = 0; i < creaks.length; i++) {
            float since = age - creaks[i];
            if (since < 0) break;
            float step = Math.min(1f, since / 7f);
            lean = Mth.lerp(step * step * (3 - 2 * step), lean, angles[i])
                    + Mth.sin(since * 0.9f) * (float) Math.exp(-since / 9f) * 1.8f; // the jolt
        }
        if (lean > 0) lean += Mth.sin(age * 0.11f) * 0.7f;
        if (fallAt >= 0 && age > fallAt) {
            float t = Math.min(1f, (age - fallAt) / FALL_TIME);
            float swing = Math.min(1f, t / 0.82f);
            lean = Mth.lerp((float) Math.pow(swing, 2.2), lean, 90f);
            if (t > 0.82f) lean -= Mth.sin((t - 0.82f) / 0.18f * Mth.PI) * 5f;
        }
        return lean;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        int age = tickCount + startAge;
        for (int creak : creaks) {
            if (age == creak) {
                sound(level, BetterWeather.CREAK.get(), 2.2f, 0.85f + random.nextFloat() * 0.3f);
                splinters(level, 14);
            }
        }
        if (fallAt < 0) {
            if (age >= (creaks.length == 0 ? 20 : creaks[creaks.length - 1] + 40)) settle(level);
            return;
        }
        // the wind can die before the trunk gives way
        if (age == fallAt - 1 && Wind.server.speedAt(level.getGameTime()) < 40) {
            settle(level);
        } else if (age == fallAt) {
            sound(level, BetterWeather.SNAP.get(), 3f, 0.9f + random.nextFloat() * 0.2f);
            splinters(level, 70);
        } else if (age == fallAt + FALL_TIME - 9) {
            sound(level, SoundEvents.GENERIC_BIG_FALL, 2f, 0.5f);
            sound(level, BetterWeather.BRANCH.get(), 3f, 0.6f);
        } else if (age >= fallAt + FALL_TIME) {
            lie(level);
            discard();
        }
    }

    private void sound(ServerLevel level, SoundEvent event, float volume, float pitch) {
        level.playSound(null, getX(), getY(), getZ(), event, SoundSource.BLOCKS, volume, pitch);
    }

    /** Wood bursting from the point where the trunk is breaking. */
    private void splinters(ServerLevel level, int amount) {
        double r = Math.toRadians(heading);
        double x = getX() + Math.sin(r) * 0.4, z = getZ() - Math.cos(r) * 0.4, y = getY() + 0.1;
        BlockState bark = states.length > 0 ? Block.stateById(states[0]) : Blocks.OAK_LOG.defaultBlockState();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, bark), x, y, z, amount, 0.25, 0.15, 0.25, 0.15);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STRIPPED_OAK_LOG.defaultBlockState()),
                x, y, z, amount, 0.2, 0.1, 0.2, 0.2);
        level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.STICK)),
                x, y, z, amount / 3, 0.2, 0.15, 0.2, 0.18);
    }

    private BlockPos home(int i) {
        return BlockPos.containing(getX() + offsets[i * 3], getY() + offsets[i * 3 + 1] + 0.1, getZ() + offsets[i * 3 + 2]);
    }

    /** Back into blocks, leaning by the last angle. */
    private void settle(ServerLevel level) {
        double r = Math.toRadians(heading);
        double slope = Math.tan(Math.toRadians(angles.length > 0 ? angles[angles.length - 1] : 0));
        for (int i = 0; i < states.length; i++) {
            BlockState state = Block.stateById(states[i]);
            if (state.getBlock() instanceof LeavesBlock) state = state.setValue(LeavesBlock.PERSISTENT, true);
            double shift = (offsets[i * 3 + 1] + 1) * slope;
            BlockPos pos = home(i).offset((int) Math.round(Math.sin(r) * shift), 0, (int) Math.round(-Math.cos(r) * shift));
            if (!level.getBlockState(pos).canBeReplaced()) pos = home(i);
            // 2 = tell clients, 16 = no neighbour updates, so nothing decays or pops off
            if (level.getBlockState(pos).canBeReplaced()) level.setBlock(pos, state, 18);
            else if (!(state.getBlock() instanceof LeavesBlock)) Block.popResource(level, pos, new ItemStack(state.getBlock()));
        }
        discard();
    }

    private void lie(ServerLevel level) {
        double r = Math.toRadians(heading);
        double dx = Math.sin(r), dz = -Math.cos(r);
        Direction.Axis axis = Math.abs(dx) > Math.abs(dz) ? Direction.Axis.X : Direction.Axis.Z;
        for (int i = 0; i < states.length; i++) {
            BlockState state = Block.stateById(states[i]);
            double height = offsets[i * 3 + 1] + 1;
            BlockPos pos = BlockPos.containing(getX() + offsets[i * 3] + dx * height, getY(),
                    getZ() + offsets[i * 3 + 2] + dz * height);
            if (state.getBlock() instanceof LeavesBlock) {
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
        buffer.writeVarIntArray(creaks);
        buffer.writeVarIntArray(angles);
        buffer.writeInt(fallAt);
        buffer.writeInt(startAge + tickCount);
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf buffer) {
        offsets = buffer.readVarIntArray();
        states = buffer.readVarIntArray();
        heading = buffer.readFloat();
        creaks = buffer.readVarIntArray();
        angles = buffer.readVarIntArray();
        fallAt = buffer.readInt();
        startAge = buffer.readInt();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        setTree(tag.getIntArray("offsets"), tag.getIntArray("states"), tag.getFloat("heading"),
                tag.getIntArray("creaks"), tag.getIntArray("angles"), tag.getInt("fallAt"));
        startAge = tag.getInt("age");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putIntArray("offsets", offsets);
        tag.putIntArray("states", states);
        tag.putFloat("heading", heading);
        tag.putIntArray("creaks", creaks);
        tag.putIntArray("angles", angles);
        tag.putInt("fallAt", fallAt);
        tag.putInt("age", startAge + tickCount);
    }
}
