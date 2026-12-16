package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import net.minecraft.util.math.Vec3i;

record QuestPlacementRules(Strategy strategy, int nearMax, int primaryMax, int maxCandidates,
                           int foundationDepth, boolean clearPlants, int siteBuffer, int structureBuffer,
                           int villageBuffer, int largeStructureBuffer, int habitationBuffer) {
    enum Strategy { ON_ACCEPT, PREPARE_NEAR_NPC, PREEXISTING_SITE }
    enum Size {
        MICRO, SMALL, MEDIUM, LARGE;

        static Size classify(Vec3i size, int blocks) {
            int span = Math.max(size.getX(), size.getZ());
            if (span <= 7 && size.getY() <= 8 && blocks <= 256) return MICRO;
            if (span <= 12 && size.getY() <= 16 && blocks <= 2304) return SMALL;
            if (span <= 32 && size.getY() <= 24 && blocks <= 8192) return MEDIUM;
            return LARGE;
        }
    }

    static final QuestPlacementRules DEFAULT = new QuestPlacementRules(Strategy.ON_ACCEPT, 300, 500, 24,
            4, false, 64, 48, 96, 80, 8);

    static QuestPlacementRules parse(JsonObject quest) {
        if (!quest.has("placement")) return DEFAULT;
        var row = QuestJson.object(quest.get("placement"));
        QuestJson.fields(row, "strategy", "nearMax", "primaryMax", "maxCandidates", "foundationDepth",
                "clearPlants", "siteBuffer", "structureBuffer", "villageBuffer", "largeStructureBuffer", "habitationBuffer");
        int near = number(row, "nearMax", 32, 1024, DEFAULT.nearMax);
        int primary = number(row, "primaryMax", near, 1024, Math.max(near, DEFAULT.primaryMax));
        return new QuestPlacementRules(row.has("strategy") ? Strategy.valueOf(QuestJson.string(row, "strategy", 24)) : DEFAULT.strategy,
                near, primary, number(row, "maxCandidates", 4, 24, DEFAULT.maxCandidates),
                number(row, "foundationDepth", 1, 12, DEFAULT.foundationDepth),
                row.has("clearPlants") && QuestJson.bool(row, "clearPlants"),
                number(row, "siteBuffer", 0, 128, DEFAULT.siteBuffer),
                number(row, "structureBuffer", 0, 128, DEFAULT.structureBuffer),
                number(row, "villageBuffer", 0, 128, DEFAULT.villageBuffer),
                number(row, "largeStructureBuffer", 0, 128, DEFAULT.largeStructureBuffer),
                number(row, "habitationBuffer", 0, 24, DEFAULT.habitationBuffer));
    }

    private static int number(JsonObject row, String key, int min, int max, int fallback) {
        return row.has(key) ? QuestJson.number(row, key, min, max) : fallback;
    }
}
