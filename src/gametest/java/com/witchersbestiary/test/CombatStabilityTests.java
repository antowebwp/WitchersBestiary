package com.witchersbestiary.test;

import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.ai.ResponsiveMeleeGoal;
import com.witchersbestiary.entity.monster.FiendEntity;
import com.witchersbestiary.entity.monster.GriffinEntity;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignType;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;

public final class CombatStabilityTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName = ARENA)
    public void committedSwingSurvivesRetargetAndDamage(TestContext context) {
        var world = context.getWorld();
        var base = prepareArena(context);
        var target = dummy(context, base, 1.8, 0);
        var attacker = player(context, base, 0, 2);
        var ghoul = ModEntities.GHOUL.create(world);
        place(ghoul, base, 0, 0);
        world.spawnEntity(ghoul);
        var melee = new ResponsiveMeleeGoal(ghoul, false);
        ghoul.setTarget(target);
        melee.tick();
        context.assertTrue(melee.state() == CombatState.ATTACK_WINDUP && !melee.canStop(),
                "Windup holds MOVE/LOOK against a competing pounce");

        float before = target.getHealth();
        float afterContact = before;
        hit(context, ghoul, attacker);
        hit(context, ghoul, attacker);
        context.assertTrue(ghoul.getTarget() == attacker, "Player damage exercised LocalAggression retarget");
        context.assertTrue(melee.shouldContinue(), "A valid committed target survives retarget");
        for (int tick = 1; tick <= 14; tick++) {
            target.timeUntilRegen = 0;
            melee.tick();
            if (tick == 6) {
                context.assertTrue(melee.state() == CombatState.ATTACK_ACTIVE, "Contact window opened on schedule");
                afterContact = target.getHealth();
                burn(context, ghoul);
                bleed(context, ghoul);
            }
            if (tick == 9) {
                context.assertTrue(melee.state() == CombatState.ATTACK_RECOVERY, "Entered recovery on schedule");
                hit(context, ghoul, attacker);
                burn(context, ghoul);
                bleed(context, ghoul);
            }
        }
        context.assertTrue(afterContact < before && target.getHealth() == afterContact,
                "Exactly one contact on the committed target across the active window");
        context.assertTrue(attacker.getHealth() == attacker.getMaxHealth(), "A new goal target does not inherit the swing");
        context.assertTrue(melee.canStop() && melee.state() == CombatState.CHASE, "Completed swing releases the goal");
        for (int tick = 0; tick < 6 && !melee.isSwinging(); tick++) melee.tick();
        context.assertTrue(melee.isSwinging(), "Melee resumes against the new target");
        Stun.apply(ghoul, 12);
        melee.tick();
        context.assertTrue(!melee.isSwinging() && !melee.canStart(), "Explicit stun cancels the next swing");
        ghoul.discard();
        target.discard();
        attacker.discard();
        context.complete();
    }

    @GameTest(templateName = ARENA, tickLimit = 70)
    public void fiendAndGroundedGriffinKeepTheirActions(TestContext context) {
        var base = prepareArena(context);
        var world = context.getWorld();
        var fiend = ModEntities.FIEND.create(world);
        var griffin = ModEntities.GRIFFIN.create(world);
        var hornTarget = dummy(context, base, 0, 2.6);
        var clawTarget = dummy(context, base, 8, 2.1);
        var attacker = player(context, base, 0, -22);
        fiend.setAiDisabled(true);
        griffin.setAiDisabled(true);
        place(fiend, base, 0, 0);
        place(griffin, base, 8, 0);
        world.spawnEntity(fiend);
        world.spawnEntity(griffin);
        fiend.setTarget(hornTarget);
        griffin.setTarget(clawTarget);
        context.runAtTick(25, () -> {
            fiend.setAiDisabled(false);
            griffin.setAiDisabled(false);
            fiend.setTarget(hornTarget);
            griffin.setTarget(clawTarget);
            context.assertTrue(fiend.beginHornAttack(), "Fiend starts horn attack");
            context.assertTrue(griffin.beginGroundAttack(GriffinEntity.Action.CLAW_ATTACK), "Griffin starts claw attack");
            for (var mob : new MobEntity[]{fiend, griffin}) {
                hit(context, mob, attacker);
                burn(context, mob);
                bleed(context, mob);
            }
            fiend.setTarget(attacker);
            griffin.setTarget(attacker);
            context.assertTrue(fiend.getAction() == FiendEntity.Action.HORN_ATTACK, "Damage leaves horn attack active");
            context.assertTrue(griffin.getAction() == GriffinEntity.Action.CLAW_ATTACK, "Damage leaves grounded claw attack active");
        });
        context.runAtEveryTick(() -> {
            place(hornTarget, base, 0, 2.6);
            place(clawTarget, base, 8, 2.1);
        });
        context.runAtTick(39, () -> {
            context.assertTrue(hornTarget.getHealth() < hornTarget.getMaxHealth(), "Horn contact still deals damage");
            context.assertTrue(clawTarget.getHealth() < clawTarget.getMaxHealth(), "Claw contact still deals damage");
            Stun.apply(fiend, 12);
            context.assertTrue(fiend.getAction() == FiendEntity.Action.NONE && Stun.active(fiend), "Stun explicitly cancels Fiend");
            fiend.discard();
            griffin.discard();
            hornTarget.discard();
            clawTarget.discard();
            attacker.discard();
            context.complete();
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 70)
    public void noonwraithFollowupSurvivesDamage(TestContext context) {
        var base = prepareArena(context);
        var world = context.getWorld();
        var target = dummy(context, base, 0, 1.5);
        var attacker = player(context, base, 0, -22);
        var caster = player(context, base, 2, 0);
        var untrack = SignTests.trackOnline(caster);
        SignManager.state(caster).learn(SignType.YRDEN);
        SignManager.state(caster).select(SignType.YRDEN);
        context.assertTrue(SignManager.cast(caster, 1), "Yrden prepares a valid melee hit");
        var specter = ModEntities.NOONWRAITH.create(world);
        place(specter, base, 0, 0);
        world.spawnEntity(specter);
        specter.setTarget(target);
        int[] contacts = {0};
        var phases = java.util.EnumSet.noneOf(CombatState.class);
        float[] previous = {target.getHealth()};
        context.runAtEveryTick(() -> {
            place(target, base, 0, 1.5);
            phases.add(specter.getCombatState());
            if (contacts[0] == 0) specter.setTarget(target);
            target.timeUntilRegen = 0;
            if (target.getHealth() < previous[0]) {
                contacts[0]++;
                if (contacts[0] == 1) {
                    context.assertTrue(SignManager.yrdenExposed(specter), "Noonwraith stays exposed during the first contact");
                    hit(context, specter, attacker);
                    burn(context, specter);
                    bleed(context, specter);
                    specter.setTarget(attacker);
                }
            }
            previous[0] = target.getHealth();
        });
        context.runAtTick(24, () -> {
            context.assertTrue(contacts[0] == 2, "Expected two spectral contacts, got " + contacts[0] + " with phases " + phases);
            context.assertTrue(!specter.isRetreating(), "One melee hit and DoT do not cause healing retreat");
            untrack.run();
            caster.discard();
            specter.discard();
            target.discard();
            attacker.discard();
            context.complete();
        });
    }

    private static void hit(TestContext context, LivingEntity victim, ServerPlayerEntity attacker) {
        victim.timeUntilRegen = 0;
        context.assertTrue(victim.damage(context.getWorld().getDamageSources().playerAttack(attacker), 1),
                "Direct hit accepted");
    }

    private static void burn(TestContext context, LivingEntity victim) {
        victim.setOnFireFor(4);
        victim.timeUntilRegen = 0;
        context.assertTrue(victim.damage(context.getWorld().getDamageSources().onFire(), 1), "Fire tick accepted");
    }

    private static void bleed(TestContext context, LivingEntity victim) {
        victim.timeUntilRegen = 0;
        float before = victim.getHealth();
        ModEffects.BLEEDING.value().applyUpdateEffect(victim, 0);
        context.assertTrue(victim.getHealth() < before, "Bleeding tick dealt damage");
    }

    private static LivingEntity dummy(TestContext context, BlockPos base, double x, double z) {
        var dummy = EntityType.COW.create(context.getWorld());
        dummy.setAiDisabled(true);
        dummy.setNoGravity(true);
        dummy.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        dummy.setHealth(100);
        place(dummy, base, x, z);
        context.getWorld().spawnEntity(dummy);
        return dummy;
    }

    private static ServerPlayerEntity player(TestContext context, BlockPos base, double x, double z) {
        var player = UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        player.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        player.setHealth(100);
        player.setNoGravity(true);
        place(player, base, x, z);
        return player;
    }

    private static BlockPos prepareArena(TestContext context) {
        var base = context.getAbsolutePos(new BlockPos(8, 10, 12));
        for (int x = -4; x <= 12; x++) {
            for (int z = -4; z <= 5; z++) {
                var feet = base.add(x, 0, z);
                context.getWorld().setBlockState(feet.down(), Blocks.STONE.getDefaultState());
                for (int y = 0; y < 4; y++) context.getWorld().setBlockState(feet.up(y), Blocks.AIR.getDefaultState());
            }
        }
        return base;
    }

    private static void place(LivingEntity entity, BlockPos base, double x, double z) {
        entity.refreshPositionAndAngles(base.getX() + .5 + x, base.getY(), base.getZ() + .5 + z, 0, 0);
        entity.setVelocity(0, 0, 0);
    }
}
