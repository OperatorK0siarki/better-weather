package dev.betterweather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** An ice cube that falls, bounces, rolls and comes to rest. */
public class HailStone extends Entity {
    private static final EntityDataAccessor<Integer> SIZE =
            SynchedEntityData.defineId(HailStone.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> EDGE =
            SynchedEntityData.defineId(HailStone.class, EntityDataSerializers.FLOAT);
    private int rest;
    private int bounces;
    private float spin, previousSpin;

    public HailStone(EntityType<? extends HailStone> type, Level level) {
        super(type, level);
    }

    public void setSize(int size) {
        entityData.set(SIZE, size);
        // size 1 is 0.5, 0.75 or 1 pixel; bigger sizes vary a little around their own size
        float pixels = size <= 1
                ? 0.5f + 0.25f * random.nextInt(3)
                : (1f + (size - 1) * 1.1f) * (0.8f + random.nextFloat() * 0.4f);
        entityData.set(EDGE, pixels / 16f);
    }

    public int size() {
        return entityData.get(SIZE);
    }

    public float edge() {
        return entityData.get(EDGE);
    }

    public boolean resting() {
        return rest > 0;
    }

    public float spin(float partialTick) {
        return Mth.lerp(partialTick, previousSpin, spin);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SIZE, 3);
        builder.define(EDGE, 0.2f);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}

    private BlockHitResult trace(Vec3 from, Vec3 to) {
        return level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && (tickCount > 300 || rest > 30)) {
            discard();
            return;
        }
        previousSpin = spin;
        BlockPos here = blockPosition();
        FluidState water = level().getFluidState(here);
        if (!water.isEmpty() && getY() <= here.getY() + water.getHeight(level(), here) + 0.02) {
            swim(here, water);
            return;
        }
        if (rest > 0) {
            rest++;
            // the block under it may have gone
            if (trace(position(), position().add(0, -0.1, 0)).getType() != HitResult.Type.MISS) return;
            rest = 0;
        }

        Vec3 v = getDeltaMovement();
        v = new Vec3(v.x, Math.max(v.y - 0.04, -1.6), v.z);
        if (bounces == 0) {
            Vec3 air = Wind.of(level()).perTick(level().getGameTime());
            v = v.add((air.x * 0.5 - v.x) * 0.03, 0, (air.z * 0.5 - v.z) * 0.03);
        }
        spin += bounces == 0 ? 0.45f : (float) Math.min(1.2, v.horizontalDistance() / Math.max(0.03, edge()));
        Vec3 from = position();
        Vec3 to = from.add(v);
        BlockHitResult hit = trace(from, to);
        if (hit.getType() == HitResult.Type.MISS) {
            setDeltaMovement(v);
            setPos(to.x, to.y, to.z);
            return;
        }

        BlockPos pos = hit.getBlockPos();
        BlockState state = level().getBlockState(pos);
        Direction face = hit.getDirection();
        double impact = face.getAxis().isVertical() ? Math.abs(v.y) : v.horizontalDistance();
        Vec3 at = hit.getLocation().add(face.getStepX() * 0.003, face.getStepY() * 0.003, face.getStepZ() * 0.003);

        if (!state.getFluidState().isEmpty()) {
            // splash, dip under and float; currents (including the Water Current mod) then carry it
            setPos(at.x, at.y - 0.08, at.z);
            setDeltaMovement(v.x * 0.3, v.y * 0.12, v.z * 0.3);
            if (level().isClientSide) {
                for (int i = 0; i < 3 + size(); i++) level().addParticle(ParticleTypes.SPLASH, at.x, at.y + 0.1, at.z, 0, 0, 0);
            } else {
                sound(SoundEvents.GENERIC_SPLASH, 0.04f + size() * 0.03f);
            }
            return;
        }

        boolean glass = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().contains("glass");
        if (!level().isClientSide && impact > 0.4 && breakBlock(pos, state, glass)) {
            discard();
            return;
        }

