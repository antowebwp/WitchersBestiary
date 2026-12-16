package com.witchersbestiary.signs;

import com.witchersbestiary.alchemy.MoonDust;
import com.witchersbestiary.alchemy.WitcherBombItem;
import com.witchersbestiary.combat.CategorizedMonster;
import com.witchersbestiary.combat.ProgressiveDifficulty;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.config.ModConfig;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.NoonwraithEntity;
import com.witchersbestiary.entity.monster.WraithEntity;
import com.witchersbestiary.fist.FistRegistry;
import com.witchersbestiary.quest.QuestHardeningTests;
import com.witchersbestiary.registry.ModItems;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public final class CombatRegressionTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    private static ServerPlayerEntity player(TestContext c) {
        var p = QuestHardeningTests.player(c, UUID.randomUUID(), "CombatProbe", true);
        p.setNoGravity(true);
        var at = c.getAbsolutePos(new BlockPos(6, 2, 6));
        p.refreshPositionAndAngles(at.getX()+.5, at.getY(), at.getZ()+.5,0,0);
        c.getWorld().setBlockState(at.down(), Blocks.STONE.getDefaultState());
        return p;
    }

    private static void removePlayer(ServerPlayerEntity p) {
        QuestHardeningTests.track(p, false);
        p.discard();
    }

    private static <T extends MobEntity> T spawn(TestContext c, EntityType<T> type, Vec3d at) {
        var mob = type.create(c.getWorld());
        mob.refreshPositionAndAngles(at.x,at.y,at.z,180,0);
        c.assertTrue(c.getWorld().spawnEntity(mob), "Spawned " + type);
        return mob;
    }

    private static boolean materialized(NoonwraithEntity mob) {
        return mob instanceof WraithEntity wraith ? wraith.isMaterialized() : mob.isNoonwraithMaterialized();
    }

    @GameTest(templateName=ARENA, tickLimit=240)
    public void spectralSuppressionOverlapsAndExpires(TestContext c) {
        var p = player(c);
        List<NoonwraithEntity> specters = List.of(spawn(c, ModEntities.WRAITH,p.getPos().add(1,0,0)),
                spawn(c, ModEntities.NOONWRAITH,p.getPos().add(-1,0,0)));
        var melee = c.getWorld().getDamageSources().playerAttack(p);
        for (var mob : specters) {
            mob.setAiDisabled(true);
            c.assertTrue(!mob.damage(melee,2),"Incorporeality rejects melee");
            MoonDust.apply(mob);
            c.assertTrue(materialized(mob) && mob.damage(melee,2), "Dust opens melee outside Yrden");
        }
        c.runAtTick(60, () -> MoonDust.apply(specters.getFirst()));
        c.runAtTick(105, () -> {
            var state=SignManager.state(p);
            state.learn(SignType.YRDEN);
            state.select(SignType.YRDEN);
            c.assertTrue(SignManager.cast(p,1), "Cast Yrden over active Moon Dust");
        });
        c.runAtTick(128, () -> {
            c.assertTrue(specters.stream().allMatch(CombatRegressionTests::materialized), "Yrden supports both specters after original dust expires");
            specters.getFirst().setPosition(p.getPos().add(0,0,9));
        });
        c.runAtTick(155, () -> {
            var outside=specters.getFirst();
            outside.timeUntilRegen=0;
            c.assertTrue(materialized(outside)&&outside.damage(melee,2),"Refreshed dust sustains melee after leaving Yrden");
            specters.getLast().setPosition(p.getPos().add(0,0,10));
        });
        c.runAtTick(201, () -> {
            for (var mob : specters) {
                mob.timeUntilRegen=0;
                c.assertTrue(!materialized(mob)&&!mob.damage(melee,2),"Both effects expired");
                mob.discard();
            }
            removePlayer(p);
            c.complete();
        });
    }

    @GameTest(templateName=ARENA, tickLimit=90)
    public void samumSelfFriendlyRulesAndMobSight(TestContext c) {
        var p = player(c);
        var world = c.getWorld();
        var zombie=spawn(c,EntityType.ZOMBIE,p.getPos().add(1,0,0));
        var foglet=spawn(c,ModEntities.FOGLET,p.getPos().add(-1,0,0));
        var victim=spawn(c,EntityType.COW,p.getPos().add(0,0,6));
        for (var mob : List.of(zombie,foglet,victim)) mob.setAiDisabled(true);
        var feet=p.getBlockPos();
        for (var at : BlockPos.iterate(feet.add(-2,0,-1),feet.add(2,3,7))) world.setBlockState(at,Blocks.AIR.getDefaultState());
        for (var mob : List.of(zombie,foglet,victim)) mob.setNoGravity(true);
        zombie.equipStack(net.minecraft.entity.EquipmentSlot.HEAD,net.minecraft.item.Items.CARVED_PUMPKIN.getDefaultStack());
        var bomb=(WitcherBombItem)ModItems.BOMBS.get(2);
        bomb.detonate(world,p,p.getPos().add(0,.15,0));
        c.assertTrue(p.hasStatusEffect(StatusEffects.BLINDNESS),"Owner gets vanilla blindness");
        for (var mob : List.of(zombie,foglet)) {
            c.assertTrue(!mob.canSee(victim),"Samum prevents sight at range");
            c.assertTrue(!victim.damage(world.getDamageSources().mobAttack(mob),2),"Samum prevents custom attack damage at range");
        }
        p.removeStatusEffect(StatusEffects.BLINDNESS);
        bomb.detonate(world,p,p.getPos().add(0,.2,12));
        c.assertTrue(!p.hasStatusEffect(StatusEffects.BLINDNESS),"Owner outside blast stays clear");
        var server=world.getServer();
        var peer=QuestHardeningTests.player(c,UUID.randomUUID(),"PvPProbe",false);
        peer.setPosition(p.getPos().add(0,0,1.5));
        world.onPlayerConnected(peer);
        boolean pvp=server.isPvpEnabled();
        try {
            server.setPvpEnabled(false);
            bomb.detonate(world,p,p.getPos().add(0,.15,0));
            c.assertTrue(!peer.hasStatusEffect(StatusEffects.BLINDNESS),"Samum respects disabled PvP");
            server.setPvpEnabled(true);
            bomb.detonate(world,p,p.getPos().add(0,.15,0));
            c.assertTrue(peer.hasStatusEffect(StatusEffects.BLINDNESS),"Legal PvP receives the blind");
        } finally {
            server.setPvpEnabled(pvp);
            peer.discard();
        }
        c.runAtTick(67, () -> {
            c.assertTrue(zombie.canSee(victim) && victim.damage(world.getDamageSources().mobAttack(zombie),2),
                    "Sight and attack recover after blindness");
            for (var mob : List.of(zombie,foglet,victim)) mob.discard();
            removePlayer(p);
            c.complete();
        });
    }

    @GameTest(templateName=ARENA, tickLimit=45)
    public void aardUnlockedSpecialStunsAndPreservesImpulse(TestContext c) {
        var p=player(c);
        var world=c.getWorld();
        var feet=p.getBlockPos();
        for (var at : BlockPos.iterate(feet.add(-1,-1,0),feet.add(1,3,7))) {
            world.setBlockState(at,at.getY()<feet.getY()?Blocks.STONE.getDefaultState():Blocks.AIR.getDefaultState());
        }
        var target=spawn(c,EntityType.ZOMBIE,p.getPos().add(0,0,3));
        target.setPersistent();
        target.equipStack(net.minecraft.entity.EquipmentSlot.HEAD,net.minecraft.item.Items.CARVED_PUMPKIN.getDefaultStack());
        var state=SignManager.state(p);
        state.learn(SignType.AARD);
        state.select(SignType.AARD);
        state.assign(SignType.AARD,0,SignTechniques.REFORGED);
        c.assertTrue(SignManager.cast(p,1)&&!Stun.active(target)&&target.getVelocity().lengthSquared()>0,
                "Locked special falls back to base impulse");
        target.timeUntilRegen=0;
        for (int i=0;i<80;i++) state.tick();
        unlockSpecial(c,p,state);
        c.assertTrue(SignManager.cast(p,2)&&Stun.active(target),"Assigned special stuns after hit");
        c.assertTrue(!target.tryAttack(p)&&target.getVelocity().lengthSquared()>0,"Attack denied while impulse remains");
        var initial=target.getPos();
        c.runAtTick(4,()->c.assertTrue(target.isAlive() && Stun.active(target)
                        && target.getPos().subtract(initial).horizontalLength()>.1 && !target.tryAttack(p),
                "Impulse moves the stunned mob from " + initial + " to " + target.getPos()
                        + ", alive=" + target.isAlive()));
        c.runAtTick(22,()->{
            c.assertTrue(!Stun.active(target)&&target.tryAttack(p),"Mob can attack again after stun");
            target.discard();
            removePlayer(p);
            c.complete();
        });
    }

    @GameTest(templateName=ARENA)
    public void aardRespectsLargeTargetsAndRemasteredControllers(TestContext c) {
        var p=player(c);
        var state=SignManager.state(p);
        state.learn(SignType.AARD);
        state.select(SignType.AARD);
        unlockSpecial(c,p,state);
        state.assign(SignType.AARD,0,SignTechniques.REFORGED);
        long request=0;
        for (var type : List.of(ModEntities.WEREWOLF,ModEntities.KATAKAN,ModEntities.NOONWRAITH,
                ModEntities.WRAITH,ModEntities.FOGLET,FistRegistry.ROCK_TROLL,ModEntities.HIGHER_VAMPIRE,EntityType.WITHER)) {
            var mob=spawn(c,type,p.getPos().add(0,0,3));
            mob.setTarget(p);
            boolean resistant=type==FistRegistry.ROCK_TROLL||type==ModEntities.HIGHER_VAMPIRE||type==EntityType.WITHER;
            c.assertTrue(SignManager.cast(p,++request)&&Stun.active(mob)!=resistant,"Control policy for "+type);
            if (!resistant) c.assertTrue(!mob.tryAttack(p),"Melee blocked during stun for "+type);
            mob.discard();
            for (int i=0;i<300;i++) state.tick();
        }
        removePlayer(p);
        c.complete();
    }

    private static void unlockSpecial(TestContext c,ServerPlayerEntity p,SignPlayerState state) {
        if (SignProgression.INSTALLED) {
            var category=net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("witchersbestiary","mastery_of_signs")).orElseThrow();
            category.unlock(p);
            category.getSkill("aard_technique").orElseThrow().unlock(p);
            c.assertTrue(SignProgression.unlocked(p,"aard_technique"),"Registered mastery node unlocks on server");
        } else {
            state.award(200);
            for (var upgrade : SignPlayerState.Upgrade.values()) state.upgrade(SignType.AARD,upgrade);
            c.assertTrue(state.unlock(SignType.AARD,2),"Built-in mastery unlocks reforged form");
        }
    }

    @GameTest(templateName=ARENA)
    public void registrySpawnHealthAndOutgoingDamageAcrossCalendar(TestContext c) {
        var world=c.getWorld();
        long old=world.getTime();
        var settings=ModConfig.progressive();
        var at=Vec3d.ofBottomCenter(c.getAbsolutePos(new BlockPos(6,2,6)));
        try {
            for (int phase : new int[]{0,5,20}) {
                ((net.minecraft.world.level.ServerWorldProperties)world.getLevelProperties()).setTime(phase*settings.interval()*24000L+18000);
                for (var type : Registries.ENTITY_TYPE) {
                    var id=Registries.ENTITY_TYPE.getId(type);
                    if (!id.getNamespace().equals("witchersbestiary")) continue;
                    if (!(type.create(world) instanceof MobEntity mob)
                            || !(mob instanceof CategorizedMonster) && type!=FistRegistry.ROCK_TROLL
                            && type!=ModEntities.LESHEN_WOLF) continue;
                    var damageAttribute=mob.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
                    double baseAttack=damageAttribute==null?0:damageAttribute.getBaseValue();
                    double baseHealth=mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue();
                    boolean eligible=ProgressiveDifficulty.eligible(mob);
                    if(type==FistRegistry.ROCK_TROLL)c.assertTrue(eligible,"Wild troll must participate independently of monster interface");
                    double max=eligible?settings.health(baseHealth,phase,settings.elites().contains(id.toString())):baseHealth;
                    mob.setPosition(at);
                    c.assertTrue(world.spawnEntity(mob),"Raw spawn " + id);
                    var attack=world.getDamageSources().mobAttack(mob);
                    double effectiveAttack=ProgressiveDifficulty.damage(attack,(float)baseAttack);
                    double bypass=1-ProgressiveDifficulty.armor(attack,20)/20.0;
                    c.assertTrue(Math.abs(max-mob.getMaxHealth())<.01 && mob.getHealth()==mob.getMaxHealth(),
                            "Raw spawn HP " + id + " phase " + phase + " actual " + mob.getHealth()+"/"+mob.getMaxHealth());
                    c.assertTrue(Math.abs(effectiveAttack-baseAttack*settings.damage(eligible?phase:0))<.01,
                            "One outgoing damage multiplier for " + id);
                    c.assertTrue(Math.abs(bypass-settings.bypass(eligible?phase:0))<.001,
                            "Armor bypass for " + id);
                    var victim=EntityType.COW.create(world);
                    float incoming=mob instanceof CategorizedMonster ? ModConfig.damage(2) : 2;
                    float before=victim.getHealth();
                    c.assertTrue(victim.damage(attack,2) && Math.abs(before-victim.getHealth()-incoming*settings.damage(eligible?phase:0))<.01,
                            "Actual health loss from a fixed-base attack for " + id);
                    System.out.printf(java.util.Locale.ROOT,
                            "WB_COMBAT %s phase=%d eligible=%s baseHP=%.2f maxHP=%.2f HP=%.2f baseAtk=%.2f effectiveAtk=%.2f bypass=%.2f%n",
                            id,phase,eligible,baseHealth,mob.getMaxHealth(),mob.getHealth(),baseAttack,effectiveAttack,bypass);
                    mob.discard();
                }
            }
            var wounded=ModEntities.GHOUL.create(world);
            wounded.initialize(world,world.getLocalDifficulty(BlockPos.ofFloored(at)),SpawnReason.NATURAL,null);
            c.assertTrue(wounded.getHealth()==wounded.getMaxHealth()&&wounded.getMaxHealth()>40,"Natural initialization fills advanced maximum");
            wounded.setHealth(7);
            var nbt=new NbtCompound();
            wounded.saveNbt(nbt);
            var loaded=EntityType.loadEntityWithPassengers(nbt,world, entity->entity);
            loaded.setPosition(at);
            c.assertTrue(world.spawnEntity(loaded)&&((MobEntity)loaded).getHealth()==7,"Entity load preserves saved damage");
            loaded.discard();
        } finally {
            ((net.minecraft.world.level.ServerWorldProperties)world.getLevelProperties()).setTime(old);
        }
        c.complete();
    }
}
