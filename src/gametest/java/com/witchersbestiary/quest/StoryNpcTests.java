package com.witchersbestiary.quest;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

public final class StoryNpcTests implements FabricGameTest {
    private static final String QUEST = "witchersbestiary:missing_hunter";

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe03")
    public void profilesAndCombinationValidation(TestContext test) throws Exception {
        var data = QuestServer.service(test.getWorld().getServer()).storyProfiles();
        var edmund = data.get("witchersbestiary:edmund");
        var mirta = data.get("witchersbestiary:mirta");
        test.assertTrue(edmund.appearance().face().equals("male_02") && mirta.appearance().body().equals("female"),
                "Both data-defined bodies loaded");
        test.assertTrue(NpcAppearance.unpack(edmund.appearance().packed()).equals(edmund.appearance()), "Stable variant encoding");
        rejects(test, "male", "female_01", "short_gray", "peasant", List.of());
        rejects(test, "female", "female_01", "hood", "peasant", List.of("scarf"));
        rejects(test, "male", "male_01", "braid_black", "guard", List.of("satchel"));
        rejects(test, "female", "female_02", "loose_brown", "silk", List.of());
        test.complete();
    }

    private static void rejects(TestContext test, String body, String face, String hair, String outfit, List<String> accessories) {
        try {
            new NpcAppearance(body, face, hair, outfit, accessories);
        } catch (IllegalArgumentException expected) {
            return;
        }
        test.throwGameTestException("Invalid story appearance was accepted");
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe03")
    public void modularNpcUsesSharedQuestSessions(TestContext test) throws Exception {
        var world = test.getWorld();
        var service = QuestServer.service(world.getServer());
        var profile = service.storyProfiles().get("witchersbestiary:edmund");
        var npc = StoryNpcSpawns.TYPE.create(world);
        var pos = test.getAbsolutePos(new BlockPos(2, 2, 2)).toCenterPos();
        npc.refreshPositionAndAngles(pos.x, pos.y - .5, pos.z, 0, 0);
        npc.configure(profile.id(), profile.name(), profile.appearance());
        npc.addCommandTag(profile.tag());
        world.spawnEntity(npc);
        var a = new Observer(test, npc, "StoryOwner");
        var b = new Observer(test, npc, "StoryGuest");

        var dialogue = service.dialogue;
        test.assertTrue(dialogue.interact(a, Hand.MAIN_HAND, npc, a::receive) == ActionResult.SUCCESS
                && dialogue.interact(b, Hand.MAIN_HAND, npc, b::receive) == ActionResult.SUCCESS, "Two sessions open");
        test.assertTrue(a.view().options().size() == 2 && b.view().speaker().getContent().equals(QuestText.literal("Эдмунд").text().getContent())
                && !a.view().session().equals(b.view().session()) && npc.talking(), "Two topics, same rendered speaker, private sessions");
        var foreign = a.reply(0);
        dialogue.choose(b, foreign, b::receive);
        test.assertTrue(b.view().page() == 1, "Foreign reply rejected");
        dialogue.choose(a, a.reply(0), a::receive);
        dialogue.choose(a, a.reply(0), a::receive);
        dialogue.choose(b, b.reply(0), b::receive);
        test.assertTrue(b.view().options().isEmpty(), "Exclusive quest busy for guest");
        dialogue.cancel(b.getUuid(), b.view().session(), world.getServer());
        test.assertTrue(npc.talking(), "First conversation stays active when second player leaves");

        QuestServer.dispatch(a, new QuestTypes.Event("kill", "minecraft:zombie"));
        dialogue.interact(a, Hand.MAIN_HAND, npc, a::receive);
        dialogue.choose(a, a.reply(0), a::receive);
        dialogue.choose(a, a.reply(1), a::receive);
        dialogue.choose(a, a.reply(1), a::receive);
        int payment = QuestItemRewardTests.walletCrowns(a);
        var key = new QuestLedger.Key(a.getUuid(), QUEST);
        var result = QuestLedger.get(world.getServer()).result(key);
        test.assertTrue(payment == 8 && result.delivered() && result.flags().get("advice").equals("continue"),
                "Saved decision and exactly one payout on this dialogue replay");
        dialogue.cancel(a.getUuid(), a.view().session(), world.getServer());
        test.assertTrue(!npc.talking(), "NPC resumes normal behavior after the last conversation");
        dialogue.interact(b, Hand.MAIN_HAND, npc, b::receive);
        dialogue.choose(b, b.reply(0), b::receive);
        test.assertTrue(b.view().options().size() == 1, "Guest can start after owner finishes");

        var snapshot = npc.writeNbt(new NbtCompound());
        var recovered = StoryNpcSpawns.TYPE.create(world);
        recovered.readNbt(snapshot);
        test.assertTrue(recovered.getUuid().equals(npc.getUuid()) && recovered.getDisplayName().equals(npc.getDisplayName())
                && recovered.appearance().equals(npc.appearance()) && !recovered.talking(), "Entity NBT preserves identity and appearance");
        var pendingReply = b.reply(0);
        npc.discard();
        dialogue.choose(b, pendingReply, b::receive);
        test.assertTrue(b.packets.getLast() instanceof DialoguePackets.Close close && close.session().equals(pendingReply.session()),
                "Removing the NPC closes its live session and invalidates the pending reply");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe03-placement")
    public void worldPlacementDoesNotDuplicate(TestContext test) throws Exception {
        var world = test.getWorld();
        var profile = QuestServer.service(world.getServer()).storyProfiles().get("witchersbestiary:mirta");
        var identity = UUID.nameUUIDFromBytes(("wb.story/" + profile.id()).getBytes(StandardCharsets.UTF_8));
        var pos = new BlockPos(0, 0, 0);
        world.setBlockState(pos.down(), net.minecraft.block.Blocks.STONE.getDefaultState());
        try {
            var npc = StoryNpcSpawns.spawn(world, profile, pos.toBottomCenterPos(), 0);
            test.assertTrue(npc.getUuid().equals(identity), "Stable world placement identity");
            world.getServer().getOverworld().getPersistentStateManager().save();
            QuestServer.LOG.info("QE-03 placed persistent NPC for the restart fixture");
        } catch (IllegalArgumentException existing) {
            test.assertTrue(existing.getMessage().startsWith("Story profile already placed"), "Only existing reservation can reject a repeat");
            world.getChunk(pos);
            // The entity file loads via the chunk manager. Verify after the chunk's entity future has completed.
            test.addInstantFinalTask(() -> {
                test.assertTrue(world.getEntity(identity) instanceof StoryNpcEntity npc
                        && npc.appearance().equals(profile.appearance()), "Real world reload recovered the original entity");
            });
            return;
        }
        try {
            StoryNpcSpawns.spawn(world, profile, pos.add(2, 0, 0).toBottomCenterPos(), 0);
            test.throwGameTestException("Duplicate story profile spawned");
        } catch (IllegalArgumentException expected) {
            test.assertTrue(expected.getMessage().startsWith("Story profile already placed"), "Duplicate rejected before placement");
        }
        test.complete();
    }

    private static final class Observer extends ServerPlayerEntity {
        private final List<CustomPayload> packets = new ArrayList<>();

        Observer(TestContext test, StoryNpcEntity npc, String name) {
            this(test, npc, new GameProfile(UUID.randomUUID(), name));
        }

        private Observer(TestContext test, StoryNpcEntity npc, GameProfile profile) {
            super(test.getWorld().getServer(), test.getWorld(), profile, ConnectedClientData.createDefault(profile, false).syncedOptions());
            networkHandler = new net.minecraft.server.network.ServerPlayNetworkHandler(getServer(),
                    new net.minecraft.network.ClientConnection(net.minecraft.network.NetworkSide.SERVERBOUND), this,
                    ConnectedClientData.createDefault(profile, false));
            refreshPositionAndAngles(npc.getX()-1, npc.getY(), npc.getZ(), -90, 0);
            setSneaking(true);
        }

        void receive(CustomPayload payload) { packets.add(payload); }

        DialoguePackets.View view() { return (DialoguePackets.View) packets.getLast(); }

        DialoguePackets.Reply reply(int index) {
            return new DialoguePackets.Reply(view().session(), view().page(), index);
        }
    }
}
