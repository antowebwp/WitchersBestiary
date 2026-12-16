package com.witchersbestiary.notes;

import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public final class NotePackets {
    public record Save(int syncId, UUID session, String title, List<String> pages, boolean finish, NoteStyle style) implements CustomPayload {
        public static final Id<Save> ID = new Id<>(Identifier.of("witchersbestiary:note_save"));
        public static final PacketCodec<RegistryByteBuf, Save> CODEC = PacketCodec.of((value, buf) -> {
            buf.writeVarInt(value.syncId());
            buf.writeUuid(value.session());
            NoteContent.writeText(buf, value.title(), value.pages());
            buf.writeBoolean(value.finish());
            buf.writeByte(value.style().id());
        }, buf -> new Save(buf.readVarInt(), buf.readUuid(), NoteContent.readTitle(buf),
                NoteContent.readPages(buf), buf.readBoolean(), NoteStyle.byId(buf.readUnsignedByte())));
        @Override public Id<Save> getId() { return ID; }
    }

    public record Result(UUID session, boolean accepted, boolean finished) implements CustomPayload {
        public static final Id<Result> ID = new Id<>(Identifier.of("witchersbestiary:note_result"));
        public static final PacketCodec<RegistryByteBuf, Result> CODEC = PacketCodec.of((value, buf) -> {
            buf.writeUuid(value.session());
            buf.writeBoolean(value.accepted());
            buf.writeBoolean(value.finished());
        }, buf -> new Result(buf.readUuid(), buf.readBoolean(), buf.readBoolean()));
        @Override public Id<Result> getId() { return ID; }
    }

    public static void initialize() {
        PayloadTypeRegistry.playC2S().register(Save.ID, Save.CODEC);
        PayloadTypeRegistry.playS2C().register(Result.ID, Result.CODEC);
        // Initialize the screen type before registries freeze.
        NoteHandler.initialize();
        ServerPlayNetworking.registerGlobalReceiver(Save.ID, (request, context) -> context.server().execute(() -> {
            var player = context.player();
            boolean accepted = player.currentScreenHandler instanceof NoteHandler handler && handler.save(player, request);
            ServerPlayNetworking.send(player, new Result(request.session(), accepted, accepted && request.finish()));
        }));
    }

    private NotePackets() { }
}
