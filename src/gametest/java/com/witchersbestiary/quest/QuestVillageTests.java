package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.poi.PointOfInterestTypes;

public final class QuestVillageTests implements FabricGameTest {
    private static final String STORY = "price-of-silence/quests/price_of_silence.json";
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void dialogueOnlyNeedsOneResidentAndNoTerrain(TestContext test) throws Exception {
        var quest = QuestJson.parse("""
                {"schemaVersion":1,"id":"polish:talk","type":"PERSONAL",
                 "title":"Hello","description":"An ordinary conversation.",
                 "npc":{"entity":"minecraft:villager","tag":"talk"},
                 "access":{"mode":"EXCLUSIVE","lock":"polish:talk"},"repeatable":false,"start":"hello",
                 "village":{"roles":[{"npc":"polish:greeter"}]},
                 "nodes":[{"id":"hello","line":"Hello","speaker":"polish:greeter",
                   "choices":[{"label":"Farewell","ending":{"id":"done","text":"Farewell","crowns":0,"failed":false}}]}]}
                """);
        var world = test.getWorld();
        var center = test.getAbsolutePos(BlockPos.ORIGIN).withY(190);
        var actor = EntityType.VILLAGER.create(world);
        actor.refreshPositionAndAngles(center, 0, 0);
        world.spawnEntity(actor);
        var villages = QuestServer.villages(world.getServer());
        try {
            var home = world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.POINT_OF_INTEREST_TYPE)
                    .entryOf(PointOfInterestTypes.HOME);
            world.getPointOfInterestStorage().add(center, home);
            world.getPointOfInterestStorage().add(center.add(6, 0, 0), home);
            villages.discover(world, center, quest);
            var context = villages.context(quest, actor);
            test.assertTrue(context != null && quest.village().points().isEmpty(),
                    "A bed-backed settlement with one adult can offer a story without any terrain");
        } finally {
            world.getPointOfInterestStorage().remove(center);
            world.getPointOfInterestStorage().remove(center.add(6, 0, 0));
            actor.discard();
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void bundledStoriesUseStableIds(TestContext test) {
        var packs = QuestPackCatalog.load(test.getWorld().getServer(), Set.of());
        var village = packs.quests().get("price_of_silence:price_of_silence");
        var candle = packs.quests().get("last_candle:last_candle");
        test.assertTrue(village != null && village.entity().equals("minecraft:villager") && village.village() != null,
                "The production datapack contains the village story under its original ID");
        test.assertTrue(candle != null && candle.entity().equals("witchersbestiary:story_npc")
                        && packs.npcs().containsKey("last_candle:velimir"),
                "Velimir and The Last Candle load under their original IDs");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void ordinaryResidentsKeepRolesAndOfferTalk(TestContext test) throws Exception {
        var quest = load(STORY);
        var world = test.getWorld();
        var center = test.getAbsolutePos(new BlockPos(0, 0, 0)).withY(140);
        var villagers = new ArrayList<net.minecraft.entity.passive.VillagerEntity>();
        var villages = QuestServer.villages(world.getServer());
        for (int i = 0; i < 3; i++) {
            var actor = EntityType.VILLAGER.create(world);
            var position = center.add(i + 1, 0, 0);
            actor.refreshPositionAndAngles(position, 0, 0);
            world.spawnEntity(actor);
            villagers.add(actor);
        }
        try {
            villages.discover(world, center, quest);
            test.assertTrue(villages.context(quest, villagers.getFirst()) == null, "Villagers alone are not a settlement");
            var home = world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.POINT_OF_INTEREST_TYPE)
                    .entryOf(PointOfInterestTypes.HOME);
            world.getPointOfInterestStorage().add(center, home);
            world.getPointOfInterestStorage().add(center.add(6, 0, 0), home);
            for (var point : quest.village().points().values()) {
                var pos = center.add(point.x(), -1, point.z());
                world.setBlockState(pos, Blocks.GRASS_BLOCK.getDefaultState());
            }
            villages.discover(world, center, quest);
            var id = villages.context(quest, villagers.getFirst());
            test.assertTrue(id != null && id.equals(villages.context(quest, villagers.getLast())), "A bed-backed settlement gets one context");
            var snapshot = villages.writeNbt(new NbtCompound(), world.getRegistryManager());
            test.assertTrue(snapshot.getList("Contexts", net.minecraft.nbt.NbtElement.COMPOUND_TYPE).stream()
                    .anyMatch(row -> ((NbtCompound) row).containsUuid("Id") && ((NbtCompound) row).getUuid("Id").equals(id)),
                    "World state records the village context");
            var player = detachedPlayer(test);
            player.refreshPositionAndAngles(center.getX() + .5, center.getY(), center.getZ() + 2.5, 0, 0);
            var profiles = new ArrayList<QuestNpc>();
            for (String file : List.of("radomir", "bran", "darena")) {
                try (var input = resource("price-of-silence/npcs/" + file + ".json")) {
                    profiles.add(QuestNpc.parse(QuestJson.document(QuestCatalog.readSource(input))));
                }
            }
            var ledger = new QuestLedger();
            var defs = Map.of(quest.id(), quest);
            var dialogue = new QuestDialogue(Map.of("minecraft:villager", profiles), defs, new QuestEngine(ledger, defs), ledger);
            var replies = new ArrayList<net.minecraft.network.packet.CustomPayload>();
            test.assertTrue(dialogue.interact(player, Hand.MAIN_HAND, villagers.getFirst(), replies::add).isAccepted(),
                    "An ordinary right click opens the interaction without sneak");
            var view = (DialoguePackets.View) replies.getFirst();
            test.assertTrue(view.options().size() == 2, "The interaction offers talk and vanilla trade");
            var elder = villagers.getFirst();
            elder.setVillagerData(elder.getVillagerData().withProfession(net.minecraft.village.VillagerProfession.FARMER));
            dialogue.choose(player, new DialoguePackets.Reply(view.session(), view.page(), 1), replies::add);
            test.assertTrue(player.currentScreenHandler instanceof net.minecraft.screen.MerchantScreenHandler,
                    "Trade opens the vanilla merchant screen");
            player.closeHandledScreen();
            elder.setCustomer(null);
            dialogue.interact(player, Hand.MAIN_HAND, elder, replies::add);
            for (int step = 0; step < 4; step++) {
                var current = (DialoguePackets.View) replies.getLast();
                dialogue.choose(player, new DialoguePackets.Reply(current.session(), current.page(), 0), replies::add);
            }
            var accepted = ledger.run(new QuestLedger.Key(player.getUuid(), quest.id()));
            test.assertTrue(accepted != null && accepted.node.equals("act02_talk") && id.equals(accepted.origin.provider()),
                    "Radomir's acceptance persists the quest and its village");
        } finally {
            villagers.forEach(net.minecraft.entity.Entity::discard);
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void threeOutcomesAndIndependentCombatDefinition(TestContext test) throws Exception {
        var quest = load(STORY);
        var payee = detachedPlayer(test);
        for (String ending : List.of("a", "b", "c")) {
            var run = new Campaign(test, quest);
            if (ending.equals("b")) {
                run.interview("darena", "d_dar_01_1", "d_dar_02_1", "d_dar_done_1_2");
                run.interview("bran", "d_bran_01_3", "d_bran_04_1_1");
            } else {
                run.interview("bran", "d_bran_01_3", "d_bran_04_1_2");
                run.interview("darena", "d_dar_01_1", "d_dar_02_1", "d_dar_done_1_1");
            }
            run.clue("cl_cord");
            test.assertTrue(!run.interact("cl_cord"), "One clue cannot be credited twice");
            run.clue("cl_cart");
            run.win("witchersbestiary:ghoul");
            run.reopen("act04_aftermath");
            run.clue("cl_remains");
            run.clue("cl_drag");
            run.clue("cl_boot");
            run.clue("cl_stones");
            for (String answer : List.of("d_bran_confront_01_1", "d_bran_confront_02_1", "d_bran_confront_04_1",
                    "d_bran_confront_06_1", "d_bran_confront_end_1", "act06_decide_3")) run.choose(answer);
            test.assertTrue(!run.answer("d_choice_01_2_1"), "Restoration needs boundary knowledge");
            if (ending.equals("b")) {
                run.interview("darena", "d_dar_preend_2", "d_dar_boundary_1", "d_dar_preend_3");
                run.choose("d_choice_01_2_1");
                run.choose("d_final_b_commit_1");
                run.reopen("b_restore");
                for (String action : List.of("b_timber_moved", "b_markers_repaired", "b_withdrawn")) run.clue(action);
            } else if (ending.equals("a")) {
                run.choose("d_choice_01_1");
                run.choose("d_final_a_commit_1");
                run.reopen("a_fight");
                run.win("witchersbestiary:leshen");
            } else {
                run.choose("d_choice_01_4");
                run.choose("d_final_c_commit_1");
                run.reopen("c_block");
                run.clue("c_herd_moved");
                run.clue("c_path_blocked");
            }
            run.choose(ending + "_epilog_1");
            if (ending.equals("c")) run.choose("d_end_c_dar_1");
            run.choose("complete_" + ending);
            var result = run.ledger.result(run.key);
            int expected = Map.of("a", 90, "b", 70, "c", 100).get(ending);
            test.assertTrue(result.ending().equals(ending) && result.crowns() == expected, "Saved ending and payout " + ending);
            test.assertTrue(ending.equals("c") == "true".equals(result.flags().get("darena_distrust")), "Darena's reaction follows the outcome");
            run.reopen(null);
            int before = QuestItemRewardTests.walletCrowns(payee);
            test.assertTrue(run.engine.claim(run.key, (sequence, crowns) ->
                    QuestRewards.deliver(payee, quest.id() + "/" + ending, sequence, crowns)), "First payment");
            test.assertTrue(QuestItemRewardTests.walletCrowns(payee) == before + expected, "Exact wallet credit across independent endings");
            test.assertTrue(!run.engine.claim(run.key, (sequence, crowns) -> true), "Second payment blocked");
        }
        var example = load("broken-fish-trap/quests/broken_fish_trap.json");
        var spawn = example.nodes().get("guard").encounters().getFirst();
        test.assertTrue(spawn.entity().equals("witchersbestiary:drowner") && spawn.defeatAll()
                && example.nodes().get("proof").objectives().getFirst().interaction() != null,
                "The independent pack uses a distinct mob and an evidence turn-in");
        test.complete();
    }

    private static net.minecraft.server.network.ServerPlayerEntity detachedPlayer(TestContext test) {
        var world = test.getWorld();
        var profile = new com.mojang.authlib.GameProfile(UUID.randomUUID(), "VillageTest");
        var data = net.minecraft.server.network.ConnectedClientData.createDefault(profile, false);
        var player = new net.minecraft.server.network.ServerPlayerEntity(world.getServer(), world, profile, data.syncedOptions());
        var connection = new net.minecraft.network.ClientConnection(net.minecraft.network.NetworkSide.SERVERBOUND);
        player.networkHandler = new net.minecraft.server.network.ServerPlayNetworkHandler(world.getServer(), connection, player, data);
        return player;
    }

    private static java.io.InputStream resource(String name) {
        return Objects.requireNonNull(QuestVillageTests.class.getResourceAsStream("/village-fixtures/" + name), name);
    }

    private static QuestDefinition load(String name) throws Exception {
        try (var input = resource(name)) {
            return QuestCatalog.decode(input);
        }
    }

    private static final class Campaign {
        final TestContext test;
        final QuestDefinition quest;
        final UUID actor = UUID.randomUUID();
        final QuestLedger.Key key;
        final java.nio.file.Path journal;
        QuestLedger ledger;
        QuestEngine engine;

        Campaign(TestContext test, QuestDefinition quest) throws Exception {
            this.test = test;
            this.quest = quest;
            key = new QuestLedger.Key(actor, quest.id());
            journal = Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "vq01-");
            reopen(null);
            test.assertTrue(engine.start(key, quest, EMPTY), "Accept");
            test.assertTrue(!engine.start(new QuestLedger.Key(UUID.randomUUID(), quest.id()), quest, EMPTY),
                    "A second player cannot occupy the active scene");
        }

        void reopen(String expected) {
            var old = ledger == null ? null : ledger.run(key);
            ledger = new QuestLedger();
            ledger.openJournal(new QuestJournal(journal));
            engine = new QuestEngine(ledger, Map.of(quest.id(), quest));
            var current = ledger.run(key);
            test.assertTrue(Objects.equals(expected, current == null ? null : current.node), "Restore the saved stage");
            if (old != null)
                test.assertTrue(old.instance.equals(current.instance) && old.flags.equals(current.flags), "Restore identity and decisions");
        }

        boolean answer(String id) {
            var run = ledger.run(key);
            var choices = quest.nodes().get(run.node).choices();
            for (int index = 0; index < choices.size(); index++) {
                if (id.equals(choices.get(index).id()))
                    return engine.choose(key, quest, run.instance, run.node, index, new QuestTypes.Context(run.flags, ignored -> 0));
            }
            return false;
        }

        void interview(String role, String... answers) {
            test.assertTrue(engine.enterDialogue(key, quest, "price_of_silence:npc_" + role), "Speak to " + role);
            for (String answer : answers) choose(answer);
        }

        void choose(String id) { test.assertTrue(answer(id), "Choose " + id); }

        boolean interact(String id) {
            var run = ledger.run(key);
            var objective = quest.nodes().get(run.node).objectives().stream()
                    .map(QuestDefinition.Objective::interaction).filter(Objects::nonNull)
                    .filter(entry -> entry.id().endsWith(":" + id)).findFirst().orElseThrow();
            var receipt = QuestScene.unique(run.instance, run.node, objective.type(), objective.id());
            return engine.dispatch(actor, new QuestTypes.Event(objective.type(), objective.id(), run.instance, null, null, receipt));
        }

        void clue(String id) { test.assertTrue(interact(id), "Investigate " + id); }

        void win(String type) {
            var run = ledger.run(key);
            var spawns = quest.nodes().get(run.node).encounters();
            var enemies = new HashMap<String, String>();
            spawns.forEach(spawn -> enemies.put(spawn.tag(), QuestEncounters.RESERVED));
            test.assertTrue(ledger.update(key, run.update(run.progress, false, run.receipts, enemies)), "Reserve the enemy UUIDs");
            test.assertTrue(!engine.dispatch(actor, new QuestTypes.Event("kill", type, null, UUID.randomUUID(), null, null)),
                    "Natural spawn does not count");
            for (var spawn : spawns) {
                var uid = QuestScene.unique(run.instance, run.node, "enemy", spawn.tag());
                var event = new QuestTypes.Event("kill", type, run.instance, uid, spawn.tag(), uid);
                test.assertTrue(!engine.dispatch(UUID.randomUUID(), event), "An outsider gets no quest credit");
                test.assertTrue(engine.dispatch(actor, event), "Credit one exact participant");
                test.assertTrue(!engine.dispatch(actor, event), "Duplicate credit rejected");
            }
        }
    }
}