        // seeded by the entity id, so the client and the server bounce it the same way
        RandomSource chance = RandomSource.create(getId() * 341873128712L + bounces * 132897987541L);
        boolean onTop = face == Direction.UP;
        if (impact > 0.25) {
            bounces++;
            if (!level().isClientSide) sound(glass ? SoundEvents.GLASS_HIT : SoundEvents.STONE_HIT, 0.25f + size() * 0.07f);
        }

        if (onTop && impact > 0.25 && bounces <= 2 && chance.nextFloat() < 0.55f) {
            double kick = 0.02 + chance.nextDouble() * 0.05;
            double angle = chance.nextDouble() * Math.PI * 2;
            v = new Vec3(v.x * 0.5 + Math.cos(angle) * kick, impact * (0.08 + chance.nextDouble() * 0.1),
                    v.z * 0.5 + Math.sin(angle) * kick);
            setPos(at.x, at.y, at.z);
        } else if (onTop) {
            double x = v.x * 0.84, z = v.z * 0.84;
            if (impact > 0.25 && chance.nextBoolean()) {
                double angle = chance.nextDouble() * Math.PI * 2;
                x += Math.cos(angle) * 0.06;
                z += Math.sin(angle) * 0.06;
            }
            v = new Vec3(x, 0, z);
            setPos(at.x, at.y, at.z);
            Vec3 along = at.add(x, 0, z);
            if (trace(at, along).getType() == HitResult.Type.MISS) setPos(along.x, along.y, along.z);
            else v = new Vec3(-x * 0.3, 0, -z * 0.3);
            if (v.horizontalDistance() < 0.015) {
                v = Vec3.ZERO;
                rest = 1;
            }
        } else {
            Direction.Axis axis = face.getAxis();
            v = new Vec3(axis == Direction.Axis.X ? -v.x * 0.35 : v.x * 0.7,
                    axis == Direction.Axis.Y ? 0 : v.y,
                    axis == Direction.Axis.Z ? -v.z * 0.35 : v.z * 0.7);
            setPos(at.x, at.y, at.z);
        }
        setDeltaMovement(v);
    }

    private void swim(BlockPos here, FluidState water) {
        double surface = here.getY() + water.getHeight(level(), here);
        if (!level().getFluidState(here.above()).isEmpty()) surface = here.getY() + 1.5;
        double target = surface - Math.max(0.04, edge() * 0.6);
        Vec3 flow = water.getFlow(level(), here).scale(0.015);
        Vec3 v = getDeltaMovement();
        v = new Vec3(v.x * 0.9 + flow.x, (v.y + Mth.clamp((target - getY()) * 0.08, -0.04, 0.04)) * 0.7, v.z * 0.9 + flow.z);
        setDeltaMovement(v);
        setPos(getX() + v.x, getY() + v.y, getZ() + v.z);
        spin += 0.02f;
    }

    private boolean breakBlock(BlockPos pos, BlockState state, boolean glass) {
        if (glass) {
            if (random.nextFloat() >= Math.max(0.01f, size() * size() / 100f)) return false;
            level().destroyBlock(pos, false);
            return true;
        }
        Block broken = state.is(Blocks.REDSTONE_LAMP) ? BetterWeather.BROKEN_REDSTONE_LAMP.get()
                : state.is(Blocks.SEA_LANTERN) ? BetterWeather.BROKEN_SEA_LANTERN.get() : null;
        if (broken == null || size() < 6 || random.nextFloat() >= (size() - 5) / 6f) return false;
        level().setBlockAndUpdate(pos, broken.defaultBlockState());
        level().playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.2f, 0.8f + random.nextFloat() * 0.2f);
        return true;
    }

    private void sound(SoundEvent event, float volume) {
        level().playSound(null, getX(), getY(), getZ(), event, SoundSource.WEATHER, volume, 1.7f - size() * 0.09f);
    }
}
