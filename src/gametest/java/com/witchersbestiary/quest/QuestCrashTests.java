package com.witchersbestiary.quest;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

public final class QuestCrashTests implements FabricGameTest {
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe02-crash")
    public void isolatedAbruptRecovery(TestContext test) throws Exception {
        var mode = System.getProperty("witchersbestiary.qe02Crash");
        if (mode == null) {
            test.complete();
            return;
        }
        var cwd = Path.of("").toRealPath();
        var server = test.getWorld().getServer();
        var world = server.getSavePath(WorldSavePath.ROOT).toRealPath();
        if (!cwd.getFileName().toString().startsWith("qe02-crash") || !world.startsWith(cwd)
                || !Files.readString(cwd.resolve("qe02-crash-fixture")).strip().equals("isolated QE-02 test"))
            throw new IllegalStateException("Crash fixture requires a dedicated QE-02 test directory");
        boolean seed = mode.equals("seed");
        if (!seed && !mode.equals("verify")) throw new IllegalArgumentException(mode);
        var ledger = QuestLedger.get(server);

        String template;
        try (var input = QuestCrashTests.class.getResourceAsStream("/witchersbestiary/quests/missing_hunter.json")) {
            template = QuestCatalog.readSource(java.util.Objects.requireNonNull(input));
        }
        for (int phase = 0; phase < 4; phase++) {
            var name = "CrashFixture" + phase;
            var uuid = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
            var profile = new GameProfile(uuid, name);
            var player = new ServerPlayerEntity(server, test.getWorld(), profile,
                    ConnectedClientData.createDefault(profile, false).syncedOptions());
            String id = "quest_test:crash_" + phase;
            var key = new QuestLedger.Key(uuid, id);
            var definition = QuestJson.parse(template.replace("witchersbestiary:missing_hunter", id)
                    .replace("witchersbestiary:hunter_trail", "quest_test:crash_lock_" + phase));
            var engine = new QuestEngine(ledger, Map.of(id, definition));
            var data = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(uuid + ".dat");
            if (seed) {
                test.assertTrue(engine.start(key, definition, EMPTY), "Create isolated crash run");
                engine.dispatch(uuid, new QuestTypes.Event("kill", "minecraft:zombie"));
                var instance = ledger.run(key).instance;
                if (phase > 0) {
                    test.assertTrue(engine.choose(key, definition, instance, "trail", 0, EMPTY), "Commit branch");
                    test.assertTrue(engine.choose(key, definition, instance, "report", 0,
                            new QuestTypes.Context(ledger.run(key).flags, ignored -> 0)), "Commit ending without finalizing payment");
                }
                if (phase == 2) {
                    // A read error at the player-data boundary must leave the pending result and inventory intact.
                    Files.createDirectories(data);
                    test.assertTrue(!QuestRewards.deliver(player, id, 1, 12) && QuestItemRewardTests.walletCrowns(player) == 0,
                            "Player data failure refuses reward");
                    Files.delete(data);
                }
                if (phase == 3) test.assertTrue(QuestRewards.deliver(player, id, 1, 12), "Receipt durable before finalization");
            } else if (phase == 0) {
                var run = ledger.run(key);
                test.assertTrue(run != null && run.node.equals("trail") && run.progress[0] == 1 && run.flags.isEmpty()
                        && key.equals(ledger.owner(definition.lock())), "Before decision: progress and lock durable");
            } else {
                var result = ledger.result(key);
                test.assertTrue(result != null && !result.delivered() && result.ending().equals("closed_trail")
                        && result.flags().get("advice").equals("stop"), "Ending persisted before settlement");
                if (phase == 3) {
                    test.assertTrue(server.getPlayerManager().loadPlayerData(player).isPresent()
                            && QuestItemRewardTests.walletCrowns(player) == 12, "Paid inventory recovered");
                }
                test.assertTrue(engine.claim(key, (sequence, crowns) -> QuestRewards.deliver(player, id, sequence, crowns)),
                        "Pending payout reconciles");
                test.assertTrue(QuestItemRewardTests.walletCrowns(player) == 12
                        && !engine.claim(key, (sequence, crowns) -> true), "Exactly one stack after this process-crash fixture");
            }
        }
        if (seed) {
            QuestServer.LOG.info("QE-02 crash fixture armed. Halting without saving the world.");
            Runtime.getRuntime().halt(79);
        }
        QuestServer.LOG.info("QE-02 recovered four interruption boundaries from the isolated world");
        test.complete();
    }
}
