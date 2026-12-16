package com.witchersbestiary.quest;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

record QuestNpcCatalog(Map<String, List<QuestNpc>> byEntity, Map<String, QuestNpc> storyProfiles) {
    static QuestNpcCatalog load(Path folder, Map<String, QuestDefinition> quests) {
        return load(folder, quests, Map.of());
    }

    static QuestNpcCatalog load(Path folder, Map<String, QuestDefinition> quests, Map<String, QuestNpc> packed) {
        var profiles = new LinkedHashMap<>(packed);
        for (String builtIn : List.of("hunter_brother", "edmund", "edmund-trail", "mirta",
                "mill_borislav", "mill_edmund", "mill_ratibor", "bell_radomir", "bell_mirena", "bell_saveliy", "roadside_guide")) {
            try (var input = QuestNpcCatalog.class.getResourceAsStream("/witchersbestiary/quests/" + builtIn + ".npc.json")) {
                if (input == null) throw new IOException("Bundled NPC resource missing");
                add(profiles, QuestNpc.parse(QuestJson.document(QuestCatalog.readSource(input))), quests);
            } catch (IOException | RuntimeException e) {
                QuestServer.LOG.error("Bundled NPC definition rejected: {}", builtIn, e);
            }
        }
        try {
            Files.createDirectories(folder);
            try (var paths = Files.list(folder)) {
                var files = paths.filter(path -> path.toString().endsWith(".json")
                        && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).limit(257).sorted().toList();
                if (files.size() > 256) throw new IOException("At most 256 NPC files are supported");
                for (var path : files) {
                    try (var input = Files.newInputStream(path)) {
                        add(profiles, QuestNpc.parse(QuestJson.document(QuestCatalog.readSource(input))), quests);
                    } catch (IOException | RuntimeException e) {
                        QuestServer.LOG.warn("NPC definition rejected [{}]: {}", path, e.getMessage());
                    }
                }
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            QuestServer.LOG.warn("NPC folder unavailable [{}]: {}", folder, e.getMessage());
        }

        var byEntity = new HashMap<String, List<QuestNpc>>();
        profiles.values().forEach(npc -> byEntity.computeIfAbsent(npc.entity(), key -> new ArrayList<>()).add(npc));
        for (var quest : quests.values()) {
            var legacy = QuestNpc.legacy(quest);
            var list = byEntity.computeIfAbsent(legacy.entity(), key -> new ArrayList<>());
            if (list.stream().noneMatch(npc -> npc.offers(quest) && legacy.tag().equals(npc.tag())))
                list.add(legacy);
            for (var entry : quest.nodes().entrySet()) {
                String speaker = entry.getValue().speaker();
                if (speaker == null) continue;
                var profile = profiles.get(speaker);
                if (profile == null || !profile.offers(quest))
                    QuestServer.LOG.warn("Quest {} node {} needs an NPC profile {} linked to this quest",
                            quest.id(), entry.getKey(), speaker);
            }
        }
        byEntity.replaceAll((id, list) -> List.copyOf(list));
        var story = new LinkedHashMap<String, QuestNpc>();
        profiles.forEach((id, npc) -> { if (npc.appearance() != null) story.put(id, npc); });
        return new QuestNpcCatalog(Map.copyOf(byEntity), Collections.unmodifiableMap(story));
    }

    private static void add(Map<String, QuestNpc> profiles, QuestNpc npc, Map<String, QuestDefinition> quests) {
        if (npc.quest() != null && !quests.containsKey(npc.quest()))
            throw new IllegalArgumentException("Unknown quest " + npc.quest());
        if (npc.pool() != null) npc.pool().validate(npc, quests);
        if (profiles.putIfAbsent(npc.id(), npc) != null) throw new IllegalArgumentException("Duplicate NPC " + npc.id());
    }

}
