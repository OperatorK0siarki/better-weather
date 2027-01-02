package dev.betterweather;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

public class WeatherData extends SavedData {
    public Kind kind = Kind.NORMAL;
    public float wetness;
    public int hailSize = 3;
    public boolean raining;
    public Wind wind = Wind.CALM;
    /** Trunk bases that have already leaned or fallen; they are left as they are. */
    public final java.util.Set<Long> strained = new java.util.HashSet<>();

    public static WeatherData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(WeatherData::new, WeatherData::load), "betterweather");
    }

    private static WeatherData load(CompoundTag tag, HolderLookup.Provider registries) {
        WeatherData data = new WeatherData();
        data.kind = Kind.byId(tag.getInt("kind"));
        data.wetness = tag.getFloat("wetness");
        data.hailSize = Math.max(1, tag.getInt("hailSize"));
        data.wind = new Wind(tag.getInt("windMode"), tag.getFloat("windSpeed"),
                tag.getFloat("windHeading"), tag.getLong("windStart"),
                tag.getFloat("windFrom"), tag.getFloat("windFromHeading"));
        for (long at : tag.getLongArray("strained")) data.strained.add(at);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("kind", kind.ordinal());
        tag.putFloat("wetness", wetness);
        tag.putInt("hailSize", hailSize);
        tag.putInt("windMode", wind.mode());
        tag.putFloat("windSpeed", wind.speed());
        tag.putFloat("windHeading", wind.heading());
        tag.putLong("windStart", wind.start());
        tag.putFloat("windFrom", wind.from());
        tag.putFloat("windFromHeading", wind.fromHeading());
        tag.putLongArray("strained", strained.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }

    public void set(Kind next) {
        kind = next;
        setDirty();
    }

    public WeatherPayload payload() {
        return new WeatherPayload(kind.ordinal(), wetness, raining);
    }
}
