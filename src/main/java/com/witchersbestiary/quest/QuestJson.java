package com.witchersbestiary.quest;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.Function;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

/** Runtime validation includes graph and registry checks beyond the authoring JSON Schema. */
public final class QuestJson {
    static final int MAX_BYTES = 128 * 1024;

    private QuestJson() {}

    static QuestDefinition parse(String source) throws IOException {
        var json = document(source);
        fields(json, "schemaVersion", "id", "type", "title", "description", "npc", "access", "repeatable",
                "start", "requirements", "nodes", "revision", "location", "party", "locations", "placement", "director", "prologue", "dialogueLoops", "village");
        number(json, "schemaVersion", 1, 1);
        var scope = QuestDefinition.Scope.valueOf(string(json, "type", 16));
        if (scope == QuestDefinition.Scope.WORLD) throw invalid("WORLD quests are unsupported");
        QuestDefinition.PartySize party = null;
        if (scope == QuestDefinition.Scope.COOPERATIVE) {
            var size = object(json.get("party"));
            fields(size, "minPlayers", "maxPlayers", "checkpointMembership", "lobby");
            int min = number(size, "minPlayers", 2, QuestParties.MAX_MEMBERS);
            int max = number(size, "maxPlayers", min, QuestParties.MAX_MEMBERS);
            boolean checkpoint = size.has("checkpointMembership") && bool(size, "checkpointMembership");
            QuestDefinition.Lobby lobby = null;
            if (size.has("lobby")) {
                var policy = object(size.get("lobby"));
                fields(policy, "requireReady", "allowNpcJoin", "allowInvites");
                lobby = new QuestDefinition.Lobby(!policy.has("requireReady") || bool(policy, "requireReady"),
                        !policy.has("allowNpcJoin") || bool(policy, "allowNpcJoin"),
                        !policy.has("allowInvites") || bool(policy, "allowInvites"));
                if (checkpoint || json.has("director")) throw invalid("NPC lobbies require a fixed roster and a fixed giver");
            }
            party = new QuestDefinition.PartySize(min, max, checkpoint, lobby);
        } else if (json.has("party")) throw invalid("party requires COOPERATIVE");
        var npc = object(json.get("npc"));
        fields(npc, "entity", "tag");
        String entity = id(npc, "entity");
        if (!Registries.ENTITY_TYPE.containsId(Identifier.of(entity))) throw invalid("Unknown entity " + entity);
        var access = object(json.get("access"));
        fields(access, "mode", "lock");
        String lock = switch (string(access, "mode", 16)) {
            case "INDEPENDENT" -> {
                if (access.has("lock")) throw invalid("INDEPENDENT access cannot have a lock");
                yield null;
            }
            case "EXCLUSIVE" -> id(access, "lock");
            default -> throw invalid("Unknown access mode");
        };

        String quest = id(json, "id");
        var locations = QuestLocationSpec.parse(json, lock);
        var village = QuestVillage.Spec.parse(json);
        if (village != null && (scope != QuestDefinition.Scope.PERSONAL || lock == null
                || !entity.equals("minecraft:villager") || !locations.isEmpty() || json.has("location") || json.has("director")))
            throw invalid("Village quests require personal exclusive access and a villager");
        var nodes = new LinkedHashMap<String, QuestDefinition.Node>();
        var decisions = new HashSet<String>();
        for (var row : list(json, "nodes", 1, 128, Function.identity())) {
            fields(row, "id", "line", "objectives", "choices", "showUnavailable", "checkpoint", "emotion", "onEnter", "speaker", "hint", "decision", "hud", "navigation", "autoAdvance", "speakerSite", "minimumObjectives", "dialogueEntries", "autoAdvanceMessage", "personalClues", "items");
            var objectives = list(row, "objectives", 0, 8, o -> {
                var interaction = QuestScene.interaction(o, quest, locations);
                var authored = o.deepCopy();
                authored.remove("remember");
                authored.remove("optional");
                var remember = o.has("remember") ? key(o, "remember") : null;
                if (remember != null && interaction == null) throw invalid("remember requires a single interaction");
                int count = number(o, "count", 1, interaction == null ? 1024 : 1);
                return new QuestDefinition.Objective(text(o, "label", 128), count, QuestTypes.objective(authored), interaction,
                        o.has("line") ? text(o, "line", 500) : null, remember,
                        o.has("optional") && bool(o, "optional"));
            });
            int required = (int) objectives.stream().filter(objective -> !objective.optional()).count();
            int minimum = row.has("minimumObjectives") ? number(row, "minimumObjectives", 1, required) : required;
            var choices = list(row, "choices", 1, 8, QuestJson::choice);
            var items = list(row, "items", 0, 8, QuestItems.Requirement::read);
            for (var reply : choices) {
                if ((reply.itemStatus() != null || reply.transferItems()) && items.isEmpty())
                    throw invalid("itemStatus and transferItems require node items");
                if (reply.changesItems() && scope != QuestDefinition.Scope.PERSONAL)
                    throw invalid("Inventory changes require PERSONAL quests");
                if (reply.transferItems() && reply.itemStatus() != null && reply.itemStatus() != QuestItems.Status.COMPLETE)
                    throw invalid("transferItems requires the complete item set");
            }
            if (!items.isEmpty() && scope != QuestDefinition.Scope.PERSONAL)
                throw invalid("Item objectives require PERSONAL quests");
            var clues = list(row, "personalClues", 0, 16, clue -> {
                if (scope != QuestDefinition.Scope.COOPERATIVE || !json.getAsJsonObject("party").has("lobby"))
                    throw invalid("personalClues require a cooperative NPC lobby");
                fields(clue, "id", "slot", "label", "line");
                return new QuestDefinition.PersonalClue(key(clue, "id"),
                        number(clue, "slot", 1, json.getAsJsonObject("party").get("minPlayers").getAsInt()),
                        text(clue, "label", 160), text(clue, "line", 500));
            });
            if (clues.stream().map(QuestDefinition.PersonalClue::id).distinct().count() != clues.size())
                throw invalid("Duplicate personal clue");
            String voteId = null;
            boolean unanimous = false;
            if (row.has("decision")) {
                if (party == null) throw invalid("decision requires COOPERATIVE");
                var decision = object(row.get("decision"));
                fields(decision, "id", "mode", "rule");
                switch (string(decision, "mode", 16)) {
                    case "LEADER" -> {
                        if (decision.has("rule") || decision.has("id")) throw invalid("LEADER has no rule or id");
                    }
                    case "VOTE" -> {
                        voteId = key(decision, "id");
                        String rule = string(decision, "rule", 16);
                        unanimous = rule.equals("UNANIMOUS");
                        if (!decisions.add(voteId) || !(unanimous || rule.equals("MAJORITY"))
                                || choices.size() < 2 || choices.stream().anyMatch(choice -> choice.id() == null))
                            throw invalid("VOTE needs a unique decision ID, a supported rule and stable IDs on at least two replies");
                    }
                    default -> throw invalid("Unknown decision mode");
                }
            }
            var ids = new HashSet<String>();
            for (var reply : choices)
                if (reply.id() != null && !ids.add(reply.id())) throw invalid("Duplicate reply " + reply.id());
            var encounters = list(row, "onEnter", 0, 4, value -> QuestEncounters.parse(value, quest, locations))
                    .stream().flatMap(List::stream).toList();
            if (encounters.size() > 12) throw invalid("At most twelve encounter participants per node");
            if (encounters.stream().anyMatch(QuestEncounters.Spawn::defeatAll) && lock == null)
                throw invalid("Combat groups require an exclusive scene lock");
            var tags = new HashSet<String>();
            for (var spawn : encounters)
                if (!tags.add(spawn.tag())) throw invalid("Duplicate enemy tag " + spawn.tag());
            var ordered = new TreeSet<Integer>();
            var sites = new HashSet<String>();
            var interactions = new HashSet<String>();
            for (var objective : objectives) {
                var entry = objective.interaction();
                if (entry != null && !sites.add(entry.site().dimension() + "/" + entry.site().anchor() + "/" + entry.site().location() + "/" + (entry.site().village() ? entry.site().point() : entry.site().pos().asLong())))
                    throw invalid("Multiple objectives at one site in a node");
                if (entry != null && !interactions.add(entry.type() + "/" + entry.id()))
                    throw invalid("Duplicate interaction target " + entry.id());
                if (entry != null && entry.order() != 0 && !ordered.add(entry.order()))
                    throw invalid("Duplicate clue order " + entry.order());
            }
            for (int i = 1; i <= ordered.size(); i++)
                if (!ordered.contains(i)) throw invalid("Clue order must be contiguous from 1");
            boolean autoAdvance = row.has("autoAdvance") && bool(row, "autoAdvance");
            if (autoAdvance && (!items.isEmpty() || choices.stream().anyMatch(QuestDefinition.Choice::changesItems) || !clues.isEmpty() || (locations.isEmpty() && village == null) || (minimum == 0 && encounters.isEmpty()) || voteId != null || choices.size() != 1
                    || choices.getFirst().next() == null || !choices.getFirst().conditions().isEmpty()))
                throw invalid("autoAdvance requires locations, objectives or enemies, and one unconditional next node");
            if (row.has("autoAdvanceMessage") && !autoAdvance) throw invalid("autoAdvanceMessage requires autoAdvance");
            var speakerSite = row.has("speakerSite") ? QuestScene.site(
                    object(row.get("speakerSite")), false).bind(quest, locations) : null;
            if (speakerSite != null && (speakerSite.location() == null || autoAdvance))
                throw invalid("speakerSite requires a named point on a dialogue node");
            var dialogueEntries = new LinkedHashMap<String, String>();
            for (var entry : list(row, "dialogueEntries", 0, 4, Function.identity())) {
                fields(entry, "npc", "next");
                String profile = id(entry, "npc");
                if (village == null || autoAdvance || !objectives.isEmpty() || !encounters.isEmpty()
                        || !village.roles().contains(profile) || dialogueEntries.putIfAbsent(profile, key(entry, "next")) != null)
                    throw invalid("Dialogue entries require distinct village roles and a conversation-only node");
            }
            String node = key(row, "id");
            if (nodes.putIfAbsent(node, new QuestDefinition.Node(text(row, "line", 500), objectives, choices,
                    row.has("showUnavailable") && bool(row, "showUnavailable"),
                    row.has("checkpoint") && bool(row, "checkpoint"), QuestGreeting.emotion(row), encounters,
                    row.has("speaker") ? id(row, "speaker") : null,
                    row.has("hint") ? text(row, "hint", 500) : null, voteId,
                    row.has("hud") ? text(row, "hud", 100) : null, autoAdvance,
                    QuestLocationSpec.navigation(row, quest, locations), speakerSite, minimum, Map.copyOf(dialogueEntries),
                    row.has("autoAdvanceMessage") ? text(row, "autoAdvanceMessage", 500) : null, unanimous, clues, items)) != null)
                throw invalid("Duplicate node " + node);
        }
        String start = key(json, "start");
        boolean loops = json.has("dialogueLoops") && bool(json, "dialogueLoops");
        for (var node : nodes.values()) for (var entry : node.dialogueEntries().entrySet()) {
            var target = nodes.get(entry.getValue());
            if (target == null || target.autoAdvance() || !entry.getKey().equals(target.speaker()))
                throw invalid("Dialogue entry must lead to its own role's conversation: " + entry.getValue());
        }
        validateGraph(start, nodes, loops);
        if (village != null) {
            var startSpeaker = nodes.get(start).speaker();
            if (!village.roles().getFirst().equals(startSpeaker))
                throw invalid("The first village role must speak at the start node");
            for (var node : nodes.values()) {
                if (node.speaker() != null && !village.roles().contains(node.speaker()))
                    throw invalid("Unknown village speaker " + node.speaker());
                if (node.speakerSite() != null) throw invalid("Village speakers use their ordinary schedules");
                for (var spawn : node.encounters()) {
                    var site = spawn.site();
                    if (!site.village() || !village.points().containsKey(site.point()) || !village.points().get(site.point()).combat())
                        throw invalid("Village encounters require surveyed combat points");
                }
                for (var objective : node.objectives()) {
                    if (objective.interaction() == null) continue;
                    var site = objective.interaction().site();
                    if (!site.village() || !village.points().containsKey(site.point()) || village.points().get(site.point()).combat())
                        throw invalid("Village clues require surveyed interaction points");
                }
            }
        }
        var usedSites = new ArrayList<>(QuestLocations.sites(nodes.values()));
        nodes.values().forEach(node -> {
            if (node.navigation() != null) usedSites.add(node.navigation().site());
        });
        for (var site : usedSites)
            if (site.village() && (village == null || !village.points().containsKey(site.point())))
                throw invalid("Unknown village point " + site.point());
        var prologue = json.has("prologue") ? QuestPrologue.parse(object(json.get("prologue"))) : null;
        var location = json.has("location") ? QuestLocations.Layout.parse(object(json.get("location"))) : null;
        if (QuestLocations.sites(nodes.values()).stream().anyMatch(site -> site.anchor() != null
                && (location == null || !quest.equals(site.anchor())))) throw invalid("A relative site must use this quest's location");
        var placement = QuestPlacementRules.parse(json);
        if (placement.strategy() == QuestPlacementRules.Strategy.PREEXISTING_SITE
                && locations.values().stream().anyMatch(site -> site.existing() == null))
            throw invalid("PREEXISTING_SITE requires existing locations");
        return new QuestDefinition(quest, gameplayFingerprint(json),
                json.has("revision") ? number(json, "revision", 1, Integer.MAX_VALUE) : 1, scope,
                text(json, "title", 100), text(json, "description", 500), entity, key(npc, "tag"), lock,
                bool(json, "repeatable"), start, list(json, "requirements", 0, 8, QuestTypes::condition),
                Map.copyOf(nodes), location, party, locations, placement, QuestDirectorRules.parse(json, bool(json, "repeatable")), prologue, village);
    }

