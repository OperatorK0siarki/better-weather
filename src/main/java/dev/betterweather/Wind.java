package dev.betterweather;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The wind, worked out from the game time so server and client agree without constant messages.
 * heading is the compass direction it blows towards: 0 = north, 90 = east.
 */
public record Wind(int mode, float speed, float heading, long start) {
    public static final int STEADY = 0, DERECHO = 1, HURRICANE = 2;
    public static final Wind CALM = new Wind(STEADY, 0, 0, 0);
    public static volatile Wind server = CALM;
    public static volatile Wind client = CALM;

    public static Wind of(Level level) {
        return level.isClientSide ? client : server;
    }

    /** Seconds from the derecho command until its front reaches you. */
    public static final int ARRIVE = 45;
    /** How fast the shelf cloud closes in, in blocks per second. */
    public static final double FRONT_SPEED = 6;

    /** Blocks the derecho front still has to travel; negative once it has passed. */
    public double frontDistance(double time) {
        return (ARRIVE - (time - start) / 20.0) * FRONT_SPEED;
    }

    private static double ramp(double age, double from, double to, double a, double b) {
        return a + (b - a) * Math.max(0, Math.min(1, (age - from) / (to - from)));
    }

    /** km/h at this moment, gusts included. */
    public float speedAt(long time) {
        double age = (time - start) / 20.0;
        double gust = 1 + 0.12 * Math.sin(time * 0.047) + 0.08 * Math.sin(time * 0.131 + 2);
        double base;
        if (mode == DERECHO) {
            // uneasy calm, then a wall of straight wind that hits within seconds
            if (age < ARRIVE - 1) base = ramp(age, 30, ARRIVE - 1, 10, 22);
            else if (age < 175) base = ramp(age, ARRIVE - 1, ARRIVE + 2, 22, 150);
            else base = ramp(age, 175, 235, 150, 0);
            if (age > ARRIVE + 2 && age < 175) gust += 0.15 * Math.max(0, Math.sin(time * 0.021));
        } else if (mode == HURRICANE) {
            // builds up, front eye wall, calm eye, back eye wall from the other side, dies down
            if (age < 180) base = ramp(age, 0, 60, 30, 185);
            else if (age < 230) base = ramp(age, 180, 200, 185, 6);
            else if (age < 360) base = ramp(age, 230, 245, 6, 185);
            else base = ramp(age, 360, 420, 185, 0);
        } else {
            base = speed * Math.max(0, Math.min(1, age / 5));
        }
        return (float) Math.max(0, base * gust);
    }

    public float headingAt(long time) {
        if (mode != HURRICANE) return heading + (float) Math.sin(time * 0.009) * 6;
        double age = (time - start) / 20.0;
        return (float) (heading + Math.min(age, 215) * 0.15 + (age > 215 ? 180 : 0) + Math.sin(time * 0.013) * 12);
    }

    public Vec3 direction(long time) {
        double r = Math.toRadians(headingAt(time));
        return new Vec3(Math.sin(r), 0, -Math.cos(r));
    }

    /** How far the air travels in one tick, in blocks. */
    public Vec3 perTick(long time) {
        // drawn and flung things top out at 250 km/h, or they would jump several blocks at once
        return direction(time).scale(Math.min(speedAt(time), 250) / 3.6 / 20);
    }

    /** False indoors and close behind a wall. */
    public boolean exposed(Level level, Vec3 at, long time) {
        net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(at.x, at.y + 0.5, at.z);
        if (!level.canSeeSky(pos)) return false;
        Vec3 d = direction(time);
        for (int i = 1; i <= 4; i++) {
            var upwind = net.minecraft.core.BlockPos.containing(at.x - d.x * i, at.y + 0.5, at.z - d.z * i);
            if (!level.getBlockState(upwind).getCollisionShape(level, upwind).isEmpty()) return false;
        }
        return true;
    }
}
