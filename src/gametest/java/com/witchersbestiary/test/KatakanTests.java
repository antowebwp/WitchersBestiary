package com.witchersbestiary.test;

import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.KatakanEntity;
import com.witchersbestiary.registry.ModItems;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

public final class KatakanTests implements FabricGameTest {
    @GameTest(templateName="witchersbestiary:notice_board_arena", tickLimit=480)
    public void escapesRecoverOnceAndBatInterceptionKeepsTheBeast(TestContext c) {
        var bat = spawn(c, new BlockPos(4, 2, 4));
        float max = bat.getMaxHealth();
        float first = max * .50f;
        bat.setHealth(first);
        c.assertTrue(bat.beginBatForm() && bat.getMaxHealth()==8, "First escape changes the same entity to an 8 HP bat");
        bat.damage(c.getWorld().getDamageSources().generic(), 2);
        var nbt = new NbtCompound();
        bat.saveNbt(nbt);
        var reloaded = (KatakanEntity)EntityType.loadEntityWithPassengers(nbt,c.getWorld(),entity->entity);
        c.assertTrue(reloaded.getUuid().equals(bat.getUuid())&&reloaded.isBatForm()
                &&reloaded.getMaxHealth()==8&&reloaded.getHealth()==6&&Math.abs(reloaded.getStoredBeastHealth()-first)<.01,
                "A saved injured bat retains its UUID, current health, and stored beast health");
        c.runAtTick(105,()->{
            c.assertTrue(!bat.isBatForm()&&Math.abs(bat.getHealth()-first-max*.10f)<.01, "Only a completed escape restores 10% of the beast cap");
            bat.setHealth(max*.30f);
            c.assertTrue(!bat.beginBatForm(), "A return has a minimum lockout");
        });
        c.runAtTick(195,()->{
            c.assertTrue(bat.beginBatForm(), "Second threshold allows the second escape");
            var source=c.getWorld().getDamageSources().generic();
            bat.damage(source, 100);
            c.assertTrue(!bat.isBatForm()&&bat.isAlive()&&bat.getStunTicks()>0
                    &&Math.abs(bat.getHealth()-max*.30f)<.01, "Interception returns the stunned beast with zero healing");
        });
        c.runAtTick(285,()->{
            bat.setHealth(max*.16f);
            c.assertTrue(bat.beginBatForm(), "Third threshold allows the third escape");
        });
        c.runAtTick(475,()->{
            c.assertTrue(!bat.isBatForm()&&Math.abs(bat.getHealth()-max*.26f)<.01, "Third survival recovers exactly one increment");
            bat.setHealth(max*.05f);
            c.assertTrue(!bat.beginBatForm(), "An exhausted Katakan cannot escape a fourth time");
            c.assertTrue(c.getWorld().getEntitiesByClass(KatakanEntity.class,bat.getBoundingBox().expand(12),
                    entity->entity.getUuid().equals(bat.getUuid())).size()==1, "The single beast remains in the world");
            bat.discard();
            c.complete();
        });
    }

    @GameTest(templateName="witchersbestiary:notice_board_arena", tickLimit=120)
    public void closesDistanceAndAttacks(TestContext c) {
        arenaFloor(c);
        var katakan = spawn(c,new BlockPos(3,2,3));
        var cow = c.spawnEntity(EntityType.COW, new BlockPos(3,2,10));
        cow.setAiDisabled(true);
        katakan.setAiDisabled(false);
        katakan.setTarget(cow);
        c.runAtTick(28,()->c.assertTrue(katakan.squaredDistanceTo(cow)<20,"A rush or chase closes distance promptly"));
        c.runAtTick(72,()->{
            c.assertTrue(cow.getHealth()<cow.getMaxHealth()||!cow.isAlive(),"Katakan follows movement with a strike");
            c.complete();
        });
    }

