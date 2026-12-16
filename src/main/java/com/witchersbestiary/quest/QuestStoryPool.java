package com.witchersbestiary.quest;

import com.google.gson.JsonElement;
import java.util.*;

record QuestStoryPool(List<String> quests, Set<String> categories, Set<String> themes, Set<String> namespaces,
                      int count, int ttlMinutes, boolean manual) {
    static QuestStoryPool parse(JsonElement json) {
        var row = QuestJson.object(json);
        QuestJson.fields(row, "quests", "categories", "themes", "namespaces", "count", "ttlMinutes", "manual");
        var pool = new QuestStoryPool(QuestDirectorRules.identifiers(row, "quests", 64),
                Set.copyOf(QuestDirectorRules.tags(row, "categories")), Set.copyOf(QuestDirectorRules.tags(row, "themes")), Set.copyOf(QuestDirectorRules.tags(row, "namespaces")),
                QuestDirectorRules.number(row, "count", 1, 4, 2), QuestDirectorRules.number(row, "ttlMinutes", 1, 120, 10),
                row.has("manual") && QuestJson.bool(row, "manual"));
        if (pool.quests.isEmpty() && pool.categories.isEmpty() && pool.themes.isEmpty() && pool.namespaces.isEmpty())
            throw QuestJson.invalid("Pool needs quests, categories, themes or namespaces");
        return pool;
    }

    boolean selects(QuestDefinition quest, String entity, String tag) {
        var rules = quest.director();
        return rules.enabled() && rules.sources().contains(QuestDirectorRules.Source.STORY_NPC)
                && quest.entity().equals(entity) && quest.tag().equals(tag)
                && (quests.isEmpty() || quests.contains(quest.id()))
                && (categories.isEmpty() || categories.contains(rules.category()))
                && (themes.isEmpty() || !Collections.disjoint(themes, rules.themes()))
                && (namespaces.isEmpty() || namespaces.contains(quest.id().substring(0, quest.id().indexOf(':'))));
    }

    void validate(QuestNpc npc, Map<String, QuestDefinition> catalog) {
        for (var id : quests) {
            var quest = catalog.get(id);
            if (quest == null || !selects(quest, npc.entity(), npc.tag()))
                throw QuestJson.invalid("Pool " + npc.id() + " cannot offer " + id);
        }
        if (catalog.values().stream().noneMatch(quest -> selects(quest, npc.entity(), npc.tag())))
            throw QuestJson.invalid("Empty quest pool " + npc.id());
    }
}