    static JsonObject document(String source) throws IOException {
        JsonObject json;
        try (var reader = new JsonReader(new StringReader(source))) {
            reader.setLenient(false);
            json = object(read(reader, 0));
            if (reader.peek() != JsonToken.END_DOCUMENT) throw invalid("Trailing data");
        }
        return json;
    }

    private static QuestDefinition.Choice choice(JsonObject json) {
        fields(json, "label", "conditions", "actions", "next", "ending", "id", "emotion", "presentation", "close", "itemStatus", "transferItems", "grantItems");
        if (json.has("next") == json.has("ending")) throw invalid("Each choice needs exactly one next or ending");
        QuestDefinition.Ending ending = null;
        if (json.has("ending")) {
            var value = object(json.get("ending"));
            fields(value, "id", "text", "crowns", "failed", "summary", "document", "rewards");
            boolean failed = bool(value, "failed");
            ending = new QuestDefinition.Ending(key(value, "id"), text(value, "text", 500),
                    number(value, "crowns", 0, failed ? 0 : QuestRewards.MAX_CROWNS), failed,
                    value.has("summary") ? text(value, "summary", 100) : null,
                    value.has("document") ? QuestScene.document(object(value.get("document")), "witchersbestiary:quest_ending") : null,
                    list(value, "rewards", 0, failed ? 0 : 8, QuestItemReward::read));
        }
        return new QuestDefinition.Choice(text(json, "label", 160), DialoguePackets.Style.parse(json), json.has("id") ? key(json, "id") : null, QuestGreeting.emotion(json),
                list(json, "conditions", 0, 8, QuestTypes::condition), list(json, "actions", 0, 8, QuestTypes::action),
                ending == null ? key(json, "next") : null, ending, json.has("close") && bool(json, "close"),
                json.has("itemStatus") ? QuestItems.Status.valueOf(string(json, "itemStatus", 8)) : null,
                json.has("transferItems") && bool(json, "transferItems"),
                list(json, "grantItems", 0, 8, QuestItemReward::read));
    }

