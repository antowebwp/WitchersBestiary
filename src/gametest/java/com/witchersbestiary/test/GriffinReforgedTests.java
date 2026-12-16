package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.GriffinEntity;
import com.witchersbestiary.entity.monster.GriffinEntity.Action;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;

public final class GriffinReforgedTests implements FabricGameTest {
    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 110)
    public void committedSpinHitsItsArcOnce(TestContext context) {
        verifyWingContact(context, Action.WING_SPIN, -3.9, -2.1, 11);
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 110)
    public void sideSweepHitsUnderCounterattack(TestContext context) {
        verifyWingContact(context, Action.WING_RIGHT, 4, 1, 9);
    }

    private static void verifyWingContact(TestContext context, Action attack, double x, double z, int damage) {
        var origin = flatArena(context);
        var world = context.getWorld();
        var griffin = ModEntities.GRIFFIN.create(world);
        place(griffin, origin, 0, 0);
        griffin.setAiDisabled(true);
        world.spawnEntity(griffin);
        var victim = UnicornTests.player(context);
        var opposite = UnicornTests.player(context);
        for (var player : java.util.List.of(victim, opposite)) player.changeGameMode(GameMode.SURVIVAL);
        place(victim, origin, x, z);
        place(opposite, origin, -x, z);

        // Let the vanilla spawn-damage grace period expire before measuring the attack.
        context.runAtTick(66, () -> {
            place(griffin, origin, 0, 0);
            griffin.setAiDisabled(false);
            griffin.setTarget(victim);
            context.assertTrue(griffin.beginGroundAttack(attack), "Wing starts against its flank");
        });
        context.runAtEveryTick(() -> {
            victim.timeUntilRegen = 0;
            place(victim, origin, x, z);
            place(opposite, origin, -x, z);
        });
        context.runAtTick(71, () -> {
            griffin.damage(world.getDamageSources().playerAttack(victim), 1);
            context.assertTrue(griffin.getAction() == attack && victim.getHealth() == 20,
                    "The windup survives a counterattack and deals no early damage");
        });
        context.runAtTick(84, () -> {
            context.assertTrue(victim.getHealth() == 20 - damage, "One wing impact: " + victim.getHealth());
            context.assertTrue(opposite.getHealth() == 20, "Opposite flank is untouched");
            griffin.discard();
            victim.discard();
            opposite.discard();
            context.complete();
        });
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 75)
    public void lostTargetCancelsThreatWithoutRepeatingOnReacquire(TestContext context) {
        var origin = flatArena(context);
        var griffin = ModEntities.GRIFFIN.create(context.getWorld());
        place(griffin, origin, 0, 0);
        context.getWorld().spawnEntity(griffin);
        var target = UnicornTests.player(context);
        place(target, origin, 0, 4);
        target.changeGameMode(GameMode.SURVIVAL);
        griffin.setTarget(target);

        context.runAtTick(9, () -> {
            context.assertTrue(griffin.getAction() == Action.INTIMIDATE, "First nearby target gets a warning");
            target.changeGameMode(GameMode.CREATIVE);
            griffin.setTarget(null);
        });
        context.runAtTick(12, () -> {
            context.assertTrue(griffin.getAction() == Action.NONE, "Target loss ends the threat early");
            target.changeGameMode(GameMode.SURVIVAL);
            griffin.setTarget(target);
        });
        context.runAtTick(34, () -> {
            context.assertTrue(griffin.getAction() != Action.INTIMIDATE, "Threat cooldown survives reacquisition");
            griffin.discard();
            target.discard();
            context.complete();
        });
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 110)
    public void clawHitsOnlyAtItsTwoStrikes(TestContext context) {
        verifyFrontalContact(context, Action.CLAW_ATTACK, false, 6, 7, 18);
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 110)
    public void biteRespectsFacingAndContactTick(TestContext context) {
        verifyFrontalContact(context, Action.BITE, false, 7, 11);
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 110)
    public void biteMissesAfterTargetLeavesTheReach(TestContext context) {
        verifyFrontalContact(context, Action.BITE, true, 20);
    }

    private static void verifyFrontalContact(TestContext context, Action attack, boolean dodge,
                                             float remainingHealth, int... expectedTicks) {
        var origin = flatArena(context);
        var world = context.getWorld();
        var griffin = ModEntities.GRIFFIN.create(world);
        place(griffin, origin, 0, 0);
        griffin.setAiDisabled(true);
        world.spawnEntity(griffin);
        var player = UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        place(player, origin, 0, 3);

        var hitTicks = new java.util.ArrayList<Long>();
        var started = new long[]{Long.MAX_VALUE};
        var previousHp = new float[]{20};
        context.runAtTick(66, () -> {
            context.assertTrue(Math.abs(griffin.getWidth() - 4.8) < .001
                    && Math.abs(griffin.getHeight() - 5.6) < .001, "Original adult hitbox");
            place(griffin, origin, 0, 0);
            griffin.setAiDisabled(false);
            griffin.setTarget(player);
            context.assertTrue(griffin.beginGroundAttack(attack), "Frontal attack begins");
            started[0] = world.getTime();
        });
        context.runAtEveryTick(() -> {
            long elapsed = world.getTime() - started[0];
            if (player.getHealth() < previousHp[0]) hitTicks.add(elapsed);
            previousHp[0] = player.getHealth();
            player.timeUntilRegen = 0;
            place(player, origin, 0, dodge && elapsed >= 8 ? -5.5 : 3);
        });
        context.runAtTick(88, () -> {
            context.assertTrue(player.getHealth() == remainingHealth && hitTicks.size() == expectedTicks.length,
                    "Damage and contact count match " + attack + ": " + player.getHealth() + ", " + hitTicks);
            for (int i = 0; i < expectedTicks.length; i++) {
                context.assertTrue(Math.abs(hitTicks.get(i) - expectedTicks[i]) <= 1,
                        "Contact occurs on its authored strike tick: " + hitTicks);
            }
            griffin.discard();
            player.discard();
            context.complete();
        });
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 50)
    public void closeGriffinRepositionsDuringAttackCooldown(TestContext context) {
        var origin = flatArena(context);
        var griffin = ModEntities.GRIFFIN.create(context.getWorld());
        var player = UnicornTests.player(context);
        var data = new net.minecraft.nbt.NbtCompound();
        griffin.writeCustomDataToNbt(data);
        data.putInt("GriffinThreatCooldown", 360);
        griffin.readCustomDataFromNbt(data);
        griffin.setAiDisabled(true);
        place(griffin, origin, 0, 0);
        context.getWorld().spawnEntity(griffin);
        player.changeGameMode(GameMode.SURVIVAL);
        place(player, origin, 0, 3.1);

        context.runAtTick(6, () -> {
            place(griffin, origin, 0, 0);
            griffin.setAiDisabled(false);
            griffin.setTarget(player);
        });
        context.runAtTick(14, () -> {
            context.assertTrue(griffin.getAction() == Action.NONE && Math.abs(griffin.getX()-origin.getX()-.5) > .04,
                    "The griffin takes a flank step before its cooldown ends");
            griffin.discard();
            player.discard();
            context.complete();
        });
    }

    @GameTest(templateName = "witchersbestiary:village_board_arena", tickLimit = 115)
    public void lungeTransitionsDirectlyToTheNextMeleeAttack(TestContext context) {
        var origin = flatArena(context);
        var world = context.getWorld();
        for (int x = -4; x <= 4; x++) for (int z = 6; z <= 12; z++)
            world.setBlockState(origin.add(x,-1,z), Blocks.STONE.getDefaultState());
        var griffin = ModEntities.GRIFFIN.create(world);
        var player = UnicornTests.player(context);
        griffin.setAiDisabled(true);
        place(griffin, origin, 0, 0);
        world.spawnEntity(griffin);
        player.changeGameMode(GameMode.SURVIVAL);
        place(player, origin, 0, 7);
        context.runAtTick(66, () -> {
            place(griffin, origin, 0, 0);
            place(player, origin, 0, 7);
            griffin.setAiDisabled(false);
            griffin.setTarget(player);
            context.assertTrue(griffin.beginGroundAttack(Action.LUNGE), "Ready griffin lunges");
        });
        context.runAtEveryTick(() -> {
            player.setHealth(20);
            if (context.getTick() < 82) place(player, origin, 0, 7);
            else {
                var opening = griffin.getPos().add(net.minecraft.util.math.Vec3d.fromPolar(0, griffin.getYaw()).multiply(3.4));
                player.refreshPositionAndAngles(opening.x, opening.y, opening.z, 0, 0);
                player.setVelocity(net.minecraft.util.math.Vec3d.ZERO);
            }
        });
        context.runAtTick(90, () -> {
            context.assertTrue(griffin.getAction() == Action.CLAW_ATTACK || griffin.getAction() == Action.BITE,
                    "Normal melee follows the lunge clip without an additional cooldown: " + griffin.getAction());
            griffin.discard();
            player.discard();
            context.complete();
        });
    }

    private static BlockPos flatArena(TestContext context) {
        var origin = context.getAbsolutePos(new BlockPos(8, 10, 12));
        var world = context.getWorld();
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++) {
            world.setBlockState(origin.add(x, -1, z), Blocks.STONE.getDefaultState());
            for (int y = 0; y < 6; y++) world.setBlockState(origin.add(x, y, z), Blocks.AIR.getDefaultState());
        }
        return origin;
    }

    private static void place(net.minecraft.entity.Entity entity, BlockPos origin, double x, double z) {
        entity.refreshPositionAndAngles(origin.getX() + .5 + x, origin.getY(), origin.getZ() + .5 + z, 0, 0);
        entity.setVelocity(0, 0, 0);
    }
}
