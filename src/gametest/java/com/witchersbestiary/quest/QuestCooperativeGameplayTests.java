package com.witchersbestiary.quest;

import com.witchersbestiary.signs.SignManager;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

public final class QuestCooperativeGameplayTests implements FabricGameTest {
    private static final String QUEST = "example:cooperative_field_trial";
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), item -> 0);
    private static final QuestTypes.Context DIAMOND = new QuestTypes.Context(Map.of(),
            item -> "minecraft:diamond".equals(item) ? 1 : 0);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05b-ballot")
    public void ballotSurvivesPauseAndJournalReload(TestContext test) throws Exception {
        var f = new Fixture(test, 2);
        f.advanceToFight();
        f.kill(f.b);
        f.choose("fight");
        f.choose("regroup");
        test.assertTrue(f.engine.openBallot(f.a, f.key, f.quest, id -> id.equals(f.b) ? DIAMOND : EMPTY) != null, "Create ballot");
        test.assertTrue(!f.vote(UUID.randomUUID(), "open", false).accepted()
                && !f.vote(f.a, "claim_storehouse", false).accepted(), "Outsider and unavailable option rejected");
        test.assertTrue(f.vote(f.a, "open", false).accepted() && !f.vote(f.a, "seal", false).accepted()
                && f.ledger.result(f.key) == null, "First vote immutable, ending unset");
        var instance = f.run().instance;
        f.online.remove(f.b);
        test.assertTrue(f.engine.reconcile(f.key, f.run(), f.b) && !f.vote(f.a, "open", true).accepted(),
                "Disconnection pauses the ballot");
        f.reload();
        test.assertTrue(f.run().instance.equals(instance) && f.run().quorumPause
                && f.run().ballot.votes().equals(Map.of(f.a, "open"))
                && f.run().ballot.electorate().equals(Set.of(f.a, f.b)), "Restart loads fixed electorate and submitted vote");
        f.online.add(f.b);
        test.assertTrue(!f.vote(f.b, "seal", false).accepted() && f.engine.resume(f.key), "Resume must be explicit");
        test.assertTrue(f.vote(f.b, "seal", false).accepted() && f.run().ballot.finalists().equals(Set.of("open", "seal"))
                && f.ledger.result(f.key) == null, "Tie waits for explicit resolution");
        test.assertTrue(!f.vote(f.b, "open", true).accepted() && !f.vote(f.a, "claim_storehouse", true).accepted(),
                "Non-leader and unvoted choice rejected at tie");
        test.assertTrue(f.parties.transfer(f.a, f.b).equals("transferred") && !f.vote(f.a, "open", true).accepted(),
                "Only current leader can break an existing tie");
        test.assertTrue(f.vote(f.b, "open", true).committedChoice() == 0
                && !f.vote(f.b, "open", true).accepted(), "One commit despite repeated final packet");
        f.reload();
        var result = f.ledger.result(f.key);
        test.assertTrue(result.ending().equals("opened") && result.participation().decisions().equals(Map.of("storehouse", "open"))
                && result.payout().recipients().equals(Set.of(f.a, f.b)), "Ending and vote outcome are journaled");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05b-membership")
    public void checkpointRosterAndContribution(TestContext test) throws Exception {
        var f = new Fixture(test, 2);
        var c = UUID.randomUUID();
        f.online.add(c);
        f.advanceToFight();
        test.assertTrue(!f.parties.invite(f.a, c, 4).equals("invited"), "Cannot recruit in combat");
        var a = QuestHardeningTests.player(test, f.a, false);
        var b = QuestHardeningTests.player(test, f.b, false);
        var outsider = QuestHardeningTests.player(test, UUID.randomUUID(), false);
        var guard = Objects.requireNonNull(EntityType.HUSK.create(test.getWorld()));
        QuestEncounters.bind(guard, f.binding());
        var combat = new QuestCombat(f.ledger, f.engine, new QuestEncounters(f.ledger));
        combat.damage(guard, guard.getDamageSources().playerAttack(a), 3);
        var damageTypes = test.getWorld().getRegistryManager().get(RegistryKeys.DAMAGE_TYPE);
        var arrow = Objects.requireNonNull(EntityType.ARROW.create(test.getWorld()));
        combat.damage(guard, new DamageSource(damageTypes.entryOf(DamageTypes.ARROW), arrow, a), 2);
        combat.damage(guard, new DamageSource(damageTypes.entryOf(SignManager.DAMAGE), b), 4);
        // SignManager resolves owned periodic fire to this same player-attributed damage type.
        combat.damage(guard, new DamageSource(damageTypes.entryOf(SignManager.FIRE), b), 1);
        combat.damage(guard, guard.getDamageSources().playerAttack(outsider), 8);
        combat.damage(guard, guard.getDamageSources().fall(), 12);
        test.assertTrue(f.run().participation.stats().size() == 2 && combat.flush(f.key) && combat.flush(f.key),
                "Damage stays buffered and retry is idempotent");
        f.kill(f.b);
        var stats = f.run().participation.stats();
        test.assertTrue(stats.get(f.a).damage() == 5 && stats.get(f.b).damage() == 5
                && stats.get(f.b).kills() == 1 && stats.get(f.a).encounters().equals(Set.of("fight"))
                && !stats.containsKey(outsider.getUuid()), "Damage, encounter, and kill credit belong to their actual actors");
        f.choose("fight");
        var instance = f.run().instance;
        test.assertTrue(f.engine.membership(f.b, f.key, false).equals("run_left") && f.run().quorumPause
                && !f.engine.resume(f.key), "Leave preserves run and pauses below minimum");
        test.assertTrue(f.engine.membership(f.b, f.key, true).equals("run_joined") && f.engine.resume(f.key), "Rejoin at safe checkpoint");
        test.assertTrue(f.parties.invite(f.a, c, 5).equals("invited") && f.parties.respond(c, f.a, true, 6).equals("joined")
                && !f.run().participants.contains(c) && f.engine.membership(c, f.key, true).equals("run_joined"),
                "Recruit and then enroll the new member");
        f.reload();
        test.assertTrue(f.run().instance.equals(instance) && f.run().participants.size() == 3 && f.run().node.equals("regroup")
                && f.run().flags.equals(Map.of("searched", "yes")) && f.parties.of(c) != null, "Checkpoint roster survives reload");
        f.choose("regroup");
        f.engine.openBallot(f.a, f.key, f.quest, id -> EMPTY);
        test.assertTrue(f.engine.membership(c, f.key, false).equals("checkpoint_required"), "Cannot leave during a vote");
        test.assertTrue(f.vote(f.a, "seal", false).accepted() && f.vote(f.b, "seal", false).committedChoice() == 1,
                "Two votes decide for three even without the late third participant");
        test.assertTrue(f.ledger.result(f.key).payout().recipients().equals(Set.of(f.a, f.b))
                && f.ledger.result(f.key).participation().stats().get(f.b).activities().contains("vote")
                && f.engine.membership(c, f.key, false).equals("no_run"),
                "Post-join vote qualifies, absent contribution does not, completed roster cannot change");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05b-rewards")
    public void individualReceiptsRecoverAcrossSaveBoundaries(TestContext test) throws Exception {
        var f = new Fixture(test, 3);
        var a = QuestHardeningTests.player(test, f.a, false);
        var b = QuestHardeningTests.player(test, f.b, false);
        var c = QuestHardeningTests.player(test, f.c, false);
        f.advanceToFight();
        f.kill(f.a);
        f.choose("fight");
        f.choose("regroup");
        f.engine.openBallot(f.a, f.key, f.quest, id -> EMPTY);
        f.online.remove(f.b);
        test.assertTrue(!f.engine.reconcile(f.key, f.run(), f.b) && f.vote(f.a, "open", false).accepted()
                && f.vote(f.c, "open", false).committedChoice() == 0, "Offline member retains eligibility with quorum");
        f.reload();
        var result = f.ledger.result(f.key);
        test.assertTrue(result.payout().recipients().equals(Set.of(f.a, f.b, f.c)) && result.payout().paid().isEmpty(),
                "Record all eligible recipients before issuing any items");
        test.assertTrue(QuestRewards.deliver(a, result.payout().receipt(), 1, 10), "Simulate playerdata save before ledger acknowledgment");
        f.reload();
        a = QuestHardeningTests.player(test, f.a, false);
        test.assertTrue(a.getServer().getPlayerManager().loadPlayerData(a).isPresent(), "Reload inventory from playerdata");
        test.assertTrue(f.claim(a) && f.claim(c) && !f.claim(a) && QuestItemRewardTests.walletCrowns(a) == 10
                && QuestItemRewardTests.walletCrowns(c) == 10, "Replay acknowledges existing receipt, and separate recipient gets full amount");
        f.reload();
        result = f.ledger.result(f.key);
        test.assertTrue(result.pending(f.b) && result.payout().paid().equals(Set.of(f.a, f.c)), "Ledger replay between players");
        for (int slot = 0; slot < b.getInventory().main.size(); slot++)
            b.getInventory().setStack(slot, new ItemStack(Items.COBBLESTONE, 64));
        test.assertTrue(f.claim(b) && QuestRewards.overflow(b).size() == 1,
                "The returning player receives a saved wallet drop even with full inventory");
        b.getInventory().setStack(0, ItemStack.EMPTY);
        QuestRewards.collect(b, QuestRewards.overflow(b).keySet().iterator().next());
        test.assertTrue(!f.claim(b) && QuestItemRewardTests.walletCrowns(b) == 10
                && f.ledger.result(f.key).delivered(), "One complete payout per player, including noncombat participant");
        test.complete();
    }

    private static final class Fixture {
        final TestContext test;
        final Path folder;
        final QuestDefinition quest;
        final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        final Set<UUID> online = new HashSet<>(Set.of(a, b));
        QuestLedger ledger;
        QuestParties parties;
        QuestEngine engine;
        QuestLedger.Key key;
        UUID instance;

        Fixture(TestContext test, int players) throws Exception {
            this.test = test;
            folder = Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "qe05b-");
            try (var input = getClass().getResourceAsStream("/quest-fixtures/cooperative_field_trial.json")) {
                quest = QuestCatalog.decode(Objects.requireNonNull(input));
            }
            reload();
            parties.create(a, 1);
            add(b);
            if (players == 3) {
                online.add(c);
                add(c);
            }
            key = engine.key(a, QUEST);
            test.assertTrue(engine.start(a, key, quest, EMPTY), "Start cooperative fixture");
            instance = run().instance;
        }

        void reload() {
            ledger = new QuestLedger();
            ledger.openJournal(new QuestJournal(folder.resolve("journal")));
            parties = new QuestParties(folder.resolve("parties.dat"), ledger);
            engine = new QuestEngine(ledger, Map.of(QUEST, quest), parties, online::contains);
            parties.allowRecruitment(engine::safeMembership);
        }

        void add(UUID player) {
            test.assertTrue(parties.invite(a, player, 2).equals("invited") && parties.respond(player, a, true, 3).equals("joined"),
                    "Join fixture party");
        }

        QuestLedger.Run run() { return ledger.run(key); }

        void advanceToFight() {
            for (var objective : quest.nodes().get("search").objectives()) {
                var site = objective.interaction();
                var receipt = QuestScene.unique(instance, "search", site.type(), site.id());
                var actor = site.type().equals("read_document") ? a : b;
                test.assertTrue(engine.dispatch(actor, new QuestTypes.Event(site.type(), site.id(), instance, null, null, receipt)), "Credit shared action");
            }
            choose("search");
            var run = run();
            test.assertTrue(ledger.update(key, run.update(run.progress, false, run.receipts, Map.of("guard", QuestEncounters.ISSUED))), "Issue guard");
        }

        void choose(String node) {
            test.assertTrue(engine.choose(a, key, quest, instance, node, 0, EMPTY), "Leader advances " + node);
        }

        QuestEncounters.Binding binding() { return new QuestEncounters.Binding(key.player(), QUEST, instance, "fight", "guard", true); }

        void kill(UUID actor) {
            var id = binding().entityId();
            var kill = new QuestTypes.Event("kill", "minecraft:husk", instance, id, "guard", id);
            test.assertTrue(engine.dispatch(actor, kill) && !engine.dispatch(actor, kill), "Kill receipt is unique");
        }

        QuestEngine.Vote vote(UUID actor, String choice, boolean tie) {
            return engine.vote(actor, key, quest, instance, "verdict", "storehouse", choice, tie, EMPTY);
        }

        boolean claim(ServerPlayerEntity player) {
            return engine.claimParty(key, player.getUuid(), (receipt, crowns) -> QuestRewards.deliver(player, receipt, 1, crowns));
        }
    }
}
