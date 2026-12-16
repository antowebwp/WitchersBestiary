package com.witchersbestiary.test;

import com.witchersbestiary.combat.RootBinding;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.ai.LeshenSummons;
import com.witchersbestiary.entity.monster.GriffinEntity.Action;
import com.witchersbestiary.entity.monster.LeshenWolfEntity;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

public final class ReforgedPursuitTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName = ARENA, tickLimit = 180)
    public void drownerClimbsAndDescendsDrySteps(TestContext c) {
        var base = floor(c);
        for (int x = 2; x <= 8; x++) for (int z = -5; z <= 5; z++) {
            c.getWorld().setBlockState(base.add(x, 0, z), Blocks.STONE.getDefaultState());
            if (x >= 4) c.getWorld().setBlockState(base.add(x, 1, z), Blocks.STONE.getDefaultState());
        }
        var drowner = ModEntities.DROWNER.create(c.getWorld());
        place(drowner, base);
        c.getWorld().spawnEntity(drowner);
        var target = dummy(c, base.add(8, 2, 0));
        drowner.setTarget(target);
        c.runAtTick(74, () -> {
            c.assertTrue(drowner.getY() >= base.getY() + 1.9 && drowner.getX() > base.getX() + 4,
                    "Drowner climbs both one-block rises: " + drowner.getPos());
            place(target, base.west(4));
        });
        c.runAtTick(154, () -> {
            c.assertTrue(drowner.getY() < base.getY() + .1 && drowner.getX() < base.getX() + 2,
                    "Drowner safely descends toward the relocated target: " + drowner.getPos());
            drowner.discard(); target.discard(); c.complete();
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 85)
    public void griffinMissFinishesClipAndImmediatelyChoosesAgain(TestContext c) {
        var base = floor(c);
        var griffin = ModEntities.GRIFFIN.create(c.getWorld());
        griffin.setAiDisabled(true);
        place(griffin, base);
        c.getWorld().spawnEntity(griffin);
        var target = dummy(c, base.south(3));
        c.runAtTick(22, () -> {
            griffin.setAiDisabled(false);
            griffin.setTarget(target);
            c.assertTrue(griffin.beginGroundAttack(Action.BITE), "Grounded bite starts");
            place(target, base.east(8));
        });
        c.runAtTick(47, () -> c.assertTrue(griffin.getAction() == Action.BITE
                && target.getHealth() == target.getMaxHealth(), "Dodge misses the bite and leaves its tail playing"));
        c.runAtTick(51, () -> {
            c.assertTrue(griffin.getAction() == Action.NONE && !griffin.getNavigation().isIdle(),
                    "Finished bite goes straight into pursuit");
            place(target, griffin.getBlockPos().south(2));
        });
        c.runAtTick(53, () -> {
            c.assertTrue(griffin.getAction() != Action.NONE && !griffin.isFlying(),
                    "Next ground attack starts once the target is back in reach");
            griffin.discard(); target.discard(); c.complete();
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 40)
    public void rootsFollowOnlyTheChosenTarget(TestContext c) {
        var base = floor(c);
        var leshen = ModEntities.LESHEN.create(c.getWorld());
        place(leshen, base);
        c.getWorld().spawnEntity(leshen);
        var target = dummy(c, base.east(7));
        var bystander = dummy(c, base.east(4));
        leshen.setTarget(target);
        c.runAtTick(1, () -> {
            var saved = new net.minecraft.nbt.NbtCompound();
            leshen.writeCustomDataToNbt(saved);
            saved.putInt("RootCooldown", 0);
            leshen.readCustomDataFromNbt(saved);
            c.assertTrue(leshen.tryRootAttack(target), "Cast begins on valid target");
            place(target, base.east(5).south(5));
        });
        c.runAtTick(16, () -> {
            c.assertTrue(RootBinding.active(target) && target.getHealth() == 92, "Moved target is bound and hit once");
            c.assertTrue(!RootBinding.active(bystander) && bystander.getHealth() == 100, "Bystander on former line is untouched");
            leshen.discard(); target.discard(); bystander.discard(); c.complete();
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 40)
    public void rootsRejectTargetBehindWallAndPackUsesSafeRing(TestContext c) {
        var base = floor(c);
        var world = c.getWorld();
        var leshen = ModEntities.LESHEN.create(world);
        place(leshen, base);
        world.spawnEntity(leshen);
        var target = dummy(c, base.east(8));
        leshen.setTarget(target);
        c.runAtTick(1, () -> {
            var saved = new net.minecraft.nbt.NbtCompound();
            leshen.writeCustomDataToNbt(saved);
            saved.putInt("RootCooldown", 0);
            leshen.readCustomDataFromNbt(saved);
            c.assertTrue(leshen.tryRootAttack(target), "Cast begins before wall is placed");
            for (int y = 0; y < 5; y++) for (int z = -1; z <= 1; z++)
                world.setBlockState(base.add(4, y, z), Blocks.STONE.getDefaultState());
            world.setBlockState(base.west(5), Blocks.LAVA.getDefaultState());
            var pack = new LeshenSummons();
            pack.summon(world, leshen, 8);
            pack.summon(world, leshen, 8);
            var wolves = world.getEntitiesByClass(LeshenWolfEntity.class, new Box(base).expand(12), Entity::isAlive);
            c.assertTrue(wolves.size() == LeshenSummons.MAX_WOLVES && pack.size() == wolves.size(), "Pack obeys its cap");
            for (var wolf : wolves) {
                double distance = Math.sqrt(wolf.squaredDistanceTo(leshen));
                c.assertTrue(distance >= 4 && distance <= 9 && !world.containsFluid(wolf.getBoundingBox())
                        && world.isSpaceEmpty(wolf) && wolf.getTarget() == target, "Wolf has free, dry ground and the assigned target");
                c.assertTrue(wolves.stream().noneMatch(other -> other != wolf && other.squaredDistanceTo(wolf) < 6.25),
                        "Pack is spread around the caster");
            }
            pack.clear(world);
        });
        c.runAtTick(16, () -> {
            c.assertTrue(!RootBinding.active(target) && target.getHealth() == 100, "Wall blocks roots at contact");
            leshen.discard(); target.discard(); c.complete();
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 130)
    public void heavyMissPreservesStagger(TestContext c) {
        var base = floor(c);
        var target = dummy(c, base.south(3));
        var giant = ModEntities.BONECRUSHER.create(c.getWorld());
        var saved = new net.minecraft.nbt.NbtCompound();
        giant.writeCustomDataToNbt(saved);
        saved.putInt("HeavyCooldown", 0);
        saved.putInt("ChargeCooldown", 200);
        giant.readCustomDataFromNbt(saved);
        place(giant, base);
        c.getWorld().spawnEntity(giant);
        giant.setTarget(target);
        final var stagger = com.witchersbestiary.entity.monster.BonecrusherEntity.Action.STAGGER;
        int[] started = {-1};
        c.runAtEveryTick(() -> {
            if (giant.getAction() == stagger && started[0] < 0) started[0] = (int)c.getTick();
            if (started[0] < 0) return;
            int elapsed = (int)c.getTick() - started[0];
            if (elapsed < 27) c.assertTrue(giant.getAction() == stagger, "Heavy miss keeps the stagger");
            if (elapsed == 29) {
                c.assertTrue(giant.getAction() != stagger && target.getHealth() == target.getMaxHealth(),
                        "Heavy attack missed and the stagger ends naturally");
                giant.discard(); target.discard(); c.complete();
            }
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 100)
    public void unreachableRouteWaitsAndResumesOnTargetMove(TestContext c) {
        var base = floor(c);
        var ghoul = ModEntities.GHOUL.create(c.getWorld());
        place(ghoul, base);
        c.getWorld().spawnEntity(ghoul);
        var trapped = base.east(6);
        var target = dummy(c, trapped);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            for (int y = 0; y <= 4; y++) if (x != 0 || z != 0 || y == 4)
                c.getWorld().setBlockState(trapped.add(x,y,z), Blocks.STONE.getDefaultState());
        }
        ghoul.setTarget(target);
        c.runAtTick(55, () -> {
            c.assertTrue(!ghoul.getBoundingBox().intersects(new Box(trapped)) && ghoul.getTarget() == target
                    && target.getHealth() == 100 && ghoul.getNavigation().isIdle(),
                    "Sealed route stops without a hit or target loss: " + ghoul.getPos()
                    + ", target retained " + (ghoul.getTarget()==target) + ", path idle " + ghoul.getNavigation().isIdle());
            place(target, base.east(4).south(3));
        });
        c.runAtTick(86, () -> {
            c.assertTrue(ghoul.squaredDistanceTo(target) < 7 || !ghoul.getNavigation().isIdle(),
                    "Moved target invalidates the failed route");
            ghoul.discard(); target.discard(); c.complete();
        });
    }

    private static BlockPos floor(TestContext c) {
        var base = c.getAbsolutePos(new BlockPos(11, 10, 12));
        for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) {
            var at = base.add(x, 0, z);
            c.getWorld().setBlockState(at.down(), Blocks.STONE.getDefaultState());
            for (int y = 0; y < 6; y++) c.getWorld().setBlockState(at.up(y), Blocks.AIR.getDefaultState());
        }
        return base;
    }

    private static net.minecraft.entity.LivingEntity dummy(TestContext c, BlockPos pos) {
        var cow = EntityType.COW.create(c.getWorld());
        cow.setAiDisabled(true);
        cow.setNoGravity(true);
        cow.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        cow.setHealth(100);
        place(cow, pos);
        c.getWorld().spawnEntity(cow);
        return cow;
    }

    private static void place(Entity entity, BlockPos at) {
        entity.refreshPositionAndAngles(at.getX()+.5, at.getY(), at.getZ()+.5, 0, 0);
        entity.setVelocity(0,0,0);
    }
}
