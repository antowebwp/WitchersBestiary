package com.witchersbestiary.quest;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

record QuestNpc(String id, String entity, String tag, QuestText name, String quest, QuestText line, boolean showUnavailable,
                List<Predicate<QuestTypes.Context>> requirements, NpcAppearance appearance, QuestGreeting.Script greetings, QuestStoryPool pool) {
    static QuestNpc parse(com.google.gson.JsonObject json) {
        QuestJson.fields(json, "id", "entity", "tag", "name", "quest", "line", "requirements", "showUnavailable", "appearance", "greetings", "pool", "bindByTag");
        var entity = QuestJson.id(json, "entity");
        if (!Registries.ENTITY_TYPE.containsId(Identifier.of(entity))) throw new IllegalArgumentException("Unknown entity " + entity);
        if (!json.has("quest") && !json.has("line") && !json.has("pool") || json.has("quest") && json.has("pool"))
            throw QuestJson.invalid("Use a quest, a pool or a line");
        boolean bindByTag = json.has("bindByTag") && QuestJson.bool(json, "bindByTag");
        if (bindByTag && (!entity.equals(StoryNpcEntity.TYPE_ID) || !json.has("line")
                || json.has("quest") || json.has("pool") || json.has("appearance")))
            throw QuestJson.invalid("bindByTag requires a line-only Story NPC topic");
        NpcAppearance appearance = entity.equals(StoryNpcEntity.TYPE_ID) && !bindByTag ? NpcAppearance.DEFAULT : null;
        if (json.has("appearance")) {
            if (!entity.equals(StoryNpcEntity.TYPE_ID) || !json.get("appearance").isJsonObject())
                throw new IllegalArgumentException("Appearance requires a story_npc entity and an object");
            appearance = NpcAppearance.parse(json.getAsJsonObject("appearance"));
        }
        return new QuestNpc(QuestJson.id(json, "id"), entity, QuestJson.key(json, "tag"),
                QuestJson.text(json, "name", 100), json.has("quest") ? QuestJson.id(json, "quest") : null,
                json.has("line") ? QuestJson.text(json, "line", 500) : null,
                json.has("showUnavailable") && QuestJson.bool(json, "showUnavailable"), QuestJson.list(json, "requirements", 0, 8, QuestTypes::condition), appearance, QuestGreeting.parse(json),
                json.has("pool") ? QuestStoryPool.parse(json.get("pool")) : null);
    }

    static QuestNpc legacy(QuestDefinition quest) {
        return new QuestNpc(quest.id(), quest.entity(), quest.tag(), null, quest.id(), null, false, List.of(), null, QuestGreeting.Script.EMPTY, null);
    }

    QuestNpc topic(String quest) {
        return new QuestNpc(id, entity, tag, name, quest, line, showUnavailable, requirements, appearance, greetings, pool);
    }

    boolean offers(QuestDefinition definition) {
        return definition.id().equals(quest) || pool != null && pool.selects(definition, entity, tag);
    }

    boolean matches(Entity npc) {
        if (appearance != null) return npc instanceof StoryNpcEntity story && id.equals(story.profileId());
        return entity.equals(Registries.ENTITY_TYPE.getId(npc.getType()).toString())
                && npc.getCommandTags().contains(tag);
    }

    Text speaker(Entity npc) {
        return npc instanceof StoryNpcEntity || name == null ? npc.getDisplayName() : name.text();
    }
}
