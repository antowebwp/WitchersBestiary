package com.witchersbestiary.test;
import com.witchersbestiary.merchant.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.*;
import net.minecraft.nbt.NbtCompound;
import java.util.*;
public final class MerchantAssortmentTests implements FabricGameTest {
 @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
 public void herbalistStocksDimeritium(TestContext c) {
  var merchant = ArcaneMerchants.TYPE.create(c.getWorld());
  var old = new NbtCompound();
  old.putByte("MerchantOutfit", (byte)ArcaneMerchant.Outfit.HERBALIST.ordinal());
  merchant.readCustomDataFromNbt(old);
  var offers = merchant.offers();
  c.assertTrue(offers.stream().anyMatch(o -> o.id.equals("witchersbestiary:dimeritium_ingot")
          && o.price == 45 && o.stock == 2), "Limited dimeritium ingots");
  c.assertTrue(offers.stream().anyMatch(o -> o.id.equals("witchersbestiary:dimeritium_dust")
          && o.price == 12 && o.stock == 6), "Limited dimeritium dust");
  c.assertTrue(offers.stream().anyMatch(o -> o.id.equals("witchersbestiary:dimeritium_bomb")
          && o.price == 38 && o.stock == 2), "Limited ready bombs");
  merchant.discard();
  c.complete();
 }
 @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
 public void newWanderingAssortment(TestContext c){
  var swords=Set.of("witchersbestiary:steel_hunter_sword","witchersbestiary:silver_witcher_sword","witchersbestiary:grave_blade");
  var seen=new HashSet<String>();int armed=0;var seeds=new Random(21021);
  for(int i=0;i<64;i++){
   var e=ArcaneMerchants.TYPE.create(c.getWorld());e.setUuid(new UUID(1,seeds.nextLong()));var offers=e.offers();
   for(var id:List.of("minecraft:bread","minecraft:cooked_beef","minecraft:cooked_porkchop","minecraft:golden_carrot","witchersbestiary:griffin_feather","witchersbestiary:gravebound_steel_fragment"))c.assertTrue(offers.stream().anyMatch(o->o.id.equals(id)&&o.stock>0&&o.price>0),"New food/material registered: "+id);
   var weapons=offers.stream().filter(o->swords.contains(o.id)).toList();c.assertTrue(weapons.size()<=1,"At most one rare sword");
   for(var o:weapons){armed++;seen.add(o.id);c.assertTrue(o.price>=2500&&o.price<=7000&&o.stock==1,"Expensive registered sword with limited stock");o.stock=0;}
   var n=new NbtCompound();e.writeCustomDataToNbt(n);var copy=ArcaneMerchants.TYPE.create(c.getWorld());copy.readCustomDataFromNbt(n);
   c.assertTrue(copy.offers().stream().map(o->o.id+":"+o.price+":"+o.stock).toList().equals(offers.stream().map(o->o.id+":"+o.price+":"+o.stock).toList()),"New stock persists including sold sword");
   e.village("assortment",e.getBlockPos());c.assertTrue(e.offers().stream().anyMatch(o->o.id.equals("minecraft:glass_bottle")),"Village essentials remain available");e.discard();copy.discard();
  }
  c.assertTrue(armed>0&&armed<64&&seen.size()==3,"Rare selection covers all three existing swords");c.complete();
 }
 @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
 public void villageRotationSurvivesReload(TestContext context) {
  var world = context.getWorld();
  var merchant = ArcaneMerchants.TYPE.create(world);
  merchant.village("rotation-fixture", context.getAbsolutePos(net.minecraft.util.math.BlockPos.ORIGIN));
  merchant.offers().getFirst().stock = 1;
  var before = merchant.offers().stream().map(o -> o.id).collect(java.util.stream.Collectors.toSet());
  var data = new NbtCompound();
  merchant.writeCustomDataToNbt(data);
  context.assertTrue(data.getLong("MerchantRotation") == world.getTime() + 72000, "Three day deadline");
  var loaded = ArcaneMerchants.TYPE.create(world);
  loaded.readCustomDataFromNbt(data);
  loaded.tick();
  context.assertTrue(loaded.offers().getFirst().stock == 1, "Reload retains stock before deadline");
  data.putLong("MerchantRotation", world.getTime());
  loaded.readCustomDataFromNbt(data);
  loaded.tick();
  var rotated = loaded.offers().stream().map(o -> o.id).collect(java.util.stream.Collectors.toSet());
  context.assertTrue(!before.equals(rotated), "Due rotation changes item selection");
  loaded.tick();
  context.assertTrue(rotated.equals(loaded.offers().stream().map(o -> o.id)
          .collect(java.util.stream.Collectors.toSet())), "Rotation happens only once");
  merchant.discard();
  loaded.discard();
  context.complete();
 }

 @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
 public void registeredAlchemyIsReachableAndTwoSlotsStayDistinct(TestContext c){
  var seeds=new Random(23518);
  var counts=new TreeMap<String,Integer>();
  for(int i=0;i<768;i++){
   var merchant=ArcaneMerchants.TYPE.create(c.getWorld());
   merchant.setUuid(new UUID(seeds.nextLong(),seeds.nextLong()));
   var offers=merchant.offers();
   var alchemy=offers.stream().filter(o->com.witchersbestiary.workshop.AlchemyRecipes.consumable(o.result)).toList();
   c.assertTrue(alchemy.size()==2&&alchemy.getFirst().result.getItem() instanceof com.witchersbestiary.alchemy.WeaponOilItem
      &&!(alchemy.getLast().result.getItem() instanceof com.witchersbestiary.alchemy.WeaponOilItem),"One oil and one elixir");
   var ids=offers.stream().map(o->o.id).toList();
   c.assertTrue(new HashSet<>(ids).size()==ids.size()&&offers.equals(merchant.offers()),"Distinct offers and stable read");
   for(var offer:alchemy)counts.merge(offer.id,1,Integer::sum);
   if(i<3)System.out.println("23B5 merchant stock "+alchemy.stream().map(o->o.id+" @ "+o.price).toList());
   merchant.discard();
  }
  var registry=net.minecraft.registry.Registries.ITEM;
  var eligible=registry.getIds().stream().filter(id->id.getNamespace().equals("witchersbestiary"))
      .filter(id->com.witchersbestiary.workshop.AlchemyRecipes.consumable(new net.minecraft.item.ItemStack(registry.get(id)))).toList();
  c.assertTrue(eligible.size()==14&&eligible.stream().allMatch(id->counts.getOrDefault(id.toString(),0)>15),
      "Every registered oil or elixir appears repeatedly: "+counts);
  c.assertTrue(counts.values().stream().allMatch(n->n<250),"No alchemy item dominates its slot: "+counts);
  System.out.println("23B5 alchemy rotations "+counts);
  c.complete();
 }
}
