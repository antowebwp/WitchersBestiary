package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

public final class QuestSeventhNameTests implements FabricGameTest {
    private static final String ID = "seventh_name:seventh_name";

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "nq02")
    public void publicAndPrivateLedgerRoutes(TestContext test) throws Exception {
        var world = test.getWorld();
        var catalog = QuestPackCatalog.load(world.getServer(), Set.of());
        var quest = catalog.quests().get(ID);
        var source = java.nio.file.Path.of("").toAbsolutePath();
        while (source != null && !Files.exists(source.resolve("build.gradle"))) source = source.getParent();
        if (source == null) throw new IllegalStateException("Project root needed for Seventh Name GameTest");
        var pack = source.resolve("examples/quest-packs/seventh-name");
        boolean zipPresent = Files.isRegularFile(world.getServer().getSavePath(WorldSavePath.DATAPACKS)
                .resolve("witchersbestiary-seventh-name-1.0.1.zip"));
        if (zipPresent) test.assertTrue(quest != null, "External Seventh Name ZIP loaded");
        if (quest == null) quest = QuestJson.parse(Files.readString(pack.resolve("quests/seventh_name.json")));
        for (String id : Set.of("prokhor", "yarina")) {
            var profile = catalog.npcs().get("seventh_name:" + id);
            if (profile == null && !zipPresent)
                profile = QuestNpc.parse(QuestJson.document(Files.readString(pack.resolve("npcs/" + id + ".json"))));
            test.assertTrue(profile != null && profile.appearance() != null && ID.equals(profile.quest()),
                    "Registered speaking profile " + id);
        }

        verify(test, quest, 0, "public", 90, false);
        verify(test, quest, 1, "private", 120, true);
        test.complete();
    }

    private static void verify(TestContext test, QuestDefinition quest, int branch, String ending, int crowns,
                               boolean optional) throws Exception {
        var root = test.getWorld().getServer().getSavePath(WorldSavePath.ROOT);
        var journal = Files.createTempDirectory(root, "nq02-" + ending);
        var owner = new QuestLedger.Key(UUID.randomUUID(), ID);
        var visitor = new QuestLedger.Key(UUID.randomUUID(), ID);
        var route = new Route(quest, new QuestJournal(journal), owner);
        test.assertTrue(route.engine.start(owner, quest, context(Map.of())), "Start contract");
        test.assertTrue(!route.engine.start(visitor, quest, context(Map.of())), "Second player excluded");

        route.to("nq02_s02", 0);
        for (String node : new String[]{"yar_search", "yar_sister", "yar_register", "vestibule"}) route.to(node, 0);
        test.assertTrue(route.event("read_document", "c03"), "The register can precede the slab");
        route.reopen();
        test.assertTrue("true".equals(route.run().flags.get("register_read")) && !route.choose(0),
                "Early register persisted and alone cannot unlock confrontation");
        test.assertTrue(route.event("investigate_clue", "c02"), "Read slab");
        for (String node : new String[]{"confront_01", "confront_02", "confront_work", "nq02_s03"}) route.to(node, 0);
        test.assertTrue(route.event("interact_with_object", "efim_marker")
                && route.event("investigate_clue", "c04") && route.run().node.equals("nq02_s04"),
                "Both latch and grave marker arm the encounter");

        var run = route.run();
        var spawn = quest.nodes().get(run.node).encounters().getFirst();
        test.assertTrue(quest.nodes().get(run.node).encounters().size() == 1, "Only one combat slot");
        var binding = new QuestEncounters.Binding(owner.player(), ID, run.instance, run.node, spawn.tag());
        test.assertTrue(route.ledger.update(owner, run.update(run.progress, false, run.receipts,
                Map.of(spawn.tag(), QuestEncounters.ISSUED))), "Record the encounter fixture as issued");
        var kill = new QuestTypes.Event("kill", spawn.entity(), run.instance, binding.entityId(), spawn.tag(), binding.entityId());
        test.assertTrue(!route.engine.dispatch(visitor.player(), kill), "Outsider cannot report the kill");
        route.reopen();
        test.assertTrue(route.engine.dispatch(owner.player(), kill) && route.run().node.equals("nq02_s05"),
                "Bound defeat advances after reopening");
        test.assertTrue(!route.engine.dispatch(owner.player(), kill), "Defeat cannot advance twice");

        test.assertTrue(route.event("read_document", "c08") && route.event("investigate_clue", "c07") && !route.choose(0),
                "Evidence is unordered, with the vent required");
        if (optional) {
            test.assertTrue(route.event("read_document", "d03") && route.event("read_document", "c05"), "Optional documents");
        }
        test.assertTrue(route.event("investigate_clue", "c06"), "Inspect vent");
        route.to("nq02_s06", 0);
        for (String node : new String[]{"conf_smoke", "conf_knock", "conf_vent", "conf_name", "conf_admit",
                "nq02_s07", "yar_here", "yar_lied", "yar_react"}) route.to(node, 0);
        if (optional) {
            route.to("nq02_s05", 4);
            test.assertTrue(!route.choose(0), "Returning to the site does not replay the confession");
            route.to("nq02_s07", 1);
            for (String node : new String[]{"yar_here", "yar_lied", "yar_react"}) route.to(node, 0);
            route.to("yar_letter", 2);
            route.to("yar_react", 0);
        }
        route.to("yar_context", 3);
        route.to("nq02_s08", 0);
        route.to(branch == 0 ? "nq02_s09a" : "nq02_s09b", branch);
        route.reopen();
        test.assertTrue(ending.equals(route.run().flags.get("ending")), "Decision retained");
        while (!route.run().node.startsWith("nq02_complete_")) {
            test.assertTrue(route.choose(0), "Advance epilogue");
        }
        test.assertTrue(route.choose(0), "Commit ending");
        route.reopen();
        var result = route.ledger.result(owner);
        test.assertTrue(result != null && result.crowns() == crowns && "true".equals(result.flags().get("yarina_informed")),
                "Correct reward and Yarina informed in " + ending);
        test.assertTrue(result.items().equals(List.of(
                new QuestItemReward("minecraft:iron_ingot", 2, null),
                new QuestItemReward("minecraft:candle", branch + 1, null))),
                "Exact item rewards survive reopening the ending snapshot");
        test.assertTrue(route.engine.claim(owner, (sequence, amount) -> amount == crowns), "Claim exact reward");
        route.reopen();
        test.assertTrue(!route.engine.claim(owner, (sequence, amount) -> true) && route.ledger.run(owner) == null,
                "Cannot claim again after restore");
        test.assertTrue(route.engine.start(visitor, quest, context(Map.of())), "Site released to the next player");
    }

    private static QuestTypes.Context context(Map<String, String> flags) {
        return new QuestTypes.Context(flags, ignored -> 0);
    }

    private static final class Route {
        final QuestDefinition quest;
        final QuestJournal journal;
        final QuestLedger.Key key;
        QuestLedger ledger;
        QuestEngine engine;

        Route(QuestDefinition quest, QuestJournal journal, QuestLedger.Key key) {
            this.quest = quest;
            this.journal = journal;
            this.key = key;
            reopen();
        }

        void reopen() {
            ledger = new QuestLedger();
            ledger.openJournal(journal);
            engine = new QuestEngine(ledger, Map.of(ID, quest));
        }

        QuestLedger.Run run() { return ledger.run(key); }

        boolean event(String type, String id) {
            var run = run();
            return engine.dispatch(key.player(), new QuestTypes.Event(type, "seventh_name:" + id, run.instance,
                    null, null, QuestScene.unique(run.instance, run.node, type, id)));
        }

        boolean choose(int index) {
            var run = run();
            return engine.choose(key.player(), key, quest, run.instance, run.node, index, context(run.flags));
        }

        void to(String next, int index) {
            if (!choose(index) || !next.equals(run().node)) throw new IllegalStateException("Expected " + next);
        }
    }
}
