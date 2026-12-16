package com.witchersbestiary.quest;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.WerewolfEntity;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

import java.util.Map;
import java.util.UUID;

public final class WerewolfEncounterTests implements FabricGameTest {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "werewolf-encounter", tickLimit = 85)
    public void exclusiveDaylightEncounterCanReloadAndCreditAKill(TestContext test) throws Exception {
        var world = test.getWorld();
        var point = new BlockPos(8, 120, 40);
        var owner = QuestHardeningTests.player(test, UUID.randomUUID(), true);
        var guest = QuestHardeningTests.player(test, UUID.randomUUID(), true);
        var service = QuestServer.service(world.getServer());
        var definitions = service.definition("werewolf_review:hunt");
        test.assertTrue(definitions != null, "The JSON Quest Pack loads during normal server startup");
        var engineField = QuestServer.class.getDeclaredField("engine");
        var ledgerField = QuestServer.class.getDeclaredField("ledger");
        var activate = QuestServer.class.getDeclaredMethod("activate", net.minecraft.server.network.ServerPlayerEntity.class);
        engineField.setAccessible(true);
        ledgerField.setAccessible(true);
        activate.setAccessible(true);
        var engine = (QuestEngine) engineField.get(service);
        var ledger = (QuestLedger) ledgerField.get(service);
        var key = new QuestLedger.Key(owner.getUuid(), definitions.id());
        var outsider = new QuestLedger.Key(guest.getUuid(), definitions.id());
        var context = new QuestTypes.Context(Map.of(), ignored -> 0);
        world.setChunkForced(0, 2, true);
        test.runAtTick(14, () -> {
            long oldTime = world.getTimeOfDay();
            try {
                world.setTimeOfDay(4500);
                world.getChunk(point);
                for (var base : BlockPos.iterate(point.add(-2,-1,-2),point.add(2,-1,2))) {
                    world.setBlockState(base,Blocks.STONE.getDefaultState());
                    for (int i = 1; i <= 5; i++) world.setBlockState(base.up(i), Blocks.AIR.getDefaultState());
                }
                owner.refreshPositionAndAngles(point.getX()+.5, point.getY(), point.getZ()+4.5, 180, 0);
                guest.refreshPositionAndAngles(point.getX()+.5, point.getY(), point.getZ()+5.5, 180, 0);
                test.assertTrue(engine.start(key, definitions, context) && !engine.start(outsider, definitions, context),
                        "The owner holds EXCLUSIVE access");
                UUID instance = ledger.run(key).instance;
                activate.invoke(service, owner);
                var binding = new QuestEncounters.Binding(owner.getUuid(), definitions.id(), instance, "hunt", "wolf_1", false);
                var wolf = (WerewolfEntity) QuestEncounters.find(world.getServer(), binding.entityId());
                test.assertTrue(wolf != null && wolf.getType() == ModEntities.WEREWOLF && !wolf.isHumanForm(),
                        "A normal encounter spawns the existing beast during daylight");
                wolf.setAiDisabled(true);
                test.assertTrue(!wolf.canTarget(guest) && !wolf.damage(world.getDamageSources().playerAttack(guest), 150), "Outsider cannot hunt the bound wolf");
                var nbt = new NbtCompound();
                wolf.saveNbt(nbt);
                var copy = EntityType.loadEntityWithPassengers(nbt, world, entity -> entity);
                test.assertTrue(copy != null && binding.equals(QuestEncounters.binding(copy)) && copy.getUuid().equals(wolf.getUuid()),
                        "Persistent encounter binding and identity round-trip");
                test.assertTrue(wolf.damage(world.getDamageSources().playerAttack(owner), 550) && !wolf.isAlive(), "Owner can deliver a real killing blow");
                var run = ledger.run(key);
                test.assertTrue(!"hunt".equals(run.node) || engine.choose(key, definitions, instance, "hunt", 0, context),
                        "The normal AFTER_DEATH hook satisfies the defeat_all objective");
                test.assertTrue("report".equals(ledger.run(key).node), "The encounter unlocks its result node");
                wolf.discard();
                test.complete();
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            } finally {
                ledger.abandon(key);
                QuestHardeningTests.track(owner,false);
                QuestHardeningTests.track(guest,false);
                world.setTimeOfDay(oldTime);
                world.setChunkForced(0, 2, false);
            }
        });
    }
}
