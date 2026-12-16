package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Function;

record QuestDirectorRules(boolean enabled, String category, Set<String> themes, Set<String> mechanics,
                          int estimatedMinutes, Journey journey, int weight, Repeat repeat,
                          Set<Source> sources, Set<String> dimensions, List<Prerequisite> requires) {
    enum Source { STORY_NPC, QUEST_BOARD, SCRIPTED, FUTURE_DISCOVERY, VILLAGE }
    enum Journey { LOCAL, JOURNEY, MULTI_SITE }
    enum Mode { ONCE, AFTER_COOLDOWN, REPEATABLE, MANUAL_ONLY }
    record Repeat(Mode mode, int cooldownMinutes, int minimumOtherQuests, int recentLimit) {}
    record Prerequisite(String quest, String ending, String flag, String decision, String value) {}

    static QuestDirectorRules parse(JsonObject quest, boolean repeatable) {
        var row = quest.has("director") ? QuestJson.object(quest.get("director")) : new JsonObject();
        QuestJson.fields(row, "enabled", "category", "themes", "mechanics", "estimatedMinutes", "journey",
                "weight", "repeat", "offerSources", "dimensions", "requires");
        var settings = row.has("repeat") ? QuestJson.object(row.get("repeat")) : new JsonObject();
        QuestJson.fields(settings, "mode", "cooldownMinutes", "minimumOtherQuests", "recentLimit");
        var mode = settings.has("mode") ? Mode.valueOf(QuestJson.string(settings, "mode", 16))
                : repeatable ? Mode.REPEATABLE : Mode.ONCE;
        if (!repeatable && mode != Mode.ONCE) throw QuestJson.invalid("Repeat policy requires repeatable=true");
        if (mode != Mode.AFTER_COOLDOWN && (settings.has("cooldownMinutes") || settings.has("minimumOtherQuests")))
            throw QuestJson.invalid("Cooldown fields require AFTER_COOLDOWN");
        var repeat = new Repeat(mode, number(settings, "cooldownMinutes", 0, 10080, mode == Mode.AFTER_COOLDOWN ? 60 : 0),
                number(settings, "minimumOtherQuests", 0, 16, 0), number(settings, "recentLimit", 0, 16, 4));
        var sources = row.has("offerSources") ? Set.copyOf(values(row, "offerSources", 1, 4, Source::valueOf))
                : Set.of(Source.STORY_NPC);
        var requires = QuestJson.list(row, "requires", 0, 8, prerequisite -> {
            QuestJson.fields(prerequisite, "quest", "ending", "flag", "decision", "value");
            boolean flag = prerequisite.has("flag"), decision = prerequisite.has("decision");
            if (flag && decision || (flag || decision) != prerequisite.has("value"))
                throw QuestJson.invalid("Expected a flag or decision with a value");
            String previous = QuestJson.id(prerequisite, "quest");
            if (previous.equals(QuestJson.id(quest, "id"))) throw QuestJson.invalid("Self-referencing prerequisite");
            return new Prerequisite(previous,
                    prerequisite.has("ending") ? QuestJson.key(prerequisite, "ending") : null,
                    flag ? QuestJson.key(prerequisite, "flag") : null,
                    decision ? QuestJson.key(prerequisite, "decision") : null,
                    prerequisite.has("value") ? QuestJson.string(prerequisite, "value", 128) : null);
        });
        return new QuestDirectorRules(row.has("enabled") && QuestJson.bool(row, "enabled"),
                row.has("category") ? QuestJson.key(row, "category") : "story",
                Set.copyOf(tags(row, "themes")), Set.copyOf(tags(row, "mechanics")),
                number(row, "estimatedMinutes", 1, 240, 15),
                row.has("journey") ? Journey.valueOf(QuestJson.string(row, "journey", 16)) : Journey.LOCAL,
                number(row, "weight", 1, 1000, 100), repeat, sources, Set.copyOf(identifiers(row, "dimensions", 8)), requires);
    }

    static List<String> tags(JsonObject row, String field) {
        return values(row, field, 0, 16, text -> {
            if (!text.matches("[a-z0-9_.-]{1,64}")) throw QuestJson.invalid("Invalid tag " + text);
            return text;
        });
    }

    static List<String> identifiers(JsonObject row, String field, int max) {
        return values(row, field, 0, max, text -> {
            var token = new JsonObject();
            token.addProperty("id", text);
            return QuestJson.id(token, "id");
        });
    }

    static <T> List<T> values(JsonObject row, String field, int min, int max, Function<String, T> parse) {
        if (!row.has(field) && min == 0) return List.of();
        var value = row.get(field);
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() < min || value.getAsJsonArray().size() > max)
            throw QuestJson.invalid("Invalid " + field);
        var result = new LinkedHashSet<T>();
        for (var item : value.getAsJsonArray()) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString() || !result.add(parse.apply(item.getAsString())))
                throw QuestJson.invalid("Invalid or duplicate value in " + field);
        }
        return List.copyOf(result);
    }

    static int number(JsonObject row, String key, int min, int max, int fallback) {
        return row.has(key) ? QuestJson.number(row, key, min, max) : fallback;
    }
}