    private static void validateGraph(String start, Map<String, QuestDefinition.Node> nodes, boolean loops) {
        var visited = new HashSet<String>();
        visit(start, nodes, visited, new LinkedHashSet<>(), new HashMap<>(), loops);
        if (loops) {
            var canFinish = new HashSet<String>();
            boolean changed;
            do {
                changed = false;
                for (var row : nodes.entrySet())
                    if (row.getValue().choices().stream().anyMatch(choice ->
                            choice.ending() != null || canFinish.contains(choice.next()))
                            || row.getValue().dialogueEntries().values().stream().anyMatch(canFinish::contains))
                        changed |= canFinish.add(row.getKey());
            } while (changed);
            if (canFinish.size() != nodes.size()) throw invalid("Dialogue without a terminal route");
        }
        if (visited.size() != nodes.size()) {
            var unreachable = new TreeSet<>(nodes.keySet());
            unreachable.removeAll(visited);
            throw invalid("Unreachable nodes " + unreachable);
        }
    }

    private static void visit(String id, Map<String, QuestDefinition.Node> nodes, Set<String> visited,
                              Set<String> path, Map<String, QuestDefinition.Ending> endings, boolean loops) {
        if (path.contains(id) && (!loops || path.stream().dropWhile(node -> !node.equals(id)).anyMatch(node -> nodes.get(node).autoAdvance())))
            throw invalid("Cycle at node " + id);
        if (!visited.add(id)) return;
        var node = nodes.get(id);
        if (node == null) throw invalid("Unknown node " + id);
        path.add(id);
        for (var choice : node.choices()) {
            if (choice.next() != null) {
                visit(choice.next(), nodes, visited, path, endings, loops);
            } else {
                var previous = endings.putIfAbsent(choice.ending().id(), choice.ending());
                if (previous != null && !previous.equals(choice.ending()))
                    throw invalid("Conflicting ending " + choice.ending().id());
            }
        }
        for (String target : node.dialogueEntries().values()) visit(target, nodes, visited, path, endings, loops);
        path.remove(id);
    }

