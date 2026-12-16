package com.witchersbestiary.quest;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

/** Run the class twice against the same isolated world to cross a dedicated JVM restart. */
public final class QuestCooperativeRestartTests implements FabricGameTest {
    private static final String QUEST = "quest_test:cooperative_recovery";
    private enum Boundary { BEFORE_PAYMENT, BETWEEN_PLAYERS, BEFORE_ACKNOWLEDGMENT }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05b-dedicated-restart")
    public void recoverPlayerReceiptsAfterServerRestart(TestContext test) throws Exception {
        var server = test.getWorld().getServer();
        var folder = server.getSavePath(WorldSavePath.ROOT).resolve("qe05b-reward-restart");
        Files.createDirectories(folder);
        var marker = folder.resolve("seeded");
        var ledger = new QuestLedger();
        ledger.openJournal(new QuestJournal(folder.resolve("journal")));
        var engine = new QuestEngine(ledger, Map.of());
        boolean seed = Files.notExists(marker);
        for (var phase : Boundary.values()) {
            var a = QuestHardeningTests.player(test, uuid(phase, "A"), false);
            var b = QuestHardeningTests.player(test, uuid(phase, "B"), false);
            var key = new QuestLedger.Key(uuid(phase, "Party"), QUEST, true);
            if (seed) {
                var run = new QuestLedger.Run(uuid(phase, "Instance"), "test", 1, null, "finish",
                        new int[0], Map.of(), false, Set.of(), Map.of(), false, Set.of(a.getUuid(), b.getUuid()));
                var ending = new QuestDefinition.Ending("paid", QuestText.literal("Paid"), 10, false, null);
                test.assertTrue(ledger.start(key, run) && ledger.finish(key, ending, Map.of()), "Commit shared result");
                if (phase == Boundary.BETWEEN_PLAYERS) {
                    test.assertTrue(claim(engine, key, a), "Ledger confirms first recipient");
                } else if (phase == Boundary.BEFORE_ACKNOWLEDGMENT) {
                    test.assertTrue(QuestRewards.deliver(a, ledger.result(key).payout().receipt(), 1, 10),
                            "Persist inventory and receipt without journal confirmation");
                }
            } else {
                var result = ledger.result(key);
                test.assertTrue(result != null && result.payout().instance().equals(uuid(phase, "Instance"))
                        && result.payout().recipients().equals(Set.of(a.getUuid(), b.getUuid())), "Restore result and recipients");
                server.getPlayerManager().loadPlayerData(a);
                server.getPlayerManager().loadPlayerData(b);
                if (result.pending(b.getUuid())) {
                    int aBefore = phase == Boundary.BEFORE_PAYMENT ? 0 : 10;
                    test.assertTrue(QuestItemRewardTests.walletCrowns(b) == 0
                            && QuestItemRewardTests.walletCrowns(a) == aBefore, "Restore original crash boundary " + phase);
                    test.assertTrue(claim(engine, key, a) == (phase != Boundary.BETWEEN_PLAYERS)
                            && claim(engine, key, b), "Recover each pending receipt");
                }
                test.assertTrue(QuestItemRewardTests.walletCrowns(a) == 10 && QuestItemRewardTests.walletCrowns(b) == 10
                        && !claim(engine, key, a) && !claim(engine, key, b) && ledger.result(key).delivered(),
                        "No duplicate rewards after reload " + phase);
            }
        }
        if (seed) Files.writeString(marker, "QE-05B dedicated restart fixture");
        QuestServer.LOG.info("QE-05B dedicated restart payout fixture {}", seed ? "seeded" : "verified");
        test.complete();
    }

    private static UUID uuid(Boundary phase, String role) {
        return UUID.nameUUIDFromBytes(("qe05b/" + phase.name() + "/" + role).getBytes(StandardCharsets.UTF_8));
    }

    private static boolean claim(QuestEngine engine, QuestLedger.Key key, ServerPlayerEntity player) {
        return engine.claimParty(key, player.getUuid(), (receipt, crowns) -> QuestRewards.deliver(player, receipt, 1, crowns));
    }
}
