package com.witchersbestiary.quest;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class QuestStructureMaterials {
    private static final Set<String> ALLOWED = load();

    private static Set<String> load() {
        try (var source = Objects.requireNonNull(QuestStructureMaterials.class
                .getResourceAsStream("/witchersbestiary/quest-structure-materials.json"));
             var reader = new InputStreamReader(source, StandardCharsets.UTF_8)) {
            return Set.copyOf(com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().keySet());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static boolean contains(String id) { return ALLOWED.contains(id); }

    private QuestStructureMaterials() {}
}
