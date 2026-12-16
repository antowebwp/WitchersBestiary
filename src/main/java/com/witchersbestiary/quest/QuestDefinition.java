package com.witchersbestiary.quest;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

record QuestDefinition(String id, String fingerprint, int revision, Scope scope, QuestText title, QuestText description,
                       String entity, String tag, String lock, boolean repeatable, String start,
                       List<Predicate<QuestTypes.Context>> requirements, Map<String, Node> nodes, QuestLocations.Layout location, PartySize party,
                       Map<String, QuestLocationSpec> locations, QuestPlacementRules placement, QuestDirectorRules director, QuestPrologue prologue, QuestVillage.Spec village) {
    boolean accepts(String saved) {
        // Exact migration pair for the bundled mill presentation update. Custom scenario edits still require a matching hash.
        return fingerprint.equals(saved) || id.equals("witchersbestiary:blood_at_old_mill")
                && fingerprint.equals("1005632a8d195511ac62fa2a31e87869ae93c239c618822ceaac26467da82892")
                && saved.equals("ef3ecadd6d6622fe302217f6e857390b937d7752241fc20fe65aba4b64ca964e");
    }

    Ending journalEnding(String id) {
        return nodes.values().stream().flatMap(node -> node.choices().stream()).map(Choice::ending)
                .filter(ending -> ending != null && ending.summary() != null && ending.id().equals(id))
                .findFirst().orElse(null);
    }

    enum Scope { PERSONAL, COOPERATIVE, WORLD }

    record PartySize(int minPlayers, int maxPlayers, boolean checkpointMembership, Lobby lobby) {}
    record Lobby(boolean requireReady, boolean allowNpcJoin, boolean allowInvites) {}
    record PersonalClue(String id, int slot, QuestText label, QuestText line) {}

    record Node(QuestText line, List<Objective> objectives, List<Choice> choices, boolean showUnavailable,
                boolean checkpoint, String emotion, List<QuestEncounters.Spawn> encounters,
                String speaker, QuestText hint, String voteId, QuestText hud, boolean autoAdvance,
                QuestLocationSpec.Navigation navigation, QuestScene.Site speakerSite, int minimumObjectives, Map<String, String> dialogueEntries, QuestText autoAdvanceMessage, boolean unanimous, List<PersonalClue> personalClues,
                List<QuestItems.Requirement> items) {}
    record Objective(QuestText label, int count, Predicate<QuestTypes.Event> matches,
                     QuestScene.Interaction interaction, QuestText line, String remember, boolean optional) {}
    record Choice(QuestText label, DialoguePackets.Style style, String id, String emotion, List<Predicate<QuestTypes.Context>> conditions,
                  List<QuestTypes.Action> actions, String next, Ending ending, boolean close,
                  QuestItems.Status itemStatus, boolean transferItems, List<QuestItemReward> grantItems) {
        boolean changesItems() { return transferItems || !grantItems.isEmpty(); }
    }
    record Ending(String id, QuestText text, int crowns, boolean failed, QuestText summary, QuestScene.Document document, List<QuestItemReward> items) {
        boolean hasReward() { return crowns > 0 || !items.isEmpty(); }
        Ending(String id, QuestText text, int crowns, boolean failed, QuestText summary) {
            this(id, text, crowns, failed, summary, null, List.of());
        }
    }
}
