package com.witchersbestiary.quest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.network.packet.CustomPayload.Id;
import net.minecraft.text.Text;
import net.minecraft.text.TextCodecs;
import net.minecraft.util.Identifier;

public final class DialoguePackets {
    public enum Style {
        MAIN, OPTIONAL, IMPORTANT_CHOICE, EXIT, BACK;

        static Style parse(com.google.gson.JsonObject reply) {
            if (!reply.has("presentation")) return OPTIONAL;
            var presentation = QuestJson.object(reply.get("presentation"));
            QuestJson.fields(presentation, "type");
            return valueOf(QuestJson.key(presentation, "type").toUpperCase(java.util.Locale.ROOT));
        }
    }

    public record Option(Text text, boolean enabled, boolean read, Style style) {
        public Option(Text text, boolean enabled) { this(text, enabled, false, Style.OPTIONAL); }
    }

    public record View(UUID session, int page, Text speaker, Text title, Text body, List<Option> options,
                       int speakerEntity, UUID speakerUuid)
            implements CustomPayload {
        public View(UUID session, int page, Text speaker, Text title, Text body, List<Option> options) {
            this(session, page, speaker, title, body, options, -1, null);
        }

        public static final Id<View> ID = id("quest_dialogue_v4");
        public static final PacketCodec<RegistryByteBuf, View> CODEC = PacketCodec.of((value, buf) -> {
            buf.writeUuid(value.session());
            buf.writeVarInt(value.page());
            buf.writeBoolean(value.speakerUuid() != null);
            if (value.speakerUuid() != null) {
                buf.writeVarInt(value.speakerEntity());
                buf.writeUuid(value.speakerUuid());
            }
            TextCodecs.REGISTRY_PACKET_CODEC.encode(buf, value.speaker());
            TextCodecs.REGISTRY_PACKET_CODEC.encode(buf, value.title());
            TextCodecs.REGISTRY_PACKET_CODEC.encode(buf, value.body());
            buf.writeVarInt(value.options().size());
            for (var item : value.options()) {
                TextCodecs.REGISTRY_PACKET_CODEC.encode(buf, item.text());
                buf.writeBoolean(item.enabled());
                buf.writeBoolean(item.read());
                buf.writeEnumConstant(item.style());
            }
        }, buf -> {
            var session = buf.readUuid();
            int page = buf.readVarInt();
            boolean hasSpeaker = buf.readBoolean();
            int speakerEntity = hasSpeaker ? buf.readVarInt() : -1;
            var speakerUuid = hasSpeaker ? buf.readUuid() : null;
            var speaker = TextCodecs.REGISTRY_PACKET_CODEC.decode(buf);
            var title = TextCodecs.REGISTRY_PACKET_CODEC.decode(buf);
            var body = TextCodecs.REGISTRY_PACKET_CODEC.decode(buf);
            int size = buf.readVarInt();
            if (size < 0 || size > 256) throw new IllegalArgumentException("Invalid option count");
            var options = new ArrayList<Option>(size);
            for (int i = 0; i < size; i++) options.add(new Option(TextCodecs.REGISTRY_PACKET_CODEC.decode(buf), buf.readBoolean(), buf.readBoolean(), buf.readEnumConstant(Style.class)));
            return new View(session, page, speaker, title, body, List.copyOf(options), speakerEntity, speakerUuid);
        });
        @Override public Id<View> getId() { return ID; }
    }

    public record VillageMarker(int entity, boolean active) {}

    public record VillageMarkers(List<VillageMarker> markers) implements CustomPayload {
        public static final int LIMIT = 32;
        public static final Id<VillageMarkers> ID = id("village_markers");
        public static final PacketCodec<RegistryByteBuf, VillageMarkers> CODEC = PacketCodec.of((value, buf) -> {
            buf.writeVarInt(value.markers().size());
            for (var marker : value.markers()) {
                buf.writeVarInt(marker.entity());
                buf.writeBoolean(marker.active());
            }
        }, buf -> {
            int size = buf.readVarInt();
            if (size < 0 || size > LIMIT) throw new IllegalArgumentException("Invalid village marker count");
            var markers = new ArrayList<VillageMarker>(size);
            for (int i = 0; i < size; i++) markers.add(new VillageMarker(buf.readVarInt(), buf.readBoolean()));
            return new VillageMarkers(List.copyOf(markers));
        });
        @Override public Id<VillageMarkers> getId() { return ID; }
    }

    public record Reply(UUID session, int page, int index) implements CustomPayload {
        public static final Id<Reply> ID = id("quest_dialogue_reply");
        public static final PacketCodec<RegistryByteBuf, Reply> CODEC = PacketCodec.of((value, buf) -> {
            buf.writeUuid(value.session());
            buf.writeVarInt(value.page());
            buf.writeVarInt(value.index());
        }, buf -> new Reply(buf.readUuid(), buf.readVarInt(), buf.readVarInt()));
        @Override public Id<Reply> getId() { return ID; }
    }

    public record Presented(UUID session, int page) implements CustomPayload {
        public static final Id<Presented> ID = id("quest_dialogue_presented");
        public static final PacketCodec<RegistryByteBuf, Presented> CODEC = PacketCodec.of((value, buf) -> {
            buf.writeUuid(value.session());
            buf.writeVarInt(value.page());
        }, buf -> new Presented(buf.readUuid(), buf.readVarInt()));
        @Override public Id<Presented> getId() { return ID; }
    }

    public record Close(UUID session) implements CustomPayload {
        public static final Id<Close> ID = id("quest_dialogue_close");
        public static final PacketCodec<RegistryByteBuf, Close> CODEC = PacketCodec.of(
                (value, buf) -> buf.writeUuid(value.session()), buf -> new Close(buf.readUuid()));
        @Override public Id<Close> getId() { return ID; }
    }

    static void register() {
        PayloadTypeRegistry.playS2C().register(View.ID, View.CODEC);
        PayloadTypeRegistry.playS2C().register(VillageMarkers.ID, VillageMarkers.CODEC);
        PayloadTypeRegistry.playS2C().register(Close.ID, Close.CODEC);
        PayloadTypeRegistry.playC2S().register(Reply.ID, Reply.CODEC);
        PayloadTypeRegistry.playC2S().register(Presented.ID, Presented.CODEC);
        PayloadTypeRegistry.playC2S().register(Close.ID, Close.CODEC);
    }

    private static <T extends CustomPayload> Id<T> id(String path) {
        return new Id<>(Identifier.of("witchersbestiary", path));
    }

    private DialoguePackets() {}
}
