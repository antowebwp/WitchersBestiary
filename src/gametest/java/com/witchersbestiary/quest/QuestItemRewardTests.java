package com.witchersbestiary.quest;

import com.google.gson.JsonParser;
import com.witchersbestiary.economy.Currency;
import com.witchersbestiary.economy.WalletComponents;
import com.witchersbestiary.economy.WalletTransactions;
import com.witchersbestiary.equipment.armory.IrisItem;
import com.witchersbestiary.registry.ModItems;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

public final class QuestItemRewardTests implements FabricGameTest {
    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void mixedRewardPreservesInventoryAndPersistsReceipt(TestContext test) throws IOException {
        var world = test.getWorld();
        var owner = UUID.randomUUID();
        var key = new QuestLedger.Key(owner, "witchersbestiary:iris_reward_test");
        var player = player(test, owner);
        var other = player(test, UUID.randomUUID());
        var iris = reward("""
                {"type":"item","item":"witchersbestiary:iris","count":1,
                 "components":{"witchersbestiary:iris_charge":2}}
                """);
        var apples = reward("""
                {"type":"item","item":"minecraft:apple","count":5}
                """);
        var rewards = List.of(iris, apples);
        var ledger = new QuestLedger();
        test.assertTrue(ledger.finish(key, new QuestDefinition.Ending("victory", QuestText.literal("Victory"),
                2, false, null, null, rewards), Map.of()), "Ending saves both reward types");
        var restored = QuestLedger.read(ledger.writeNbt(new NbtCompound(), world.getRegistryManager()),
                world.getRegistryManager());
        var result = restored.result(key);
        test.assertTrue(result != null && result.items().equals(rewards) && !result.delivered(),
                "Pending reward snapshot survives ledger serialization");

        var inventory = player.getInventory();
        for (int i = 0; i < inventory.main.size(); i++) inventory.setStack(i, new ItemStack(Items.STONE, 64));
        inventory.setStack(0, new ItemStack(Items.APPLE, 62));
        var wallet = new ItemStack(Currency.WALLET);
        wallet.set(WalletComponents.BALANCE, 7L);
        inventory.offHand.set(0, wallet);
        var engine = new QuestEngine(restored, Map.of());
        java.util.function.BiPredicate<Long, Integer> deliver = (sequence, crowns) ->
                QuestRewards.deliver(player, key.quest(), sequence, crowns, result.items());
        test.assertTrue(engine.claim(key, deliver) && !engine.claim(key, deliver)
                && QuestRewards.deliver(player, key.quest(), result.sequence(), 2, rewards),
                "One durable receipt finalizes the obligation and prevents replay");
        test.assertTrue(walletCrowns(player) == 9 && inventory.count(Items.APPLE) == 64
                && QuestRewards.overflow(player).size() == 2, "Two apples fit and three overflow alongside Iris");
        var drops = world.getEntitiesByClass(QuestRewardDrop.class, player.getBoundingBox().expand(3), drop -> true);
        test.assertTrue(drops.size() == 2 && drops.stream().allMatch(drop -> !drop.saveSelfNbt(new NbtCompound())),
                "Only one nonpersistent entity represents each pending stack");
        for (var drop : drops) drop.collect(other);
        test.assertTrue(other.getInventory().count(ModItems.IRIS) == 0 && other.getInventory().count(Items.APPLE) == 0,
                "Another player cannot pick up the protected rewards");

        var returned = player(test, owner);
        test.assertTrue(world.getServer().getPlayerManager().loadPlayerData(returned).isPresent()
                && walletCrowns(returned) == 9 && QuestRewards.overflow(returned).size() == 2
                && QuestRewards.hasNewerPlayerSnapshot(returned, new NbtCompound()),
                "Player data restores the wallet and both obligations and supersedes a stale host snapshot");
        drops.forEach(QuestRewardDrop::discard);
        returned.getInventory().setStack(1, ItemStack.EMPTY);
        returned.getInventory().setStack(2, ItemStack.EMPTY);
        QuestRewards.showOverflow(returned);
        var returnedDrops = world.getEntitiesByClass(QuestRewardDrop.class, returned.getBoundingBox().expand(3), drop -> true);
        var file = world.getServer().getSavePath(WorldSavePath.PLAYERDATA).resolve(owner + ".dat");
        var saved = file.resolveSibling(owner + ".test-hold");
        Files.move(file, saved);
        try {
            Files.createDirectory(file);
            try {
                returnedDrops.forEach(drop -> drop.collect(returned));
                test.assertTrue(returned.getInventory().count(ModItems.IRIS) == 0
                        && returned.getInventory().count(Items.APPLE) == 64 && QuestRewards.overflow(returned).size() == 2,
                        "A failed atomic write exposes no items and retains the obligations");
            } finally {
                Files.delete(file);
            }
        } finally {
            Files.move(saved, file);
        }
        returnedDrops.forEach(drop -> drop.collect(returned));
        var again = player(test, owner);
        test.assertTrue(world.getServer().getPlayerManager().loadPlayerData(again).isPresent()
                && again.getInventory().count(Items.APPLE) == 67 && again.getInventory().count(ModItems.IRIS) == 1
                && again.getInventory().main.stream().anyMatch(stack -> stack.isOf(ModItems.IRIS) && IrisItem.charge(stack) == 2)
                && QuestRewards.overflow(again).isEmpty(), "Pickup persists the items and clears the overflow without duplicates");
        test.complete();
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void emptyInventoryReceivesEverything(TestContext test) {
        var player = player(test, UUID.randomUUID());
        var item = reward("""
                {"type":"item","item":"minecraft:apple","count":5}
                """);
        test.assertTrue(QuestRewards.deliver(player, "example:empty_inventory", 1, 4, List.of(item))
                && walletCrowns(player) == 4 && player.getInventory().count(Items.APPLE) == 5
                && QuestRewards.overflow(player).isEmpty(), "A new wallet and the full item reward arrive immediately");
        test.complete();
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void fullInventorySpawnsWalletAndItems(TestContext test) {
        var player = player(test, UUID.randomUUID());
        for (int i = 0; i < player.getInventory().main.size(); i++)
            player.getInventory().setStack(i, new ItemStack(Items.STONE, 64));
        var item = reward("""
                {"type":"item","item":"minecraft:apple","count":5}
                """);
        test.assertTrue(QuestRewards.deliver(player, "example:full_inventory", 1, 4, List.of(item))
                && player.getInventory().count(Items.STONE) == 36 * 64 && QuestRewards.overflow(player).size() == 2,
                "Full inventory preserves every slot and saves the wallet and item stack");
        var drops = test.getWorld().getEntitiesByClass(QuestRewardDrop.class, player.getBoundingBox().expand(3), drop -> true);
        test.assertTrue(drops.stream().anyMatch(drop -> drop.getItemStack().isOf(Currency.WALLET)
                    && WalletTransactions.balance(drop.getItemStack()) == 4)
                && drops.stream().anyMatch(drop -> drop.getItemStack().isOf(Items.APPLE)
                    && drop.getItemStack().getCount() == 5), "Both full stacks appear next to the player");
        drops.forEach(QuestRewardDrop::discard);
        test.complete();
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void pendingPersonalRewardArrivesOnJoin(TestContext test) {
        var id = UUID.randomUUID();
        var key = new QuestLedger.Key(id, "example:personal_recovery");
        var server = test.getWorld().getServer();
        var ledger = QuestLedger.get(server);
        test.assertTrue(ledger.finish(key, new QuestDefinition.Ending("victory", QuestText.literal("Victory"),
                3, false, null, null, List.of()), Map.of()), "Ending is committed before the player returns");
        var player = player(test, id);
        ServerPlayConnectionEvents.JOIN.invoker().onPlayReady(player.networkHandler, null, server);
        ServerPlayConnectionEvents.JOIN.invoker().onPlayReady(player.networkHandler, null, server);
        test.assertTrue(ledger.result(key).delivered() && walletCrowns(player) == 3,
                "Joining resumes the personal payout once without consulting a live quest definition");
        test.complete();
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void integrationTemplatesCanBeQuestRewards(TestContext test) {
        var player = player(test, UUID.randomUUID());
        var heraldry = reward("""
                {"type":"item","item":"witchersbestiary:temeria_banner_pattern","count":1}
                """);
        var smithing = reward("""
                {"type":"item","item":"witchersbestiary:wolf_mastercrafted_template","count":1}
                """);
        var heraldryItem = net.minecraft.registry.Registries.ITEM.get(
                net.minecraft.util.Identifier.of("witchersbestiary:temeria_banner_pattern"));
        var smithingItem = net.minecraft.registry.Registries.ITEM.get(
                net.minecraft.util.Identifier.of("witchersbestiary:wolf_mastercrafted_template"));
        test.assertTrue(heraldryItem instanceof net.minecraft.item.BannerPatternItem
                && smithingItem != Items.AIR
                && QuestRewards.deliver(player, "example:integration_templates", 1, 0, List.of(heraldry, smithing))
                && player.getInventory().count(heraldryItem) == 1
                && player.getInventory().count(smithingItem) == 1,
                "The Quest Engine delivers both registered templates from JSON");
        test.complete();
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void arsenalItemsCanBeQuestRewards(TestContext test) {
        var player = player(test, UUID.randomUUID());
        var ids = List.of("dancing_star", "devils_puffball", "northern_wind", "dimeritium_bomb",
                "dimeritium_ingot", "dimeritium_dust");
        var rewards = ids.stream().map(id -> reward("""
                {"type":"item","item":"witchersbestiary:%s","count":1}
                """.formatted(id))).toList();
        test.assertTrue(QuestRewards.deliver(player, "example:alchemical_arsenal", 1, 0, rewards),
                "Quest authoring JSON resolves every new item");
        for (String id : ids) {
            var item = net.minecraft.registry.Registries.ITEM.get(net.minecraft.util.Identifier.of("witchersbestiary", id));
            test.assertTrue(item != Items.AIR && player.getInventory().count(item) == 1, "Delivered " + id);
        }
        test.complete();
    }

    private static ServerPlayerEntity player(TestContext test, UUID id) {
        var player = QuestHardeningTests.player(test, id, false);
        var pos = test.getAbsolutePos(new BlockPos(2, 2, 2));
        player.refreshPositionAndAngles(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        return player;
    }

    static int walletCrowns(ServerPlayerEntity player) {
        return Math.toIntExact(Stream.concat(player.getInventory().main.stream(), player.getInventory().offHand.stream())
                .filter(stack -> stack.isOf(Currency.WALLET)).mapToLong(WalletTransactions::balance).sum());
    }

    private static QuestItemReward reward(String json) {
        return QuestItemReward.read(JsonParser.parseString(json).getAsJsonObject());
    }
}
