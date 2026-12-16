package com.witchersbestiary.quest;

import java.io.*;
import java.util.*;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;

/** Datapack entries are published as a unit after their IDs and references have been checked. */
record QuestPackCatalog(Map<String, QuestDefinition> quests, Map<String, QuestNpc> npcs) {
    private static final String MANIFEST = "witcher_quest_pack/manifest.json";
    private static final Identifier BUNDLED_MARKER =
            Identifier.of("witchersbestiary", "witcher_quest_pack/bundled.json");
    private static final String QUESTS = "witcher_quest_pack/quests";
    private static final String NPCS = "witcher_quest_pack/npcs";

    static QuestPackCatalog load(MinecraftServer server, Set<String> occupiedQuests) {
        var manager = server.getResourceManager();
        var bundledPack = manager.getResource(BUNDLED_MARKER).map(Resource::getPackId).orElse(null);
        var manifests = manager.findAllResources("witcher_quest_pack", id -> id.getPath().equals(MANIFEST));
        var questFiles = files(manager, QUESTS);
        var npcFiles = files(manager, NPCS);
        var quests = new LinkedHashMap<String, QuestDefinition>();
        var npcs = new LinkedHashMap<String, QuestNpc>();
        if (manifests.size() > 64) {
            QuestServer.LOG.warn("Too many quest pack namespaces; limit is 64");
            return new QuestPackCatalog(Map.of(), Map.of());
        }
        for (var entry : manifests.entrySet()) {
            var namespace = entry.getKey().getNamespace();
            try {
                require(!Set.of("minecraft", "witchersbestiary").contains(namespace), "Reserved namespace");
                var candidates = entry.getValue();
                var external = candidates.stream().filter(resource -> !resource.getPackId().equals(bundledPack)).toList();
                require(external.size() <= 1, "Multiple external quest pack manifests for " + namespace);
                var manifest = external.isEmpty() ? candidates.getFirst() : external.getFirst();
                var packId = manifest(manifest, namespace);
                if (candidates.size() > 1) {
                    var embedded = candidates.stream().filter(resource -> resource.getPackId().equals(bundledPack))
                            .findFirst().orElseThrow();
                    var bundledId = manifest(embedded, namespace);
                    if (packId.equals(bundledId)) {
                        QuestServer.LOG.info("External quest pack {} from {} overrides its bundled copy",
                                packId, manifest.getPackId());
                    } else {
                        QuestServer.LOG.warn("External quest pack {} from {} overrides bundled {}",
                                packId, manifest.getPackId(), bundledId);
                    }
                }
                var definitions = new LinkedHashMap<String, QuestDefinition>();
                var actors = new LinkedHashMap<String, QuestNpc>();
                for (var file : from(questFiles, namespace, manifest, bundledPack)) {
                    try (var stream = file.getInputStream()) {
                        var quest = QuestCatalog.decode(stream);
                        require(!occupiedQuests.contains(quest.id()), "Conflicting quest " + quest.id());
                        put(definitions, namespace, quest.id(), quest);
                    }
                }
                require(!definitions.isEmpty(), "Pack requires one or more quests");
                for (var file : from(npcFiles, namespace, manifest, bundledPack)) {
                    try (var stream = file.getInputStream()) {
                        var npc = QuestNpc.parse(QuestJson.document(QuestCatalog.readSource(stream)));
                        require(npc.quest() == null || definitions.containsKey(npc.quest()), "Unknown NPC quest " + npc.quest());
                        if (npc.pool() != null) npc.pool().validate(npc, definitions);
                        put(actors, namespace, npc.id(), npc);
                    }
                }
                for (var quest : definitions.values()) {
                    for (var requirement : quest.director().requires())
                        require(!Identifier.of(requirement.quest()).getNamespace().equals(namespace) || definitions.containsKey(requirement.quest()),
                                "Unknown prerequisite " + requirement.quest());
                    if (quest.entity().equals("witchersbestiary:story_npc"))
                        require(actors.values().stream().anyMatch(npc -> npc.offers(quest)
                                && npc.entity().equals(quest.entity()) && npc.tag().equals(quest.tag())
                                && npc.appearance() != null), "Missing story quest giver for " + quest.id());
                    for (var node : quest.nodes().values()) {
                        require(node.speaker() == null || actors.containsKey(node.speaker())
                                && actors.get(node.speaker()).offers(quest), "Invalid speaker " + node.speaker());
                    }
                    if (quest.location() != null) for (var actor : quest.location().actors())
                        require(actors.containsKey(actor.profile()) && actors.get(actor.profile()).appearance() != null,
                                "Missing spawnable NPC " + actor.profile());
                    for (var spec : quest.locations().values().stream().flatMap(site -> site.options().stream()).toList()) {
                        if (spec.existing() != null) continue;
                        if (spec.structure() != null) structure(manager, namespace, manifest, spec.structure());
                        for (var piece : spec.pieces()) structure(manager, namespace, manifest, piece.structure());
                        QuestStructure.load(server, spec).validate(spec, QuestLocations.sites(quest.nodes().values()));
                    }
                }
                quests.putAll(definitions);
                npcs.putAll(actors);
                QuestServer.LOG.info("Loaded quest pack {} from {} ({} quests, {} NPCs)",
                        packId, manifest.getPackId(), definitions.size(), actors.size());
            } catch (IOException | RuntimeException ex) {
                QuestServer.LOG.warn("Quest pack rejected [{}]: {}", namespace, ex.getMessage());
            }
        }
        return new QuestPackCatalog(Map.copyOf(quests), Map.copyOf(npcs));
    }

