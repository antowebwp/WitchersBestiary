package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

public final class QuestItemObjectiveTests implements FabricGameTest {
    private static final String DEFINITION = """
            {"schemaVersion":1,"id":"qe11:items","type":"PERSONAL",
             "title":"Test","description":"Technical test","repeatable":false,"dialogueLoops":true,
             "npc":{"entity":"minecraft:villager","tag":"items"},"access":{"mode":"INDEPENDENT"},
             "start":"collect","nodes":[
               {"id":"collect","line":"Show your supplies","items":[
                 {"tag":"minecraft:logs","count":1},{"item":"minecraft:oak_log","count":2}],
                "choices":[{"label":"Show","itemStatus":"COMPLETE","next":"confirm"}]},
               {"id":"confirm","line":"Confirm","items":[
                 {"tag":"minecraft:logs","count":1},{"item":"minecraft:oak_log","count":2}],
                "choices":[
                  {"label":"Confirm","transferItems":true,
                   "grantItems":[{"type":"item","item":"minecraft:stick","count":1}],
                   "ending":{"id":"done","text":"Done","summary":"Done","failed":false,"crowns":3}},
                  {"label":"Back","next":"collect"}]}
             ]}
            """;

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void dialogueRechecksAndTransfersOnlyAfterConfirmation(TestContext test) throws Exception {
        var world = test.getWorld();
        var player = QuestHardeningTests.player(test, UUID.randomUUID(), false);
        var other = QuestHardeningTests.player(test, UUID.randomUUID(), false);
        var quest = QuestJson.parse(DEFINITION);
        var key = new QuestLedger.Key(player.getUuid(), quest.id());
        var otherKey = new QuestLedger.Key(other.getUuid(), quest.id());
        var definitions = Map.of(quest.id(), quest);
        var journal = journal(test);
        var ledger = new QuestLedger();
        ledger.openJournal(journal);
        var engine = new QuestEngine(ledger, definitions);
        var profile = QuestNpc.parse(QuestJson.document("""
                {"id":"qe11:giver","quest":"qe11:items","entity":"minecraft:villager",
                 "tag":"items","name":"Tester"}
                """));
        var dialogue = new QuestDialogue(Map.of("minecraft:villager", List.of(profile)), definitions, engine, ledger);
        var pos = test.getAbsolutePos(new BlockPos(1, 2, 1));
        var villager = EntityType.VILLAGER.create(world);
        villager.refreshPositionAndAngles(pos, 0, 0);
        villager.addCommandTag("items");
        world.spawnEntity(villager);
        player.refreshPositionAndAngles(pos.getX() + 1.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        player.setSneaking(true);

        var requirements = quest.nodes().get("collect").items();
        test.assertTrue(QuestItems.plan(player, requirements).status() == QuestItems.Status.NONE, "Empty inventory");
        var inventory = player.getInventory();
        var named = new ItemStack(Items.OAK_LOG);
        named.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Keep me"));
        inventory.setStack(0, named);
        inventory.setStack(1, new ItemStack(Items.OAK_LOG));
        test.assertTrue(QuestItems.plan(player, requirements).status() == QuestItems.Status.PARTIAL, "Named log does not count");
        inventory.setStack(2, new ItemStack(Items.OAK_LOG));
        inventory.offHand.set(0, new ItemStack(Items.BIRCH_LOG));
        test.assertTrue(QuestItems.plan(player, requirements).status() == QuestItems.Status.COMPLETE, "Allocation uses split stacks and does not double count overlapping tags");
        test.assertTrue(QuestItems.plan(other, requirements).status() == QuestItems.Status.NONE, "Inventory is personal");

        var packets = new ArrayList<CustomPayload>();
        test.assertTrue(dialogue.interact(player, Hand.MAIN_HAND, villager, packets::add).isAccepted(), "Open dialogue");
        dialogue.cancel(player.getUuid(), view(packets).session(), world.getServer());
        test.assertTrue(ledger.run(key) == null, "Declining does not activate the quest");
        dialogue.interact(player, Hand.MAIN_HAND, villager, packets::add);
        reply(dialogue, player, packets, 0);
        test.assertTrue(ledger.run(key).node.equals("collect"), "Accept with materials already in inventory");
        reply(dialogue, player, packets, 0);
        test.assertTrue(ledger.run(key).node.equals("confirm") && inventory.count(Items.OAK_LOG) == 3, "Showing items does not consume any");
        reply(dialogue, player, packets, 1);
        test.assertTrue(ledger.run(key).node.equals("collect") && inventory.count(Items.OAK_LOG) == 3, "Back cancels the hand-in");
        reply(dialogue, player, packets, 0);
        inventory.setStack(2, ItemStack.EMPTY);
        reply(dialogue, player, packets, 0);
        test.assertTrue(ledger.run(key).node.equals("confirm") && inventory.count(Items.OAK_LOG) == 2, "Stale complete view fails atomically");
        inventory.setStack(2, new ItemStack(Items.OAK_LOG));
        dialogue.interact(player, Hand.MAIN_HAND, villager, packets::add);
        var confirm = view(packets);
        var request = new DialoguePackets.Reply(confirm.session(), confirm.page(), 0);
        dialogue.choose(other, request, packets::add);
        test.assertTrue(ledger.run(key) != null && ledger.run(otherKey) == null, "A different player cannot replay a reply");
        dialogue.choose(player, request, packets::add);
        dialogue.choose(player, request, packets::add);
        test.assertTrue(ledger.run(key) == null && ledger.result(key).sequence() == 1
                && inventory.getStack(0) == named && inventory.count(Items.OAK_LOG) == 1
                && inventory.count(Items.BIRCH_LOG) == 0 && inventory.count(Items.STICK) == 1, "The complete set is exchanged exactly once");
        var returned = QuestHardeningTests.player(test, player.getUuid(), false);
        test.assertTrue(world.getServer().getPlayerManager().loadPlayerData(returned).isPresent()
                && returned.getInventory().getStack(0).contains(DataComponentTypes.CUSTOM_NAME)
                && returned.getInventory().count(Items.STICK) == 1, "Player snapshot retains the protected item and one grant");

        var restored = new QuestLedger();
        restored.openJournal(journal);
        var restoredEngine = new QuestEngine(restored, definitions);
        var result = restored.result(key);
        test.assertTrue(restoredEngine.claim(key, (sequence, crowns) -> QuestRewards.deliver(returned, quest.id(), sequence, crowns))
                && !restoredEngine.claim(key, (sequence, crowns) -> QuestRewards.deliver(returned, quest.id(), sequence, crowns))
                && QuestItemRewardTests.walletCrowns(returned) == result.crowns(), "Journal reopen settles the payout once");
        villager.discard();
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void reconcilesBothInterruptedWriteBoundaries(TestContext test) throws Exception {
        var server = test.getWorld().getServer();
        var player = QuestHardeningTests.player(test, UUID.randomUUID(), false);
        var quest = QuestJson.parse(DEFINITION);
        var key = new QuestLedger.Key(player.getUuid(), quest.id());
        var journal = journal(test);
        var ledger = new QuestLedger();
        ledger.openJournal(journal);
        var run = new QuestLedger.Run(UUID.randomUUID(), quest.fingerprint(), quest.revision(), null, "confirm",
                new int[0], Map.of());
        test.assertTrue(ledger.start(key, run), "Start the hand-in node");
        player.getInventory().setStack(0, new ItemStack(Items.OAK_LOG, 3));
        long revision = QuestRewards.nextRevision(player);
        var pending = run.withFlags(Map.of(QuestLedger.ITEM_INTENT, "0/" + revision));
        test.assertTrue(ledger.prepareItems(key, pending) && !ledger.abandon(key), "Intent blocks other writes");
        var reopened = new QuestLedger();
        reopened.openJournal(journal);
        var engine = new QuestEngine(reopened, Map.of(quest.id(), quest));
        test.assertTrue(!engine.recoverItems(player, key, quest) && !reopened.run(key).itemPending()
                && player.getInventory().count(Items.OAK_LOG) == 3, "Intent alone is rolled back");

        test.assertTrue(reopened.prepareItems(key, pending), "Retry can prepare a new write");
        var node = quest.nodes().get("confirm");
        var plan = QuestItems.plan(player, node.items());
        QuestRewards.exchange(player, quest.id(), revision, plan.removals(), node.choices().getFirst().grantItems());
        var returned = QuestHardeningTests.player(test, player.getUuid(), false);
        test.assertTrue(server.getPlayerManager().loadPlayerData(returned).isPresent(), "Reload the committed inventory");
        var after = new QuestLedger();
        after.openJournal(journal);
        var recovery = new QuestEngine(after, Map.of(quest.id(), quest));
        test.assertTrue(recovery.recoverItems(returned, key, quest) && !recovery.recoverItems(returned, key, quest)
                && returned.getInventory().count(Items.OAK_LOG) == 0 && returned.getInventory().count(Items.STICK) == 1
                && after.result(key).sequence() == 1, "Receipt completes only the ledger side of the transaction");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void cooperativeMutationIsRejected(TestContext test) throws Exception {
        try {
            QuestJson.parse(DEFINITION.replace("\"type\":\"PERSONAL\"", """
                    "type":"COOPERATIVE","party":{"minPlayers":2,"maxPlayers":2}"""));
        } catch (IllegalArgumentException ex) {
            test.assertTrue(ex.getMessage().contains("PERSONAL"), "Parser rejects personal item mechanics in cooperative scope");
            test.complete();
            return;
        }
        throw new AssertionError("Cooperative item mutation was accepted");
    }

    private static QuestJournal journal(TestContext test) throws Exception {
        return new QuestJournal(Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "qe11-"));
    }

    private static DialoguePackets.View view(List<CustomPayload> packets) {
        return (DialoguePackets.View) packets.getLast();
    }

    private static void reply(QuestDialogue dialogue, net.minecraft.server.network.ServerPlayerEntity player,
                              List<CustomPayload> packets, int index) {
        var view = view(packets);
        dialogue.choose(player, new DialoguePackets.Reply(view.session(), view.page(), index), packets::add);
    }
}
