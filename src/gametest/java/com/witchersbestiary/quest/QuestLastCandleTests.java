package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

public final class QuestLastCandleTests implements FabricGameTest {
    private static final String ID = "last_candle:last_candle";
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qp01-endings")
    public void canonicalBranchesAndLedger(TestContext test) throws Exception {
        verify(test, "a", "c01", "c02", 22);
        verify(test, "b", "c03", "c02", 18);
        verify(test, "a", "c01", "c03", 22);
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qp013-activation")
    public void existingSiteBindsWithoutWarmup(TestContext test) throws Exception {
        var quest = definition();
        var world = test.getWorld();
        var giver = test.getAbsolutePos(new net.minecraft.util.math.BlockPos(0, 40, 0));
        var path = Files.createTempDirectory(world.getServer().getSavePath(WorldSavePath.ROOT), "candle-site-");
        var journal = new QuestJournal(path);
        var sites = new QuestAdventureLocations(world.getServer(), java.util.List.of(quest), journal);
        var cottage = quest.locations().get("cottage");
        for (var point : cottage.points().values()) world.getChunk(giver.add(point));
        test.assertTrue(sites.status(quest, world, giver) == QuestAdventureLocations.Status.READY,
                "An existing site offer is independent of the expiring terrain cache");
        test.assertTrue(!sites.bindExisting(quest, world, giver) && !sites.hasScene(ID),
                "Invalid landmarks leave no saved scene");
        for (var objective : QuestLocations.sites(quest.nodes().values())) {
            if (objective.block() == null) continue;
            var block = net.minecraft.registry.Registries.BLOCK.get(net.minecraft.util.Identifier.of(objective.block()));
            world.setBlockState(giver.add(cottage.points().get(objective.point())), block.getDefaultState(), net.minecraft.block.Block.FORCE_STATE);
        }
        test.assertTrue(sites.bindExisting(quest, world, giver), "Verified existing points are bound immediately");
        var reopened = new QuestAdventureLocations(world.getServer(), java.util.List.of(quest), journal);
        test.assertTrue(reopened.hasScene(ID) && reopened.status(quest, world, giver) == QuestAdventureLocations.Status.READY,
                "Only the scene anchor needs to be saved");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qp014-dialogue-identity")
    public void dialogueHistoryIdentity(TestContext test) {
        var run = UUID.randomUUID();
        var key = QuestDialogue.historyKey(ID, run, "first", "tell", 0);
        test.assertTrue(key.equals(QuestDialogue.historyKey(ID, run, "first", "tell", 3)),
                "Explicit option IDs survive reordering");
        test.assertTrue(!key.equals(QuestDialogue.historyKey(ID, run, "other", "tell", 0))
                        && !key.equals(QuestDialogue.historyKey(ID, UUID.randomUUID(), "first", "tell", 0))
                        && !key.equals(QuestDialogue.historyKey("other:quest", run, "first", "tell", 0)),
                "Dialogue identity includes the node, quest, and instance");
        test.assertTrue(!QuestDialogue.historyKey(ID, null, "prologue/page", null, 0)
                        .equals(QuestDialogue.historyKey(ID, null, "prologue/page", null, 1)),
                "Legacy authored position distinguishes options with no ID");
        test.complete();
    }

    private static void verify(TestContext test, String branch, String first, String second, int crowns) throws Exception {
        var quest = definition();
        var path = Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "candle-");
        var proof = new Run(quest, path);
        var outsider = UUID.randomUUID();
        test.assertTrue(proof.engine.offer(proof.actor, proof.key, quest, EMPTY) == QuestEngine.Offer.AVAILABLE
                && proof.ledger.run(proof.key) == null, "Viewing the offer is free of a quest instance");
        test.assertTrue(proof.engine.start(proof.key, quest, EMPTY), "Accept");
        var start = proof.ledger.run(proof.key);
        test.assertTrue("true".equals(start.flags.get("f_accepted"))
                && QuestObjective.of(quest.nodes().get(start.node), start, EMPTY).done() == 0, "Acceptance and agenda are committed together");
        test.assertTrue(!proof.engine.start(new QuestLedger.Key(outsider, ID), quest, EMPTY), "Exclusive");
        test.assertTrue(!proof.interact("bedroom_unlock", "interact_with_object"), "Early bedroom progress blocked");
        test.assertTrue(!QuestPresentation.hasDoorPermission(proof.engine, proof.ledger, proof.actor, ID, "f_key_granted"),
                "An accepted investigation still needs Velimir's key");
        proof.reload("st10");
        test.assertTrue(proof.interact(first, "investigate_clue"), "First clue");
        var legacy = proof.ledger.run(proof.key);
        var legacyFlags = new java.util.HashMap<>(legacy.flags);
        legacyFlags.remove("f_accepted");
        test.assertTrue(proof.ledger.update(proof.key, legacy.withFlags(legacyFlags)), "Persist QP-01.2 format");
        proof.reload("st10");
        proof.engine.recoverPrologueFlag(proof.actor);
        var resumed = proof.ledger.run(proof.key);
        test.assertTrue(resumed.instance.equals(legacy.instance) && "true".equals(resumed.flags.get("f_accepted"))
                && QuestObjective.of(quest.nodes().get(resumed.node), resumed, EMPTY).done() == 1, "Restore acceptance with the original clue and instance");
        test.assertTrue(!proof.interact(first, "investigate_clue") && !proof.choose("report"), "Duplicate cannot unlock");
        test.assertTrue(proof.interact(second, "investigate_clue"), "Second distinct clue");
        var ready = proof.ledger.run(proof.key);
        var objective = QuestObjective.of(quest.nodes().get(ready.node), ready, EMPTY);
        test.assertTrue(objective.done() == 2 && !objective.countVisible()
                && objective.label().fallback().contains("Велимиру"), "Two clues change the objective to reporting");
        proof.reload("st10");
        proof.chooseRequired("report", "d_investigate_01");
        proof.chooseRequired("d", "d_investigate_05");
        proof.chooseRequired("b", "d_key_transfer");
        proof.chooseRequired("a", "st20");
        proof.reload("st20");
        test.assertTrue(QuestPresentation.hasDoorPermission(proof.engine, proof.ledger, proof.actor, ID, "f_key_granted")
                        && !QuestPresentation.hasDoorPermission(proof.engine, proof.ledger, outsider, ID, "f_key_granted"),
                "Reloaded bedroom permission belongs to the key holder");
        test.assertTrue(!proof.engine.dispatch(outsider, proof.event("bedroom_unlock", "interact_with_object")), "Foreign use rejected");
        test.assertTrue(proof.interact("bedroom_unlock", "interact_with_object"), "Bedroom permission");
        proof.reload("st30");
        test.assertTrue(proof.interact("c06","investigate_clue") && !proof.interact("c06","investigate_clue"), "One credit for the wick");
        test.assertTrue(proof.interact("c08","read_document"), "Instructions");
        proof.reload("d_reveal_01");
        proof.chooseRequired("a", "d_reveal_02");
        proof.chooseRequired("a", "d_reveal_05");
        proof.chooseRequired("a", "d_reveal_06");
        test.assertTrue(!proof.choose("b"), "The optional note has not been read");
        proof.chooseRequired("a", "d_reveal_08");
        proof.chooseRequired("b", "d_reveal_13");
        proof.chooseRequired("a", "d_reveal_17");
        proof.chooseRequired("a", "d_reveal_18");
        test.assertTrue(!proof.choose("a"), "Choice blocked until confession");
        proof.chooseRequired("a_return", "d_reveal_07");
        test.assertTrue(!proof.choose("b"), "The optional letter has not been read");
        proof.chooseRequired("c", "d_reveal_12");
        proof.chooseRequired("a", "d_reveal_11");
        proof.chooseRequired("a", "d_reveal_15");
        proof.chooseRequired("a", "d_reveal_18");
        proof.chooseRequired("a", "d_reveal_19");
        String selected = branch.equals("a") ? "d_choice_testimony" : "d_choice_silence";
        proof.chooseRequired(branch, selected);
        proof.reload(selected);
        test.assertTrue(branch.equals(proof.ledger.run(proof.key).flags.get("qp01_ending")), "Saved irreversible branch");
        String ending = "d_end_" + branch;
        proof.chooseRequired("a", ending+"_01");
        proof.chooseRequired("a", ending+"_02");
        proof.chooseRequired("a", "st50"+branch+"_wick");
        proof.reload("st50"+branch+"_wick");
        test.assertTrue(proof.interact("release_wick","interact_with_object"), "Release the wick");
        if (branch.equals("b"))
            test.assertTrue(proof.interact("grave_farewell","interact_with_object"), "Farewell in the yard");
        proof.chooseRequired("a", ending+"_04");
        proof.chooseRequired("a", ending+"_06");
        test.assertTrue(proof.choose("a"), "Complete");
        proof.reload(null);
        var record = proof.ledger.result(proof.key);
        test.assertTrue(record != null && record.crowns() == crowns && "true".equals(record.flags().get("f_echo_released"))
                && (quest.journalEnding(record.ending()).document() != null) == branch.equals("a"), "Saved result and personal document");
        test.assertTrue(proof.engine.claim(proof.key, (token, amount) -> token == 1 && amount == crowns), "Claim exact reward");
        test.assertTrue(!proof.engine.claim(proof.key, (token, amount) -> true), "No duplicate reward");
        test.assertTrue(proof.engine.offer(outsider, new QuestLedger.Key(outsider, ID), quest, EMPTY) == QuestEngine.Offer.AVAILABLE,
                "Another player can take their own story");
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "wb02-dialogue")
    public void presentationChangesPreserveQuestIdentity(TestContext test) throws Exception {
        var source = QuestJson.document(sourceText());
        var current = QuestJson.parse(source.toString());
        var choice = source.getAsJsonArray("nodes").get(0).getAsJsonObject()
                .getAsJsonArray("choices").get(0).getAsJsonObject();
        choice.remove("presentation");
        var legacy = QuestJson.parse(source.toString());
        test.assertTrue(current.fingerprint().equals(legacy.fingerprint()), "Presentation preserves saved runs");
        choice.addProperty("label", "Different reply");
        test.assertTrue(!current.fingerprint().equals(QuestJson.parse(source.toString()).fingerprint()),
                "Other edits retain quest version checks");
        test.complete();
    }

    private static QuestDefinition definition() throws Exception { return QuestJson.parse(sourceText()); }

    private static String sourceText() throws Exception {
        var root = Path.of("").toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("build.gradle"))) root = root.getParent();
        if (root == null) throw new IllegalStateException("Project root needed for Last Candle GameTest");
        return Files.readString(root.resolve("examples/quest-packs/last-candle/quests/last_candle.json"));
    }

    private static final class Run {
        final QuestDefinition quest;
        final Path journal;
        final UUID actor = UUID.randomUUID();
        final QuestLedger.Key key = new QuestLedger.Key(actor, ID);
        QuestLedger ledger;
        QuestEngine engine;

        Run(QuestDefinition quest, Path journal) {
            this.quest = quest;
            this.journal = journal;
            reload(null);
        }

        void reload(String node) {
            ledger = new QuestLedger();
            ledger.openJournal(new QuestJournal(journal));
            engine = new QuestEngine(ledger, Map.of(ID, quest));
            var current = ledger.run(key);
            if (!java.util.Objects.equals(node, current == null ? null : current.node))
                throw new IllegalStateException("Journal did not retain " + node);
        }

        QuestTypes.Event event(String id, String type) {
            var run = ledger.run(key);
            return new QuestTypes.Event(type, "last_candle:"+id, run.instance, null, null,
                    QuestScene.unique(run.instance, run.node, type, id));
        }

        boolean interact(String id, String type) { return engine.dispatch(actor, event(id, type)); }

        boolean choose(String id) {
            var run = ledger.run(key);
            var choices = quest.nodes().get(run.node).choices();
            for (int i=0; i<choices.size(); i++) {
                if (id.equals(choices.get(i).id()))
                    return engine.choose(actor, key, quest, run.instance, run.node, i, new QuestTypes.Context(run.flags, ignored -> 0));
            }
            throw new IllegalStateException("Missing reply " + run.node + "/" + id);
        }

        void chooseRequired(String id, String target) {
            if (!choose(id) || !target.equals(ledger.run(key).node))
                throw new IllegalStateException("Reply did not reach " + target);
        }
    }
}
