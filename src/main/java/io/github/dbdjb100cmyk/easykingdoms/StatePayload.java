package io.github.dbdjb100cmyk.easykingdoms;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Network message carrying a KingdomView. */
public record StatePayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<StatePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("mcaeasykingdoms", "state"));
    public static final StreamCodec<ByteBuf, StatePayload> CODEC =
            ByteBufCodecs.STRING_UTF8.map(StatePayload::new, StatePayload::json);

    @Override
    public CustomPacketPayload.Type<StatePayload> type() {
        return TYPE;
    }
}
