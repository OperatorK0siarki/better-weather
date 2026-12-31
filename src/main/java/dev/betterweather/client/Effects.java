package dev.betterweather.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Ripples, flying droplets and mist puffs. All of them exist on the client only. */
public final class Effects {
    private static final RandomSource RANDOM = RandomSource.create();
    public static final List<Ripple> RIPPLES = new ArrayList<>();
    public static final List<Drop> DROPS = new ArrayList<>();
    public static final List<Puff> PUFFS = new ArrayList<>();

    private Effects() {}

    public static class Ripple {
        public final double x, y, z;
        public final float size;
        public final int life;
        public final boolean bubble;
        public int age;

        Ripple(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.size = 0.22f + RANDOM.nextFloat() * 0.45f;
            this.life = 18 + RANDOM.nextInt(14);
            this.bubble = RANDOM.nextInt(9) == 0;
        }
    }

    public static class Drop {
        public double x, y, z, px, py, pz, vx, vy, vz;
        public final double floor;
        public final boolean drip;
        public int age;

        Drop(double x, double y, double z, double vx, double vy, double vz, double floor, boolean drip) {
            this.x = this.px = x;
            this.y = this.py = y;
            this.z = this.pz = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.floor = floor;
            this.drip = drip;
        }
    }

    public static class Puff {
        public double x, y, z, px, py, pz;
        public final float radius;
        public final int life, seed;
        public int age;

        Puff(double x, double y, double z) {
            this.x = this.px = x;
            this.y = this.py = y;
            this.z = this.pz = z;
            this.radius = 2f + RANDOM.nextFloat() * 2.5f;
            this.life = 400 + RANDOM.nextInt(300);
            this.seed = RANDOM.nextInt(10000);
        }
    }

    public static void clear() {
        RIPPLES.clear();
        DROPS.clear();
        PUFFS.clear();
    }

    public static void ripple(double x, double y, double z) {
        if (RIPPLES.size() < 450) RIPPLES.add(new Ripple(x, y, z));
    }

    /** A raindrop bursting on something solid: a few small drops thrown up and out. */
    public static void splash(double x, double y, double z) {
        int count = 3 + RANDOM.nextInt(4);
        for (int i = 0; i < count && DROPS.size() < 4000; i++) {
            float angle = RANDOM.nextFloat() * Mth.TWO_PI;
            double out = 0.025 + RANDOM.nextDouble() * 0.05;
            DROPS.add(new Drop(x, y + 0.01, z, Mth.cos(angle) * out, 0.05 + RANDOM.nextDouble() * 0.09,
                    Mth.sin(angle) * out, y, false));
        }
    }

    /** A drop falling off an edge. */
    public static void drip(double x, double y, double z, double floor) {
        if (DROPS.size() < 4000) DROPS.add(new Drop(x, y, z, 0, -0.02 - RANDOM.nextDouble() * 0.08, 0, floor, true));
    }

    public static void tick(ClientLevel level, Vec3 camera, float mist) {
        RIPPLES.removeIf(r -> ++r.age > r.life);

        List<double[]> landed = new ArrayList<>();
        for (Iterator<Drop> it = DROPS.iterator(); it.hasNext(); ) {
            Drop d = it.next();
            d.px = d.x;
            d.py = d.y;
            d.pz = d.z;
            d.vy -= d.drip ? 0.045 : 0.02;
            d.x += d.vx;
            d.y += d.vy;
            d.z += d.vz;
            if (++d.age > 60 || d.y <= d.floor) {
                if (d.drip && d.y <= d.floor) landed.add(new double[]{d.x, d.floor, d.z});
                it.remove();
            }
        }
        for (double[] p : landed) splash(p[0], p[1], p[2]);

        // mist: born near the ground, drifts with the wind, follows the shape of what is under it
        int wanted = (int) (170 * Mth.clamp(mist, 0f, 1f));
        for (int i = 0; i < 3 && PUFFS.size() < wanted; i++) {
            float angle = RANDOM.nextFloat() * Mth.TWO_PI;
            double distance = 4 + RANDOM.nextDouble() * 36;
            double x = camera.x + Mth.cos(angle) * distance;
            double z = camera.z + Mth.sin(angle) * distance;
            float ground = ClientWeather.heightAt(level, Mth.floor(x), Mth.floor(z));
            if (ground > camera.y + 14 || ground < camera.y - 20) continue;
            double lift = RANDOM.nextBoolean() ? 8 + RANDOM.nextDouble() * 18 : 0.2 + RANDOM.nextDouble() * 0.9;
            PUFFS.add(new Puff(x, ground + lift, z));
        }
        double time = level.getGameTime();
        double windX = 0.025 + Math.sin(time * 0.004) * 0.015;
        double windZ = 0.012 + Math.cos(time * 0.0031) * 0.015;
        for (Iterator<Puff> it = PUFFS.iterator(); it.hasNext(); ) {
            Puff p = it.next();
            p.px = p.x;
            p.py = p.y;
            p.pz = p.z;
            p.x += windX + Math.sin(time * 0.02 + p.seed) * 0.008;
            p.z += windZ + Math.cos(time * 0.017 + p.seed) * 0.008;
            float ground = ClientWeather.heightAt(level, Mth.floor(p.x), Mth.floor(p.z));
            double rest = ground + 0.3 + (p.seed % 10) / 12.0;
            if (p.y < rest) p.y += Math.min(0.06, rest - p.y); // roll up over obstacles
            else p.y -= Math.min(p.y - rest > 1.5 ? 0.07 : 0.008, p.y - rest); // come down from the sky and settle
            double dx = p.x - camera.x, dz = p.z - camera.z;
            if (++p.age > p.life || dx * dx + dz * dz > 46 * 46) it.remove();
        }
    }
}
