package com.witchersbestiary.quest;

import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.network.packet.CustomPayload;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.*;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

public final class QuestEngineTests implements FabricGameTest {
    private static final String ID = "witchersbestiary:missing_hunter";
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), ignored -> 0);

    private static String demo() throws IOException {
        try (InputStream input = QuestEngineTests.class.getResourceAsStream("/witchersbestiary/quests/missing_hunter.json")) {
            return new String(Objects.requireNonNull(input).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe01")
    public void validationAndBadFileIsolation(TestContext test) throws Exception {
        String source = demo();
        var definition = QuestJson.parse(source);
        test.assertTrue(definition.id().equals(ID), "Bundled example validates");
        rejects(test, "{'id': 1}", "malformed JSON");
        rejects(test, source.replace("\"set_flag\"", "\"call_command\""), "unknown action");
        rejects(test, source.replace("\"next\": \"report\"", "\"next\": \"missing\""), "bad transition");
        rejects(test, source.replace("\"next\": \"report\"", "\"next\": \"trail\""), "cycle");
        rejects(test, source.replace("minecraft:zombie", "minecraft:quest_fixture_missing"), "unknown entity");
        rejects(test, source.replace("\"crowns\": 12", "\"crowns\": -1"), "negative reward");

        var dir = Files.createTempDirectory(Path.of("."), "quest-validation-");
        var valid = dir.resolve("valid.json");
        var bad = dir.resolve("bad.json");
        var duplicate = dir.resolve("duplicate.json");
        try {
            Files.writeString(valid, source.replace(ID, "example:valid"));
            Files.writeString(bad, "{");
            var loaded = QuestCatalog.load(dir);
            test.assertTrue(loaded.definitions().containsKey("example:valid") && loaded.rejected() == 1,
                    "One broken custom file does not affect valid scenarios");
            Files.copy(valid, duplicate);
            loaded = QuestCatalog.load(dir);
            test.assertTrue(!loaded.definitions().containsKey("example:valid") && loaded.rejected() == 3,
                    "Both conflicting custom definitions are rejected");
        } finally {
            Files.deleteIfExists(duplicate);
            Files.deleteIfExists(bad);
            Files.deleteIfExists(valid);
            Files.deleteIfExists(dir);
        }
        test.complete();
    }

    private static void rejects(TestContext test, String source, String reason) {
        boolean rejected = false;
        try {
            QuestJson.parse(source);
        } catch (IOException | IllegalArgumentException e) {
            rejected = true;
        }
        test.assertTrue(rejected, "Rejected " + reason);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe01")
    public void activeLockAndUnclaimedRewardRestoreFromDisk(TestContext test) throws Exception {
        var definition = QuestJson.parse(demo());
        var definitions = Map.of(ID, definition);
        var a = new QuestLedger.Key(UUID.randomUUID(), ID);
        var b = new QuestLedger.Key(UUID.randomUUID(), ID);
        var ledger = new QuestLedger();
        var engine = new QuestEngine(ledger, definitions);
        test.assertTrue(engine.start(a, definition, EMPTY), "Owner accepted");
        engine.dispatch(a.player(), new QuestTypes.Event("kill", "minecraft:zombie"));

        var path = Files.createTempFile(Path.of("."), "quest-save-", ".dat");
        try {
            var restored = roundTrip(test, ledger, path);
            engine = new QuestEngine(restored, definitions);
            var run = restored.run(a);
            test.assertTrue(run != null && run.progress[0] == 1 && a.equals(restored.owner(definition.lock())),
                    "Progress and lock are reconstructed from disk");
            test.assertTrue(!engine.start(b, definition, EMPTY), "Reconstructed lock remains exclusive");
            var changed = QuestJson.parse(demo().replace("minecraft:zombie", "minecraft:skeleton"));
            test.assertTrue(engine.offer(a, changed, EMPTY) == QuestEngine.Offer.CHANGED, "Modified script pauses run");
            test.assertTrue(engine.choose(a, definition, run.instance, "trail", 0, EMPTY), "Move to report");
            var flags = new QuestTypes.Context(restored.run(a).flags, ignored -> 0);
            test.assertTrue(!engine.choose(a, definition, run.instance, "report", 1, flags), "Gated answer rejected");
            test.assertTrue(engine.choose(a, definition, run.instance, "report", 0, flags), "Select first ending");
            test.assertTrue(engine.start(b, definition, EMPTY), "Next player takes released lock");

            restored = roundTrip(test, restored, path);
            engine = new QuestEngine(restored, definitions);
            test.assertTrue(restored.result(a).ending().equals("closed_trail")
                    && restored.result(a).flags().get("advice").equals("stop"), "Personal ending and flags persisted");
            test.assertTrue(engine.claim(a, (sequence, crowns) -> sequence == 1 && crowns == 12), "Pending reward persisted");
            restored = roundTrip(test, restored, path);
            engine = new QuestEngine(restored, definitions);
            test.assertTrue(!engine.claim(a, (sequence, crowns) -> true), "Claim replay rejected after disk reload");
            test.assertTrue(restored.abandon(b) && restored.owner(definition.lock()) == null, "Abandon releases lock");
        } finally {
            Files.deleteIfExists(path);
        }
        test.complete();
    }

    private static QuestLedger roundTrip(TestContext test, QuestLedger ledger, Path path) throws IOException {
        var registries = test.getWorld().getRegistryManager();
        NbtIo.writeCompressed(ledger.writeNbt(new NbtCompound(), registries), path);
        return QuestLedger.read(NbtIo.readCompressed(path, NbtSizeTracker.ofUnlimitedBytes()), registries);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe01")
    public void villagerDialogueKillProgressAndCrownPayment(TestContext test) throws Exception {
        var villager = test.spawnEntity(EntityType.VILLAGER, new BlockPos(2, 2, 2));
        villager.setAiDisabled(true);
        villager.addCommandTag("wb_missing_hunter");
        var profile = new GameProfile(UUID.randomUUID(), "QuestOwner");
        var a = new TestPlayer(test, profile, villager);
        var b = new TestPlayer(test, new GameProfile(UUID.randomUUID(), "QuestGuest"), villager);

        var dialogue = QuestServer.service(test.getWorld().getServer()).dialogue;
        a.setSneaking(false);
        test.assertTrue(interact(dialogue, a, villager) == ActionResult.PASS, "Normal interaction remains vanilla");
        a.setSneaking(true);
        villager.removeCommandTag("wb_missing_hunter");
        test.assertTrue(interact(dialogue, a, villager) == ActionResult.PASS, "Untagged villager remains vanilla");
        villager.addCommandTag("wb_missing_hunter");
        test.assertTrue(interact(dialogue, a, villager) == ActionResult.SUCCESS && a.view().options().size() == 1,
                "Villager opens a dialogue");
        test.assertTrue(a.view().speaker().getContent().equals(QuestText.literal("Эдмунд").text().getContent()), "Data-driven speaker name");
        interact(dialogue, b, villager);
        var first = response(a, 0);
        var competing = response(b, 0);
        test.assertTrue(!first.session().equals(competing.session()), "Each player has a separate session");
        dialogue.choose(b, first, b::receive);
        test.assertTrue(b.view().page() == competing.page(), "Cross-player reply ignored");
        dialogue.choose(a, first, a::receive);
        int activePage = a.view().page();
        dialogue.choose(a, first, a::receive);
        test.assertTrue(a.view().page() == activePage, "Replay ignored");
        dialogue.choose(b, competing, b::receive);
        test.assertTrue(b.view().body().getContent() instanceof net.minecraft.text.TranslatableTextContent busy
                && busy.getKey().equals("quest.witchersbestiary.busy"), "Competing offer becomes busy");

        killZombie(test, b);
        interact(dialogue, a, villager);
        test.assertTrue(a.view().options().stream().noneMatch(DialoguePackets.Option::enabled),
                "Guest kill cannot unlock the owner responses");
        var disabled = response(a, 0);
        dialogue.choose(a, disabled, a::receive);
        test.assertTrue(a.view().page() == disabled.page(), "Disabled reply rejected");
        killZombie(test, a);
        interact(dialogue, a, villager);
        test.assertTrue(a.view().options().stream().allMatch(DialoguePackets.Option::enabled), "Own kill unlocks alternatives");
        var stale = response(a, 0);
        ServerPlayConnectionEvents.DISCONNECT.invoker().onPlayDisconnect(a.networkHandler, a.getServer());
        a = new TestPlayer(test, profile, villager);
        dialogue.choose(a, stale, a::receive);
        test.assertTrue(a.last == null, "Rejoining invalidates the previous session");
        interact(dialogue, a, villager);
        dialogue.choose(a, response(a, 0), a::receive);
        test.assertTrue(a.view().options().stream().filter(DialoguePackets.Option::enabled).count() == 1,
                "Flag limits the next replies");
        for (int i = 0; i < a.getInventory().main.size(); i++)
            a.getInventory().setStack(i, new ItemStack(Items.COBBLESTONE, 64));
        dialogue.choose(a, response(a, 0), a::receive);
        test.assertTrue(a.view().options().isEmpty() && QuestItemRewardTests.walletCrowns(a) == 0,
                "Ending succeeds with full inventory and a protected wallet drop");

        interact(dialogue, b, villager);
        dialogue.choose(b, response(b, 0), b::receive);
        test.assertTrue(b.view().options().stream().noneMatch(DialoguePackets.Option::enabled),
                "Prior kill outside the active run does not count");
        killZombie(test, b);
        interact(dialogue, b, villager);
        dialogue.choose(b, response(b, 1), b::receive);
        dialogue.choose(b, response(b, 1), b::receive);
        test.assertTrue(QuestItemRewardTests.walletCrowns(b) == 8, "Second ending delivers eight crowns");

        test.assertTrue(QuestRewards.overflow(a).size() == 1 && command(a, "wbquest claim " + ID) == 0,
                "The full inventory leaves one durable wallet drop");
        a.getInventory().setStack(0, ItemStack.EMPTY);
        QuestRewards.collect(a, QuestRewards.overflow(a).keySet().iterator().next());
        test.assertTrue(QuestItemRewardTests.walletCrowns(a) == 12, "Picking up the protected wallet yields twelve crowns");
        var returned = new TestPlayer(test, profile, villager);
        test.assertTrue(returned.getServer().getPlayerManager().loadPlayerData(returned).isPresent()
                && QuestItemRewardTests.walletCrowns(returned) == 12, "Player data contains the paid crowns");
        test.assertTrue(QuestRewards.deliver(returned, ID, 1, 12)
                && QuestItemRewardTests.walletCrowns(returned) == 12, "Durable receipt prevents replay before journal finalization");
        test.assertTrue(command(returned, "wbquest claim " + ID) == 0, "Finalized claim stays closed");

        var ledger = QuestLedger.get(test.getWorld().getServer());
        test.assertTrue(ledger.result(new QuestLedger.Key(a.getUuid(), ID)).ending().equals("closed_trail")
                && ledger.result(new QuestLedger.Key(b.getUuid(), ID)).ending().equals("search_party"),
                "Two UUIDs retain independent endings");

        interact(dialogue, b, villager);
        var terminal = response(b, 0);
        villager.discard();
        dialogue.choose(b, terminal, b::receive);
        test.assertTrue(b.last instanceof DialoguePackets.Close, "Removed NPC closes its session");
        test.complete();
    }

    private static DialoguePackets.Reply response(TestPlayer player, int index) {
        return new DialoguePackets.Reply(player.view().session(), player.view().page(), index);
    }

    private static void killZombie(TestContext test, TestPlayer player) {
        var zombie = test.spawnEntity(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        zombie.damage(zombie.getDamageSources().playerAttack(player), 1000);
        test.assertTrue(!zombie.isAlive(), "Fixture zombie died from a player attack");
    }

    private static ActionResult interact(QuestDialogue dialogue, TestPlayer player, Entity villager) {
        return dialogue.interact(player, Hand.MAIN_HAND, villager, player::receive);
    }

    private static int command(TestPlayer player, String command) throws Exception {
        return player.getServer().getCommandManager().getDispatcher().execute(
                command.startsWith("/") ? command.substring(1) : command, player.getCommandSource());
    }

    private static final class TestPlayer extends ServerPlayerEntity {
        CustomPayload last;

        void receive(CustomPayload payload) { last = payload; }
        DialoguePackets.View view() { return (DialoguePackets.View) last; }

        TestPlayer(TestContext test, GameProfile profile, Entity villager) {
            super(test.getWorld().getServer(), test.getWorld(), profile, ConnectedClientData.createDefault(profile, false).syncedOptions());
            var data = ConnectedClientData.createDefault(profile, false);
            networkHandler = new ServerPlayNetworkHandler(getServer(), new ClientConnection(NetworkSide.SERVERBOUND), this, data);
            refreshPositionAndAngles(villager.getX() - 1, villager.getY(), villager.getZ(), -90, 0);
            setSneaking(true);
        }

    }
}
