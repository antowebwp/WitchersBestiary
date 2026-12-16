package com.witchersbestiary.quest;

import com.google.gson.JsonParser;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EntityType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

public final class QuestFinalTests implements FabricGameTest {
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void dialogueReleasesOnCloseAndDanger(TestContext test) {
        var world = test.getWorld();
        var player = QuestHardeningTests.player(test, UUID.randomUUID(), false);
        var pos = test.getAbsolutePos(new BlockPos(1, 2, 1));
        var villager = EntityType.VILLAGER.create(world);
        villager.refreshPositionAndAngles(pos, 0, 0);
        player.refreshPositionAndAngles(pos.getX() + 1.5, pos.getY(), pos.getZ() + .5, 0, 0);
        test.assertTrue(QuestConversations.begin(villager, player) && QuestConversations.active(villager, player),
                "Ordinary villagers receive a temporary conversation lease");
        QuestConversations.end(villager, player.getUuid());
        test.assertTrue(!QuestConversations.active(villager, player), "Closing releases the lease");
        var story = StoryNpcSpawns.TYPE.create(world);
        story.refreshPositionAndAngles(pos, 0, 0);
        test.assertTrue(QuestConversations.begin(story, player) && story.talking(), "Story NPC enters conversation animation");
        player.hurtTime = 8;
        test.assertTrue(!QuestConversations.active(story, player) && !QuestConversations.begin(story, player),
                "An injured player cannot continue or re-open the dialogue");
        QuestConversations.end(story, player.getUuid());
        test.assertTrue(!story.talking(), "Releasing the lease restores normal Story NPC animation");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void rewardCodecPreservesVanillaComponents(TestContext test) {
        var player = QuestHardeningTests.player(test, UUID.randomUUID(), false);
        var json = JsonParser.parseString("""
                {"type":"item","item":"minecraft:iron_sword","count":1,"components":{
                  "minecraft:enchantments":{"levels":{"minecraft:unbreaking":1}},
                  "minecraft:damage":4}}
                """).getAsJsonObject();
        var components = json.getAsJsonObject("components");
        components.addProperty("minecraft:custom_name", "{\"text\":\"Watch blade\",\"italic\":false}");
        var lore = new com.google.gson.JsonArray();
        lore.add("{\"text\":\"Issued by the captain\"}");
        components.add("minecraft:lore", lore);
        var reward = QuestItemReward.read(json);
        var stack = reward.stack(player);
        test.assertTrue(stack.getName().getString().equals("Watch blade") && stack.getDamage() == 4
                && stack.hasEnchantments() && stack.get(DataComponentTypes.LORE).lines().getFirst().getString()
                .equals("Issued by the captain"), "Registered reward components decode together");
        test.complete();
    }
}
