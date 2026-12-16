package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

public final class QuestDirectorTests implements FabricGameTest {
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);
    private static final long FINISHED = 1_000_000L;
    private static final String DIRECTOR = """
            "enabled":true,"category":"village","themes":["mystery"],"mechanics":["dialogue"],
            "estimatedMinutes":10,"journey":"LOCAL","weight":80,"offerSources":["STORY_NPC"]
            """;

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06d-selection")
    public void policiesAndWeights(TestContext test) throws Exception {
        var once = quest("once", "ONCE", false, false, "");
        var cooldown = quest("cooldown", "AFTER_COOLDOWN", true, false,
                ",\"cooldownMinutes\":2,\"minimumOtherQuests\":1");
        var manual = quest("manual", "MANUAL_ONLY", true, false, "");
        var repeat = quest("repeat", "REPEATABLE", true, false, "");
        var completed = completion(FINISHED);
        var history = Map.of(once.id(), completed, cooldown.id(), completed, manual.id(), completed, repeat.id(), completed);
        test.assertTrue(once.director().sources().contains(QuestDirectorRules.Source.STORY_NPC)
                && once.director().themes().equals(Set.of("mystery")), "Metadata decoded");
        test.assertTrue("ONCE".equals(QuestHistory.restriction(once, history, FINISHED, true)), "ONCE cannot be manually bypassed");
        test.assertTrue("MANUAL_ONLY".equals(QuestHistory.restriction(manual, history, FINISHED, false))
                && QuestHistory.restriction(manual, history, FINISHED, true) == null, "Manual-only gates completed stories");
        test.assertTrue("RECENT".equals(QuestHistory.restriction(repeat, history, FINISHED, false))
                && QuestHistory.restriction(repeat, history, FINISHED, true) == null, "Recent stories excluded from automatic selection");
        var afterOther = Map.of(cooldown.id(), completed, repeat.id(), completion(FINISHED + 10));
        test.assertTrue("COOLDOWN".equals(QuestHistory.restriction(cooldown, afterOther, FINISHED + 119_999, true))
                && "COOLDOWN".equals(QuestHistory.restriction(cooldown, history, FINISHED + 120_000, true))
                && QuestHistory.restriction(cooldown, afterOther, FINISHED + 120_000, true) == null, "Both cooldown boundaries checked");
        var locked = QuestJson.parse(source("locked", "ONCE", false, false, "")
                .replace("\"director\":{", "\"director\":{\"requires\":[{\"quest\":\"fixture:once\",\"ending\":\"done\",\"flag\":\"answer\",\"value\":\"peace\"}],"));
        test.assertTrue("PREREQUISITE".equals(QuestHistory.restriction(locked, Map.of(), FINISHED, false))
                && QuestHistory.restriction(locked, history, FINISHED, false) == null, "Earlier ending and saved flag required");
        var catalog = Map.of(once.id(), once, repeat.id(), repeat);
        int fresh = QuestDirector.weight(repeat, List.of(Map.of(), Map.of(), Map.of(repeat.id(), completed)), catalog, List.of());
        int played = QuestDirector.weight(repeat, List.of(Map.of(repeat.id(), completed), Map.of(repeat.id(), completed),
                Map.of()), catalog, List.of());
        int recentOffer = QuestDirector.weight(repeat, List.of(Map.of(), Map.of(), Map.of(repeat.id(), completed)), catalog, List.of(repeat.id()));
        test.assertTrue(fresh > played && fresh > recentOffer && played > 0, "Party majority and recent offer modify positive weights");
        var choices = List.of(new QuestDirector.Weighted<>("new", 3), new QuestDirector.Weighted<>("old", 1));
        var random = new Random(104);
        int drawn = 0;
        for (int i = 0; i < 400; i++) if ("new".equals(QuestDirector.draw(choices, random))) drawn++;
        test.assertTrue(drawn >= 260 && drawn <= 340, "Weighted draw keeps both outcomes and favors new stories");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06d-history")
    public void partyHistorySurvivesRosterChangeAndJournalReplay(TestContext test) throws Exception {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        var d = UUID.randomUUID();
        var quest = quest("party", "ONCE", true, true, "");
        var questId = quest.id();
        var origin = new QuestHistory.Origin(QuestDirectorRules.Source.STORY_NPC, UUID.randomUUID());
        var folder = Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "director-test-");
        var journal = new QuestJournal(folder.resolve("journal"));
        var ledger = new QuestLedger();
        ledger.openJournal(journal);
        var parties = new QuestParties(folder.resolve("parties.dat"), ledger);
        var engine = new QuestEngine(ledger, Map.of(questId, quest), parties, ignored -> true);
        parties.create(a, 1);
        join(parties, a, b);
        var key = engine.key(a, questId);
        test.assertTrue(engine.roster(key).size() == 2 && engine.start(a, key, quest, EMPTY, origin), "Two players can accept");
        parties.create(c, 1);
        join(parties, c, d);
        var other = engine.key(c, questId);
        test.assertTrue(engine.offer(c, other, quest, EMPTY) == QuestEngine.Offer.BUSY, "EXCLUSIVE blocks competing groups");
        var run = ledger.run(key);
        run = run.cooperative(run.participants, null, run.participation.decide("council", "peace"));
        var ending = quest.nodes().get(quest.start()).choices().getFirst().ending();
        test.assertTrue(ledger.finish(key, ending, Map.of("answer", "peace"), run), "Durable ending and payout");
        var result = ledger.result(key);
        test.assertTrue(result.payout().recipients().equals(Set.of(a, b)) && result.pending(a) && result.pending(b), "Individual payout roster");
        test.assertTrue(ledger.confirm(key, result, b) && ledger.result(key).pending(a), "Independent receipts");
        var restored = new QuestLedger();
        restored.openJournal(new QuestJournal(folder.resolve("journal")));
        var loaded = restored.history(b).get(questId);
        test.assertTrue(loaded != null && loaded.count() == 1 && loaded.first() > 0 && loaded.last() == loaded.first()
                && loaded.ending().equals("done") && loaded.origin().equals(origin) && loaded.decisions().get("answer").equals("peace")
                && loaded.decisions().get("vote:council").equals("peace"),
                "Completion, choices, and source restored");
        test.assertTrue(restored.result(key).pending(a) && !restored.result(key).pending(b), "History and receipts restored together");
        test.assertTrue(parties.leave(b, 3).equals("left"), "Member leaves after completion");
        join(parties, c, b);
        test.assertTrue(engine.roster(other).size() == 3 && engine.offer(c, other, quest, EMPTY) == QuestEngine.Offer.REQUIREMENTS,
                "Previous ONCE follows the participant into a three-player party");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06d-offers")
    public void stableOfferPersistenceAndLegacyHistory(TestContext test) {
        var actor = UUID.randomUUID();
        var origin = new QuestHistory.Origin(QuestDirectorRules.Source.STORY_NPC, UUID.randomUUID());
        var key = new QuestOfferRegistry.Key(new QuestLedger.Owner(actor, false), origin, "fixture:keeper");
        var offer = new QuestOfferRegistry.Offer(UUID.randomUUID(), "fixture:once", "fingerprint", false, "camp MICRO");
        var batch = new QuestOfferRegistry.Batch(FINISHED, Set.of(actor), List.of(offer), "fixture:camp", offer.quest(), List.of(offer.quest()));
        var registry = new QuestOfferRegistry();
        registry.put(key, batch);
        registry.put(key, batch);
        var restored = QuestOfferRegistry.read(registry.writeNbt(new NbtCompound(), null), null);
        test.assertTrue(restored.get(key).equals(batch) && restored.get(key).offers().getFirst().id().equals(offer.id()),
                "Target, source, layout, TTL, pending and original offer ID round trip");
        restored.refresh(key);
        test.assertTrue(restored.get(key).expires() == 0 && restored.recent(key).equals(batch.recent()), "Refresh retains rotation memory");
        var legacy = new QuestLedger.Result(5, "done", false, 0, true, Map.of("answer", "peace"), Set.of());
        var old = QuestHistory.migrate(new QuestLedger.Key(actor, offer.quest()), legacy).get(actor);
        test.assertTrue(old.count() == 5 && old.last() == 0 && "done".equals(old.ending()), "Legacy count and ending retained, date unknown");
        test.complete();
    }

    private static QuestHistory.Completion completion(long date) {
        return new QuestHistory.Completion(1, date, date, "done", false, Map.of("answer", "peace"), null);
    }

    private static void join(QuestParties parties, UUID leader, UUID member) {
        if (!parties.invite(leader, member, 2).equals("invited") || !parties.respond(member, leader, true, 2).equals("joined"))
            throw new IllegalStateException("Party fixture could not join");
    }

    private static QuestDefinition quest(String name, String mode, boolean repeatable, boolean party, String options) throws Exception {
        return QuestJson.parse(source(name, mode, repeatable, party, options));
    }

    private static String source(String name, String mode, boolean repeatable, boolean party, String options) {
        return """
                {"schemaVersion":1,"id":"fixture:%s","type":"%s","title":"Trial","description":"Speak at the camp",
                 "npc":{"entity":"minecraft:villager","tag":"wb_test"},
                 "access":{"mode":"EXCLUSIVE","lock":"fixture:camp"},
                 "repeatable":%b,%s
                 "start":"talk","director":{%s,"repeat":{"mode":"%s"%s}},
                 "nodes":[{"id":"talk","line":"Speak","choices":[{"label":"Finish",
                 "ending":{"id":"done","text":"Finished","crowns":4,"failed":false}}]}]}
                """.formatted(name, party ? "COOPERATIVE" : "PERSONAL", repeatable,
                party ? "\"party\":{\"minPlayers\":2,\"maxPlayers\":3}," : "", DIRECTOR, mode, options);
    }
}
