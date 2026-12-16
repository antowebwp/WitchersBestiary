package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

public final class QuestRecoveryTests implements FabricGameTest {
    private static final UUID FIXTURE = UUID.fromString("4b63f879-9fc3-459a-8ca9-a5e01a497e94");

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04c-recovery", tickLimit = 2200)
    public void reservationCrashAndEntityResidency(TestContext test) throws Exception {
        String mode = System.getProperty("witchersbestiary.qe04cCrash", "");
        var world = test.getWorld();
        var server = world.getServer();
        if (!mode.isEmpty()) {
            Path cwd = Path.of("").toRealPath();
            if ((!mode.equals("seed") && !mode.equals("verify")) || !cwd.getFileName().toString().equals("qe04c-crash")
                    || !server.getSavePath(WorldSavePath.ROOT).toRealPath().startsWith(cwd)
                    || !Files.readString(cwd.resolve("qe04c-fixture")).strip().equals("isolated QE-04C test"))
                throw new IllegalStateException("Crash mode requires the isolated QE-04C fixture");
        }
        var definition = QuestServer.service(server).definition(QuestHardeningTests.MILL);
        var payout = QuestServer.service(server).definition("witchersbestiary:missing_hunter");
        var battle = definition.nodes().get("battle");
        var key = new QuestLedger.Key(FIXTURE, definition.id());
        var ledger = QuestLedger.get(server);
        var origin = battle.encounters().getFirst().site();
        int chunkX = origin.pos().getX() >> 4, chunkZ = origin.pos().getZ() >> 4;
        var distant = new BlockPos(1202, -60, 1002);
        int distantX = distant.getX() >> 4, distantZ = distant.getZ() >> 4;
        world.setChunkForced(chunkX, chunkZ, true);
        world.getChunk(chunkX, chunkZ);
        if (mode.isEmpty()) {
            world.setChunkForced(distantX, distantZ, true);
            world.getChunk(distantX, distantZ);
        }
        // Register polling before the test starts iterating its scheduled callbacks.
        var pending = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        test.runAtEveryTick(() -> {
            var check = pending.get();
            if (check != null) check.run();
        });
        test.runAtTick(100, () -> {
            if (!mode.isEmpty()) rewardAcrossHalt(test, ledger, payout, mode.equals("seed"));
            if (!mode.equals("verify")) {
                var run = new QuestLedger.Run(UUID.randomUUID(), definition.fingerprint(), definition.revision(),
                        definition.lock(), "battle", new int[] {0, 1}, Map.of(), false, Set.of(),
                        Map.of("mill_guard_1", QuestEncounters.RESERVED, "mill_guard_2", QuestEncounters.DEFEATED));
                test.assertTrue(ledger.start(key, run), "Reserve guard in durable journal");
            }
            if (mode.equals("seed")) {
                QuestServer.LOG.info("QE-04C halting immediately after durable enemy reservation");
                Runtime.getRuntime().halt(79);
            }

            var run = ledger.run(key);
            test.assertTrue(run != null && QuestEncounters.RESERVED.equals(run.enemies.get("mill_guard_1")), "Reservation survives");
            var bind = new QuestEncounters.Binding(FIXTURE, definition.id(), run.instance, "battle", "mill_guard_1");
            test.assertTrue(QuestEncounters.find(server, bind.entityId()) == null, "Before spawn: reserved UUID is absent");
            var player = QuestHardeningTests.player(test, FIXTURE, false);
            var encounters = new QuestEncounters(ledger);
            world.setBlockState(origin.pos().down(), Blocks.COBBLESTONE.getDefaultState());
            world.setBlockState(origin.pos(), Blocks.AIR.getDefaultState());
            world.setBlockState(origin.pos().up(), Blocks.AIR.getDefaultState());
            if (!player.isAlive() || !origin.nearby(player, 24)) {
                ledger.abandon(key);
                test.assertTrue(false, "Recovery chunk not ready (loaded=" + world.isChunkLoaded(new net.minecraft.util.math.ChunkPos(origin.pos()).toLong())
                        + ", health=" + player.getHealth() + ", pos=" + player.getPos() + ")");
            }
            encounters.activate(player, key, run, battle);
            var mob = (MobEntity) QuestEncounters.find(server, bind.entityId());
            if (mob == null) {
                ledger.abandon(key);
                test.assertTrue(false, "Recovery spawn missing after valid site; reservation was " + ledger.writable());
            }
            test.assertTrue(encounters.valid(mob, bind), "One deterministic enemy was restored");
            encounters.activate(player, key, run, battle);
            test.assertTrue(QuestEncounters.find(server, bind.entityId()) == mob, "Second reconciliation keeps the original");
            test.assertTrue(!encounters.retry(server, key, definition, "mill_guard_1"), "Cannot rearm a loaded enemy");
            var other = new QuestEncounters.Binding(FIXTURE, definition.id(), run.instance, "battle", "mill_guard_2");
            test.assertTrue(QuestEncounters.find(server, other.entityId()) == null, "Defeated enemy remains absent");

            var moved = mode.isEmpty() ? distant : origin.pos().west(16);
            mob.refreshPositionAndAngles(moved.getX() + .5, moved.getY(), moved.getZ() + .5, 0, 0);
            mob.setAiDisabled(true);
            if (mode.isEmpty()) {
                world.setBlockState(moved.down(), Blocks.STONE.getDefaultState());
                world.save(null, true, false);
            } else {
                test.assertTrue(QuestServer.saveEncounterEntity(mob), "Cross-chunk serialization allowed after journal checkpoint");
            }
            test.assertTrue(QuestEncounters.ISSUED.equals(ledger.run(key).enemies.get("mill_guard_1")),
                    "Cross-chunk serialization becomes conservative");
            test.assertTrue(!encounters.retry(server, key, definition, "mill_guard_1"), "Cannot rearm an enemy that may be unloaded");
            if (mode.isEmpty()) {
                world.setChunkForced(distantX, distantZ, false);
                pending.set(() -> {
                    if (test.getTick() < 420) return;
                    test.assertTrue(QuestEncounters.find(server, bind.entityId()) == null, "Distant enemy chunk actually unloaded");
                    encounters.activate(player, key, run, battle);
                    test.assertTrue(QuestEncounters.find(server, bind.entityId()) == null, "Unloaded enemy is not recreated at origin");
                    world.setChunkForced(distantX, distantZ, true);
                    world.getChunk(distantX, distantZ);
                    pending.set(() -> {
                        var loaded = (MobEntity) QuestEncounters.find(server, bind.entityId());
                        if (loaded == null && test.getTick() < 2050) return;
                        pending.set(null);
                        if (loaded == null) ledger.abandon(key);
                        test.assertTrue(loaded != null && loaded != mob && encounters.valid(loaded, bind), "Original UUID loads from distant chunk");
                        defeat(test, ledger, encounters, key, loaded, bind, player, battle);
                        world.setChunkForced(distantX, distantZ, false);
                        world.setChunkForced(chunkX, chunkZ, false);
                        test.complete();
                    });
                });
            } else {
                defeat(test, ledger, encounters, key, mob, bind, player, battle);
                world.setChunkForced(chunkX, chunkZ, false);
                QuestServer.LOG.info("QE-04C recovered the reserved guard after process halt");
                test.complete();
            }
        });
    }

