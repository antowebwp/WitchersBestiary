package com.witchersbestiary.test;

import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.fist.FistRegistry;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

public final class CombatFlowTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName = ARENA, tickLimit = 85)
    public void ghoulRepathsAfterMissAndFlankedTarget(TestContext c) {
        var base = arena(c);
        var ghoul = ModEntities.GHOUL.create(c.getWorld());
        var target = dummy(c, base, 0, 1.65);
        spawn(c, ghoul, base);
        ghoul.setTarget(target);
        int[] windup = {-1};
        int[] firstPath = {-1};
        int[] freeTicks = {0};
        int[] idleFreeTicks = {0};
        double[] previousX = {ghoul.getX()};
        double[] previousZ = {ghoul.getZ()};
        c.runAtEveryTick(() -> {
            int tick = (int)c.getTick();
            var state = ghoul.getCombatState();
            if (windup[0] < 0 && state == CombatState.ATTACK_WINDUP) {
                windup[0] = tick;
                // Leave the locked sector and put a wall between the ghoul and the new position.
                for (int y = 0; y < 3; y++)
                    c.getWorld().setBlockState(base.add(2, y, 0), Blocks.STONE.getDefaultState());
                place(target, base, 5.5, 0);
            }
            if (windup[0] >= 0 && tick - windup[0] >= 9 && firstPath[0] < 0 && !ghoul.getNavigation().isIdle())
                firstPath[0] = tick;
            if (windup[0] >= 0 && tick - windup[0] > 20 && tick - windup[0] < 33
                    && state == CombatState.CHASE && ghoul.squaredDistanceTo(target) > 5) {
                freeTicks[0]++;
                if (Math.hypot(ghoul.getX() - previousX[0], ghoul.getZ() - previousZ[0]) < .01)
                    idleFreeTicks[0]++;
            }
            previousX[0] = ghoul.getX();
            previousZ[0] = ghoul.getZ();
        });
        c.runAtTick(48, () -> {
            c.assertTrue(windup[0] >= 0 && windup[0] <= 10, "First melee windup tick: " + windup[0]);
            c.assertTrue(firstPath[0] > windup[0] && firstPath[0] - windup[0] <= 15,
                    "Pursuit returns during melee recovery: " + windup[0] + " / " + firstPath[0]);
            c.assertTrue(ghoul.getX() > base.getX() + 2.5, "Ghoul navigated around the wall");
            c.assertTrue(freeTicks[0] == 0 || idleFreeTicks[0] < freeTicks[0],
                    "Eligible chase ticks idle: " + idleFreeTicks[0] + "/" + freeTicks[0]);
            ghoul.discard();
            target.discard();
            c.complete();
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 100)
    public void wildTrollPursuesDuringPostAttackCooldown(TestContext c) {
        var base = arena(c);
        var troll = FistRegistry.ROCK_TROLL.create(c.getWorld());
        var target = dummy(c, base, 0, 6);
        spawn(c, troll, base);
        troll.setTarget(target);
        int[] firstAttack = {-1};
        int[] recovery = {-1};
        double[] startX = {0};
        c.runAtEveryTick(() -> {
            int tick = (int)c.getTick();
            if (firstAttack[0] < 0 && (troll.pose().startsWith("wild_")
                    || troll.pose().equals("block") || troll.pose().equals("stomp") || troll.pose().equals("throw"))) {
                firstAttack[0] = tick;
                place(target, base, 8, 0);
            }
            if (firstAttack[0] >= 0 && recovery[0] < 0 && troll.pose().equals("stance")) {
                recovery[0] = tick;
                startX[0] = troll.getX();
                c.runAtTick(tick + 12, () -> {
                    c.assertTrue(troll.getX() - startX[0] > .35,
                            "Wild troll closes distance in the minimum 20-tick cooldown");
                    c.assertTrue(troll.pose().equals("stance") && troll.getTarget() == target,
                            "Pursuit preserves stance, attack cadence, and target");
                    troll.discard();
                    target.discard();
                    c.complete();
                });
            }
        });
        c.runAtTick(85, () -> c.assertTrue(firstAttack[0] >= 18 && recovery[0] >= 0,
                "Troll encounter ticks " + firstAttack[0] + "/" + recovery[0]
                        + ", pose " + troll.pose() + ", target retained " + (troll.getTarget() == target)));
    }

    @GameTest(templateName = ARENA, tickLimit = 145)
    public void basiliskStartsNextAttackWithoutReplayingElapsedTicks(TestContext c) {
        var base = arena(c);
        var basilisk = ModEntities.INFERNAL_BASILISK.create(c.getWorld());
        var target = dummy(c, base, 0, 2);
        spawn(c, basilisk, base);
        basilisk.setTarget(target);
        int[] windup = {-1};
        int[] finished = {-1};
        c.runAtEveryTick(() -> {
            int tick = (int)c.getTick();
            place(target, base, 0, 2);
            var state = basilisk.getCombatState();
            if (state == CombatState.ATTACK_WINDUP) {
                if (windup[0] < 0) windup[0] = tick;
                else if (finished[0] >= 0) {
                    int gap = tick - finished[0];
                    if (gap > 2) {
                        c.assertTrue(gap >= 11 && gap <= 14, "Only the roar keeps its post-attack delay: " + gap);
                        finished[0] = -1;
                        return;
                    }
                    c.assertTrue(gap == 1, "A regular attack starts on the first free tick: " + gap);
                    c.assertTrue(windup[0] <= 8, "First attack starts promptly: " + windup[0]);
                    basilisk.discard();
                    target.discard();
                    c.complete();
                }
            } else if (state == CombatState.CHASE && windup[0] >= 0 && finished[0] < 0) {
                finished[0] = tick;
            }
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 85)
    public void fiendCanUseHypnosisWhenMeleeIsCoolingDown(TestContext c) {
        var base = arena(c);
        var fiend = ModEntities.FIEND.create(c.getWorld());
        var target = dummy(c, base, 0, 2.6);
        spawn(c, fiend, base);
        fiend.setTarget(target);
        // This fixture makes only hypnosis eligible after the horn attack has ended.
        var data = new net.minecraft.nbt.NbtCompound();
        fiend.writeCustomDataToNbt(data);
        data.putInt("FiendChargeCooldown", 200);
        data.putInt("FiendHypnosisCooldown", 0);
        fiend.readCustomDataFromNbt(data);
        c.runAtTick(22, () -> {
            // Automatic close attacks start as soon as its initial cooldown ends.
            c.assertTrue(fiend.getAction() == com.witchersbestiary.entity.monster.FiendEntity.Action.CLAW_ATTACK,
                    "Base attack remains available while charge is cooling down");
            place(target, base, 10, 0);
        });
        c.runAtEveryTick(() -> {
            if (!fiend.isHypnotizing()) return;
            c.assertTrue(fiend.getCombatState() == CombatState.SPECIAL_ABILITY && !fiend.isAiDisabled(),
                    "Fiend picks a ready special between melee attacks");
            fiend.discard();
            target.discard();
            c.complete();
        });
    }

    private static BlockPos arena(TestContext c) {
        var base = c.getAbsolutePos(new BlockPos(8, 10, 12));
        for (int x = -4; x <= 13; x++) for (int z = -5; z <= 6; z++) {
            var feet = base.add(x, 0, z);
            c.getWorld().setBlockState(feet.down(), Blocks.STONE.getDefaultState());
            for (int y = 0; y < 5; y++)
                c.getWorld().setBlockState(feet.up(y), Blocks.AIR.getDefaultState());
        }
        return base;
    }

    private static LivingEntity dummy(TestContext c, BlockPos base, double x, double z) {
        var cow = EntityType.COW.create(c.getWorld());
        cow.setAiDisabled(true);
        cow.setNoGravity(true);
        cow.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        cow.setHealth(100);
        place(cow, base, x, z);
        c.getWorld().spawnEntity(cow);
        return cow;
    }

    private static void spawn(TestContext c, MobEntity mob, BlockPos base) {
        place(mob, base, 0, 0);
        mob.setOnGround(true);
        c.getWorld().spawnEntity(mob);
    }

    private static void place(LivingEntity e, BlockPos base, double x, double z) {
        e.refreshPositionAndAngles(base.getX() + .5 + x, base.getY(), base.getZ() + .5 + z, 0, 0);
        e.setVelocity(0, 0, 0);
    }
}
