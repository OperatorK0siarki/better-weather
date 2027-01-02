package dev.betterweather;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;

/** Wind pressure on physically assembled structures. Only loaded when Sable is installed. */
final class WindSable {
    static void register() {
        SableEventPlatform.INSTANCE.onPhysicsTick(WindSable::physicsTick);
    }

    /** Turns loose blocks into a physics structure; the wind then carries it like any other. */
    static void assemble(ServerLevel level, java.util.List<net.minecraft.core.BlockPos> blocks) {
        net.minecraft.core.BlockPos low = blocks.get(0), high = blocks.get(blocks.size() - 1);
        BoundingBox3i bounds = new BoundingBox3i(low.getX() - 1, low.getY() - 1, low.getZ() - 1,
                high.getX() + 1, high.getY() + 1, high.getZ() + 1);
        SubLevelAssemblyHelper.assembleBlocks(level, low, blocks, bounds);
    }

    /** True for a position inside a physics structure's own storage. */
    static boolean inStructure(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return Sable.HELPER.getContaining(level, pos) != null;
    }

    private static void physicsTick(SubLevelPhysicsSystem physics, double timeStep) {
        ServerLevel level = physics.getLevel();
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        long time = level.getGameTime();
        Wind wind = Wind.server;
        double speed = Math.min(wind.speedAt(time) / 3.6, 100); // metres per second
        if (speed < 6) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        Vec3 direction = wind.direction(time);

        for (SubLevel each : container.getAllSubLevels()) {
            if (!(each instanceof ServerSubLevel structure) || structure.isRemoved()) continue;
            Vector3dc com = structure.getMassTracker().getCenterOfMass();
            if (com == null) continue;
            Vec3 centre = new Vec3(com.x(), com.y(), com.z());
            Vec3 world = structure.logicalPose().transformPosition(centre);
            if (!level.canSeeSky(net.minecraft.core.BlockPos.containing(world).above(2))) continue;

            BoundingBox3ic box = structure.getPlot().getBoundingBox();
            double area = (box.maxY() - box.minY() + 1)
                    * (Math.abs(direction.x) * (box.maxZ() - box.minZ() + 1)
                    + Math.abs(direction.z) * (box.maxX() - box.minX() + 1));
            // at derecho strength one square metre gets most of one block's weight
            Vec3 impulse = direction.scale(0.0046 * speed * speed * Math.min(area, 200) * timeStep);
            RigidBodyHandle handle = physics.getPhysicsHandle(structure);
            handle.applyImpulseAtPoint(centre.add(0, 0.3, 0), structure.logicalPose().transformNormalInverse(impulse));
        }
    }
}
