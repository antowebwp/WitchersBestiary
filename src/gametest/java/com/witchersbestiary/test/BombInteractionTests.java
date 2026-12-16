package com.witchersbestiary.test;

import com.witchersbestiary.alchemy.DragonGas;
import com.witchersbestiary.alchemy.MoonDust;
import com.witchersbestiary.entity.ModEntities;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public final class BombInteractionTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 85)
    public void frostAndDimeritiumUseExistingCombatStates(TestContext context) {
        var world = context.getWorld();
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "ArsenalFixture");
        var owner = new net.minecraft.server.network.ServerPlayerEntity(world.getServer(), world, profile,
                net.minecraft.server.network.ConnectedClientData.createDefault(profile, false).syncedOptions());
        var center = Vec3d.ofCenter(context.getAbsolutePos(new BlockPos(1, 3, 1)));
        var foglet = ModEntities.FOGLET.create(world);
        foglet.setPosition(center.add(.5, 0, 0));
        foglet.setNoGravity(true);
        world.spawnEntity(foglet);
        var frost = (com.witchersbestiary.alchemy.WitcherBombItem)com.witchersbestiary.registry.ModItems.BOMBS.get(6);
        frost.detonate(world, owner, center);
        context.assertTrue(com.witchersbestiary.combat.Stun.active(foglet) && !foglet.isAiDisabled(),
                "Frost integrates with the combat state without disabling AI permanently");
        context.runAtTick(48, () -> {
            frost.detonate(world, owner, center);
            context.assertTrue(!com.witchersbestiary.combat.Stun.active(foglet), "Thaw grants re-freeze resistance");
            var dimeritium = (com.witchersbestiary.alchemy.WitcherBombItem)com.witchersbestiary.registry.ModItems.BOMBS.get(7);
            foglet.setPosition(center.add(.5, 0, 0));
            dimeritium.detonate(world, owner, center);
            context.assertTrue(com.witchersbestiary.alchemy.ArsenalBombs.magicSuppressed(foglet)
                    && !MoonDust.active(foglet) && !com.witchersbestiary.combat.Stun.active(foglet),
                    "Dimeritium suppresses magic without applying Moon Dust or stun");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void poisonUsesVanillaEffectAndExposesThrower(TestContext context) {
        var world = context.getWorld();
        var owner = com.witchersbestiary.quest.QuestHardeningTests.player(context, java.util.UUID.randomUUID(),
                "ArsenalPoisonFixture", false);
        var center = Vec3d.ofCenter(context.getAbsolutePos(new BlockPos(1, 3, 1)));
        owner.refreshPositionAfterTeleport(center);
        owner.setNoGravity(true);
        world.spawnEntity(owner);
        var zombie = net.minecraft.entity.EntityType.ZOMBIE.create(world);
        zombie.setPosition(center.add(.5, 0, 0));
        zombie.setNoGravity(true);
        zombie.setAiDisabled(true);
        world.spawnEntity(zombie);
        context.runAtTick(4, () -> {
            var puffball = (com.witchersbestiary.alchemy.WitcherBombItem)com.witchersbestiary.registry.ModItems.BOMBS.get(5);
            puffball.detonate(world, owner, center);
            context.assertTrue(com.witchersbestiary.alchemy.ArsenalBombs.bombPoisoned(owner),
                    "A survival thrower inside the cloud can be poisoned");
            context.assertTrue(!zombie.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.POISON),
                    "Immune undead retain their immunity");
            owner.discard();
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void gasCanOnlyIgniteOnce(TestContext context) {
        var world = context.getWorld();
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "BombFixture");
        var player = new net.minecraft.server.network.ServerPlayerEntity(world.getServer(), world, profile,
                net.minecraft.server.network.ConnectedClientData.createDefault(profile, false).syncedOptions());
        var start = Vec3d.ofCenter(context.getAbsolutePos(new BlockPos(1, 3, 1)));
        var end = start.add(5, 0, 0);
        DragonGas.release(world, player, start.add(3, 0, 0));
        context.assertTrue(DragonGas.ignite(player, start, end, 37.5) == 1, "Igni cone ignites one cloud");
        context.assertTrue(DragonGas.ignite(player, start, end, 0) == 0, "Consumed cloud cannot ignite again");
        DragonGas.release(world, player, start.add(3, 0, 0));
        context.assertTrue(DragonGas.ignite(player, start, end, 0) == 1, "Breath segment ignites gas");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 150)
    public void moonDustExpiresWithoutDisablingAi(TestContext context) {
        var world = context.getWorld();
        var foglet = ModEntities.FOGLET.create(world);
        var target = net.minecraft.entity.EntityType.ZOMBIE.create(world);
        foglet.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                net.minecraft.entity.effect.StatusEffects.INVISIBILITY, 200));
        MoonDust.apply(foglet);
        context.assertTrue(MoonDust.active(foglet) && !foglet.isAiDisabled()
                && !foglet.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.INVISIBILITY),
                "Reveals target and retains AI");
        context.assertTrue(foglet.summonIllusions(target) == 0, "Illusions blocked during suppression");
        context.runAtTick(126, () -> {
            context.assertTrue(!MoonDust.active(foglet), "Suppression expires");
            context.complete();
        });
    }
}
