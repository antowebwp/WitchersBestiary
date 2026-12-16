package com.witchersbestiary.test;

import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.DrownerEntity;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignType;
import java.util.ArrayList;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.GameMode;
import net.minecraft.world.SpawnHelper;

public final class DrownerReforgedTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName = ARENA, tickLimit = 80)
    public void breathesWhileSubmerged(TestContext context) {
        var base = terrain(context, true, 8);
        var mob = spawn(context, base, 0, 0, 0);
        mob.setAiDisabled(true);
        mob.setNoGravity(true);
        context.getWorld().setBlockState(mob.getBlockPos().up(), Blocks.WATER.getDefaultState());
        for (int y = 0; y < 5; y++) context.getWorld().setBlockState(base.up(y), Blocks.WATER.getDefaultState());
        mob.setAir(0);
        float health = mob.getHealth();
        context.runAtTick(35, () -> {
            context.assertTrue(mob.isSubmergedInWater() && mob.getAir() >= 0 && mob.getHealth() == health,
                    "Submerged=" + mob.isSubmergedInWater() + " air=" + mob.getAir() + " health=" + mob.getHealth() + "/" + health);
            context.assertTrue(mob.damage(context.getWorld().getDamageSources().generic(), 2), "Combat damage still applies");
            context.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = "drowner-shore", tickLimit = 150)
    public void swimsToAttackThenClimbsOntoBank(TestContext context) {
        var base = terrain(context, true, 8);
        var drowner = spawn(context, base, 0, .4, 0);
        place(drowner, base, 0, .4, 0, -90);
        drowner.setBodyYaw(-90);
        drowner.setHeadYaw(-90);
        for (int x = -4; x < 8; x++) for (int y = 0; y < 2; y++)
            for (int z : new int[]{-9, 9}) context.getWorld().setBlockState(base.add(x, y, z), Blocks.STONE.getDefaultState());
        for (int z = -9; z <= 9; z++) for (int y = 0; y < 2; y++)
            context.getWorld().setBlockState(base.add(-4, y, z), Blocks.STONE.getDefaultState());
        var prey = prey(context, base, 5.5, 1, 0);
        drowner.setTarget(prey);
        boolean[] wet = {false};
        boolean[] wetHit = {false};
        int[] consecutiveStrokes = {0};
        int[] longestStroke = {0};
        context.runAtEveryTick(() -> {
            wet[0] |= drowner.isSwimming() && drowner.getX() > base.getX() + 1.5;
            if (drowner.waterPose() == DrownerEntity.WaterPose.STROKE) {
                consecutiveStrokes[0]++;
                longestStroke[0] = Math.max(longestStroke[0], consecutiveStrokes[0]);
            } else consecutiveStrokes[0] = 0;
            if (!wetHit[0] && prey.getHealth() < 100) {
                context.assertTrue(wet[0] && drowner.isTouchingWater(), "First damage follows actual aquatic pursuit");
                wetHit[0] = true;
                place(prey, base, 12, 3, 0, 0);
            }
            if (wetHit[0] && !drowner.isTouchingWater() && !drowner.isSwimming()
                    && drowner.waterPose() == DrownerEntity.WaterPose.DRY && drowner.getY() >= base.getY() + 2.99
                    && drowner.getX() > base.getX() + 9) {
                context.assertTrue(longestStroke[0] >= 8, "Water pursuit holds the tracked stroke pose through multiple ticks");
                context.assertTrue(drowner.getTarget() == prey, "Target survives the water, shore and one-block transitions");
                drowner.discard();
                prey.discard();
                context.complete();
            }
        });
        context.runAtTick(135, () -> context.throwGameTestException(
                "Shore pursuit limit. Wet movement=" + wet[0] + ", wet hit=" + wetHit[0]
                        + ", position=" + drowner.getPos().subtract(base.toBottomCenterPos())
                        + ", velocity=" + drowner.getVelocity() + ", nav target=" + drowner.getNavigation().getTargetPos()));
    }

    @GameTest(templateName = ARENA, tickLimit = 110)
    public void missesOnLandThenAppliesAtMostOneHitPerSwing(TestContext context) {
        var base = terrain(context, false, 0);
        var drowner = spawn(context, base, 0, 0, 0);
        var prey = prey(context, base, 0, 0, 1.8);
        drowner.setTarget(prey);
        boolean[] moved = {false};
        boolean[] wasActive = {false};
        int[] hits = {0};
        int[] total = {0};
        float[] lastHealth = {100};
        context.runAtEveryTick(() -> {
            boolean active = drowner.getCombatState() == CombatState.ATTACK_ACTIVE;
            if (!moved[0] && drowner.isClawSwinging()) {
                place(prey, base, 5.5, 0, 0, 0);
                moved[0] = true;
            }
            if (!active) hits[0] = 0;
            if (lastHealth[0] != prey.getHealth()) {
                context.assertTrue(active && ++hits[0] == 1, "Each damage window applies at most one hit");
                context.assertTrue(drowner.getX() > base.getX() + 2, "The miss required renewed pursuit");
                total[0]++;
                lastHealth[0] = prey.getHealth();
            }
            if (wasActive[0] && !active && total[0] > 0) {
                drowner.discard();
                prey.discard();
                context.complete();
            }
            prey.timeUntilRegen = 0;
            wasActive[0] = active;
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 60)
    public void aardAndStunCancelCommittedClaws(TestContext context) {
        var base = terrain(context, false, 0);
        var drowner = spawn(context, base, 0, 0, 1.85);
        var player = UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        place(player, base, 0, 0, 0, 0);
        player.getInventory().setStack(0, new ItemStack(ModItems.BESTIARY));
        SignManager.learnFromBestiary(player, SignType.AARD);
        SignManager.state(player).select(SignType.AARD);
        player.setNoGravity(true);
        drowner.setTarget(player);
        boolean[] interrupted = {false};
        context.runAtEveryTick(() -> {
            if (!drowner.isClawSwinging()) return;
            if (!interrupted[0]) {
                context.assertTrue(SignManager.cast(player, 1) && !drowner.isClawSwinging()
                        && drowner.getVelocity().lengthSquared() > 0, "Aard cancels the active windup and retains knockback");
                interrupted[0] = true;
                return;
            }
            Stun.apply(drowner, 13);
            context.assertTrue(drowner.getCombatState() == CombatState.STUNNED && !drowner.isClawSwinging(),
                    "Generic stun cancels the next windup");
            context.runAtTick(context.getTick() + 9, () -> {
                context.assertTrue(player.getHealth() == 20 && !drowner.isClawSwinging(), "Interrupted claws never dealt damage");
                player.discard();
                drowner.discard();
                context.complete();
            });
        });
    }

    @GameTest(templateName = ARENA, tickLimit = 70)
    public void naturalMonsterPackUsesWetlandsAndLocalCap(TestContext context) {
        var base = terrain(context, true, 6);
        var world = context.getWorld();
        var swamp = world.getRegistryManager().get(RegistryKeys.BIOME).getEntry(Identifier.ofVanilla("swamp")).orElseThrow();
        var center = base.add(7, 2, 0);
        var chunk = world.getChunk(center);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            world.getChunk((center.getX() >> 4) + x, (center.getZ() >> 4) + z).populateBiomes(
                    (a, b, c, sampler) -> swamp, world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
        var entries = swamp.value().getSpawnSettings().getSpawnEntries(SpawnGroup.MONSTER).getEntries().stream()
                .filter(entry -> entry.type == ModEntities.DROWNER).toList();
        context.assertTrue(entries.size() == 1 && entries.getFirst().minGroupSize == 2
                && entries.getFirst().maxGroupSize == 4 && entries.getFirst().getWeight().getValue() == 24,
                "Exactly one wetland monster entry with the expected group and weight");
        var player = UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        player.setNoGravity(true);
        place(player, center, 32, 0, 0, 90);
        context.runAtTick(12, () -> {
            context.assertTrue(world.getClosestPlayer(center.getX(), center.getY(), center.getZ(), 96, false) == player,
                    "Vanilla spawner sees the survival observer");
            var random = Random.create(23);
            context.assertTrue(SpawnRestriction.canSpawn(ModEntities.DROWNER, world, SpawnReason.NATURAL, center, random),
                    "Clear wetland bank admitted");
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.DROWNER, world, SpawnReason.NATURAL, base.add(14, 3, 0), random),
                    "Dry inland position rejected");
            var pack = new ArrayList<DrownerEntity>();
            boolean witnessed = false;
            for (int i = 0; i < 1024 && !witnessed; i++) {
                pack.clear();
                SpawnHelper.spawnEntitiesInChunk(SpawnGroup.MONSTER, world, chunk, center,
                        (type, pos, source) -> type == ModEntities.DROWNER && world.getBiome(pos).equals(swamp)
                                && pos.getX() > base.getX() + 5 && pos.getX() <= base.getX() + 11
                                && Math.abs(pos.getZ() - base.getZ()) <= 5,
                        (mob, source) -> { if (mob instanceof DrownerEntity drowner) pack.add(drowner); });
                witnessed = pack.size() >= 2;
                if (!witnessed) pack.forEach(DrownerEntity::discard);
            }
            context.assertTrue(witnessed && pack.size() <= 4, "Vanilla spawn attempt produced a 2–4 member pack: " + pack.size());
            context.assertTrue(pack.stream().map(DrownerEntity::getBlockPos).distinct().count() == pack.size(),
                    "Pack members have distinct valid positions");
            while (pack.size() < 4) pack.add(spawn(context, base, 8, 2, pack.size() + 5));
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.DROWNER, world, SpawnReason.NATURAL, center, random),
                    "Local density cap rejects a fifth Drowner");
            pack.forEach(DrownerEntity::discard);
            player.discard();
            context.complete();
        });
    }

    private static BlockPos terrain(TestContext context, boolean water, int shore) {
        var base = context.getAbsolutePos(new BlockPos(9, 11, 12));
        for (int x = -4; x <= 15; x++) for (int z = -9; z <= 9; z++) {
            var floor = base.add(x, -1, z);
            for (int y = 0; y < 8; y++) {
                var block = y == 0 ? Blocks.STONE : Blocks.AIR;
                if (water && y > 0 && y <= 2) block = x < shore ? Blocks.WATER : Blocks.STONE;
                if (water && x >= shore + 2 && y == 3) block = Blocks.STONE;
                context.getWorld().setBlockState(floor.up(y), block.getDefaultState());
            }
        }
        return base;
    }

    private static DrownerEntity spawn(TestContext context, BlockPos base, double x, double y, double z) {
        var drowner = ModEntities.DROWNER.create(context.getWorld());
        place(drowner, base, x, y, z, 0);
        context.getWorld().spawnEntity(drowner);
        return drowner;
    }

    private static LivingEntity prey(TestContext context, BlockPos base, double x, double y, double z) {
        var cow = EntityType.COW.create(context.getWorld());
        cow.setAiDisabled(true);
        cow.setNoGravity(true);
        cow.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        cow.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(1);
        cow.setHealth(100);
        place(cow, base, x, y, z, 0);
        context.getWorld().spawnEntity(cow);
        return cow;
    }

    private static void place(LivingEntity entity, BlockPos base, double x, double y, double z, float yaw) {
        entity.refreshPositionAndAngles(base.getX() + .5 + x, base.getY() + y, base.getZ() + .5 + z, yaw, 0);
        entity.setVelocity(0, 0, 0);
    }
}