    private static void defeat(TestContext test, QuestLedger ledger, QuestEncounters encounters, QuestLedger.Key key,
                               MobEntity mob, QuestEncounters.Binding binding,
                               net.minecraft.server.network.ServerPlayerEntity player, QuestDefinition.Node battle) {
        mob.damage(mob.getDamageSources().playerAttack(player), 1000);
        var run = ledger.run(key);
        test.assertTrue(run.progress[0] == 1 && QuestEncounters.DEFEATED.equals(run.enemies.get("mill_guard_1")),
                "Defeat receipt is written by the actual server death callback");
        encounters.activate(player, key, run, battle);
        test.assertTrue(QuestEncounters.find(player.getServer(), binding.entityId()) == mob && !mob.isAlive(), "Defeat cannot respawn");
        ledger.abandon(key);
        mob.discard();
    }

    private static void rewardAcrossHalt(TestContext test, QuestLedger ledger, QuestDefinition definition, boolean seed) {
        var context = new QuestTypes.Context(Map.of(), ignored -> 0);
        var engine = new QuestEngine(ledger, Map.of(definition.id(), definition));
        for (boolean paidBeforeCrash : new boolean[] {false, true}) {
            UUID owner = UUID.nameUUIDFromBytes(("QE-04C payout " + paidBeforeCrash).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var key = new QuestLedger.Key(owner, definition.id());
            var player = QuestHardeningTests.player(test, owner, false);
            if (seed) {
                test.assertTrue(engine.start(key, definition, context), "Start independent payout fixture");
                var instance = ledger.run(key).instance;
                engine.dispatch(owner, new QuestTypes.Event("kill", "minecraft:zombie"));
                test.assertTrue(engine.choose(key, definition, instance, "trail", 0, context), "Record payout branch");
                var reportContext = new QuestTypes.Context(ledger.run(key).flags, ignored -> 0);
                test.assertTrue(engine.choose(key, definition, instance, "report", 0, reportContext)
                        && !engine.choose(key, definition, instance, "report", 0, reportContext), "Ending commits once");
                if (paidBeforeCrash)
                    test.assertTrue(QuestRewards.deliver(player, definition.id(), ledger.result(key).sequence(), 12),
                            "Inventory and receipt persist before quest journal confirms payout");
            } else {
                if (paidBeforeCrash) player.getServer().getPlayerManager().loadPlayerData(player);
                var result = ledger.result(key);
                test.assertTrue(result != null && !result.delivered(), "Unconfirmed payout remains pending across crash");
                test.assertTrue(engine.claim(key, (seq, crowns) -> QuestRewards.deliver(player, definition.id(), seq, crowns))
                        && !engine.claim(key, (seq, crowns) -> true) && QuestItemRewardTests.walletCrowns(player) == 12,
                        "Pending and previously written rewards reconcile once per player");
            }
        }
    }
}
