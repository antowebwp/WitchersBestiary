package com.witchersbestiary.test;

import com.witchersbestiary.equipment.armory.IrisItem;
import com.witchersbestiary.equipment.armory.LegendaryAbilities;
import com.witchersbestiary.quest.QuestHardeningTests;
import com.witchersbestiary.registry.ModItems;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

public final class IrisTests implements FabricGameTest {
    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 120)
    public void confirmedContactsConsumeOneChargeAndOneHealthPayment(TestContext test) {
        var world = test.getWorld();
        var player = LegendaryAbilityTests.player(test, "IrisTest");
        var saber = ModItems.IRIS.getDefaultStack();
        var second = ModItems.IRIS.getDefaultStack();
        player.getInventory().setStack(player.getInventory().selectedSlot, saber);
        player.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_SPEED).setBaseValue(1024);
        var target = EntityType.HUSK.create(world);
        target.refreshPositionAfterTeleport(player.getPos().add(0, 0, 2));
        target.setAiDisabled(true);
        target.setNoGravity(true);
        target.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(200);
        target.getAttributeInstance(EntityAttributes.GENERIC_ARMOR).setBaseValue(0);
        target.setHealth(200);
        world.spawnEntity(target);

        player.swingHand(Hand.MAIN_HAND);
        target.damage(world.getDamageSources().playerAttack(player), 1);
        target.setInvulnerable(true);
        hit(player, target);
        test.assertTrue(IrisItem.charge(saber) == 0 && !LegendaryAbilities.activate(player),
                "Miss, unrelated damage and invulnerability cannot generate charge");
        target.setInvulnerable(false);

        for (int i = 1; i <= 4; i++) {
            int expected = i;
            test.runAtTick(4L * i, () -> {
                test.assertTrue(hit(player, target) > 0, "Primary attack hits");
                hit(player, target);
                test.assertTrue(IrisItem.charge(saber) == expected && IrisItem.charge(second) == 0,
                        "Exactly one charge per tick, belonging to the attacking stack");
            });
        }
        test.runAtTick(20, () -> {
            var copy = ItemStack.fromNbt(world.getRegistryManager(), saber.encode(world.getRegistryManager())).orElseThrow();
            test.assertTrue(IrisItem.charge(copy) == 4, "Item NBT roundtrip retains full charge");
            player.setHealth(2);
            test.assertTrue(!LegendaryAbilities.activate(player), "Lethal cost is rejected");
            player.setHealth(20);
            test.assertTrue(LegendaryAbilities.activate(player) && !LegendaryAbilities.activate(player),
                    "One pending attack per player");
            target.setInvulnerable(true);
            hit(player, target);
            test.assertTrue(IrisItem.charge(saber) == 4 && player.getHealth() == 20,
                    "Rejected hit pays neither cost");
            target.setInvulnerable(false);
        });
        test.runAtTick(24, () -> {
            float boosted = hit(player, target);
            test.assertTrue(IrisItem.charge(saber) == 0 && Math.abs(player.getHealth() - 18) < .001,
                    "Damage, charge and health commit once");
            float ordinary = hit(player, target);
            test.assertTrue(ordinary > 0 && boosted > ordinary * 1.9f
                    && player.getHealth() == 18 && IrisItem.charge(saber) == 0
                    && !LegendaryAbilities.activate(player), "Second victim gets no replay or charge");
            QuestHardeningTests.track(player, false);
            player.discard();
            target.discard();
            test.complete();
        });
    }

    private static float hit(ServerPlayerEntity player, LivingEntity target) {
        player.refreshPositionAndAngles(target.getX(), target.getY(), target.getZ() - 2, 0, 0);
        player.setOnGround(true);
        player.setSprinting(true);
        player.fallDistance = 0;
        target.timeUntilRegen = 0;
        float before = target.getHealth();
        player.attack(target);
        target.setVelocity(Vec3d.ZERO);
        return before - target.getHealth();
    }
}
