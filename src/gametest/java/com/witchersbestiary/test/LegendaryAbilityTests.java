package com.witchersbestiary.test;

import com.witchersbestiary.entity.monster.WraithEntity;
import com.witchersbestiary.equipment.armory.LegendaryAbilities;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.quest.QuestHardeningTests;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public final class LegendaryAbilityTests implements FabricGameTest {
    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void bloodlustRequiresConfirmedPrimaryHitsAndRespectsMaxHealth(TestContext context) {
        var player = player(context, "BloodTest");
        player.setHealth(5);
        var stack = ModItems.BLOOD_LEGACY.getDefaultStack();
        player.setStackInHand(Hand.MAIN_HAND, stack);
        var target = EntityType.ZOMBIE.create(context.getWorld());
        target.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(1000);
        target.setHealth(1000);
        context.assertTrue(!LegendaryAbilities.activate(player), "Empty charge cannot activate");

        for (int i = 0; i < LegendaryAbilities.FULL_CHARGE; i++) {
            var source = player.getDamageSources().playerAttack(player);
            target.timeUntilRegen = 0;
            stack.getItem().getBonusAttackDamage(target, 14, source);
            context.assertTrue(target.damage(source, 14), "Prepared melee hit deals damage");
        }
        context.assertTrue(player.getHealth() == 5, "Charging does not heal");
        context.assertTrue(LegendaryAbilities.activate(player) && !LegendaryAbilities.activate(player),
                "Full charge activates exactly once");
        for (int i = 0; i < 6; i++) {
            var source = player.getDamageSources().playerAttack(player);
            target.timeUntilRegen = 0;
            stack.getItem().getBonusAttackDamage(target, 14, source);
            target.damage(source, 14);
        }
        context.assertTrue(player.getHealth() == player.getMaxHealth(), "Healing stops at maximum health");
        target.discard();
        removePlayer(player);
        context.complete();
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena")
    public void summonUsesOwnedTemporaryWraithAndProtectsPlayers(TestContext context) {
        var player = player(context, "GraveTest");
        player.setStackInHand(Hand.OFF_HAND, ModItems.GRAVE_BLADE.getDefaultStack());
        context.assertTrue(!LegendaryAbilities.activate(player), "Offhand cannot activate");
        player.setStackInHand(Hand.MAIN_HAND, ModItems.GRAVE_BLADE.getDefaultStack());
        context.assertTrue(LegendaryAbilities.activate(player) && !LegendaryAbilities.activate(player),
                "Summon succeeds once");
        var world = context.getWorld();
        var ghost = world.getEntitiesByClass(WraithEntity.class, player.getBoundingBox().expand(4),
                entity -> entity.getOwner() == player).getFirst();
        context.assertTrue(ghost.isSummoned() && !ghost.shouldSave() && ghost.getHealth() == 30
                && ghost.getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE) == 7, "Temporary allied Wraith profile");
        var cow = EntityType.COW.create(world);
        var zombie = EntityType.ZOMBIE.create(world);
        cow.refreshPositionAfterTeleport(player.getPos().add(2, 0, 0));
        zombie.refreshPositionAfterTeleport(player.getPos().add(3, 0, 0));
        context.assertTrue(!ghost.permitsAttack(player) && !ghost.permitsAttack(cow) && ghost.permitsAttack(zombie),
                "Owner and peaceful creatures are protected, hostiles are targetable");
        context.assertTrue(!player.damage(world.getDamageSources().mobAttack(ghost), 7), "Damage guard protects owner");
        ghost.bindSummon(player, world.getTime());
        ghost.tick();
        context.assertTrue(ghost.isRemoved() && !LegendaryAbilities.activate(player), "Expiry does not reset the cooldown");
        zombie.discard();
        cow.discard();
        removePlayer(player);
        context.complete();
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 240)
    public void graveBladeSummonDamagesZombieAndSkeleton(TestContext context) {
        var owner = player(context, "SpectralHunter");
        owner.setStackInHand(Hand.MAIN_HAND, ModItems.GRAVE_BLADE.getDefaultStack());
        context.assertTrue(LegendaryAbilities.activate(owner), "Summon through the blade");
        var world = context.getWorld();
        var ghost = world.getEntitiesByClass(WraithEntity.class, owner.getBoundingBox().expand(4),
                entity -> entity.getOwner() == owner).getFirst();
        var zombie = EntityType.ZOMBIE.create(world);
        zombie.refreshPositionAndAngles(ghost.getX() + 1.6, owner.getY(), ghost.getZ(), 0, 0);
        zombie.setAiDisabled(true);
        zombie.setNoGravity(true);
        world.spawnEntity(zombie);
        context.runAtTick(65, () -> {
            context.assertTrue(zombie.getHealth() < zombie.getMaxHealth(),
                    "Autonomous zombie damage, target=" + ghost.getTarget() + ", d=" + ghost.distanceTo(zombie)
                            + ", state=" + ghost.getCombatState());
            zombie.discard();
            var skeleton = EntityType.SKELETON.create(world);
            skeleton.refreshPositionAndAngles(ghost.getX() + 1.6, owner.getY(), ghost.getZ(), 0, 0);
            skeleton.setAiDisabled(true);
            skeleton.setNoGravity(true);
            world.spawnEntity(skeleton);
            context.runAtTick(130, () -> {
                context.assertTrue(skeleton.getHealth() < skeleton.getMaxHealth(),
                        "Autonomous skeleton damage, target=" + ghost.getTarget() + ", d=" + ghost.distanceTo(skeleton));
                skeleton.discard();
                owner.refreshPositionAfterTeleport(owner.getPos().add(7, 0, 0));
                double far = ghost.squaredDistanceTo(owner);
                context.runAtTick(205, () -> {
                    context.assertTrue(ghost.getTarget() == null && ghost.squaredDistanceTo(owner) < far,
                            "Summon comes back to the owner");
                    ghost.discard();
                    removePlayer(owner);
                    context.complete();
                });
            });
        });
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 120)
    public void graveBladeSummonUsesOwnerCombatPriority(TestContext context) {
        var owner = player(context, "WraithKeeper");
        var world = context.getWorld();
        var ghost = com.witchersbestiary.entity.ModEntities.WRAITH.create(world);
        ghost.refreshPositionAndAngles(owner.getX() + 1.2, owner.getY(), owner.getZ(), 0, 0);
        ghost.bindSummon(owner, world.getTime() + 100);
        var ally = com.witchersbestiary.entity.ModEntities.WRAITH.create(world);
        ally.refreshPositionAndAngles(owner.getX() - 1.2, owner.getY(), owner.getZ(), 0, 0);
        ally.bindSummon(owner, world.getTime() + 100);
        var bystander = player(context, "SpectralAlly");
        var zombie = EntityType.ZOMBIE.create(world);
        zombie.refreshPositionAndAngles(owner.getX(), owner.getY(), owner.getZ() + 3, 0, 0);
        var skeleton = EntityType.SKELETON.create(world);
        skeleton.refreshPositionAndAngles(owner.getX(), owner.getY(), owner.getZ() + 6, 0, 0);
        ghost.setTarget(zombie);
        owner.onAttacking(skeleton);
        ghost.tick();
        context.assertTrue(ghost.getTarget() == skeleton, "Owner's attacked target takes priority over ambient enemy");
        context.assertTrue(owner.damage(world.getDamageSources().mobAttack(zombie), 2), "Zombie damages the owner");
        ghost.tick();
        context.assertTrue(ghost.getTarget() == zombie, "Attacker of the owner takes priority");
        ghost.setTarget(ally);
        context.assertTrue(ghost.getTarget() == zombie && !ghost.permitsAttack(ally)
                && !ally.permitsAttack(ghost) && !ghost.permitsAttack(bystander)
                && !ally.damage(world.getDamageSources().mobAttack(ghost), 7),
                "Summons and other players are protected even if an attack is attempted");
        zombie.refreshPositionAfterTeleport(owner.getPos().add(19, 0, 0));
        ghost.tick();
        context.assertTrue(ghost.getTarget() != zombie && !ghost.permitsAttack(zombie), "Owner-centered leash");
        var wild = com.witchersbestiary.entity.ModEntities.WRAITH.create(world);
        wild.setTarget(owner);
        context.assertTrue(!wild.isSummoned() && wild.getTarget() == owner, "Wild Wraith still targets players");
        for (var entity : java.util.List.of(ghost, ally, wild, zombie, skeleton)) entity.discard();
        removePlayer(owner);
        removePlayer(bystander);
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void legacyGrimoireIdDecodesWithoutRecipeOrSpell(TestContext context) {
        var world = context.getWorld();
        var id = Identifier.of("witchersbestiary", "grimoire");
        var stack = new ItemStack(Registries.ITEM.get(id));
        var decoded = ItemStack.fromNbt(world.getRegistryManager(), stack.encode(world.getRegistryManager())).orElseThrow();
        context.assertTrue(decoded.getItem().getClass() == Item.class && decoded.isOf(stack.getItem()),
                "Old item round-trips as an inert compatibility item");
        context.assertTrue(world.getRecipeManager().get(id).isEmpty(), "Grimoire recipe is gone");
        context.complete();
    }

    static ServerPlayerEntity player(TestContext context, String name) {
        var player = QuestHardeningTests.player(context, UUID.randomUUID(), name, true);
        player.setNoGravity(true);
        var at = context.getAbsolutePos(new BlockPos(6, 2, 6));
        player.refreshPositionAndAngles(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        return player;
    }

    private static void removePlayer(ServerPlayerEntity player) {
        QuestHardeningTests.track(player, false);
        player.discard();
    }
}