    @GameTest(templateName="witchersbestiary:notice_board_arena", tickLimit=170)
    public void meleeDamagesOnlyOnAnimatedContacts(TestContext c) {
        arenaFloor(c);
        var beast=spawn(c,new BlockPos(4,2,4));
        var target=c.spawnEntity(EntityType.COW,new BlockPos(4,2,6));
        target.setAiDisabled(true);
        target.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        target.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(1);
        target.setHealth(100);
        beast.setTarget(target);
        String[] clips={"swipe","claws","bite","charge","swipe"};
        int[][] windows={{6,7},{7,8,18,19},{8,9},{8,13},{}};
        float[] totals={8,16,10,8,0};
        for(int i=0;i<clips.length;i++){
            int index=i;
            int start=10+i*27;
            var hits=new java.util.ArrayList<Integer>();
            c.runAtTick(start,()->{
                var spot=c.getAbsolutePos(new BlockPos(4,2,4));
                beast.refreshPositionAndAngles(spot.getX()+.5,spot.getY(),spot.getZ()+.5,0,0);
                target.refreshPositionAndAngles(spot.getX()+.5,spot.getY(),spot.getZ()+(index==3?5.12:2.23),0,0);
                target.setHealth(100);
                target.timeUntilRegen=0;
                c.assertTrue(beast.startAttack(clips[index]),"Can start "+clips[index]);
                if(index==3)beast.setAiDisabled(false);
            });
            float[] sampled={100};
            for(int offset=1;offset<=24;offset++){
                int age=offset;
                c.runAtTick(start+age,()->{
                    float hp=target.getHealth();
                    if(hp<sampled[0])hits.add(age);
                    sampled[0]=hp;
                    target.timeUntilRegen=0;
                    if(index==3&&age==17)beast.setAiDisabled(true);
                    if(index==4&&age==4)com.witchersbestiary.combat.Stun.apply(beast,12);
                });
            }
            c.runAtTick(start+25,()->{
                int[] expected=windows[index];
                c.assertTrue(hits.size()==expected.length/2&&Math.abs(100-target.getHealth()-totals[index])<.01,
                        clips[index]+" expected damage and hit count, got "+hits+" HP "+target.getHealth());
                for(int hit=0;hit<hits.size();hit++){
                    int observed=hits.get(hit);
                    c.assertTrue(observed>=expected[hit*2]&&observed<=expected[hit*2+1],
                            clips[index]+" contact tick "+observed+" outside the animation window");
                }
                if(index==clips.length-1)c.complete();
            });
        }
    }

    @GameTest(templateName="witchersbestiary:notice_board_arena", batchId="katakan-progressive-contacts", tickLimit=230)
    public void progressiveClawsAndChargeDealOneMultiplier(TestContext c) {
        arenaFloor(c);
        var world=c.getWorld();
        long previousTime=world.getTimeOfDay();
        var settings=com.witchersbestiary.config.ModConfig.progressive();
        int[] phases={0,5,20};
        for (int index=0;index<phases.length;index++) {
            int phase=phases[index];
            int start=1+index*70;
            c.runAtTick(start,()->world.setTimeOfDay(phase*settings.interval()*24000L+18000));
            checkProgressiveContact(c,start+10,phase,"claws",16,2);
            checkProgressiveContact(c,start+40,phase,"charge",8,1);
        }
        c.runAtTick(211,()->{
            world.setTimeOfDay(previousTime);
            c.complete();
        });
    }

    private static void checkProgressiveContact(TestContext c,int start,int phase,String attack,int base,int contacts) {
        var beasts=new KatakanEntity[1];
        var targets=new net.minecraft.entity.passive.CowEntity[1];
        boolean charge=attack.equals("charge");
        float[] last={100};
        int[] actualContacts={0};
        c.runAtTick(start,()->{
            var beast=beasts[0]=spawn(c,new BlockPos(4,2,4));
            var target=targets[0]=c.spawnEntity(EntityType.COW,new BlockPos(4,2,6));
            var spot=c.getAbsolutePos(new BlockPos(4,2,4));
            target.refreshPositionAndAngles(spot.getX()+.5,spot.getY(),spot.getZ()+(charge?5.12:2.23),0,0);
            target.setAiDisabled(true);
            target.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
            target.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(1);
            target.setHealth(100);
            beast.setTarget(target);
            c.assertTrue(com.witchersbestiary.combat.ProgressiveDifficulty.steps(beast)==phase,"Planned phase "+phase);
            c.assertTrue(beast.startAttack(attack),"Katakan starts "+attack);
            if (charge) beast.setAiDisabled(false);
        });
        for (int offset=1;offset<=23;offset++) {
            int age=offset;
            c.runAtTick(start+age,()->{
                var target=targets[0];
                float hp=target.getHealth();
                if (hp<last[0]) actualContacts[0]++;
                last[0]=hp;
                target.timeUntilRegen=0;
                if (charge&&age==17) beasts[0].setAiDisabled(true);
            });
        }
        c.runAtTick(start+24,()->{
            var target=targets[0];
            double expected=base*com.witchersbestiary.config.ModConfig.progressive().damage(phase);
            c.assertTrue(actualContacts[0]==contacts&&Math.abs(100-target.getHealth()-expected)<.01,
                    "Katakan "+attack+" phase "+phase+" contacts "+actualContacts[0]+" damage "+(100-target.getHealth()));
            System.out.printf(java.util.Locale.ROOT,"WB_SPECIAL katakan %s phase=%d contacts=%d damage=%.2f%n",
                    attack,phase,contacts,100-target.getHealth());
            beasts[0].discard();
            target.discard();
        });
    }

