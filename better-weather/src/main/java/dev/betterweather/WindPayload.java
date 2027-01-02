package dev.betterweather;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record WindPayload(Wind wind) implements CustomPacketPayload {
    public static final Type<WindPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("betterweather", "wind"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WindPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> {
                Wind w = payload.wind();
                buffer.writeVarInt(w.mode());
                buffer.writeFloat(w.speed());
                buffer.writeFloat(w.heading());
                buffer.writeVarLong(w.start());
                buffer.writeFloat(w.from());
                buffer.writeFloat(w.fromHeading());
            },
            buffer -> new WindPayload(new Wind(buffer.readVarInt(), buffer.readFloat(), buffer.readFloat(),
                    buffer.readVarLong(), buffer.readFloat(), buffer.readFloat())));

    public static WindPayload of(Wind w) {
        return new WindPayload(w);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
