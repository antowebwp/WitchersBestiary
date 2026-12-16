package com.witchersbestiary.quest;

import com.mojang.authlib.GameProfile;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.*;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;

public final class QuestGameplayTests implements FabricGameTest {
    private static final String ID = "example:field_practice";
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);
    private static final UUID B = UUID.fromString("1029be2b-48a1-41ae-a9f0-2ced92197a22");

    private static QuestDefinition example() throws Exception {
        try (var input = QuestGameplayTests.class.getResourceAsStream("/quest-fixtures/field_practice.json")) {
            return QuestJson.parse(QuestCatalog.readSource(java.util.Objects.requireNonNull(input))
                    .replace("\"y\": 0", "\"y\": -60").replace("\"y\": 1", "\"y\": -60"));
        }
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04b-story")
    public void bundledMillBranchesAndRepeatableRewards(TestContext test) throws Exception {
        String mill = "witchersbestiary:blood_at_old_mill";
        QuestDefinition quest;
        try (var input = QuestGameplayTests.class.getResourceAsStream("/witchersbestiary/quests/blood_at_old_mill.json")) {
            quest = QuestCatalog.decode(java.util.Objects.requireNonNull(input));
        }
        var profiles = QuestServer.service(test.getWorld().getServer()).storyProfiles();
        for (var node : quest.nodes().values()) {
            var profile = profiles.get(node.speaker());
            test.assertTrue(profile != null && mill.equals(profile.quest()) && profile.appearance() != null,
                    "Missing active speaker " + node.speaker());
        }
        var ledger = new QuestLedger();
        var engine = new QuestEngine(ledger, Map.of(mill, quest));
        var owner = new QuestLedger.Key(UUID.randomUUID(), mill);
        var outsider = new QuestLedger.Key(UUID.randomUUID(), mill);
        var finalIds = java.util.List.of("declined", "truth_and_rescue", "silence_and_rescue", "accusation", "uncertain");
        var priced = java.util.List.of(0, 14, 10, 8, 6);
        int issued = 0;
        for (int ending = 0; ending < finalIds.size(); ending++) {
            boolean evidence = ending == 1 || ending == 2;
            test.assertTrue(engine.start(owner, quest, EMPTY) && !engine.start(outsider, quest, EMPTY), "Repeatable exclusive start");
            if (ending == 0) {
                chooseMill(test, engine, ledger, owner, quest, "offer", 1);
            } else {
                chooseMill(test, engine, ledger, owner, quest, "offer", 0);
                test.assertTrue(!engine.choose(owner, quest, ledger.run(owner).instance, "ask_edmund", 0, EMPTY),
                        "Edmund objective gates the decision");
                engine.dispatch(owner.player(), talk("witchersbestiary:mill_edmund", UUID.randomUUID()));
                chooseMill(test, engine, ledger, owner, quest, "ask_edmund", evidence ? 0 : 1);
                UUID instance = ledger.run(owner).instance;
                if (evidence) {
                    test.assertTrue(!engine.dispatch(owner.player(), new QuestTypes.Event("investigate_clue", "witchersbestiary:mill_cellar", instance, null, null, UUID.randomUUID())),
                            "Second clue cannot count first");
                    for (var interaction : quest.nodes().get("tracks").objectives())
                        creditSite(engine, owner, instance, interaction.interaction());
                    chooseMill(test, engine, ledger, owner, quest, "tracks", 0);
                }
                test.assertTrue(!engine.dispatch(owner.player(), new QuestTypes.Event("kill", "minecraft:husk")),
                        "An ordinary husk cannot stand in for either guard");
                var battle = ledger.run(owner);
                var enemies = new java.util.HashMap<String, String>();
                quest.nodes().get("battle").encounters().forEach(enemy -> enemies.put(enemy.tag(), QuestEncounters.RESERVED));
                test.assertTrue(ledger.update(owner, battle.update(battle.progress, false, battle.receipts, enemies)),
                        "Reserve the mill encounter participants");
                for (var enemy : quest.nodes().get("battle").encounters()) {
                    UUID receipt = QuestScene.unique(instance, "battle", "enemy", enemy.tag());
                    test.assertTrue(engine.dispatch(owner.player(),
                            new QuestTypes.Event("kill", enemy.entity(), instance, receipt, enemy.tag(), receipt)),
                            "Credit only the reserved mill encounter participant");
                }
                chooseMill(test, engine, ledger, owner, quest, "battle", 0);
                engine.dispatch(owner.player(), talk("witchersbestiary:mill_ratibor", UUID.randomUUID()));
                if (evidence) {
                    chooseMill(test, engine, ledger, owner, quest, "ratibor", 0);
                    test.assertTrue(!engine.choose(owner, quest, instance, "rescue", 0, EMPTY),
                            "Rescue must happen at the cellar");
                    creditSite(engine, owner, instance, quest.nodes().get("rescue").objectives().getFirst().interaction());
                    chooseMill(test, engine, ledger, owner, quest, "rescue", 0);
                    chooseMill(test, engine, ledger, owner, quest, "return_evidence", ending - 1);
                } else {
                    test.assertTrue(!engine.choose(owner, quest, instance, "ratibor", 0, EMPTY), "Without clues the rescue branch is gated");
                    chooseMill(test, engine, ledger, owner, quest, "ratibor", 1);
                    chooseMill(test, engine, ledger, owner, quest, "return_uncertain", ending - 3);
                }
            }
            var result = ledger.result(owner);
            int crowns = priced.get(ending);
            test.assertTrue(finalIds.get(ending).equals(result.ending()) && result.crowns() == crowns
                    && result.failed() == (ending == 0) && ledger.owner(quest.lock()) == null, "Ending, amount and lock released");
            if (crowns > 0) {
                int previous = issued;
                test.assertTrue(engine.claim(owner, (sequence, amount) -> sequence > previous && amount == crowns),
                        "Payout has a new receipt per run");
                issued = Math.toIntExact(result.sequence());
            }
            test.assertTrue(!engine.claim(owner, (sequence, amount) -> true), "Duplicate payout rejected");
        }
        test.complete();
    }

    private static void chooseMill(TestContext test, QuestEngine engine, QuestLedger ledger, QuestLedger.Key owner,
                                   QuestDefinition quest, String node, int index) {
        var run = ledger.run(owner);
        test.assertTrue(engine.choose(owner, quest, run.instance, node, index, new QuestTypes.Context(run.flags, ignored -> 0)),
                "Could not choose " + node + "/" + index);
    }

    private static void creditSite(QuestEngine engine, QuestLedger.Key owner, UUID instance, QuestScene.Interaction interaction) {
        engine.dispatch(owner.player(), new QuestTypes.Event(interaction.type(), interaction.id(), instance, null, null, UUID.randomUUID()));
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05d-mill-presentation")
    public void priorMillProgressRecognizesPresentationUpdate(TestContext test) throws Exception {
        try (var input = getClass().getResourceAsStream("/witchersbestiary/quests/blood_at_old_mill.json")) {
            var quest = QuestCatalog.decode(java.util.Objects.requireNonNull(input));
            var old = new QuestLedger.Run(UUID.randomUUID(),
                    "ef3ecadd6d6622fe302217f6e857390b937d7752241fc20fe65aba4b64ca964e",
                    1, quest.lock(), "tracks", new int[]{1, 1, 0}, Map.of());
            test.assertTrue(QuestEngine.compatible(old, quest), "Presentation preserves exact prior mill run: " + quest.fingerprint());
            var blood = quest.nodes().get("tracks").objectives().get(1).interaction();
            test.assertTrue(blood.visual() == QuestScene.Visual.BLOOD && blood.feedback() != null
                    && quest.nodes().get("tracks").hud() != null, "HUD, localized feedback and visual are authored separately");
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04-events")
    public void ownedEventsCheckpointAndDocument(TestContext test) {
        var world = test.getWorld();
        world.setChunkForced(1, 0, true);
        world.setChunkForced(2, 0, true);
        test.runAtTick(12, () -> {
            try {
                exercise(test);
            } catch (Exception error) {
                throw new IllegalStateException(error);
            } finally {
                world.setChunkForced(1, 0, false);
                world.setChunkForced(2, 0, false);
            }
        });
    }

    private void exercise(TestContext test) throws Exception {
        UUID owner = UUID.randomUUID(), guest = UUID.randomUUID();
        var definition = example();
        var a = new QuestLedger.Key(owner, ID);
        var b = new QuestLedger.Key(guest, ID);
        var ledger = new QuestLedger();
        var definitions = Map.of(ID, definition);
        var engine = new QuestEngine(ledger, definitions);
        var world = test.getWorld();
        var player = player(test, owner, "PracticeOwner");
        var stranger = player(test, guest, "PracticeGuest");
        for (int x = 24; x < 40; x += 4) {
            world.getChunk(new BlockPos(x, -60, 0));
            world.setBlockState(new BlockPos(x, -60, 0), Blocks.STONE.getDefaultState());
        }
        var interactions = new QuestInteractions(engine, definitions);
        test.assertTrue(engine.start(a, definition, EMPTY) && !engine.start(b, definition, EMPTY), "Exclusive access");
        var instance = ledger.run(a).instance;
        var villager = UUID.randomUUID();
        test.assertTrue(!engine.dispatch(owner, talk("example:wrong", villager)) && !engine.dispatch(guest, talk("witchersbestiary:mirta", villager)),
                "Wrong NPC and foreign player cannot advance");
        test.assertTrue(engine.dispatch(owner, talk("witchersbestiary:mirta", villager))
                && !engine.dispatch(owner, talk("witchersbestiary:mirta", villager)), "First talk records once");

        aim(player, 24);
        test.assertTrue(interactions.use(player, new BlockPos(28, -60, 0)) == ActionResult.PASS, "Forged site rejected");
        test.assertTrue(interactions.use(player, new BlockPos(24, -60, 0)) == ActionResult.SUCCESS, "Object interaction records (loaded=" + world.isChunkLoaded(net.minecraft.util.math.ChunkPos.toLong(1, 0)) + ")");
        aim(player, 28);
        test.assertTrue(interactions.use(player, new BlockPos(28, -60, 0)) == ActionResult.SUCCESS
                && player.currentScreenHandler instanceof com.witchersbestiary.notes.NoteHandler, "Actual read-only note opened");

        UUID clue1 = QuestScene.unique(instance, "practice", "investigate_clue", "example:first_mark");
        UUID clue2 = QuestScene.unique(instance, "practice", "investigate_clue", "example:second_mark");
        aim(player, 36);
        test.assertTrue(!interactions.inspect(player, clue2), "Out-of-order clue blocked");
        aim(stranger, 32);
        test.assertTrue(!interactions.inspect(stranger, clue1), "Foreign clue blocked");
        aim(player, 32);
        var snapshot = new com.google.gson.JsonObject();
        snapshot.addProperty("enabled", false);
        interactions.addClue(player, snapshot);
        test.assertTrue(!snapshot.has("point") && !snapshot.has("questTargets") && snapshot.has("questHud"),
                "HUD remains visible when Witcher Senses are off, without revealing inspectable objects");
        var strangerView = new com.google.gson.JsonObject();
        strangerView.addProperty("enabled", true);
        interactions.addClue(stranger, strangerView);
        test.assertTrue(!strangerView.has("questHud") && !strangerView.has("questTargets"), "Private HUD and mark");
        var contract = new com.google.gson.JsonObject();
        contract.addProperty("contract", "test");
        contract.addProperty("enabled", false);
        interactions.addClue(player, contract);
        test.assertTrue(!contract.has("questHud"), "Auto mode respects the active contract");
        test.assertTrue(interactions.track(player, ID), "Select an active story");
        interactions.addClue(player, contract);
        test.assertTrue(contract.has("questHud"), "Explicit tracking can select a story over a contract");
        snapshot.addProperty("enabled", true);
        interactions.addClue(player, snapshot);
        test.assertTrue(snapshot.getAsJsonObject("point").get("id").getAsString().equals(clue1.toString())
                && interactions.inspect(player, clue1) && !interactions.inspect(player, clue1), "Private marker and one accepted inspection");

        test.assertTrue(!engine.pause(a, true) && engine.pause(a, false), "Checkpoint rejects combat and allows safe pause");
        var victim = UUID.randomUUID();
        var ordinary = new QuestTypes.Event("kill", "minecraft:zombie", null, victim, null, victim);
        test.assertTrue(!engine.dispatch(owner, ordinary) && !engine.start(b, definition, EMPTY), "Pause stops progress and keeps exclusivity");
        var restored = QuestLedger.read(ledger.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
        engine = new QuestEngine(restored, definitions);
        interactions = new QuestInteractions(engine, definitions);
        test.assertTrue(restored.run(a).paused && restored.run(a).receipts.contains(clue1) && engine.resume(a), "Paused progress round-trip");
        aim(player, 36);
        test.assertTrue(interactions.inspect(player, clue2) && engine.dispatch(owner, ordinary) && !engine.dispatch(owner, ordinary),
                "Resume records second clue and deduplicates ordinary mob credit");
        test.assertTrue(engine.choose(a, definition, instance, "practice", 0, EMPTY), "Advance to encounter");
        test.assertTrue(!engine.pause(a, false) && !engine.dispatch(owner, new QuestTypes.Event("kill", "minecraft:husk")),
                "Unresolved encounter cannot pause; ordinary husk does not count");

        var encounters = new QuestEncounters(restored);
        var encounter = definition.nodes().get("encounter");
        encounters.activate(player, a, restored.run(a), encounter);
        var binding = new QuestEncounters.Binding(owner, ID, instance, "encounter", "practice_target");
        var target = (net.minecraft.entity.LivingEntity) world.getEntity(binding.entityId());
        test.assertTrue(target != null && QuestEncounters.binding(target).equals(binding), "Encounter entity bound");
        encounters.activate(player, a, restored.run(a), encounter);
        test.assertTrue(world.getEntity(binding.entityId()) == target, "Spawn action replay is inert");
        test.assertTrue(!QuestEncounters.allowDamage(target, target.getDamageSources().playerAttack(stranger)), "Foreign damage blocked");
        var avatarAttack = target.getDamageSources().playerAttack(player);
        test.assertTrue(QuestEncounters.allowDamage(target, avatarAttack), "Owner damage is permitted");
        var wrong = new QuestTypes.Event("kill", "minecraft:husk", UUID.randomUUID(), binding.entityId(), binding.tag(), binding.entityId());
        test.assertTrue(!engine.dispatch(owner, wrong), "Foreign instance kill ignored");
        var valid = new QuestTypes.Event("kill", "minecraft:husk", instance, binding.entityId(), binding.tag(), binding.entityId());
        test.assertTrue(engine.dispatch(owner, valid) && !engine.dispatch(owner, valid), "Bound kill credit is applied once");
        encounters.cleanup(world.getServer(), a, restored.run(a), encounter);
        test.assertTrue(target.isRemoved(), "Defeated lease removes stale live entity");

        var context = new QuestTypes.Context(restored.run(a).flags, ignored -> 0);
        test.assertTrue(engine.pause(a, false) && engine.resume(a) && engine.choose(a, definition, instance, "encounter", 0, context),
                "Checkpoint after encounter preserves choice and completes");
        test.assertTrue(engine.claim(a, (sequence, amount) -> QuestRewards.deliver(player, ID, sequence, amount))
                && !engine.claim(a, (sequence, amount) -> true) && QuestItemRewardTests.walletCrowns(player) == 3,
                "One durable reward");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04-restart")
    public void pausedRunOnActualServerRestart(TestContext test) throws Exception {
        var definition = example();
        var world = test.getWorld();
        var ledger = QuestLedger.get(world.getServer());
        var engine = new QuestEngine(ledger, Map.of(ID, definition));
        var key = new QuestLedger.Key(B, ID);
        if (ledger.run(key) == null && ledger.result(key) == null) {
            test.assertTrue(engine.start(key, definition, EMPTY) && engine.pause(key, false), "Save paused run");
            world.getServer().getOverworld().getPersistentStateManager().save();
            QuestServer.LOG.info("QE-04A persisted the paused restart fixture");
        } else if (ledger.run(key) != null) {
            var run = ledger.run(key);
            test.assertTrue(run.paused && key.equals(ledger.owner(definition.lock())) && engine.resume(key), "Restart restored pause and lock");
            QuestServer.LOG.info("QE-04A verified pause and lock after process restart");
            ledger.abandon(key);
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04-encounter-restart", tickLimit = 100)
    public void encounterUuidSurvivesWorldReload(TestContext test) throws Exception {
        com.google.gson.JsonObject json;
        try (var input = QuestGameplayTests.class.getResourceAsStream("/quest-fixtures/field_practice.json")) {
            json = QuestJson.document(QuestCatalog.readSource(java.util.Objects.requireNonNull(input)));
        }
        var encounter = json.getAsJsonArray("nodes").remove(1);
        var nodes = new com.google.gson.JsonArray();
        nodes.add(encounter);
        json.add("nodes", nodes);
        json.addProperty("id", "example:encounter_restart");
        json.addProperty("start", "encounter");
        json.getAsJsonObject("access").addProperty("lock", "example:encounter_restart");
        var site = encounter.getAsJsonObject().getAsJsonArray("onEnter").get(0).getAsJsonObject().getAsJsonObject("site");
        site.addProperty("x", 56);
        site.addProperty("y", -60);
        var definition = QuestJson.parse(json.toString());
        var world = test.getWorld();
        var ledger = QuestLedger.get(world.getServer());
        var engine = new QuestEngine(ledger, Map.of(definition.id(), definition));
        var encounters = new QuestEncounters(ledger);
        var key = new QuestLedger.Key(B, definition.id());
        var node = definition.nodes().get("encounter");
        var owner = player(test, B, "RestartOwner");
        aim(owner, 54);
        boolean seed = ledger.run(key) == null;
        world.setChunkForced(3, 0, true);
        test.runAtTick(18, () -> {
            try {
                if (seed) test.assertTrue(engine.start(key, definition, EMPTY), "Seed independent encounter fixture");
                var run = ledger.run(key);
                var binding = new QuestEncounters.Binding(B, definition.id(), run.instance, "encounter", "practice_target");
                if (!seed) test.assertTrue(world.getEntity(binding.entityId()) != null, "Original enemy loaded before retry");
                encounters.activate(owner, key, run, node);
                var entity = world.getEntity(binding.entityId());
                test.assertTrue(entity != null && binding.equals(QuestEncounters.binding(entity))
                        && QuestEncounters.active(ledger.run(key).enemies.get("practice_target")),
                        "Original enemy and issued state match");
                if (!seed) {
                    test.assertTrue(ledger.abandon(key), "Abandon test encounter");
                    encounters.cleanup(world.getServer(), key, run, node);
                    test.assertTrue(entity.isRemoved(), "Cleanup removes loaded target");
                }
                QuestServer.LOG.info("QE-04A encounter fixture {}", seed ? "seeded" : "restored without reissuing");
                test.complete();
            } finally {
                if (!seed) world.setChunkForced(3, 0, false);
            }
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04-greetings")
    public void greetingPriorityAndUnknownEmotion(TestContext test) throws Exception {
        var profile = QuestServer.service(test.getWorld().getServer()).storyProfiles().get("witchersbestiary:edmund");
        var script = profile.greetings();
        test.assertTrue("greet".equals(script.select(false, null, null).emotion())
                && script.select(true, null, null).equals(script.repeat()), "First and repeat greeting");
        var run = new QuestLedger.Run(UUID.randomUUID(), "", 1, null, "trial", new int[0], Map.of());
        test.assertTrue(script.select(true, run, null).equals(script.active()), "Active greeting");
        var result = new QuestLedger.Result(1, "search_party", false, 8, true, Map.of("advice", "continue"), Set.of());
        test.assertTrue("surprise".equals(script.select(true, null, result).emotion()), "Flag reaction precedes completed greeting");
        var row = new com.google.gson.JsonObject();
        row.addProperty("emotion", "unregistered");
        test.assertTrue(QuestGreeting.emotion(row) == null, "Unknown emotion falls back to default");
        test.complete();
    }

    private static QuestTypes.Event talk(String id, UUID entity) {
        return new QuestTypes.Event("talk_to_npc", id, null, entity, null, null);
    }

    private static ServerPlayerEntity player(TestContext test, UUID uuid, String name) {
        var world = test.getWorld();
        var profile = new GameProfile(uuid, name);
        var data = ConnectedClientData.createDefault(profile, false);
        var player = new ServerPlayerEntity(world.getServer(), world, profile, data.syncedOptions());
        player.networkHandler = new ServerPlayNetworkHandler(world.getServer(), new ClientConnection(NetworkSide.SERVERBOUND), player, data);
        return player;
    }

    private static void aim(ServerPlayerEntity player, int x) {
        player.refreshPositionAndAngles(x + .5, -60, 2.5, 180, 32);
    }
}
