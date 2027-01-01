package dev.betterweather;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record WindPayload(int mode, float speed, float heading, long start) implements CustomPacketPayload {
    public static final Type<WindPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("betterweather", "wind"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WindPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, WindPayload::mode,
            ByteBufCodecs.FLOAT, WindPayload::speed,
            ByteBufCodecs.FLOAT, WindPayload::heading,
            ByteBufCodecs.VAR_LONG, WindPayload::start,
            WindPayload::new);

    public static WindPayload of(Wind w) {
        return new WindPayload(w.mode(), w.speed(), w.heading(), w.start());
    }

    public Wind wind() {
        return new Wind(mode, speed, heading, start);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
