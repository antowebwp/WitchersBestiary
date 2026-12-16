package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

public final class QuestBellTests implements FabricGameTest {
    private static final String QUEST = "witchersbestiary:bell_for_the_dead";
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), item -> 0);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe05c-bell")
    public void witnessesEvidenceAndDismantleSurviveReload(TestContext test) throws Exception {
        var f = new Run(test);
        test.assertTrue(f.quest.location().actors().size() == 3 && f.quest.party().minPlayers() == 2
                && f.quest.party().maxPlayers() == 4, "Three anchored characters and correct party bounds");
        test.assertTrue(!f.interact(f.a, "last_signal", "last_note") && !f.choose("witnesses"),
                "Final evidence and progression are gated");
        test.assertTrue(f.talk(f.b, "mirena") && !f.talk(f.b, "mirena") && !f.choose("witnesses")
                && f.talk(f.a, "saveliy") && f.choose("witnesses"), "Distinct witnesses update shared progress only once");
        test.assertTrue(!f.interact(f.b, "approach", "broken_bolt") && !f.interact(f.b, "approach", "register")
                && f.interact(f.a, "approach", "drag_marks"), "Investigation is ordered");
        f.reload();
        test.assertTrue(f.run().instance.equals(f.instance) && Arrays.equals(f.run().progress, new int[]{1, 0, 0})
                && !f.interact(f.b, "approach", "drag_marks"), "Clue and receipt survive restart");
        test.assertTrue(f.interact(f.b, "approach", "broken_bolt") && f.interact(f.a, "approach", "register")
                && f.choose("approach"), "Both players contribute evidence");
        f.add(f.d);
        test.assertTrue(f.engine.membership(f.d, f.key, true).equals("run_joined") && f.choose("threshold"),
                "Fourth member can enroll at the investigation checkpoint");
        test.assertTrue(f.engine.membership(f.d, f.key, false).equals("checkpoint_required")
                && !f.interact(f.a, "last_signal", "last_note"), "Fight locks the roster and ending evidence");
        test.assertTrue(f.ledger.update(f.key, f.run().update(f.run().progress, false, f.run().receipts,
                Map.of("chapel_dead", QuestEncounters.ISSUED, "chapel_bones", QuestEncounters.ISSUED))), "Issue both enemies");
        test.assertTrue(!f.kill(UUID.randomUUID(), "zombie", "chapel_dead")
                && f.kill(f.b, "zombie", "chapel_dead") && !f.choose("fight"), "Outsiders cannot progress the fight");
        f.reload();
        test.assertTrue(QuestEncounters.DEFEATED.equals(f.run().enemies.get("chapel_dead"))
                && QuestEncounters.ISSUED.equals(f.run().enemies.get("chapel_bones"))
                && !f.kill(f.b, "zombie", "chapel_dead") && f.kill(f.a, "skeleton", "chapel_bones") && f.choose("fight"),
                "Defeat is persisted without duplicate credit, and the other guard is still outstanding");
        test.assertTrue(f.engine.membership(f.d, f.key, false).equals("run_left")
                && f.interact(f.a, "last_signal", "last_note") && f.choose("last_signal")
                && !f.choose("return") && f.talk(f.a, "mirena") && f.choose("return"),
                "Safe regroup, then the final document and Mirena's argument");
        var ballot = f.engine.openBallot(f.a, f.key, f.quest, id -> EMPTY);
        test.assertTrue(ballot != null && ballot.options().equals(Set.of("dismantle", "memorial"))
                && f.engine.membership(f.b, f.key, false).equals("checkpoint_required")
                && f.run().flags.isEmpty(), "Both choices are available and the verdict cannot change early");
        f.online.remove(f.b);
        test.assertTrue(!f.engine.reconcile(f.key, f.run(), f.b) && f.vote(f.a, "dismantle").accepted()
                && !f.vote(f.a, "memorial").accepted() && f.ledger.result(f.key) == null
                && f.vote(f.c, "dismantle").committedChoice() == 0 && !f.vote(f.c, "dismantle").accepted(),
                "Online majority finalizes once while the third recipient is offline");
        f.reload();
        var result = f.ledger.result(f.key);
        test.assertTrue(result.ending().equals("chapel_marked_for_dismantling")
                && result.flags().equals(Map.of("chapel_fate", "dismantle"))
                && result.participation().decisions().equals(result.flags()) && result.crowns() == 12
                && result.payout().recipients().equals(Set.of(f.a, f.b, f.c)), "Persist the actual verdict and three independent entitlements");
        var a = QuestHardeningTests.player(test, f.a, false);
        var b = QuestHardeningTests.player(test, f.b, false);
        var c = QuestHardeningTests.player(test, f.c, false);
        test.assertTrue(f.claim(a) && f.claim(c), "The two present members receive separate payments");
        for (int slot = 0; slot < b.getInventory().main.size(); slot++)
            b.getInventory().setStack(slot, new ItemStack(Items.COBBLESTONE, 64));
        test.assertTrue(f.claim(b) && QuestRewards.overflow(b).size() == 1, "The returning recipient gets a saved wallet drop");
        f.reload();
        b.getInventory().setStack(0, ItemStack.EMPTY);
        QuestRewards.collect(b, QuestRewards.overflow(b).keySet().iterator().next());
        test.assertTrue(!f.claim(b) && !f.claim(a) && !f.claim(c)
                && QuestItemRewardTests.walletCrowns(a) == 12 && QuestItemRewardTests.walletCrowns(b) == 12
                && QuestItemRewardTests.walletCrowns(c) == 12, "Payout retries survive reload and never issue extra crowns");
        test.complete();
    }

    private static final class Run {
        final TestContext test;
        final QuestDefinition quest;
        final Path folder;
        final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
        final Set<UUID> online = new HashSet<>(Set.of(a, b, c, d));
        final Map<String, UUID> witnesses = Map.of("mirena", UUID.randomUUID(), "saveliy", UUID.randomUUID());
        final QuestLedger.Key key;
        final UUID instance;
        QuestLedger ledger;
        QuestParties parties;
        QuestEngine engine;

        Run(TestContext test) throws Exception {
            this.test = test;
            try (var json = getClass().getResourceAsStream("/witchersbestiary/quests/bell_for_the_dead.json")) {
                quest = QuestCatalog.decode(Objects.requireNonNull(json));
            }
            folder = Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "qe05c-bell-");
            reload();
            parties.create(a, 1);
            add(b);
            add(c);
            key = engine.key(a, QUEST);
            test.assertTrue(engine.start(a, key, quest, EMPTY), "Begin the story");
            instance = run().instance;
        }

        void reload() {
            ledger = new QuestLedger();
            ledger.openJournal(new QuestJournal(folder.resolve("journal")));
            parties = new QuestParties(folder.resolve("parties.dat"), ledger);
            engine = new QuestEngine(ledger, Map.of(QUEST, quest), parties, online::contains);
            parties.allowRecruitment(engine::safeMembership);
        }

        void add(UUID member) {
            test.assertTrue(parties.invite(a, member, 2).equals("invited") && parties.respond(member, a, true, 3).equals("joined"),
                    "Allow the party member at a safe checkpoint");
        }

        QuestLedger.Run run() { return ledger.run(key); }

        boolean choose(String node) { return engine.choose(a, key, quest, instance, node, 0, EMPTY); }

        boolean talk(UUID actor, String npc) {
            return engine.dispatch(actor, new QuestTypes.Event("talk_to_npc", "witchersbestiary:bell_" + npc,
                    null, witnesses.get(npc), null, null));
        }

        boolean interact(UUID actor, String node, String id) {
            String target = "witchersbestiary:bell_" + id;
            var entry = quest.nodes().get(node).objectives().stream().map(QuestDefinition.Objective::interaction)
                    .filter(interaction -> interaction != null && interaction.id().equals(target)).findFirst().orElseThrow();
            return engine.dispatch(actor, new QuestTypes.Event(entry.type(), target, instance, null, null,
                    QuestScene.unique(instance, node, entry.type(), target)));
        }

        boolean kill(UUID actor, String entity, String tag) {
            var id = new QuestEncounters.Binding(key.player(), QUEST, instance, "fight", tag, true).entityId();
            return engine.dispatch(actor, new QuestTypes.Event("kill", "minecraft:" + entity, instance, id, tag, id));
        }

        QuestEngine.Vote vote(UUID actor, String choice) {
            return engine.vote(actor, key, quest, instance, "verdict", "chapel_fate", choice, false, EMPTY);
        }

        boolean claim(ServerPlayerEntity player) {
            return engine.claimParty(key, player.getUuid(),
                    (receipt, crowns) -> QuestRewards.deliver(player, receipt, 1, crowns));
        }
    }
}