    @GameTest(templateName="witchersbestiary:notice_board_arena", tickLimit=140)
    public void healthThresholdTelegraphsThenCompletesTheSameFlight(TestContext c) {
        arenaFloor(c);
        var beast=spawn(c,new BlockPos(4,2,4));
        var target=c.spawnEntity(EntityType.COW,new BlockPos(4,2,8));
        target.setAiDisabled(true);
        double max=beast.getMaxHealth();
        c.runAtTick(9,()->{
            beast.setTarget(target);
            beast.setHealth((float)(max*.50));
        });
        c.runAtTick(13,()->c.assertTrue(!beast.isBatForm()
                &&beast.getCombatState()==com.witchersbestiary.combat.CombatState.SPECIAL_ABILITY,"A beast-form telegraph precedes departure"));
        c.runAtTick(14,()->beast.setAiDisabled(false));
        var takeoff=beast.getPos();
        c.runAtTick(35,()->{
            c.assertTrue(beast.isBatForm()&&beast.getHealth()==8,"The threshold commits an active same-entity 8 HP flight");
            c.assertTrue(beast.getPos().squaredDistanceTo(takeoff)>.10,"The bat leaves the point of transformation");
        });
        c.runAtTick(125,()->{
            c.assertTrue(!beast.isBatForm()&&Math.abs(beast.getHealth()-max*.60)<.01,
                    "A completed natural escape restores 10 percent and returns to beast form");
            c.assertTrue(beast.getTarget()==target&&beast.getCombatState()!=com.witchersbestiary.combat.CombatState.SPECIAL_ABILITY,
                    "After return the Katakan resumes combat with its target");
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void creditedBeastDeathRollsTheRealTrophyOnce(TestContext c) {
        var world = c.getWorld();
        var player = UnicornTests.player(c);
        var damage = world.getDamageSources().playerAttack(player);
        var spot = c.getAbsolutePos(new BlockPos(1,2,1));
        player.refreshPositionAndAngles(spot.getX()+.5,spot.getY(),spot.getZ()+.5,0,0);
        var box = new Box(spot).expand(4);
        boolean found = false;
        for(int i=0;i<96&&!found;i++){
            var beast=spawn(c,new BlockPos(1,2,1));
            c.assertTrue(ProceduralHunts.combat(beast)==null,"Ordinary spawn uses the ordinary trophy table");
            beast.setHealth(1);
            beast.damage(damage,40);
            c.assertTrue(!beast.isAlive(),"Credited damage killed the beast form");
            var drops=world.getEntitiesByClass(ItemEntity.class,box,item->item.getStack().isOf(ModItems.KATAKAN_HEAD));
            c.assertTrue(drops.size()<=1&&(drops.isEmpty()||drops.getFirst().getStack().getCount()==1),"At most one head from a real death");
            found=!drops.isEmpty();
            world.getEntitiesByClass(ItemEntity.class,box,item->true).forEach(ItemEntity::discard);
            beast.discard();
        }
        player.discard();
        c.assertTrue(found,"The actual Katakan death dropped the registered trophy");
        c.complete();
    }

    private static void arenaFloor(TestContext c) {
        for(int x=1;x<15;x++)for(int z=1;z<15;z++)
            c.setBlockState(new BlockPos(x,1,z),net.minecraft.block.Blocks.STONE);
    }

    private static KatakanEntity spawn(TestContext c,BlockPos relative) {
        var beast=ModEntities.KATAKAN.create(c.getWorld());
        var pos=c.getAbsolutePos(relative);
        beast.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        beast.setAiDisabled(true);
        beast.setPersistent();
        c.getWorld().spawnEntity(beast);
        return beast;
    }
}
