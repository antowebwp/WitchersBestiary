package com.witchersbestiary.quest;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

record QuestText(String key, String fallback) {
    static QuestText literal(String value) {
        // Stable keys also let the bundled QE-01 story gain translations without changing its fingerprint.
        var id = UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
        return new QuestText("quest.witchersbestiary.literal." + id, value);
    }

    MutableText text() { return Text.translatableWithFallback(key, fallback); }
}
