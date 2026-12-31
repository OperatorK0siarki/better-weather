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

    public static WeatherData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(WeatherData::new, WeatherData::load), "betterweather");
    }

    private static WeatherData load(CompoundTag tag, HolderLookup.Provider registries) {
        WeatherData data = new WeatherData();
        data.kind = Kind.byId(tag.getInt("kind"));
        data.wetness = tag.getFloat("wetness");
        data.hailSize = Math.max(1, tag.getInt("hailSize"));
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("kind", kind.ordinal());
        tag.putFloat("wetness", wetness);
        tag.putInt("hailSize", hailSize);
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
