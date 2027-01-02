package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A clump of leaves and twigs torn off a tree. It tumbles downwind and breaks apart where it lands. */
public class FlyingLeaves extends Entity {
    private static final EntityDataAccessor<Integer> STATE =
            SynchedEntityData.defineId(FlyingLeaves.class, EntityDataSerializers.INT);

    public FlyingLeaves(EntityType<? extends FlyingLeaves> type, Level level) {
        super(type, level);
    }

    public void setState(BlockState state) {
        entityData.set(STATE, Block.getId(state));
    }

    public BlockState state() {
        return Block.stateById(entityData.get(STATE));
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && tickCount > 300) {
            discard();
            return;
        }
        Vec3 air = Wind.of(level()).perTick(level().getGameTime());
        Vec3 v = getDeltaMovement();
        double flutter = Math.sin((tickCount + getId() * 13) * 0.25);
        v = new Vec3(v.x + (air.x * 0.6 - v.x) * 0.05 + flutter * 0.012,
                Math.max(v.y - 0.018, -0.3 + flutter * 0.06),
                v.z + (air.z * 0.6 - v.z) * 0.05 - flutter * 0.012);
        setDeltaMovement(v);
        Vec3 from = position();
        Vec3 to = from.add(v);
        BlockHitResult hit = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
        BlockPos pos = hit.getBlockPos();
        if (hit.getType() == HitResult.Type.MISS || level().getBlockState(pos).getBlock() instanceof LeavesBlock) {
            setPos(to.x, to.y, to.z);
            return;
        }
        if (level() instanceof ServerLevel server) {
            Vec3 at = hit.getLocation();
            if (net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level().getBlockState(pos).getBlock())
                    .getPath().contains("glass")) {
                level().destroyBlock(pos, false);
            }
            server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state()), at.x, at.y + 0.1, at.z,
                    14, 0.25, 0.1, 0.25, 0.05);
            server.playSound(null, at.x, at.y, at.z, BetterWeather.BRANCH.get(), SoundSource.BLOCKS,
                    1.1f, 0.85f + random.nextFloat() * 0.3f);
            discard();
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(STATE, 0);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}
