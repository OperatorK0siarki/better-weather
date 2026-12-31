package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class HailStone extends Entity {
    private static final EntityDataAccessor<Integer> SIZE =
            SynchedEntityData.defineId(HailStone.class, EntityDataSerializers.INT);
    private int landed;

    public HailStone(EntityType<? extends HailStone> type, Level level) {
        super(type, level);
    }

    public void setSize(int size) {
        entityData.set(SIZE, size);
    }

    public int size() {
        return entityData.get(SIZE);
    }

    /** Edge length of the ice cube in blocks. */
    public float edge() {
        return 0.08f + size() * 0.06f;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SIZE, 3);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && (tickCount > 300 || landed > 60)) {
            discard();
            return;
        }
        if (landed > 0) {
            landed++;
            return;
        }
        Vec3 from = position();
        Vec3 to = from.add(getDeltaMovement());
        BlockHitResult hit = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
        if (hit.getType() == HitResult.Type.MISS) {
            setPos(to.x, to.y, to.z);
            return;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState state = level().getBlockState(pos);
        boolean water = !state.getFluidState().isEmpty();
        boolean glass = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().contains("glass");

        if (glass) {
            float chance = Math.max(0.01f, size() * size() / 100f);
            if (!level().isClientSide && random.nextFloat() < chance) {
                level().destroyBlock(pos, false);
                discard();
                return;
            }
        }
        setPos(hit.getLocation().x, hit.getLocation().y, hit.getLocation().z);
        landed = 1;
        if (level().isClientSide) {
            if (water) {
                for (int i = 0; i < 4 + size(); i++) level().addParticle(ParticleTypes.SPLASH, getX(), getY() + 0.1, getZ(), 0, 0, 0);
            }
            return;
        }
        SoundEvent sound = water ? SoundEvents.GENERIC_SPLASH : glass ? SoundEvents.GLASS_HIT : SoundEvents.STONE_HIT;
        level().playSound(null, getX(), getY(), getZ(), sound, SoundSource.WEATHER,
                (water ? 0.1f : 0.35f) + size() * 0.07f, 1.7f - size() * 0.09f);
        if (water) discard();
    }
}
