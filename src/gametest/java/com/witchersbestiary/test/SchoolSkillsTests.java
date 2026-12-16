package com.witchersbestiary.test;
import com.witchersbestiary.signs.*;
import net.minecraft.test.*;
import net.minecraft.util.Identifier;
import net.minecraft.server.network.ServerPlayerEntity;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;

public class SchoolSkillsTests implements FabricGameTest {
 @GameTest(templateName="witchersbestiary:village_board_arena")
 public void quantitativeBranches(TestContext c) throws Exception {
  if(!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("puffish_skills")){c.complete();return;}
  var range=SignManager.class.getDeclaredMethod("range",ServerPlayerEntity.class,SignType.class);
  var radius=SignManager.class.getDeclaredMethod("trapRadius",ServerPlayerEntity.class,int.class);
  var calm=SignManager.class.getDeclaredField("CALM");
  range.setAccessible(true);radius.setAccessible(true);calm.setAccessible(true);
  var tree=net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
  for(var sign:new SignType[]{SignType.QUEN,SignType.YRDEN,SignType.AARD,SignType.AXII}){
   double previous=0;
   for(boolean asc:new boolean[]{false,true}){
    var p=SignFormsTests.player(c);
    SignManager.state(p).learn(sign);SignManager.state(p).select(sign);tree.unlock(p);
    if(asc){
     var prefix=sign.name().toLowerCase(java.util.Locale.ROOT)+"_";
     for(var key:new String[]{"range","effect","power","reach","duration"})
      tree.getSkill(prefix+key+"_asc").ifPresent(skill->skill.unlock(p));
    }
    var foe=new SignTests().target(c,p);
    foe.setAiDisabled(false);
    c.getWorld().setBlockState(p.getBlockPos().down(),net.minecraft.block.Blocks.STONE.getDefaultState());
    c.assertTrue(SignManager.cast(p,1,0),"cast "+sign);
    double metric=switch(sign){
     case QUEN -> 100-SignManager.protect(p,c.getWorld().getDamageSources().mobAttack(foe),100);
     case AARD -> foe.getVelocity().horizontalLength();
     case YRDEN -> (double)radius.invoke(null,p,0);
     case AXII -> (Long)((java.util.Map<?,?>)calm.get(null)).get(foe.getUuid())-c.getWorld().getTime();
     default -> throw new AssertionError();
    };
    System.out.println("WS04 "+sign+" asc="+asc+" metric="+metric+" range="+range.invoke(null,p,sign));
    c.assertTrue(metric>previous,"increase "+sign);
    previous=metric;foe.discard();p.discard();
   }
  }
  c.complete();
 }
 @GameTest(templateName="witchersbestiary:village_board_arena")
 public void igniAscension(TestContext c){
  if(!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("puffish_skills")){c.complete();return;}
  float previous=0;
  for(int stage=0;stage<3;stage++){
   var p=SignFormsTests.player(c);
   var state=SignManager.state(p);
   state.learn(SignType.IGNI);state.select(SignType.IGNI);
   var tree=net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
   tree.unlock(p);
   if(stage>0)for(String key:new String[]{"igni_power","igni_power_asc","igni_cost_asc"})
    tree.getSkill(key).orElseThrow().unlock(p);
   if(stage==2)for(String part:new String[]{"helmet","chestplate","leggings","boots"}){
    var armor=(net.minecraft.item.ArmorItem)net.minecraft.registry.Registries.ITEM.get(Identifier.of("witchersbestiary:griffin_"+part));
    p.equipStack(armor.getSlotType(),armor.getDefaultStack());
   }
   var target=new SignTests().target(c,p);
   float before=target.getHealth();
   c.assertTrue(SignManager.cast(p,1,0),"Igni cast");
   float loss=before-target.getHealth();
   System.out.println("WS04 Igni stage="+stage+" HP="+loss+" cost="+(100-state.concentration()));
   c.assertTrue(loss>previous,"Igni damage increases");
   previous=loss;
   target.discard();p.discard();
  }
  c.complete();
 }
 @GameTest(templateName="witchersbestiary:village_board_arena")
 public void burst(TestContext c) throws Exception {
  if(!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("puffish_skills")){c.complete();return;}
  for(boolean expire:new boolean[]{true,false}){
   var p=SignFormsTests.player(c);
   var schools=net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("witchersbestiary:witcher_schools")).orElseThrow();
   schools.unlock(p);
   c.assertTrue(schools.streamSkills().count()==120,"120 skill nodes registered");
   var skill=schools.getSkill("cat_track1_1").orElseThrow();
   skill.unlock(p);
   com.witchersbestiary.equipment.armory.SchoolMastery.updateAttributes(p);
   var attr=p.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MOVEMENT_SPEED);
   double speed=attr.getValue();
   com.witchersbestiary.equipment.armory.SchoolMastery.updateAttributes(p);
   c.assertTrue(attr.getValue()==speed && speed>attr.getBaseValue(),"Movement node applies once");
   schools.resetSkills(p);
   com.witchersbestiary.equipment.armory.SchoolMastery.updateAttributes(p);
   c.assertTrue(attr.getValue()==attr.getBaseValue(),"Reset removes the modifier");
   SchoolSkills.contract(p,"sample");SchoolSkills.contract(p,"sample");
   c.assertTrue(schools.getPointsTotal(p)==1,"single award");
   schools.getSkill("bear_1").orElseThrow().unlock(p);
   c.assertTrue(SchoolSkills.has(p,"bear_1") && schools.getSpentPoints(p)==1,"school API");
   c.assertTrue(Math.abs(com.witchersbestiary.equipment.armory.SchoolArmor.quenCapacity(p,12)-13.8)<.001,"independent of armor");
   schools.resetSkills(p);
   c.assertTrue(!SchoolSkills.has(p,"bear_1")&&schools.getPointsLeft(p)==1,"refund");
   var state=SignManager.state(p);
   state.learn(SignType.QUEN);state.select(SignType.QUEN);
   var tree=net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
   tree.unlock(p);
   tree.getSkill("quen_technique_1").orElseThrow().unlock(p);
   var foe=new SignTests().target(c,p);
   var hit=c.getWorld().getDamageSources().mobAttack(foe);
   c.assertTrue(SignManager.cast(p,1,0),"tap");
   if(expire){
    var get=SignManager.class.getDeclaredMethod("runtime",ServerPlayerEntity.class);
    get.setAccessible(true);
    var runtime=get.invoke(null,p);
    var tick=SignManager.class.getDeclaredMethod("tickShield",ServerPlayerEntity.class,runtime.getClass());
    tick.setAccessible(true);
    for(int i=0;i<240;i++)tick.invoke(null,p,runtime);
    c.assertTrue(foe.getHealth()==20 && SignManager.protect(p,hit,5)==5,"silent expiry");
   }else{
    c.assertTrue(SignManager.protect(p,hit,1)==0 && foe.getHealth()==20,"survive small hit");
    c.assertTrue(SignManager.protect(p,hit,100)<100 && foe.getHealth()<20,"passive burst");
    c.assertTrue(SignManager.protect(p,hit,5)==5,"consumed");
   }
   foe.discard();p.discard();
  }
  c.complete();
 }
}