    private static String manifest(Resource resource, String namespace) throws IOException {
        try (var stream = resource.getInputStream()) {
            var row = QuestJson.document(QuestCatalog.readSource(stream));
            QuestJson.fields(row, "id", "version", "name", "requires", "clientPack");
            var id = QuestJson.id(row, "id");
            require(Identifier.of(id).getNamespace().equals(namespace), "Manifest namespace mismatch");
            var version = QuestJson.string(row, "version", 48);
            require(version.matches("[0-9]+\\.[0-9]+\\.[0-9]+"), "Expected numeric pack version x.y.z");
            QuestJson.string(row, "name", 100);
            if (row.has("clientPack")) QuestJson.id(row, "clientPack");
            var requires = QuestJson.object(row.get("requires"));
            QuestJson.fields(requires, "minecraft", "witchersbestiary");
            var actualGame = net.minecraft.SharedConstants.getGameVersion().getName();
            var actualMod = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("witchersbestiary")
                    .orElseThrow().getMetadata().getVersion().getFriendlyString().split("-", 2)[0];
            require(QuestJson.string(requires, "minecraft", 20).equals(actualGame)
                    && QuestJson.string(requires, "witchersbestiary", 20).equals(actualMod),
                    "Expected Minecraft " + actualGame + " and Witcher's Bestiary " + actualMod);
            return id + "@" + version;
        }
    }

    private static Map<Identifier, List<Resource>> files(ResourceManager manager, String prefix) {
        return manager.findAllResources(prefix, id -> id.getPath().endsWith(".json"));
    }

    private static List<Resource> from(Map<Identifier, List<Resource>> files, String namespace, Resource owner,
                                       String bundledPack) {
        var selected = new ArrayList<Resource>();
        for (var entry : files.entrySet()) {
            if (!entry.getKey().getNamespace().equals(namespace)) continue;
            var sources = entry.getValue();
            if (!owner.getPackId().equals(bundledPack)) {
                sources = sources.stream().filter(resource -> !resource.getPackId().equals(bundledPack)).toList();
            }
            if (sources.isEmpty()) continue;
            selected.add(owned(sources, owner, entry.getKey()));
            require(selected.size() <= 64, "At most 64 JSON files per content type");
        }
        return selected;
    }

    private static void structure(ResourceManager manager, String namespace, Resource owner, Identifier id) {
        require(id.getNamespace().equals(namespace), "Pack structure must use its own namespace: " + id);
        var resource = id.withPath(path -> "structure/" + path + ".nbt");
        owned(manager.getAllResources(resource), owner, resource);
    }

    private static Resource owned(List<Resource> resources, Resource owner, Identifier id) {
        require(resources.size() == 1 && owner.getPackId().equals(resources.getFirst().getPackId()),
                "Missing or conflicting resource " + id);
        return resources.getFirst();
    }

    private static <T> void put(Map<String, T> target, String namespace, String id, T value) {
        require(Identifier.of(id).getNamespace().equals(namespace) && target.putIfAbsent(id, value) == null,
                "Duplicate or foreign ID " + id);
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw QuestJson.invalid(message);
    }
}
