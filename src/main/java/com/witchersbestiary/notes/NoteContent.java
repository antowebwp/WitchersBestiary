package com.witchersbestiary.notes;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.util.Identifier;

/** Plain text shared by the persistent item component and the screen protocol. */
public record NoteContent(String title, List<String> pages, boolean finished, Optional<Identifier> storyId, NoteStyle style) {
    public static final int MAX_TITLE = 48;
    public static final int MAX_PAGES = 12;
    public static final int MAX_PAGE = 1024;
    public static final NoteContent EMPTY = new NoteContent("", List.of(""), false, Optional.empty());

    public static final Codec<NoteContent> CODEC = RecordCodecBuilder.<NoteContent>create(fields -> fields.group(
            Codec.STRING.fieldOf("title").forGetter(NoteContent::title),
            Codec.STRING.listOf().fieldOf("pages").forGetter(NoteContent::pages),
            Codec.BOOL.optionalFieldOf("finished", false).forGetter(NoteContent::finished),
            Identifier.CODEC.optionalFieldOf("story_id").forGetter(NoteContent::storyId),
            NoteStyle.CODEC.lenientOptionalFieldOf("style", NoteStyle.AGED).forGetter(NoteContent::style)
    ).apply(fields, NoteContent::new)).validate(note -> valid(note.title(), note.pages())
            ? DataResult.success(note) : DataResult.error(() -> "Invalid torn page text"));

    public static final PacketCodec<RegistryByteBuf, NoteContent> PACKET_CODEC = PacketCodec.of(
            (note, buf) -> {
                writeText(buf, note.title(), note.pages());
                buf.writeBoolean(note.finished());
                buf.writeOptional(note.storyId(), (out, id) -> out.writeIdentifier(id));
                buf.writeByte(note.style().id());
            },
            buf -> new NoteContent(readTitle(buf), readPages(buf), buf.readBoolean(),
                    buf.readOptional(in -> in.readIdentifier()), NoteStyle.byId(buf.readUnsignedByte())));

    public NoteContent(String title, List<String> pages, boolean finished, Optional<Identifier> storyId) {
        this(title, pages, finished, storyId, NoteStyle.AGED);
    }

    public NoteContent {
        pages = List.copyOf(pages);
    }

    public static boolean valid(String title, List<String> pages) {
        return title.length() <= MAX_TITLE && safe(title, false)
                && !pages.isEmpty() && pages.size() <= MAX_PAGES
                && pages.stream().allMatch(page -> page.length() <= MAX_PAGE && safe(page, true));
    }

    private static boolean safe(String text, boolean multiline) {
        return text.codePoints().allMatch(cp -> (multiline && cp == '\n')
                || (!Character.isISOControl(cp) && !(cp >= 0xD800 && cp <= 0xDFFF)
                && cp != 0xA7 && Character.getType(cp) != Character.FORMAT));
    }

    public static String cleanPageInput(String text) {
        var clean = new StringBuilder();
        text.replace("\r\n", "\n").replace('\r', '\n').codePoints().forEach(cp -> {
            if (cp == '\n' || (!Character.isISOControl(cp) && !(cp >= 0xD800 && cp <= 0xDFFF)
                    && cp != 0xA7 && Character.getType(cp) != Character.FORMAT)) clean.appendCodePoint(cp);
        });
        return clean.toString();
    }

    static String readTitle(RegistryByteBuf buf) { return buf.readString(MAX_TITLE); }

    static List<String> readPages(RegistryByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 1 || count > MAX_PAGES) throw new io.netty.handler.codec.DecoderException("Invalid page count");
        var pages = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) pages.add(buf.readString(MAX_PAGE));
        return List.copyOf(pages);
    }

    static void writeText(RegistryByteBuf buf, String title, List<String> pages) {
        buf.writeString(title, MAX_TITLE);
        buf.writeVarInt(pages.size());
        for (String page : pages) buf.writeString(page, MAX_PAGE);
    }
}
