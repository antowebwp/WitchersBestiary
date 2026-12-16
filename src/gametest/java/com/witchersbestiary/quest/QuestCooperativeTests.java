package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

public final class QuestCooperativeTests implements FabricGameTest {
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);
    private static final String QUEST = "example:cooperative_field_trial";
    private static final String LOCK = "example:field_storehouse";

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "cq-engine")
    public void npcLobbyCluesAndUnanimity(TestContext test) throws Exception {
        var folder = fixtureFolder(test);
        var journal = new QuestJournal(folder.resolve("journal"));
        var ledger = new QuestLedger();
        ledger.openJournal(journal);
        var file = folder.resolve("parties.dat");
        var parties = new QuestParties(file, ledger);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var outsider = UUID.randomUUID();
        var npc = UUID.randomUUID();
        var quest = QuestJson.parse(Files.readString(Path.of("..", "..", "docs", "quest-engine",
                "examples", "two_at_the_old_stone.json")));
        var definitions = Map.of(quest.id(), quest);
        var online = new HashSet<>(Set.of(a, b, outsider));
        long now = 1000;
        test.assertTrue(parties.openLobby(a, quest, npc, "minecraft:overworld", "example:old_stone_keeper", now)
                .equals("created"), "NPC creates durable waiting session");
        var id = parties.of(a).id();
        test.assertTrue(parties.inviteToLobby(parties.of(a), quest, b, now).equals("invited")
                && parties.inviteToLobby(parties.of(a), quest, b, now + 1).equals("duplicate_invite"), "Duplicate invite refused");
        parties = new QuestParties(file, ledger);
        var lobby = parties.lobby(parties.of(a));
        test.assertTrue(lobby.npc().equals(npc) && parties.of(a).id().equals(id)
                && parties.of(a).invitations().containsKey(b), "Waiting and invite survive disk reload");
        test.assertTrue(parties.respondToLobby(parties.of(a), quest, b, true, now + 2).equals("joined")
                && parties.respondToLobby(parties.of(a), quest, outsider, true, now + 2).equals("unavailable"), "Roster cap");
        var engine = new QuestEngine(ledger, definitions, parties, online::contains);
        var key = engine.key(a, quest.id());
        parties.consent(lobby).set(a, true);
        test.assertTrue(!engine.start(a, key, quest, EMPTY), "A cannot confirm for B");
        parties.consent(lobby).set(b, true);
        parties.resetConsent(b);
        test.assertTrue(!engine.start(a, key, quest, EMPTY), "Disconnect invalidates readiness");
        parties.consent(lobby).set(b, true);
        test.assertTrue(engine.start(a, key, quest, EMPTY) && !engine.start(a, key, quest, EMPTY), "One start");
        test.assertTrue(parties.lobby(parties.of(a)) == null && parties.leave(b, now + 3).equals("fixed_roster"), "Roster locked");
        var run = ledger.run(key);
        var node = quest.nodes().get(run.node);
        var first = node.personalClues().getFirst();
        var second = node.personalClues().getLast();
        test.assertTrue(!engine.readClue(outsider, key, quest, run.instance, run.node, first)
                && !engine.readClue(a, key, quest, run.instance, run.node, second)
                && engine.readClue(a, key, quest, run.instance, run.node, first)
                && engine.openBallot(a, key, quest, ignored -> EMPTY) == null, "Personal clue requires the assigned reader");
        online.remove(b);
        test.assertTrue(engine.reconcile(key, ledger.run(key), b)
                && !engine.readClue(b, key, quest, run.instance, run.node, second), "Quorum pause");
        ledger = new QuestLedger();
        ledger.openJournal(new QuestJournal(folder.resolve("journal")));
        parties = new QuestParties(file, ledger);
        engine = new QuestEngine(ledger, definitions, parties, online::contains);
        online.add(b);
        test.assertTrue(engine.resume(key) && QuestEngine.hasActivity(ledger.run(key), a, QuestEngine.clueKey(run.node, first))
                && engine.readClue(b, key, quest, run.instance, run.node, second), "Saved clues and roster resume");
        var ballot = engine.openBallot(a, key, quest, ignored -> EMPTY);
        test.assertTrue(ballot != null && ballot.options().size() == 2, "Both choices open after sharing clues");
        test.assertTrue(engine.vote(a, key, quest, run.instance, run.node, ballot.id(), "cover", false, EMPTY).accepted()
                && engine.vote(b, key, quest, run.instance, run.node, ballot.id(), "uncover", false, EMPTY).disagreement()
                && ledger.run(key).ballot.votes().isEmpty(), "Disagreement resets both votes");
        test.assertTrue(!engine.vote(a, key, quest, run.instance, run.node, ballot.id(), "cover", true, EMPTY).accepted()
                && engine.vote(a, key, quest, run.instance, run.node, ballot.id(), "cover", false, EMPTY).committedChoice() < 0
                && engine.vote(b, key, quest, run.instance, run.node, ballot.id(), "cover", false, EMPTY).committedChoice() == 1,
                "Only unanimous choice commits");
        var payments = new HashSet<UUID>();
        for (var member : List.of(a, b)) {
            test.assertTrue(engine.claimParty(key, member, (receipt, crowns) -> crowns == 6 && payments.add(member))
                    && !engine.claimParty(key, member, (receipt, crowns) -> false), "Independent payout");
        }
        test.assertTrue(!engine.claimParty(key, outsider, (receipt, crowns) -> false) && payments.equals(Set.of(a, b)),
                "Only the frozen roster is paid");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05a-party")
    public void invitationsAndMembership(TestContext test) throws Exception {
        var file = fixtureFolder(test).resolve("parties.dat");
        var ledger = new QuestLedger();
        var parties = new QuestParties(file, ledger);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        var d = UUID.randomUUID();
        var e = UUID.randomUUID();
        var other = UUID.randomUUID();
        long now = 1000;
        test.assertTrue(parties.create(a, now).equals("created") && parties.create(other, now).equals("created"), "Create two parties");
        var group = parties.of(a).id();
        test.assertTrue(parties.invite(a, a, now).equals("invalid_invitee"), "Self-invite refused");
        test.assertTrue(parties.invite(a, b, now).equals("invited") && parties.invite(a, b, now + 1).equals("invited")
                && parties.of(a).invitations().size() == 1, "Repeat replaces invitation");
        test.assertTrue(parties.respond(b, a, true, now + 1 + QuestParties.INVITE_MILLIS).equals("no_invite"), "Expiration boundary");
        parties.invite(a, b, now + 2);
        test.assertTrue(parties.respond(b, a, false, now + 3).equals("declined")
                && parties.respond(b, a, true, now + 3).equals("no_invite"), "Decline consumes invitation");
        parties.invite(other, b, now + 3);
        for (var member : List.of(b, c, d, e)) parties.invite(a, member, now + 3);
        for (var member : List.of(b, c, d))
            test.assertTrue(parties.respond(member, a, true, now + 4).equals("joined"), "Invitation accepted");
        test.assertTrue(parties.respond(b, other, true, now + 4).equals("already_member")
                && parties.respond(b, a, true, now + 4).equals("no_invite"), "No double membership or replay");
        test.assertTrue(parties.respond(e, a, true, now + 4).equals("full"), "Capacity enforced at acceptance");
        long created = parties.of(a).created();
        var restored = new QuestParties(file, ledger);
        test.assertTrue(restored.of(b).id().equals(group) && restored.of(b).members().size() == 4
                && restored.of(b).created() == created && restored.of(a).invitations().containsKey(e), "Roster and invites survive disk reload");
        test.assertTrue(restored.leave(a, now + 5).equals("transfer_first") && restored.transfer(a, b).equals("transferred")
                && restored.leave(a, now + 5).equals("left"), "Leader can transfer and leave");
        test.assertTrue(restored.of(b).history().getLast().equals(new QuestParties.Membership(a, now + 5, false))
                && restored.disband(b).equals("disbanded") && restored.of(c) == null, "Departure history and disband");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05a-shared")
    public void sharedCommitAndRecovery(TestContext test) throws Exception {
        var folder = fixtureFolder(test);
        var ledger = new QuestLedger();
        var journal = new QuestJournal(folder.resolve("journal"));
        ledger.openJournal(journal);
        var parties = new QuestParties(folder.resolve("parties.dat"), ledger);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var stranger = UUID.randomUUID();
        join(parties, a, b);
        var c = UUID.randomUUID();
        var d = UUID.randomUUID();
        join(parties, c, d);
        var online = new HashSet<>(Set.of(a, c, d, stranger));
        var quest = QuestJson.parse(source());
        var definitions = Map.of(QUEST, quest);
        var engine = new QuestEngine(ledger, definitions, parties, online::contains);
        var key = engine.key(a, QUEST);
        test.assertTrue(engine.offer(a, key, quest, EMPTY) == QuestEngine.Offer.PARTY_OFFLINE, "Full roster must be online at start");
        online.add(b);
        test.assertTrue(!engine.start(b, key, quest, EMPTY) && engine.start(a, key, quest, EMPTY)
                && !engine.start(a, key, quest, EMPTY), "Leader creates one instance");
        var another = engine.key(c, QUEST);
        test.assertTrue(engine.offer(c, another, quest, EMPTY) == QuestEngine.Offer.BUSY, "Competing party cannot acquire scene");
        test.assertTrue(engine.key(b, QUEST).equals(key) && ledger.active(a).isEmpty() && ledger.active(b).isEmpty(), "No personal instance");
        test.assertTrue(parties.leave(b, 3).equals("fixed_roster") && parties.disband(a).equals("fixed_roster"), "Active roster is immutable");
        var run = ledger.run(key);
        var document = event(run, "read_document", "example:anchor_document");
        var clue = event(run, "investigate_clue", "example:anchor_clue");
        test.assertTrue(!engine.dispatch(stranger, document) && engine.dispatch(a, document)
                && !engine.dispatch(b, document), "Outsider and adjacent duplicate event rejected");
        test.assertTrue(engine.pause(key, false) && !ledger.run(key).quorumPause && !engine.dispatch(b, clue)
                && engine.resume(key) && engine.dispatch(b, clue), "Manual pause preserves completed shared objective");
        test.assertTrue(Arrays.equals(engine.active(b).get(key).progress, new int[]{1, 1}), "Two participants see shared progress");

        test.assertTrue(!engine.choose(b, key, quest, run.instance, "search", 0, EMPTY), "Member cannot make story choice");
        test.assertTrue(engine.choose(a, key, quest, run.instance, "search", 0, EMPTY)
                && !engine.choose(a, key, quest, run.instance, "search", 0, EMPTY), "Only one transition");
        run = ledger.run(key);
        test.assertTrue(run.node.equals("fight") && run.flags.get("searched").equals("yes") && !engine.pause(key, false),
                "Shared choice flag and combat pause safety");

        // Same UUID, same spawn reservation, regardless of which member resolves the encounter.
        var binding = new QuestEncounters.Binding(key.player(), QUEST, run.instance, run.node, "guard", true);
        var enemy = Objects.requireNonNull(EntityType.HUSK.create(test.getWorld()));
        enemy.setUuid(binding.entityId());
        test.assertTrue(ledger.update(key, run.update(run.progress, false, run.receipts, Map.of("guard", QuestEncounters.ISSUED))),
                "Persist issued guard");
        var encounters = new QuestEncounters(ledger);
        var kill = new QuestTypes.Event("kill", "minecraft:husk", run.instance, binding.entityId(), "guard", binding.entityId());
        test.assertTrue(encounters.canFight(a, enemy, binding, engine) && encounters.canFight(b, enemy, binding, engine)
                && !encounters.canFight(stranger, enemy, binding, engine) && !engine.dispatch(stranger, kill), "Group-bound combat");
        online.remove(a);
        test.assertTrue(engine.reconcile(key, ledger.run(key), a) && !engine.dispatch(b, kill)
                && !encounters.canFight(b, enemy, binding, engine) && encounters.valid(enemy, binding),
                "Leader disconnect freezes damage and progress without invalidating saved mob");
        test.assertTrue(!engine.resume(key), "Resume requires quorum");

        // Recover exclusively from the write-ahead journal, with no saved world NBT.
        var reloaded = new QuestLedger();
        reloaded.openJournal(journal);
        var registry = new QuestParties(folder.resolve("parties.dat"), reloaded);
        var restarted = new QuestEngine(reloaded, definitions, registry, online::contains);
        var paused = reloaded.run(key);
        test.assertTrue(paused.instance.equals(run.instance) && paused.quorumPause && key.equals(reloaded.owner(LOCK))
                && paused.flags.equals(run.flags) && paused.enemies.get("guard").equals(QuestEncounters.ISSUED),
                "Journal restores instance, pause reason, scene lock, flags and guard");
        test.assertTrue(registry.of(b).leader().equals(a) && registry.transfer(registry.of(b), b).equals("transferred"), "Leader persisted and operator can recover leadership");
        online.add(a);
        test.assertTrue(!restarted.dispatch(b, kill) && restarted.resume(key), "Reconnection requires explicit resume");
        var invalid = new QuestTypes.Event("kill", "minecraft:husk", run.instance, UUID.randomUUID(), "guard", UUID.randomUUID());
        test.assertTrue(!restarted.dispatch(a, invalid) && restarted.dispatch(b, kill) && !restarted.dispatch(a, kill),
                "Correctly attributed member kill counted exactly once");
        test.assertTrue(!restarted.choose(a, key, quest, run.instance, "fight", 0, EMPTY)
                && restarted.choose(b, key, quest, run.instance, "fight", 0, EMPTY)
                && !restarted.choose(b, key, quest, run.instance, "fight", 0, EMPTY), "Only new leader can commit the single ending");
        var saved = QuestLedger.read(reloaded.writeNbt(new NbtCompound(), null), null);
        var result = saved.result(key);
        test.assertTrue(result.participants().equals(Set.of(a, b)) && result.ending().equals("cleared")
                && result.crowns() == 0 && result.delivered() && saved.owner(LOCK) == null
                && saved.partyResults(a).size() == 1 && saved.partyResults(stranger).isEmpty(), "Durable eligibility and lock release");
        test.assertTrue(!restarted.claim(key, (sequence, crowns) -> { throw new AssertionError("Payout attempted"); }),
                "Cooperative claims cannot deliver item rewards");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05a-schema")
    public void legacySchemaAndInvalidParty(TestContext test) throws Exception {
        String json = source();
        test.assertTrue(QuestJson.parse(json).party().maxPlayers() == 4, "Example loads through the runtime parser");
        for (var bad : List.of(json.replace("\"minPlayers\": 2", "\"minPlayers\": 1"),
                json.replace("\"minPlayers\": 2", "\"minPlayers\": 4").replace("\"maxPlayers\": 4", "\"maxPlayers\": 3"),
                json.replace("\"maxPlayers\": 4", "\"maxPlayers\": 5"),
                json.replace("COOPERATIVE", "PERSONAL"), json.replace("COOPERATIVE", "WORLD"))) {
            try {
                QuestJson.parse(bad);
                throw new AssertionError("Invalid quest accepted");
            } catch (IllegalArgumentException expected) {
                // The runtime must reject invalid scope, size or payment.
            }
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05d-summon-quest-safety")
    public void summonedWraithCannotAttackQuestEnemies(TestContext test) {
        var world = test.getWorld();
        var owner = QuestHardeningTests.player(test, UUID.randomUUID(), true);
        var summon = Objects.requireNonNull(com.witchersbestiary.entity.ModEntities.WRAITH.create(world));
        summon.refreshPositionAfterTeleport(owner.getPos());
        summon.bindSummon(owner, world.getTime() + 100);
        for (boolean party : new boolean[]{false, true}) {
            var guard = Objects.requireNonNull(EntityType.HUSK.create(world));
            guard.refreshPositionAfterTeleport(owner.getPos().add(2, 0, 0));
            var binding = new QuestEncounters.Binding(party ? UUID.randomUUID() : owner.getUuid(), QUEST,
                    UUID.randomUUID(), "fight", "guard", party);
            QuestEncounters.bind(guard, binding);
            var attack = world.getDamageSources().mobAttack(summon);
            test.assertTrue(!summon.permitsAttack(guard) && !QuestEncounters.allowDamage(guard, attack)
                    && com.witchersbestiary.contracts.Contracts.killer(guard, attack) == null,
                    "Quest guard stays excluded from targeting, damage and player kill credit: " + party);
            guard.discard();
        }
        summon.discard();
        QuestHardeningTests.track(owner, false);
        owner.discard();
        test.complete();
    }

    private static QuestTypes.Event event(QuestLedger.Run run, String type, String target) {
        return new QuestTypes.Event(type, target, run.instance, null, null,
                QuestScene.unique(run.instance, run.node, type, target));
    }

    private static void join(QuestParties parties, UUID leader, UUID member) {
        if (!parties.create(leader, 1).equals("created") || !parties.invite(leader, member, 1).equals("invited")
                || !parties.respond(member, leader, true, 2).equals("joined")) throw new AssertionError("Party fixture failed");
    }

    private static String source() throws Exception {
        try (var input = QuestCooperativeTests.class.getResourceAsStream("/quest-fixtures/cooperative_field_trial_qe05a.json")) {
            return QuestCatalog.readSource(Objects.requireNonNull(input));
        }
    }

    private static Path fixtureFolder(TestContext test) throws Exception {
        return Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "qe05a-");
    }
}
