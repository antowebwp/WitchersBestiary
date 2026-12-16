package com.witchersbestiary.test;

import com.witchersbestiary.alchemy.MoonDust;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.contracts.ContractInstance;
import com.witchersbestiary.contracts.Contracts;
import com.witchersbestiary.contracts.hunt.SwampHunt;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.WerewolfEntity;
import com.witchersbestiary.entity.monster.WerewolfEntity.Attack;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.world.WerewolfSpawns;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.AfterBatch;
import net.minecraft.test.BeforeBatch;
import net.minecraft.test.GameTest;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.GameMode;

public final class WerewolfTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:notice_board_arena";
    private static final String COMBAT = "werewolf-night-combat";
    private static long priorTime;

    @BeforeBatch(batchId = COMBAT)
    public void night(ServerWorld world) {
        priorTime = world.getTimeOfDay();
        world.setTimeOfDay(17500);
    }

    @AfterBatch(batchId = COMBAT)
    public void restoreTime(ServerWorld world) {
        world.setTimeOfDay(priorTime);
    }

    @GameTest(templateName = ARENA, batchId = "werewolf-lycanthropy", tickLimit = 280)
    public void dayNightAndDawnPreserveHealthAndIdentity(TestContext test) {
        var world = test.getWorld();
        long previousTime = world.getTimeOfDay();
        world.setTimeOfDay(5000);
        floor(test);
        var wolf = wolf(test);
        var hunter = player(test, 5, 7);
        wolf.setHealth(81);
        test.runAtTick(4, () -> {
            test.assertTrue(wolf.isHumanForm() && wolf.getHeight() < 2 && !wolf.canTarget(hunter), "A daylight human is passive");
            wolf.setTarget(hunter);
            test.assertTrue(!wolf.startAttack(Attack.LEFT), "Daylight human cannot use claws");
            wolf.setTarget(null);
            var nbt = new NbtCompound();
            wolf.saveNbt(nbt);
            var copy = (WerewolfEntity) EntityType.loadEntityWithPassengers(nbt, world, e -> e);
            test.assertTrue(copy != null && copy.isHumanForm() && copy.getHealth() == 81 && wolf.getUuid().equals(copy.getUuid()),
                    "The saved human form retains identity and health");
            var other = wolf(test);
            other.refreshPositionAndAngles(wolf.getPos().add(3, 0, 0), 0, 0);
            other.tick();
            test.assertTrue(other.isHumanForm(), "Second daylight human");
            other.damage(world.getDamageSources().playerAttack(hunter), 200);
            test.assertTrue(world.getEntitiesByClass(ItemEntity.class, other.getBoundingBox().expand(2), entity ->
                    entity.getStack().isOf(ModItems.WEREWOLF_HEAD) || entity.getStack().isOf(ModItems.WEREWOLF_ESSENCE)).isEmpty(),
                    "Human death has no beast loot");
            other.discard();
            world.setTimeOfDay(18000);
        });
        test.runAtTick(12, () -> test.assertTrue(wolf.isTransforming() && wolf.isHumanForm(), "Transition takes time"));
        test.runAtTick(38, () -> {
            test.assertTrue(!wolf.isHumanForm() && wolf.getHeight() > 3 && wolf.getHealth() == 81, "Night restores the beast dimensions and preserves health");
            wolf.setTarget(hunter);
            world.setTimeOfDay(1000);
        });
        test.runAtTick(79, () -> {
            test.assertTrue(!wolf.isHumanForm(), "An engaged beast stays through dawn");
            var nbt = new NbtCompound();
            wolf.saveNbt(nbt);
            var copy = (WerewolfEntity) EntityType.loadEntityWithPassengers(nbt, world, e -> e);
            test.assertTrue(copy != null && !copy.isHumanForm() && copy.getHeight() > 3, "Daybreak beast state survives reload");
            wolf.setTarget(null);
            hunter.discard();
        });
        test.runAtTick(232, () -> {
            test.assertTrue(wolf.isHumanForm() && !wolf.isTransforming() && wolf.getHeight() < 2, "The beast reverts after disengagement");
            world.setTimeOfDay(previousTime);
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = "werewolf-procedural", tickLimit = 85)
    public void proceduralHuntKeepsTheRolledProfileAndCreditsTheKillOnce(TestContext test) {
        floor(test);
        var world = test.getWorld();
        long previousTime = world.getTimeOfDay();
        world.setTimeOfDay(4500);
        var owner = player(test, 5, 10);
        owner.experienceLevel = 30;
        var site = test.getAbsolutePos(new BlockPos(5, 2, 5));
        var hunt = Contracts.assign(owner, ProceduralHunts.id("werewolf"), 31L);
        if (hunt.hunt == null) hunt.hunt = new SwampHunt(world.getRegistryKey().getValue().toString(), site);
        test.assertTrue(ProceduralHunts.spawn(owner, hunt, site), "Procedural target spawns through the normal hunt adapter");
        var wolf = (WerewolfEntity) world.getEntity(hunt.hunt.target);
        wolf.setAiDisabled(true);
        test.runAtTick(8, () -> {
            test.assertTrue(!wolf.isHumanForm(), "A newly activated hunt starts the encounter in beast form");
            wolf.setHealth(wolf.getMaxHealth() * .75f);
            var nbt = new NbtCompound();
            wolf.saveNbt(nbt);
            wolf.remove(net.minecraft.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var copy = (WerewolfEntity) EntityType.loadEntityWithPassengers(nbt, world, e -> e);
            test.assertTrue(copy != null && copy.getUuid().equals(hunt.hunt.target) && hunt.id().equals(ProceduralHunts.binding(copy))
                    && ProceduralHunts.combat(copy).profile.equals(hunt.procedural) && copy.getHealth() == wolf.getHealth()
                    && world.spawnEntity(copy), "Reload retains the identity, rolled profile, and injured state");
        });
        test.runAtTick(17, () -> {
            var restored = (WerewolfEntity) world.getEntity(hunt.hunt.target);
            test.assertTrue(restored != null && !restored.isHumanForm(), "The saved daytime encounter is still active");
            restored.damage(world.getDamageSources().playerAttack(owner), 10000);
            test.assertTrue(hunt.status() == ContractInstance.Status.COMPLETED, "The correct death completes the contract");
            Contracts.claim(owner, hunt.id());
            boolean duplicate = true;
            try {
                Contracts.claim(owner, hunt.id());
            } catch (IllegalStateException alreadyClaimed) {
                duplicate = false;
            }
            test.assertTrue(!duplicate, "The contract rewards the kill once");
            restored.discard();
            owner.discard();
            world.setTimeOfDay(previousTime);
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 175)
    public void gallopsFromTwentyBlocksAndReentersAfterSeparation(TestContext test) {
        for (var p : BlockPos.iterate(new BlockPos(2, 14, 1), new BlockPos(10, 14, 29))) {
            test.setBlockState(p, Blocks.STONE);
            for (int height = 1; height <= 5; height++) test.setBlockState(p.up(height), Blocks.AIR);
        }
        var wolf = wolf(test);
        var start = test.getAbsolutePos(new BlockPos(5, 15, 3)).toBottomCenterPos();
        var target = test.spawnEntity(EntityType.COW, 5, 2, 5);
        target.setAiDisabled(true);
        target.setInvulnerable(true);
        wolf.refreshPositionAndAngles(start, 0, 0);
        target.refreshPositionAndAngles(test.getAbsolutePos(new BlockPos(5, 15, 23)).toBottomCenterPos(), 0, 0);
        wolf.setTarget(target);
        wolf.setAiDisabled(false);
        var initial = wolf.getPos();
        test.runAtTick(28, () -> test.assertTrue(wolf.isGalloping() && wolf.getPos().distanceTo(initial) > 1.8,
                "The long route immediately uses gallop speed: moved=" + wolf.getPos().distanceTo(initial)
                        + ", gallop=" + wolf.isGalloping() + ", path=" + wolf.getNavigation().getCurrentPath()
                        + ", target=" + (wolf.getTarget() == target) + ", action=" + wolf.getAttack() + ", ground=" + wolf.isOnGround()));
        var chasedAgain = new java.util.concurrent.atomic.AtomicBoolean();
        test.runAtTick(73, () -> {
            test.assertTrue(!wolf.isGalloping() && wolf.distanceTo(target) <= 3.5, "The beast reaches melee range");
            target.refreshPositionAndAngles(start, 0, 0);
        });
        for (int tick = 74; tick < 155; tick++) {
            test.runAtTick(tick, () -> {
                if (wolf.isGalloping() && wolf.getTarget() == target) chasedAgain.set(true);
            });
        }
        test.runAtTick(155, () -> {
            test.assertTrue(chasedAgain.get() && wolf.distanceTo(target) <= 4,
                    "Gallop re-engages after a melee miss: range=" + wolf.distanceTo(target) + ", resumed=" + chasedAgain);
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 85)
    public void doubleHitsInTwoSeparateWindows(TestContext test) {
        floor(test);
        var wolf = wolf(test);
        var target = test.spawnEntity(EntityType.COW, 5, 2, 7);
        target.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        target.setHealth(100);
        target.setAiDisabled(true);
        target.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(1);
        wolf.setTarget(target);
        test.assertTrue(wolf.startAttack(Attack.DOUBLE), "Double claw can start");
        test.runAtTick(5, () -> test.assertTrue(target.getHealth() == 100, "Windup causes no damage"));
        test.runAtTick(11, () -> test.assertTrue(target.getHealth() == 92, "First claw lands for 8 HP"));
        test.runAtTick(18, () -> test.assertTrue(target.getHealth() == 92, "Second claw has an independent tell"));
        test.runAtTick(24, () -> {
            test.assertTrue(target.getHealth() == 82, "Second claw lands for 10 HP after vanilla hit immunity");
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 125)
    public void sweepUsesForwardSectorAndHitsMultiplePlayers(TestContext test) {
        floor(test);
        var wolf = wolf(test);
        var front = player(test, 5, 7);
        var side = player(test, 7, 7);
        var behind = player(test, 5, 3);
        test.runAtTick(65, () -> {
            wolf.setTarget(front);
            test.assertTrue(wolf.startAttack(Attack.SWEEP), "Sweep starts toward the primary target");
        });
        test.runAtTick(75, () -> test.assertTrue(front.getHealth() == 20 && side.getHealth() == 20, "Players have time to dodge"));
        test.runAtTick(82, () -> {
            test.assertTrue(front.getHealth() < 20 && side.getHealth() < 20, "One swing connects with two players");
            test.assertTrue(behind.getHealth() == 20, "Player behind the wolf is excluded");
            for (var player : java.util.List.of(front, side, behind)) player.discard();
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 85)
    public void rendBleedsAndStunCancelsACommittedClaw(TestContext test) {
        floor(test);
        var first = wolf(test);
        var victim = test.spawnEntity(EntityType.COW, 5, 2, 7);
        victim.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(80);
        victim.setHealth(80);
        victim.setAiDisabled(true);
        first.setTarget(victim);
        test.assertTrue(first.startAttack(Attack.REND), "Rend starts");
        test.runAtTick(20, () -> {
            test.assertTrue(victim.getHealth() <= 66 && victim.hasStatusEffect(ModEffects.BLEEDING), "Rend applies the shared bleeding effect");
            first.discard();
            var wolf = wolf(test);
            wolf.setTarget(victim);
            test.assertTrue(wolf.startAttack(Attack.LEFT) && wolf.canInterruptAttack(), "Aard can interrupt early windup");
            wolf.interruptAttack();
            test.assertTrue(Stun.active(wolf) && wolf.getAttack() == Attack.NONE, "An interruption cancels the telegraph immediately");
            test.runAtTick(57, () -> {
                test.assertTrue(!Stun.active(wolf) && wolf.startAttack(Attack.RIGHT), "Combat resumes after stun");
                test.assertTrue(!wolf.canInterruptAttack(), "Interruption cooldown prevents chain stun");
                test.complete();
            });
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 295)
    public void suppressionAndRageSurviveReloadWithoutAnAction(TestContext test) {
        floor(test);
        var wolf = wolf(test);
        wolf.setHealth(35);
        test.runAtTick(4, () -> {
            test.assertTrue(wolf.isEnraged() && wolf.getAttack() == Attack.RAGE, "Rage starts once below 30 percent");
            var nbt = new NbtCompound();
            wolf.saveNbt(nbt);
            var copy = (WerewolfEntity) EntityType.loadEntityWithPassengers(nbt, test.getWorld(), e -> e);
            test.assertTrue(copy != null && copy.getUuid().equals(wolf.getUuid()) && copy.isEnraged()
                    && copy.getHealth() == wolf.getHealth() && copy.getAttack() == Attack.NONE, "Reload keeps rage and cancels temporary actions");
            var source = new DamageSource(test.getWorld().getRegistryManager().get(RegistryKeys.DAMAGE_TYPE).entryOf(SignManager.FIRE));
            wolf.damage(source, 1);
            test.assertTrue(wolf.regenerationSuppressed(), "Igni suppresses recovery");
        });
        test.runAtTick(112, () -> {
            test.assertTrue(wolf.getHealth() == 34 && wolf.regenerationSuppressed(), "Igni blocks the first passive heal");
            MoonDust.apply(wolf);
        });
        test.runAtTick(218, () -> test.assertTrue(wolf.getHealth() == 34 && wolf.regenerationSuppressed(), "Moon Dust extends the suppression"));
        test.runAtTick(281, () -> {
            test.assertTrue(wolf.getHealth() > 34 && wolf.getHealth() <= 38, "Passive healing resumes at a bounded rate");
            test.assertTrue(wolf.getAttack() == Attack.NONE && wolf.isEnraged(), "Crossing the threshold again causes no second howl");
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 120)
    public void leapRejectsObstructionAndNeverHitsDuringWindup(TestContext test) {
        floor(test);
        var wolf = wolf(test);
        var target = test.spawnEntity(EntityType.COW, 5, 2, 10);
        target.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        target.setHealth(100);
        target.setAiDisabled(true);
        // Stage away from the template ceiling and old neighboring fixtures.
        for (var p : BlockPos.iterate(new BlockPos(3, 10, 4), new BlockPos(8, 10, 12))) {
            test.setBlockState(p, Blocks.STONE);
            for (int y = 1; y <= 6; y++) test.setBlockState(p.up(y), Blocks.AIR);
        }
        var feet = test.getAbsolutePos(new BlockPos(5,11,5)).toBottomCenterPos();
        wolf.refreshPositionAndAngles(feet,0,0);
        target.refreshPositionAndAngles(feet.add(0,0,5),0,0);
        var barrier = new BlockPos(5, 11, 7);
        test.setBlockState(barrier, Blocks.STONE);
        test.runAtTick(5, () -> {
            wolf.setTarget(target);
            wolf.setOnGround(true);
            test.assertTrue(!wolf.startAttack(Attack.LEAP), "Low collision blocks launch even when the head sees over it");
            test.setBlockState(barrier, Blocks.AIR);
        });
        test.runAtTick(8, () -> {
            wolf.setOnGround(true);
            wolf.setAiDisabled(false);
            test.assertTrue(wolf.startAttack(Attack.LEAP), "Clear route admits the leap, ground="+wolf.isOnGround()
                    +", visible="+wolf.canSee(target)+", action="+wolf.getAttack()+", distance="+wolf.distanceTo(target));
        });
        test.runAtTick(15, () -> test.assertTrue(target.getHealth() == 100 && wolf.isOnGround(), "Leap telegraph does not launch or damage"));

        test.runAtTick(23, () -> test.assertTrue(wolf.getVelocity().horizontalLengthSquared() > .02 || wolf.distanceTo(target) < 4.8, "Actual launch: action="+wolf.getAttack()+", ground="+wolf.isOnGround()+", velocity="+wolf.getVelocity()+", distance="+wolf.distanceTo(target)));
        test.runAtTick(45, () -> {
            test.assertTrue(target.getHealth() == 85, "A single landing hit resolves through mob damage: "+target.getHealth()+", distance="+wolf.distanceTo(target));
            test.complete();
        });
    }

    @GameTest(templateName=ARENA, batchId="werewolf-progressive-leap", tickLimit=195)
    public void progressiveLeapDealsOneMultiplier(TestContext test) {
        floor(test);
        var world=test.getWorld();
        long previousTime=world.getTimeOfDay();
        var settings=com.witchersbestiary.config.ModConfig.progressive();
        for (var p : BlockPos.iterate(new BlockPos(3,10,4),new BlockPos(8,10,12))) {
            test.setBlockState(p,Blocks.STONE);
            for (int y=1;y<=6;y++) test.setBlockState(p.up(y),Blocks.AIR);
        }
        var feet=test.getAbsolutePos(new BlockPos(5,11,5)).toBottomCenterPos();
        int[] phases={0,5,20};
        for (int index=0;index<phases.length;index++) {
            int phase=phases[index];
            int start=1+index*55;
            var wolves=new WerewolfEntity[1];
            var targets=new net.minecraft.entity.passive.CowEntity[1];
            test.runAtTick(start,()->{
                world.setTimeOfDay(phase*settings.interval()*24000L+18000);
                var wolf=wolves[0]=wolf(test);
                var target=targets[0]=test.spawnEntity(EntityType.COW,5,2,10);
                target.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
                target.setHealth(100);
                target.setAiDisabled(true);
                wolf.refreshPositionAndAngles(feet,0,0);
                target.refreshPositionAndAngles(feet.add(0,0,5),0,0);
            });
            test.runAtTick(start+8,()->{
                var wolf=wolves[0];
                wolf.setTarget(targets[0]);
                wolf.setOnGround(true);
                wolf.setAiDisabled(false);
                test.assertTrue(wolf.startAttack(Attack.LEAP),"Werewolf starts leap at phase "+phase);
            });
            test.runAtTick(start+15,()->test.assertTrue(targets[0].getHealth()==100,"Leap windup deals no damage"));
            test.runAtTick(start+45,()->{
                var target=targets[0];
                double expected=15*settings.damage(phase);
                test.assertTrue(Math.abs(100-target.getHealth()-expected)<.01,
                        "Werewolf leap phase "+phase+" damage "+(100-target.getHealth()));
                System.out.printf(java.util.Locale.ROOT,"WB_SPECIAL werewolf leap phase=%d contacts=1 damage=%.2f%n",
                        phase,100-target.getHealth());
                wolves[0].discard();
                target.discard();
            });
        }
        test.runAtTick(166,()->{
            world.setTimeOfDay(previousTime);
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT)
    public void fullMoonFavorsSpawnsAndLegacyHumanLoadsAsBeast(TestContext test) {
        var random = Random.create(15);
        int ordinaryMoon = 0;
        for (int i = 0; i < 90; i++) {
            test.assertTrue(WerewolfSpawns.admits(18000, 0, random), "Full moon admits an eligible trial");
            test.assertTrue(!WerewolfSpawns.admits(6000, 0, random), "Full moon does not bypass the night window");
            if (WerewolfSpawns.admits(18000, 4, random)) ordinaryMoon++;
        }
        test.assertTrue(ordinaryMoon > 10 && ordinaryMoon < 55, "Other moon phases admit roughly one third of trials");
        var wolf = wolf(test);
        var saved = new NbtCompound();
        wolf.saveNbt(saved);
        saved.remove("WerewolfHuman");
        saved.putBoolean("HumanForm", true);
        saved.putFloat("Health", 10);
        var copy = (WerewolfEntity) EntityType.loadEntityWithPassengers(saved, test.getWorld(), e -> e);
        test.assertTrue(copy != null && !copy.isHumanForm() && copy.getMaxHealth() == 120 && copy.getHealth() == 60,
                "Old human-form NBT migrates with half of beast HP and retains the same registered type");
        test.complete();
    }

    @GameTest(templateName = ARENA, batchId = COMBAT)
    public void trophyRemainsARareSinglePlayerKillDrop(TestContext test) {
        var world = test.getWorld();
        var player = player(test, 5, 5);
        int trophies = 0;
        for (int i = 0; i < 100; i++) {
            var wolf = wolf(test);
            wolf.setHealth(1);
            wolf.damage(world.getDamageSources().playerAttack(player), 40);
            var items = world.getEntitiesByClass(ItemEntity.class, wolf.getBoundingBox().expand(3), item -> true);
            long count = items.stream().filter(item -> item.getStack().isOf(ModItems.WEREWOLF_HEAD)).count();
            test.assertTrue(count <= 1, "Each wolf can drop at most one head");
            trophies += (int) count;
            wolf.discard();
            items.forEach(ItemEntity::discard);
        }
        test.assertTrue(trophies > 0 && trophies < 40, "The existing trophy is present in credited loot");
        player.discard();
        test.complete();
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 270)
    public void rageCanRetreatAndHealOnlyOnce(TestContext test) {
        floor(test);
        var wolf = wolf(test);
        var target = test.spawnEntity(EntityType.COW, 5, 2, 12);
        target.setAiDisabled(true);
        wolf.setTarget(target);
        wolf.setHealth(35);
        test.runAtTick(60, () -> {
            test.assertTrue(wolf.getAttack() == Attack.REGENERATE, "The single retreat opens active recovery");
        });
        test.runAtTick(112, () -> {
            test.assertTrue(wolf.getAttack() == Attack.REGENERATE && wolf.getHealth() == 44, "Exactly three 3 HP pulses before the phase ends");
            wolf.damage(test.getWorld().getDamageSources().generic(), 12);
            test.assertTrue(wolf.getAttack() != Attack.REGENERATE, "Damage interrupts active recovery");
        });
        test.runAtTick(242, () -> {
            test.assertTrue(wolf.isEnraged() && wolf.getAttack() == Attack.NONE
                    && wolf.getHealth() >= 32 && wolf.getHealth() <= 34, "No repeat howl or retreat after a second low-health crossing");
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT, tickLimit = 120)
    public void normalSignCastsCounterRealCombatDamage(TestContext test) {
        floor(test);
        var wolf = wolf(test);
        var hunter = player(test, 5, 7);
        var quen = com.witchersbestiary.signs.SignType.QUEN;
        var aard = com.witchersbestiary.signs.SignType.AARD;
        var state = SignManager.state(hunter);
        state.learn(quen);
        state.learn(aard);
        hunter.setYaw(180);
        test.runAtTick(65, () -> {
            wolf.setTarget(hunter);
            test.assertTrue(wolf.startAttack(Attack.REND), "Rend begins with a telegraph");
            hunter.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, wolf.getEyePos());
            state.select(aard);
            boolean cast = SignManager.cast(hunter, 1);
            test.assertTrue(cast && Stun.active(wolf), "Aard: cast="+cast+", hp="+wolf.getHealth()+", visible="+hunter.canSee(wolf)+", range="+hunter.distanceTo(wolf)+", cosine="+hunter.getRotationVec(1).dotProduct(wolf.getEyePos().subtract(hunter.getEyePos()).normalize()));
            state.select(quen);
            test.assertTrue(SignManager.cast(hunter, 2), "Real Quen cast succeeds");
        });
        test.runAtTick(90, () -> {
            var target = wolf(test);
            target.setTarget(hunter);
            test.assertTrue(target.startAttack(Attack.DOUBLE), "New wolf winds up the combo");
        });
        test.runAtTick(101, () -> test.assertTrue(hunter.getHealth() == 20, "Quen absorbs the first claw"));
        test.runAtTick(117, () -> {
            test.assertTrue(hunter.getHealth() < 20 && hunter.isAlive(), "The follow-up spends the remaining shield and can reach health");
            hunter.discard();
            test.complete();
        });
    }

    @GameTest(templateName = ARENA, batchId = COMBAT)
    public void taggedForestSpawnIncludesModdedBiomesWhenInstalled(TestContext test) {
        var biomes = test.getWorld().getRegistryManager().get(RegistryKeys.BIOME);
        var names = new java.util.ArrayList<>(java.util.List.of("minecraft:forest", "minecraft:taiga", "minecraft:dark_forest",
                "minecraft:birch_forest", "minecraft:old_growth_pine_taiga"));
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("biomesoplenty")) {
            names.addAll(java.util.List.of("biomesoplenty:woodland", "biomesoplenty:seasonal_forest",
                    "biomesoplenty:coniferous_forest", "biomesoplenty:redwood_forest"));
        }
        for (String id : names) {
            var biome = biomes.get(net.minecraft.util.Identifier.of(id));
            test.assertTrue(biome != null && biome.getSpawnSettings().getSpawnEntries(net.minecraft.entity.SpawnGroup.MONSTER)
                    .getEntries().stream().anyMatch(entry -> entry.type == ModEntities.WEREWOLF && entry.minGroupSize == 1
                            && entry.maxGroupSize == 1), "Solitary werewolf entry in " + id);
        }
        test.complete();
    }

    private static WerewolfEntity wolf(TestContext test) {
        var wolf = test.spawnEntity(ModEntities.WEREWOLF, 5, 2, 5);
        wolf.setAiDisabled(true);
        wolf.setPersistent();
        return wolf;
    }

    private static net.minecraft.server.network.ServerPlayerEntity player(TestContext test, int x, int z) {
        var player = UnicornTests.player(test);
        var pos = test.getAbsolutePos(new BlockPos(x, 2, z));
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        player.changeGameMode(GameMode.SURVIVAL);
        player.getHungerManager().setFoodLevel(10);
        return player;
    }

    private static void floor(TestContext test) {
        for (var pos : BlockPos.iterate(new BlockPos(1, 1, 1), new BlockPos(12, 1, 13))) {
            test.setBlockState(pos, Blocks.STONE);
            test.setBlockState(pos.up(), Blocks.AIR);
            test.setBlockState(pos.up(2), Blocks.AIR);
            test.setBlockState(pos.up(3), Blocks.AIR);
        }
    }
}
