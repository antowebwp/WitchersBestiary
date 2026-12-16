package com.witchersbestiary.test;

import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.config.NaturalSpawnSettings;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.ai.LocalAggression;
import com.witchersbestiary.entity.monster.GhoulEntity;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.GameMode;
import net.minecraft.world.SpawnHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Properties;

public final class GhoulReforgedTests {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName = ARENA, batchId = "ghoul-pack", tickLimit = 70)
    public void vanillaNightPacksAndPopulationLimit(TestContext context) {
        var old = new Properties();
        old.setProperty("ghoulMinGroupSize", "2");
        old.setProperty("ghoulMaxGroupSize", "4");
        var legacy = new NaturalSpawnSettings(old).group("ghoul", 3, 5);
        context.assertTrue(legacy.min() == 3 && legacy.max() == 5, "Former generated defaults use the new range");

        var world = context.getWorld();
        var anchor = context.getAbsolutePos(new BlockPos(11, 11, 12));
        var center = new BlockPos((anchor.getX() & ~15) + 8, anchor.getY(), (anchor.getZ() & ~15) + 8);
        var chunk = world.getChunk(center);
        var plains = world.getRegistryManager().get(RegistryKeys.BIOME).getEntry(Identifier.ofVanilla("plains")).orElseThrow();
        var entries = plains.value().getSpawnSettings().getSpawnEntries(SpawnGroup.MONSTER).getEntries().stream()
                .filter(entry -> entry.type == ModEntities.GHOUL).toList();
        context.assertTrue(entries.size() == 1 && entries.getFirst().minGroupSize == 3
                && entries.getFirst().maxGroupSize == 5 && entries.getFirst().getWeight().getValue() == 4,
                "Single natural-spawn entry with default 3–5 and weight 4");
        for (int cx = -1; cx <= 1; cx++) for (int cz = -1; cz <= 1; cz++)
            world.getChunk((center.getX() >> 4) + cx, (center.getZ() >> 4) + cz).populateBiomes(
                    (x, y, z, sampler) -> plains, world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
        for (int x = -15; x <= 15; x++) for (int z = -15; z <= 15; z++) {
            world.setBlockState(center.add(x, -1, z), Blocks.STONE.getDefaultState());
            for (int y = 0; y < 3; y++) world.setBlockState(center.add(x, y, z), Blocks.AIR.getDefaultState());
        }
        var player = UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        player.setNoGravity(true);
        player.teleport(world, center.getX()+39.5, center.getY(), center.getZ()+.5, 90, 0);
        long oldTime = world.getTimeOfDay();
        world.setTimeOfDay(18000);
        var lantern = center.add(-12, 0, -12);
        world.setBlockState(lantern, Blocks.TORCH.getDefaultState());
        context.runAtTick(20, () -> {
            var random = Random.create(3316);
            context.assertTrue(SpawnRestriction.canSpawn(ModEntities.GHOUL, world, SpawnReason.NATURAL, center, random),
                    "Clear dark hunting ground admitted");
            world.setTimeOfDay(6000);
            world.calculateAmbientDarkness();
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.GHOUL, world, SpawnReason.NATURAL, center, random),
                    "Daylight spawn rejected");
            world.setTimeOfDay(18000);
            world.calculateAmbientDarkness();
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.GHOUL, world, SpawnReason.NATURAL, lantern.east(), random),
                    "Block light breaks up a pack");
            world.setBlockState(lantern, Blocks.AIR.getDefaultState());
            var blocked = center.add(3, 0, 3);
            world.setBlockState(blocked, Blocks.STONE.getDefaultState());
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.GHOUL, world, SpawnReason.NATURAL, blocked, random),
                    "Solid block rejects a member");
            world.setBlockState(blocked, Blocks.AIR.getDefaultState());

            var members = new ArrayList<GhoulEntity>();
            int[] sizes = new int[6];
            int encounters = 0;
            boolean capExercised = false;
            for (int roll = 0; roll < 4096 && encounters < 32; roll++) {
                members.clear();
                SpawnHelper.spawnEntitiesInChunk(SpawnGroup.MONSTER, world, chunk, center,
                        (type, pos, source) -> type == ModEntities.GHOUL && Math.abs(pos.getX()-center.getX()) <= 13
                                && Math.abs(pos.getZ()-center.getZ()) <= 13,
                        (mob, source) -> { if (mob instanceof GhoulEntity ghoul) members.add(ghoul); });
                if (members.isEmpty()) continue;
                encounters++;
                context.assertTrue(members.size() <= 5, "A vanilla attempt stays within five");
                context.assertTrue(members.stream().allMatch(ghoul -> world.isSpaceEmpty(ghoul.getBoundingBox()))
                        && members.stream().map(GhoulEntity::getBlockPos).distinct().count() == members.size(),
                        "Members have distinct clear positions");
                sizes[members.size()]++;
                if (members.size() == 5) {
                    capExercised = true;
                    context.assertFalse(SpawnRestriction.canSpawn(ModEntities.GHOUL, world, SpawnReason.NATURAL, center, random),
                            "A full natural pack blocks further nearby Ghoul spawns");
                }
                members.forEach(GhoulEntity::discard);
            }
            WitchersBestiary.LOGGER.info("Ghoul vanilla encounter sizes 1–5: {}", Arrays.toString(Arrays.copyOfRange(sizes, 1, 6)));
            player.discard();
            world.setTimeOfDay(oldTime);
            context.assertTrue(encounters >= 20 && sizes[3]+sizes[4]+sizes[5] > encounters/2 && capExercised,
                    "Most encounters contain 3–5 and a full five exercised the cap: " + Arrays.toString(sizes));
            context.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = "ghoul-combat", tickLimit = 100)
    public void wildPounceReturnsToPursuitAndStunCancels(TestContext context) {
        var world = context.getWorld();
        var floor = context.getAbsolutePos(new BlockPos(8, 11, 9));
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 7; z++) {
            world.setBlockState(floor.add(x, -1, z), Blocks.STONE.getDefaultState());
            for (int y = 0; y < 4; y++) world.setBlockState(floor.add(x, y, z), Blocks.AIR.getDefaultState());
        }
        var ghoul = ModEntities.GHOUL.create(world);
        ghoul.refreshPositionAndAngles(floor.getX()+.5, floor.getY(), floor.getZ()+.5, 0, 0);
        ghoul.setOnGround(true);
        world.spawnEntity(ghoul);
        var prey = EntityType.COW.create(world);
        prey.refreshPositionAndAngles(floor.getX()+.5, floor.getY(), floor.getZ()+3.65, 0, 0);
        world.spawnEntity(prey);
        prey.setAiDisabled(true);
        prey.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        prey.setHealth(100);
        ghoul.setTarget(prey);
        boolean[] pounced = {false};
        boolean[] leftGround = {false};
        context.runAtEveryTick(() -> {
            pounced[0] |= ghoul.getCombatState() == CombatState.SPECIAL_ABILITY;
            leftGround[0] |= pounced[0] && !ghoul.isOnGround() && ghoul.getY() > prey.getY() + .25;
        });
        context.runAtTick(25, () -> {
            context.assertTrue(pounced[0] && leftGround[0] && ghoul.getCombatState() != CombatState.SPECIAL_ABILITY,
                    "Wild pounce takes off and relinquishes control promptly: " + pounced[0] + "/" + leftGround[0] + "/" + ghoul.getCombatState());
            context.assertTrue(prey.getHealth() <= 95 && prey.getHealth() >= 90, "Pounce made a valid contact and returned to melee");
            Stun.apply(ghoul, 13);
            context.assertTrue(ghoul.getCombatState() == CombatState.STUNNED, "Stun interrupts the active action");
        });
        context.runAtTick(29, () -> {
            context.assertTrue(ghoul.getCombatState() == CombatState.STUNNED, "Stun is maintained");
            ghoul.discard();
            prey.discard();
            context.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = "ghoul-combat", tickLimit = 40)
    public void boundedPackAlertDoesNotRelay(TestContext context) {
        var caller = context.spawnEntity(ModEntities.GHOUL, 3, 2, 5);
        var ally = context.spawnEntity(ModEntities.GHOUL, 13, 2, 5);
        var distant = context.spawnEntity(ModEntities.GHOUL, 20, 2, 5);
        var player = UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        LocalAggression.alert(caller, player);
        LocalAggression.tick(ally);
        context.assertTrue(ally.getTarget() == player && distant.getTarget() == null,
                "Local alert recruits a neighbor without a chain broadcast");
        caller.discard();
        ally.discard();
        distant.discard();
        player.discard();
        context.complete();
    }
}
