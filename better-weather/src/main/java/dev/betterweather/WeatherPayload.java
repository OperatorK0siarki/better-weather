package dev.betterweather;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record WeatherPayload(int kind, float wetness, boolean raining) implements CustomPacketPayload {
    public static final Type<WeatherPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("betterweather", "sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WeatherPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, WeatherPayload::kind,
            ByteBufCodecs.FLOAT, WeatherPayload::wetness,
            ByteBufCodecs.BOOL, WeatherPayload::raining,
            WeatherPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
