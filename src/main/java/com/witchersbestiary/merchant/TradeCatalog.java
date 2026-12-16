package com.witchersbestiary.merchant;

import com.google.gson.*;
import java.util.*;
import net.minecraft.item.*;
import net.minecraft.registry.*;
import net.minecraft.registry.tag.EnchantmentTags;
import net.minecraft.enchantment.EnchantmentLevelEntry;
import net.minecraft.util.Identifier;
import com.witchersbestiary.WitchersBestiary;

final class TradeCatalog {
 record Entry(String id,String category,int price,int buyback,boolean rare,int weight,int min,int max,int limit,
              String merchant,boolean sell,boolean buy,int minDay){}
 record Candidate(Entry entry, ItemStack stack,double rank){}
 static final List<Entry> items=new ArrayList<>();
 static int[] village={250,750,35,27}, wandering={800,2500,55,42};
 static long rotation=72000;
 static int[] settings(JsonObject json,String key,int[] fallback){
  int[] a=new Gson().fromJson(json.get(key),int[].class);
  return a!=null&&a.length==4&&a[0]>=0&&a[1]>=a[0]&&a[1]<=10000000&&a[2]>0&&a[2]<=80&&a[3]>0&&a[3]<=80?a:fallback;
 }
 static {
  var gson=new Gson();
  try(var stream=TradeCatalog.class.getResourceAsStream("/merchants.json")){
   var path=net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("wb-merchants.json");
   var json=JsonParser.parseString(java.nio.file.Files.exists(path)?java.nio.file.Files.readString(path):new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
   village=settings(json,"village",village);
   wandering=settings(json,"wandering",wandering);
   rotation=Math.clamp(json.get("rotation").getAsLong(),1200,24000000);
   var ids=new HashSet<String>();
   for(var row:json.getAsJsonArray("items"))try{
    var e=gson.fromJson(row,Entry.class);
    var item=Registries.ITEM.get(Identifier.of(e.id));
    if(item==Items.AIR||item==Items.ENCHANTED_BOOK||e.price<2||e.price>1000000||e.buyback<=0||e.buyback>=e.price||
       e.weight<1||e.min<1||e.max<e.min||e.max>64||e.limit<1||e.limit>64||e.category==null||
       !Set.of("both","village","wandering").contains(e.merchant)||!ids.add(e.id))throw new IllegalArgumentException();
    items.add(e);
   }catch(Exception bad){WitchersBestiary.LOGGER.warn("Invalid merchant entry: {}",row);}
  }catch(Exception ex){WitchersBestiary.LOGGER.error("Cannot load merchant catalog",ex);}
 }
 static boolean isTemplate(Candidate c){return c.entry.id.endsWith("_template");}
 static void populate(ArcaneMerchant npc,List<ArcaneMerchant.Offer> offers){
  boolean far=npc.mode()==ArcaneMerchant.Mode.WANDERING;
  var config=far?wandering:village;
  var rng=npc.getRandom();
  npc.capital=config[0]+rng.nextInt(config[1]-config[0]+1);
  for(boolean payout:new boolean[]{false,true}){
   var pool=new ArrayList<Candidate>();
   for(var e:items){
    if(!e.merchant.equals("both")&&!e.merchant.equals(far?"wandering":"village")||npc.getWorld().getTime()/24000<e.minDay)continue;
    var item=Registries.ITEM.get(Identifier.of(e.id));
    if(payout?!e.buy:!e.sell||item instanceof ArmorItem&&e.id.startsWith("witchersbestiary:"))continue;
    double weight=e.weight*(e.rare&&!far?.16:1)*(far&&e.id.startsWith("witchersbestiary:")?2:1);
    pool.add(new Candidate(e,new ItemStack(item),-Math.log(1-rng.nextDouble())/weight));
   }
   npc.getRegistryManager().get(RegistryKeys.ENCHANTMENT).streamEntries().forEach(ref->{
    String ns=ref.registryKey().getValue().getNamespace();
    boolean custom=ns.equals("witchersbestiary");
    if(!custom&&(!ns.equals("minecraft")||!ref.isIn(EnchantmentTags.TRADEABLE)))return;
    var ench=ref.value();
    int weight=ench.getWeight();
    for(int level=ench.getMinLevel();level<=Math.min(255,ench.getMaxLevel());level++){
     boolean rare=weight<=2||level==ench.getMaxLevel()||ref.isIn(EnchantmentTags.TREASURE);
     int price=(custom?95:38)+(12-Math.min(10,weight))*7+level*level*(custom?32:14)+(rare?75:0);
     var e=new Entry(ref.getIdAsString(),custom?"custom":"book",price,price*2/5,rare,weight,1,1,1,"both",true,true,0);
     double chance=(custom?5:1)*(rare?(far?2:.06):1)*Math.sqrt(weight);
     pool.add(new Candidate(e,EnchantedBookItem.forEnchantment(new EnchantmentLevelEntry(ref,level)),-Math.log(1-rng.nextDouble())/chance));
    }
   });
   pool.sort(Comparator.comparingDouble(Candidate::rank));
   int count=config[payout?3:2];
   var groups=new ArrayList<>(List.of("custom","book","resource","loot","alchemy","upgrade","heraldry","misc","resource","loot","alchemy"));
   if(far)groups.addAll(List.of("custom","custom","weapon","upgrade","rare","book","heraldry","weapon"));
   if(payout)groups.addAll(List.of("armor","weapon","loot","loot"));
   var totals=new HashMap<String,Integer>();
   for(int i=0;i<count&&!pool.isEmpty();i++){
    String group=i<groups.size()?groups.get(i):"";
    if(far&&i==0)pool.sort(Comparator.comparing((Candidate c)->!c.entry.rare).thenComparingDouble(Candidate::rank));
    if(far&&i==1)pool.sort(Comparator.comparingDouble(Candidate::rank));
    var choice=pool.stream().filter(c->c.entry.category.equals(group)&&(!group.equals("upgrade")||!far||(isTemplate(c)==(totals.getOrDefault("upgrade",0)==0)))).findFirst().orElseGet(()->pool.stream()
      .filter(c->totals.getOrDefault(c.entry.category,0)<Math.max(4,count/4)).findFirst().orElse(pool.getFirst()));
    pool.remove(choice);
    var e=choice.entry;
    totals.merge(e.category,1,Integer::sum);
    String category=e.category.equals("custom")?"book":e.category;
    offers.add(new ArcaneMerchant.Offer(UUID.randomUUID().toString(),choice.stack,payout?e.buyback:e.price,
      payout?e.limit:e.min+rng.nextInt(e.max-e.min+1),payout,category));
   }
  }
 }
}
