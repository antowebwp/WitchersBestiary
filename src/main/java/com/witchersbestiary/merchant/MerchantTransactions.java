package com.witchersbestiary.merchant;
import com.witchersbestiary.economy.*;
import com.witchersbestiary.economy.Currency;
import net.minecraft.item.*;
import net.minecraft.server.network.ServerPlayerEntity;
import java.util.*;

/** Exact copied-inventory payment. No dropped output and no partial debit on rejection. */
public final class MerchantTransactions {
 public static long balance(ServerPlayerEntity p){long total=0;for(int i=0;i<37;i++){var s=i<36?p.getInventory().main.get(i):p.getOffHandStack();long n=s.isOf(Currency.CROWN)?s.getCount():s.isOf(Currency.WALLET)?WalletTransactions.balance(s):0;total=total>Long.MAX_VALUE-n?Long.MAX_VALUE:total+n;}return total;}

 static boolean matches(ItemStack stack,ArcaneMerchant.Offer offer){
  if(stack.isEmpty()||!stack.isOf(offer.result.getItem()))return false;
  if(stack.isOf(Items.ENCHANTED_BOOK))return ItemStack.areItemsAndComponentsEqual(stack,offer.result);
  return true;
 }
 static long quote(ItemStack stack,ArcaneMerchant.Offer offer){
  if(!stack.isDamageable())return offer.price;
  long bonus=0;
  var enchants=stack.getEnchantments();
  for(var ref:enchants.getEnchantments()){
   int level=enchants.getLevel(ref);
   if(level>0&&level<=ref.value().getMaxLevel()&&ref.value().isSupportedItem(stack))bonus+=level*12L;
  }
  return Math.max(1,(offer.price+Math.min(offer.price/2,bonus))*Math.clamp(stack.getMaxDamage()-stack.getDamage(),0,stack.getMaxDamage())/stack.getMaxDamage());
 }
 static ItemStack first(ServerPlayerEntity p,ArcaneMerchant.Offer offer){
  if(offer.payout)for(var stack:p.getInventory().main)if(matches(stack,offer))return stack;
  return ItemStack.EMPTY;
 }
 public static boolean buy(ServerPlayerEntity p,ArcaneMerchant merchant,String offerId){return purchase(p,merchant,offerId).equals("bought");}
 public static String purchase(ServerPlayerEntity p,ArcaneMerchant merchant,String offerId){
  if(!merchant.isAlive()||merchant.getWorld()!=p.getWorld()||p.squaredDistanceTo(merchant)>36||!p.isAlive()||p.isSpectator()||com.witchersbestiary.fist.FistFights.busy(p))return "unavailable";
  String[] args=offerId.split("@",-1);
  int quantity=1;
  long expected=-1;
  try{
   if(args.length==3){quantity=Integer.parseInt(args[1]);expected=Long.parseLong(args[2]);}
   else if(args.length!=1)return "unavailable";
  }catch(NumberFormatException ex){return "unavailable";}
  if(quantity<1||quantity>64)return "unavailable";
  var offer=merchant.offers().stream().filter(o->o.id.equals(args[0])).findFirst().orElse(null);if(offer==null||offer.price<=0||offer.result.isEmpty())return "unavailable";if(offer.stock<quantity)return offer.payout?"limit":"stock";
  var sample=first(p,offer);
  long unit=sample.isEmpty()?offer.price:quote(sample,offer);
  if(unit>1000000||unit<=0||args.length==3&&unit!=expected)return "unavailable";
  long total=unit*quantity;
  var copy=new ArrayList<ItemStack>();p.getInventory().main.forEach(s->copy.add(s.copy()));copy.add(p.getOffHandStack().copy());
  if(offer.payout){
   if(merchant.capital<total)return "poor";
   int needed=quantity;
   for(int i=0;i<36&&needed>0;i++){
    var stack=copy.get(i);
    if(!matches(stack,offer)||quote(stack,offer)!=unit)continue;
    int take=Math.min(needed,stack.getCount());
    stack.decrement(take);
    needed-=take;
   }
   if(needed!=0)return "missing";
   boolean deposited=false;
   for(var stack:copy)if(stack.isOf(Currency.WALLET)){
    long old=WalletTransactions.balance(stack);
    if(old>Long.MAX_VALUE-total)return "space";
    stack.set(WalletComponents.BALANCE,CrownBalance.deposit(old,total));
    deposited=true;
    break;
   }
   if(!deposited&&!insert(copy,new ItemStack(Currency.CROWN,(int)total)))return "space";
   merchant.capital-=total;
  }else{
  if(merchant.capital>Long.MAX_VALUE-total)return "unavailable";
  long remaining=total;
  for(var stack:copy)if(stack.isOf(Currency.CROWN)&&remaining>0){int n=(int)Math.min(remaining,stack.getCount());stack.decrement(n);remaining-=n;}
  for(var stack:copy)if(stack.isOf(Currency.WALLET)&&remaining>0){long old=WalletTransactions.balance(stack),n=Math.min(old,remaining);stack.set(WalletComponents.BALANCE,CrownBalance.withdraw(old,n));remaining-=n;}
  if(remaining!=0)return "funds";if(!insert(copy,offer.result.copyWithCount(quantity)))return "space";
  merchant.capital+=total;
  }
  for(int i=0;i<36;i++)p.getInventory().main.set(i,copy.get(i));p.getInventory().offHand.set(0,copy.get(36));offer.stock-=quantity;p.getInventory().markDirty();return offer.payout?"sold":"bought";
 }
 private static boolean insert(List<ItemStack> bag,ItemStack result){for(int i=0;i<36;i++){var s=bag.get(i);if(!s.isEmpty()&&ItemStack.areItemsAndComponentsEqual(s,result)){int n=Math.min(result.getCount(),s.getMaxCount()-s.getCount());s.increment(n);result.decrement(n);if(result.isEmpty())return true;}}for(int i=0;i<36;i++)if(bag.get(i).isEmpty()){int n=Math.min(result.getCount(),result.getMaxCount());bag.set(i,result.copyWithCount(n));result.decrement(n);if(result.isEmpty())return true;}return false;}
}
