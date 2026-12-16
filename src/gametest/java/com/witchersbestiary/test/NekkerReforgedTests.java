package com.witchersbestiary.test;

import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.config.NaturalSpawnSettings;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.NekkerEntity;
import com.witchersbestiary.entity.monster.NekkerEntity.HeadVariant;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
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
import java.util.EnumSet;
import java.util.Properties;

public final class NekkerReforgedTests {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName = ARENA, batchId = "nekker-pack", tickLimit = 70)
    public void naturalForestPacks(TestContext context) {
        var previous = new Properties();
        previous.setProperty("nekkerMinGroupSize", "3");
        previous.setProperty("nekkerMaxGroupSize", "5");
        var migrated = new NaturalSpawnSettings(previous).group("nekker", 4, 7);
        context.assertTrue(migrated.min() == 4 && migrated.max() == 7, "Former group defaults use the new range");

        var world = context.getWorld();
        var anchor = context.getAbsolutePos(new BlockPos(11, 11, 12));
        var center = new BlockPos((anchor.getX() & ~15) + 8, 64, (anchor.getZ() & ~15) + 8);
        var chunk = world.getChunk(center);
        var forest = world.getRegistryManager().get(RegistryKeys.BIOME)
                .getEntry(Identifier.ofVanilla("forest")).orElseThrow();
        var entries = forest.value().getSpawnSettings().getSpawnEntries(SpawnGroup.MONSTER).getEntries().stream()
                .filter(entry -> entry.type == ModEntities.NEKKER).toList();
        context.assertTrue(entries.size() == 1 && entries.getFirst().minGroupSize == 4
                && entries.getFirst().maxGroupSize == 7 && entries.getFirst().getWeight().getValue() == 4,
                "Single forest entry at 4–7 and weight 4");
        for (int cx = -1; cx <= 1; cx++) for (int cz = -1; cz <= 1; cz++)
            world.getChunk((center.getX() >> 4) + cx, (center.getZ() >> 4) + cz).populateBiomes(
                    (x,y,z,sampler) -> forest, world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
        floor(context, center, 15, 15);
        var torch = center.add(-12, 0, -12);
        world.setBlockState(torch, Blocks.TORCH.getDefaultState());
        var observer = UnicornTests.player(context);
        observer.changeGameMode(GameMode.SURVIVAL);
        observer.setNoGravity(true);
        observer.teleport(world, center.getX()+39.5, center.getY(), center.getZ()+.5, 90, 0);
        long oldTime = world.getTimeOfDay();
        world.setTimeOfDay(18000);
        world.calculateAmbientDarkness();

        context.runAtTick(20, () -> {
            var random = Random.create(237);
            context.assertTrue(SpawnRestriction.canSpawn(ModEntities.NEKKER, world, SpawnReason.NATURAL, center, random),
                    "Dark forest ground admitted");
            world.setTimeOfDay(6000);
            world.calculateAmbientDarkness();
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.NEKKER, world, SpawnReason.NATURAL, center, random),
                    "Surface daylight rejected");
            world.setTimeOfDay(18000);
            world.calculateAmbientDarkness();
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.NEKKER, world, SpawnReason.NATURAL, torch.east(), random),
                    "Torch block light rejected");
            world.setBlockState(torch, Blocks.AIR.getDefaultState());
            var barrier = center.add(2, 0, 1);
            world.setBlockState(barrier, Blocks.STONE.getDefaultState());
            context.assertFalse(SpawnRestriction.canSpawn(ModEntities.NEKKER, world, SpawnReason.NATURAL, barrier, random),
                    "Solid collision rejected");
            world.setBlockState(barrier, Blocks.AIR.getDefaultState());

            var pack = new ArrayList<NekkerEntity>();
            var heads = EnumSet.noneOf(HeadVariant.class);
            int[] sizes = new int[8];
            int encounters = 0;
            for (int roll = 0; roll < 4096 && encounters < 32; roll++) {
                pack.clear();
                SpawnHelper.spawnEntitiesInChunk(SpawnGroup.MONSTER, world, chunk, center,
                        (type,pos,source) -> type == ModEntities.NEKKER && Math.abs(pos.getX()-center.getX()) <= 13
                                && Math.abs(pos.getZ()-center.getZ()) <= 13,
                        (mob,source) -> { if (mob instanceof NekkerEntity nekker) pack.add(nekker); });
                if (pack.isEmpty()) continue;
                encounters++;
                context.assertTrue(pack.size() <= 7, "Vanilla chunk attempt respects cap seven");
                context.assertTrue(pack.stream().allMatch(n -> world.isSpaceEmpty(n.getBoundingBox()))
                        && pack.stream().map(NekkerEntity::getBlockPos).distinct().count() == pack.size(),
                        "All members occupy distinct clear positions");
                sizes[pack.size()]++;
                pack.forEach(n -> heads.add(n.headVariant()));
                if (pack.size() == 7)
                    context.assertFalse(SpawnRestriction.canSpawn(ModEntities.NEKKER, world, SpawnReason.NATURAL, center, random),
                            "An eighth nearby Nekker is rejected");
                pack.forEach(NekkerEntity::discard);
            }
            observer.discard();
            world.setTimeOfDay(oldTime);
            world.calculateAmbientDarkness();
            WitchersBestiary.LOGGER.info("Nekker encounters with 1–7 members: {}", Arrays.toString(Arrays.copyOfRange(sizes,1,8)));
            context.assertTrue(encounters >= 20 && sizes[4]+sizes[5]+sizes[6]+sizes[7] > encounters/2 && sizes[7]>0,
                    "Most forest encounters formed 4–7 and the cap was witnessed: " + Arrays.toString(sizes));
            context.assertTrue(heads.size() == 5, "All five variants occurred through the natural pipeline");
            context.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = "nekker-variants", tickLimit = 30)
    public void headVariantsArePersistentAndKeepTheEntityId(TestContext context) {
        var world = context.getWorld();
        var pos = context.getAbsolutePos(new BlockPos(5, 2, 5));
        var mob = ModEntities.NEKKER.create(world);
        context.assertTrue(mob.headVariant() == HeadVariant.BARE, "A directly created or legacy animal has a safe fallback");
        mob.setPosition(pos.getX()+.5, pos.getY(), pos.getZ()+.5);
        for (var reason : new SpawnReason[]{SpawnReason.SPAWN_EGG, SpawnReason.COMMAND}) {
            var heads = EnumSet.noneOf(HeadVariant.class);
            for (int i = 0; i < 96; i++) {
                mob.initialize(world, world.getLocalDifficulty(pos), reason, null);
                heads.add(mob.headVariant());
            }
            context.assertTrue(heads.size() == 5, reason + " initialization can select all head variants");
        }
        for (var variant : HeadVariant.values()) {
            var data = new NbtCompound();
            data.putByte("NekkerSkull", (byte)variant.ordinal());
            mob.readCustomDataFromNbt(data);
            var saved = new NbtCompound();
            context.assertTrue(mob.saveNbt(saved), "Nekker saves with the existing entity ID");
            var copy = (NekkerEntity)EntityType.loadEntityWithPassengers(saved, world, entity -> entity);
            context.assertTrue(copy != null && copy.headVariant() == variant
                    && Registries.ENTITY_TYPE.getId(copy.getType()).equals(Identifier.of("witchersbestiary", "nekker")),
                    "Save/load round-trip for " + variant);
        }
        var invalid = new NbtCompound();
        invalid.putInt("NekkerSkull", 49);
        mob.readCustomDataFromNbt(invalid);
        context.assertTrue(mob.headVariant() == HeadVariant.BARE, "Invalid saved variant uses the safe bare fallback");
        mob.discard();
        context.complete();
    }

    @GameTest(templateName = ARENA, batchId = "nekker-combat", tickLimit = 105)
    public void localPackFansOutAndHitsWhileStunStillInterrupts(TestContext context) {
        var world = context.getWorld();
        var at = context.getAbsolutePos(new BlockPos(11, 11, 10));
        floor(context, at, 12, 11);
        var scout = ModEntities.NEKKER.create(world);
        var ally = ModEntities.NEKKER.create(world);
        var prey = EntityType.COW.create(world);
        prey.setAiDisabled(true);
        prey.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        prey.setHealth(100);
        scout.refreshPositionAndAngles(at.getX()+.5,at.getY(),at.getZ()-4.5,0,0);
        ally.refreshPositionAndAngles(at.getX()-4.5,at.getY(),at.getZ()-4.5,0,0);
        prey.refreshPositionAndAngles(at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
        world.spawnEntity(scout);
        world.spawnEntity(ally);
        world.spawnEntity(prey);
        var starting = ally.getPos();
        scout.setTarget(prey);
        context.runAtTick(24, () -> {
            context.assertTrue(ally.getTarget() == prey, "A nearby packmate noticed the scout's target");
            context.assertTrue(scout.getPackSize() == 2 && ally.getPackSize() == 2
                    && scout.approachPosition(prey).distanceTo(ally.approachPosition(prey)) > .5,
                    "Members approach at distinct angles");
        });
        context.runAtTick(70, () -> {
            context.assertTrue(ally.getPos().distanceTo(starting) > .7 && prey.getHealth()<100,
                    "Packmate pursued and server damage reached the target");
            Stun.apply(scout, 15);
            context.assertTrue(scout.getCombatState()==CombatState.STUNNED && scout.getAction()==NekkerEntity.Action.NONE,
                    "Stun interrupts an active Nekker");
            scout.discard();
            ally.discard();
            prey.discard();
            context.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = "nekker-combat", tickLimit = 88)
    public void leapTelegraphsAndReleasesOnLanding(TestContext context) {
        var world = context.getWorld();
        var at = context.getAbsolutePos(new BlockPos(10, 11, 11));
        floor(context, at, 7, 10);
        var nekker = ModEntities.NEKKER.create(world);
        var state = new NbtCompound();
        state.putInt("NekkerLeapCooldown", 0);
        nekker.readCustomDataFromNbt(state);
        nekker.refreshPositionAndAngles(at.getX()+.5, at.getY(), at.getZ()+.5, 0, 0);
        nekker.setAiDisabled(true);
        world.spawnEntity(nekker);
        var prey = EntityType.COW.create(world);
        prey.setAiDisabled(true);
        prey.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        prey.setHealth(100);
        prey.refreshPositionAndAngles(at.getX()+.5, at.getY(), at.getZ()+5.6, 0, 0);
        world.spawnEntity(prey);
        context.runAtTick(24, () -> {
            nekker.setAiDisabled(false);
            nekker.setTarget(prey);
        });
        int[] first = {-1}, airborne = {-1}, landed = {-1};
        context.runAtEveryTick(() -> {
            int now = (int)context.getTick();
            if (first[0] < 0 && nekker.getAction()==NekkerEntity.Action.LEAP) first[0] = now;
            if (first[0] < 0) return;
            if (airborne[0] < 0) {
                context.assertTrue(prey.getHealth()==100, "Pounce has no damage before takeoff");
                if (nekker.getY()>at.getY()+.20) airborne[0] = now;
            } else if (landed[0] < 0 && nekker.isOnGround() && nekker.getAction()!=NekkerEntity.Action.LEAP) {
                landed[0] = now;
            }
        });
        context.runAtTick(72, () -> {
            context.assertTrue(first[0]>=24 && airborne[0]-first[0]>=7 && landed[0]>airborne[0]
                    && landed[0]-first[0]<32 && nekker.getLeapCooldown()>0,
                    "Windup, takeoff, early landing release, and cooldown: "
                            + first[0] + "/" + airborne[0] + "/" + landed[0]);
            nekker.discard();
            prey.discard();
            context.complete();
        });
    }

    private static void floor(TestContext context, BlockPos center, int xRadius, int zRadius) {
        for (int x=-xRadius; x<=xRadius; x++) for (int z=-zRadius; z<=zRadius; z++) {
            var world=context.getWorld();
            world.setBlockState(center.add(x,-1,z),Blocks.STONE.getDefaultState());
            for (int y=0; y<4; y++) world.setBlockState(center.add(x,y,z),Blocks.AIR.getDefaultState());
        }
    }
}
