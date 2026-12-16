package com.witchersbestiary.quest;

import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** Run twice with the same GameTest run directory to verify the real world save across JVMs. */
public final class QuestRestartTests implements FabricGameTest {
    private static final String QUEST = "quest_test:restart";
    private static final QuestLedger.Key ACTIVE = new QuestLedger.Key(UUID.fromString("862fd833-2bce-4f3f-afa0-59f7aaae5101"), QUEST);
    private static final QuestLedger.Key FINISHED = new QuestLedger.Key(UUID.fromString("862fd833-2bce-4f3f-afa0-59f7aaae5102"), QUEST);
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe01-restart")
    public void worldSaveSurvivesServerRestart(TestContext test) throws Exception {
        QuestDefinition definition;
        try (var input = QuestRestartTests.class.getResourceAsStream("/witchersbestiary/quests/missing_hunter.json")) {
            String json = new String(java.util.Objects.requireNonNull(input).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            definition = QuestJson.parse(json.replace("witchersbestiary:missing_hunter", QUEST)
                    .replace("witchersbestiary:hunter_trail", "quest_test:restart_lock"));
        }
        var ledger = QuestLedger.get(test.getWorld().getServer());
        var engine = new QuestEngine(ledger, Map.of(QUEST, definition));

        if (ledger.run(ACTIVE) == null && ledger.result(FINISHED) == null) {
            test.assertTrue(engine.start(FINISHED, definition, EMPTY), "Start first fixture");
            engine.dispatch(FINISHED.player(), new QuestTypes.Event("kill", "minecraft:zombie"));
            var first = ledger.run(FINISHED);
            test.assertTrue(engine.choose(FINISHED, definition, first.instance, "trail", 0, EMPTY), "Progress to ending");
            test.assertTrue(engine.choose(FINISHED, definition, first.instance, "report", 0,
                    new QuestTypes.Context(ledger.run(FINISHED).flags, ignored -> 0)), "Save first ending and pending reward");
            test.assertTrue(engine.start(ACTIVE, definition, EMPTY), "Next owner acquires lock");
            engine.dispatch(ACTIVE.player(), new QuestTypes.Event("kill", "minecraft:zombie"));
            test.getWorld().getServer().getOverworld().getPersistentStateManager().save();
            QuestServer.LOG.info("QE-01 restart fixture saved by the world PersistentStateManager");
        } else {
            var active = ledger.run(ACTIVE);
            var finished = ledger.result(FINISHED);
            test.assertTrue(active != null && active.progress[0] == 1 && ACTIVE.equals(ledger.owner(definition.lock())),
                    "World reload restored the active owner, objective and lock");
            test.assertTrue(finished != null && finished.ending().equals("closed_trail")
                    && finished.crowns() == 12 && !finished.delivered(), "World reload restored ending and pending reward");
            QuestServer.LOG.info("QE-01 restart fixture verified through the reloaded world PersistentStateManager");
        }
        test.complete();
    }
}