    private static JsonElement read(JsonReader reader, int depth) throws IOException {
        if (depth > 24) throw invalid("JSON nesting exceeds 24");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                var result = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (result.has(key)) throw invalid("Duplicate JSON property " + key);
                    result.add(key, read(reader, depth + 1));
                }
                reader.endObject();
                yield result;
            }
            case BEGIN_ARRAY -> {
                var result = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) result.add(read(reader, depth + 1));
                reader.endArray();
                yield result;
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            case NUMBER -> new JsonPrimitive(new BigDecimal(reader.nextString()));
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> { reader.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw invalid("Expected JSON value");
        };
    }

    public static void fields(JsonObject json, String... keys) {
        var allowed = Set.of(keys);
        for (var key : json.keySet()) if (!allowed.contains(key)) throw invalid("Unknown field " + key);
    }

    static JsonObject object(JsonElement value) {
        if (value == null || !value.isJsonObject()) throw invalid("Expected object");
        return value.getAsJsonObject();
    }

    static QuestText text(JsonObject json, String field, int limit) {
        var row = json.get(field);
        if (row == null || !row.isJsonObject()) return QuestText.literal(string(json, field, limit));
        var translated = row.getAsJsonObject();
        fields(translated, "key", "fallback");
        String key = string(translated, "key", 160);
        if (!key.matches("[a-z0-9_./:-]+")) throw invalid("Invalid translation key " + key);
        return new QuestText(key, string(translated, "fallback", limit));
    }

    public static String string(JsonObject json, String key, int max) {
        var field = json.get(key);
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isString())
            throw invalid("Expected text for " + key);
        String value = field.getAsString();
        if (value.isBlank() || value.length() > max) throw invalid("Invalid text length for " + key);
        return value;
    }

    static String key(JsonObject json, String key) {
        String value = string(json, key, 64);
        if (!value.matches("[a-z0-9_.-]+")) throw invalid("Invalid key " + key);
        return value;
    }

    public static String id(JsonObject json, String key) {
        String value = string(json, key, 128);
        if (!value.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) throw invalid("Invalid identifier " + key);
        return value;
    }

    public static int number(JsonObject json, String key, int min, int max) {
        var field = json.get(key);
        if (field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isNumber()) {
            try {
                int value = field.getAsBigDecimal().intValueExact();
                if (value >= min && value <= max) return value;
            } catch (ArithmeticException ignored) { /* Report bounds with the field name. */ }
        }
        throw invalid("Expected integer " + key + " in " + min + ".." + max);
    }

    static boolean bool(JsonObject json, String key) {
        var field = json.get(key);
        if (field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isBoolean())
            return field.getAsBoolean();
        throw invalid("Expected boolean " + key);
    }

    static <T> List<T> list(JsonObject json, String key, int min, int max, Function<JsonObject, T> convert) {
        if (!json.has(key) && min == 0) return List.of();
        var field = json.get(key);
        if (field == null || !field.isJsonArray() || field.getAsJsonArray().size() < min
                || field.getAsJsonArray().size() > max) throw invalid("Invalid array " + key);
        var result = new ArrayList<T>();
        for (var row : field.getAsJsonArray()) result.add(convert.apply(object(row)));
        return List.copyOf(result);
    }

    private static String gameplayFingerprint(JsonObject document) {
        var gameplay = document.deepCopy();
        for (var entry : gameplay.getAsJsonArray("nodes")) {
            for (var choice : entry.getAsJsonObject().getAsJsonArray("choices")) {
                choice.getAsJsonObject().remove("presentation");
            }
        }
        if (gameplay.has("prologue")) {
            for (var page : gameplay.getAsJsonObject("prologue").getAsJsonArray("pages")) {
                for (var reply : page.getAsJsonObject().getAsJsonArray("replies")) {
                    reply.getAsJsonObject().remove("presentation");
                }
            }
        }
        return fingerprint(gameplay.toString());
    }

    private static String fingerprint(String json) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }
}
