package com.witchersbestiary.notes;

import com.mojang.serialization.Codec;

/** Stable IDs shared by the item component, editor and future authored documents. */
public enum NoteStyle {
    AGED(0, "aged"),
    SEALED(1, "sealed"),
    TORN(2, "torn"),
    ALCHEMIST(3, "alchemist");

    private static final NoteStyle[] STYLES = values();
    public static final Codec<NoteStyle> CODEC = Codec.INT.xmap(NoteStyle::byId, NoteStyle::id);

    private final int id;
    private final String key;

    NoteStyle(int id, String key) {
        this.id = id;
        this.key = key;
    }

    public int id() { return id; }
    public String key() { return key; }

    public static NoteStyle byId(int id) {
        for (var style : STYLES) if (style.id == id) return style;
        return AGED;
    }
}
