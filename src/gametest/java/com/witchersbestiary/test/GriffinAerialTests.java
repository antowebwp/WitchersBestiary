package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.GriffinEntity;
import com.witchersbestiary.entity.monster.GriffinEntity.Action;
import java.util.EnumSet;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

public final class GriffinAerialTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName = ARENA, tickLimit = 310, batchId = "grabSequenceAndAardCounter")
    public void grabSequenceAndAardCounter(TestContext context) {
        verifyAardCounter(context, false);
    }

    @GameTest(templateName = ARENA, tickLimit = 310, batchId = "beakSequenceAndAardCounter")
    public void beakSequenceAndAardCounter(TestContext context) {
        verifyAardCounter(context, true);
    }

    @GameTest(templateName = ARENA, tickLimit = 330, batchId = "grabHitsOnceAlongTheApproach")
    public void grabHitsOnceAlongTheApproach(TestContext context) {
        verifyDiveContact(context, false, false);
    }

    @GameTest(templateName = ARENA, tickLimit = 330, batchId = "beakHitsOnceAlongTheApproach")
    public void beakHitsOnceAlongTheApproach(TestContext context) {
        verifyDiveContact(context, true, false);
    }

    @GameTest(templateName = ARENA, tickLimit = 330, batchId = "grabMissesAnEvadingTarget")
    public void grabMissesAnEvadingTarget(TestContext context) {
        verifyDiveContact(context, false, true);
    }

    @GameTest(templateName = ARENA, tickLimit = 330, batchId = "beakMissesAnEvadingTarget")
    public void beakMissesAnEvadingTarget(TestContext context) {
        verifyDiveContact(context, true, true);
    }

    private static void verifyAardCounter(TestContext context, boolean beak) {
        var fight = setup(context, beak);
        var griffin = fight.griffin;
        var target = fight.player;
        var expected = beak ? Action.DIVE_BEAK : Action.DIVE_GRAB;
        var warning = beak ? Action.DIVE_BEAK_WARNING : Action.DIVE_GRAB_WARNING;
        var observed = EnumSet.noneOf(Action.class);
        var approach = new double[1];
        context.runAtEveryTick(() -> {
            if (!observed.contains(expected)) {
                fight.positionTarget(0);
                fight.keepOpponent();
            }
            var action = griffin.getAction();
            if (action == Action.AIR_CHASE) {
                approach[0] = Math.max(approach[0], griffin.getX()-fight.origin.getX());
            }
            if (observed.add(action)) {
                if (action == Action.TAKEOFF_PREPARE)
                    context.assertFalse(griffin.hasTakeoffMeleeProtection(), "Preparation allows melee");
                if (action == Action.TAKEOFF)
                    context.assertTrue(griffin.hasTakeoffMeleeProtection()
                            && !griffin.damage(context.getWorld().getDamageSources().playerAttack(target),2),
                            "Only ascent blocks normal melee");
                if (action.isDive()) {
                    context.assertTrue(action == expected && observed.contains(warning), "The warning commits to its dive");
                    context.assertTrue(approach[0] > 7 && observed.contains(Action.AIR_CHASE),
                            "Airborne pursuit closes distance before the dive: " + approach[0] + ", " + observed);
                    context.assertFalse(griffin.hasTakeoffMeleeProtection(), "Ascent protection must end");
                    griffin.timeUntilRegen = 0;
                    context.assertTrue(griffin.damage(context.getWorld().getDamageSources().onFire(), 1),
                            "Airborne fire damage accepted");
                    griffin.timeUntilRegen = 0;
                    com.witchersbestiary.registry.ModEffects.BLEEDING.value().applyUpdateEffect(griffin, 0);
                    context.assertTrue(griffin.getAction() == expected, "Low DoT does not force landing");
                    griffin.interruptDive();
                    context.assertTrue(griffin.getAction() == Action.STAGGER && !griffin.isFlying()
                            && !griffin.hasNoGravity(), "Aard counter restores gravity");
                    griffin.setTarget(null);
                    target.changeGameMode(GameMode.CREATIVE);
                }
            }
            if (observed.contains(expected) && griffin.isOnGround() && !griffin.isFlying()) {
                context.assertTrue(target.getHealth() == 20, "Cancelled dive deals no damage");
                fight.complete(context);
            }
        });
        context.runAtTick(295, () -> {
            throw new net.minecraft.test.GameTestException("Aard flight did not complete: " + observed + ", " + griffin.getPos());
        });
    }

    private static void verifyDiveContact(TestContext context, boolean beak, boolean dodge) {
        var fight = setup(context, beak);
        var griffin = fight.griffin;
        var player = fight.player;
        var expected = beak ? Action.DIVE_BEAK : Action.DIVE_GRAB;
        var warning = beak ? Action.DIVE_BEAK_WARNING : Action.DIVE_GRAB_WARNING;
        var state = new DiveObservation();
        context.runAtEveryTick(() -> {
            var action = griffin.getAction();
            if (action.isDiveWarning()) {
                context.assertTrue(action == warning, "Selected the expected windup");
                state.warned = true;
            }
            if (action.isDive()) {
                context.assertTrue(action == expected && state.warned, "Committed variant stays unchanged");
                state.ticks++;
                Vec3d position = griffin.getPos();
                if (state.last != null) {
                    var velocity = griffin.getVelocity().multiply(1, 0, 1);
                    var facing = Vec3d.fromPolar(0, griffin.getYaw());
                    context.assertTrue(velocity.horizontalLength() < .10 || velocity.normalize().dotProduct(facing) > .97,
                            "The griffin faces its committed dive path: " + velocity + ", " + facing);
                }
                state.last = position;
                if (state.ticks >= 8 && state.ticks <= 15) {
                    Vec3d delta = player.getPos().subtract(position);
                    state.approachNotes.append(String.format(java.util.Locale.ROOT, " [%d: %.2fH %.2fY]",
                            state.ticks, delta.horizontalLength(), delta.y));
                }
            }
            if (!state.exited && player.getHealth() < state.previousHp) {
                int first = beak ? 8 : 9;
                int last = beak ? 13 : 15;
                context.assertTrue(state.ticks >= first && state.ticks <= last+1,
                        "Damage occurs on the authored contact window: " + state.ticks);
                state.contacts++;
            }
            state.previousHp = player.getHealth();
            player.timeUntilRegen = 0;
            if (!state.exited) {
                fight.positionTarget(dodge && state.ticks > 0 ? (beak ? 1.65 : 6) : 0);
                fight.keepOpponent();
                if (state.ticks > 0 && (action == Action.LANDING || !griffin.isFlying())) {
                    context.assertTrue(state.contacts == (dodge ? 0 : 1) && player.getHealth() == (dodge ? 20 : 5),
                            expected + " contacts: " + state.contacts + ", HP: " + player.getHealth() + state.approachNotes);
                    var saved = new net.minecraft.nbt.NbtCompound();
                    griffin.writeCustomDataToNbt(saved);
                    context.assertTrue(saved.getBoolean("GriffinPreferBeak") != beak, "Next normal dive alternates");
                    state.exited = true;
                }
            }
            if (state.exited && !griffin.isFlying() && griffin.isOnGround()) {
                if (!state.groundTargetPlaced) {
                    // Keep the fixture in its prepared lane and measure a fresh ground pursuit.
                    double axis = griffin.getX() > fight.origin.getX()+16 ? -1 : 1;
                    player.refreshPositionAndAngles(griffin.getX()+8*axis, fight.origin.getY(), fight.origin.getZ()+.5, 0, 0);
                    player.setVelocity(Vec3d.ZERO);
                    player.setHealth(player.getMaxHealth());
                    griffin.setTarget(player);
                    state.groundTargetPlaced = true;
                    state.landedAt = context.getTick();
                    state.landingPosition = griffin.getPos();
                } else if (action == Action.CLAW_ATTACK || action == Action.BITE || action == Action.LUNGE
                        || action == Action.WING_ATTACK || action == Action.WING_RIGHT || action == Action.INTIMIDATE
                        || griffin.getPos().subtract(state.landingPosition).horizontalLengthSquared() > .16) {
                    context.assertTrue(context.getTick()-state.landedAt<=19 && !griffin.hasNoGravity()
                            && griffin.getTarget()==player,"Ground pursuit or attack promptly resumes with the same target");
                    fight.complete(context);
                }
            }
        });
        context.runAtTick(320, () -> {
            throw new net.minecraft.test.GameTestException("Dive did not return to combat: " + expected + ", "
                    + griffin.getAction() + ", contact ticks " + state.ticks + ", exited " + state.exited
                    + ", grounded " + griffin.isOnGround() + ", position " + griffin.getPos());
        });
    }

    private static Fight setup(TestContext context, boolean beak) {
        var origin = context.getAbsolutePos(new BlockPos(8, 10, 12));
        var world = context.getWorld();
        for (int x = -6; x <= 33; x++) for (int z = -8; z <= 10; z++) {
            world.setBlockState(origin.add(x,-1,z), Blocks.STONE.getDefaultState());
            for (int y = 0; y < 5; y++) world.setBlockState(origin.add(x,y,z), Blocks.AIR.getDefaultState());
        }
        var griffin = ModEntities.GRIFFIN.create(world);
        griffin.refreshPositionAndAngles(origin.getX()+.5,origin.getY(),origin.getZ()+.5,-90,0);
        griffin.setAiDisabled(true);
        var saved = new net.minecraft.nbt.NbtCompound();
        griffin.writeCustomDataToNbt(saved);
        saved.putBoolean("GriffinPreferBeak", beak);
        saved.putInt("GriffinFlightCooldown", 40);
        griffin.readCustomDataFromNbt(saved);
        world.spawnEntity(griffin);
        var player = UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        var fight = new Fight(griffin, player, origin);
        fight.positionTarget(0);
        context.runAtTick(48, () -> {
            griffin.setOnGround(true);
            griffin.setAiDisabled(false);
            griffin.setTarget(player);
            context.assertTrue(griffin.beginTakeoff(), "Clear staging ground allows takeoff");
        });
        return fight;
    }

    private record Fight(GriffinEntity griffin, ServerPlayerEntity player, BlockPos origin) {
        void positionTarget(double z) {
            player.refreshPositionAndAngles(origin.getX()+27.5,origin.getY(),origin.getZ()+.5+z,90,0);
            player.setVelocity(Vec3d.ZERO);
        }

        void keepOpponent() {
            if (griffin.getAction() == Action.AIR_CHASE && griffin.getTarget() != player)
                griffin.setTarget(player);
        }

        void complete(TestContext context) {
            griffin.discard();
            player.discard();
            context.complete();
        }
    }

    private static final class DiveObservation {
        long landedAt;
        Vec3d landingPosition;
        private boolean warned, exited, groundTargetPlaced;
        private int ticks, contacts;
        private float previousHp = 20;
        private Vec3d last;
        private final StringBuilder approachNotes = new StringBuilder();
    }
}
