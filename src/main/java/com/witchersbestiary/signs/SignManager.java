package com.witchersbestiary.signs;
import com.witchersbestiary.combat.StageCombatBalance;
import com.witchersbestiary.equipment.armory.SchoolArmor;
import com.witchersbestiary.equipment.armory.SchoolWeaponEffects;
import com.witchersbestiary.equipment.armory.SchoolMastery;
import java.util.*;import net.minecraft.server.network.ServerPlayerEntity;import net.minecraft.server.world.ServerWorld;import net.minecraft.entity.*;import net.minecraft.entity.mob.*;import net.minecraft.entity.passive.*;import net.minecraft.entity.effect.*;import net.minecraft.entity.damage.*;import net.minecraft.registry.*;import net.minecraft.registry.tag.DamageTypeTags;import net.minecraft.util.*;import net.minecraft.util.math.*;import net.minecraft.particle.*;import net.minecraft.sound.*;import net.minecraft.text.Text;import net.fabricmc.fabric.api.networking.v1.*;import net.fabricmc.fabric.api.event.lifecycle.v1.*;
public final class SignManager {
 private static final int SPECIAL = SignTechniques.REFORGED;
 public static final RegistryKey<DamageType> DAMAGE=RegistryKey.of(RegistryKeys.DAMAGE_TYPE,Identifier.of("witchersbestiary:sign"));
 public static final RegistryKey<DamageType> FIRE=RegistryKey.of(RegistryKeys.DAMAGE_TYPE,Identifier.of("witchersbestiary:igni"));
 public static final net.minecraft.registry.tag.TagKey<EntityType<?>> CONTROL_IMMUNE=net.minecraft.registry.tag.TagKey.of(RegistryKeys.ENTITY_TYPE,Identifier.of("witchersbestiary:control_immune"));
 public static boolean signDamage(DamageSource source){return source.isOf(DAMAGE)||source.isOf(FIRE);}
 private record Burn(UUID owner,RegistryKey<net.minecraft.world.World> dimension,long until){}
 private static final Map<UUID,Burn> BURNS=new HashMap<>();
 public static DamageSource resolveBurn(LivingEntity victim,DamageSource source){if(!source.isOf(DamageTypes.ON_FIRE)||!(victim.getWorld() instanceof ServerWorld w))return source;var burn=BURNS.get(victim.getUuid());if(burn==null||burn.until<w.getTime())return source;var owner=w.getServer().getPlayerManager().getPlayer(burn.owner);if(owner==null||owner.getWorld()!=w||!allowed(owner)||!enemy(owner,victim)){victim.extinguish();BURNS.remove(victim.getUuid());return null;}return new DamageSource(w.getRegistryManager().get(RegistryKeys.DAMAGE_TYPE).entryOf(FIRE),owner);}
 public static float burnDamage(LivingEntity victim, ServerPlayerEntity owner){return StageCombatBalance.burnDamage(victim,level(owner,SignType.IGNI,SignPlayerState.Upgrade.POWER));}
 private static void clearBurns(net.minecraft.server.MinecraftServer server,UUID owner){var it=BURNS.entrySet().iterator();while(it.hasNext()){var entry=it.next();var burn=entry.getValue();if(owner==null||owner.equals(burn.owner)){var w=server.getWorld(burn.dimension);if(w!=null&&w.getEntity(entry.getKey()) instanceof LivingEntity e)e.extinguish();it.remove();}}}
 private static final Map<UUID,Runtime> ACTIVE=new HashMap<>();private static final Map<UUID,Long> CALM=new HashMap<>(),EXPOSED=new HashMap<>();
 public static boolean yrdenExposed(LivingEntity e){return EXPOSED.getOrDefault(e.getUuid(),Long.MIN_VALUE)>e.getWorld().getTime();}
 private record Disarm(ServerPlayerEntity caster, ServerWorld world, int until) {}
 private static final Map<UUID,Disarm> DISARMS=new HashMap<>();
 private static final Map<UUID,Integer> AXII_IMMUNITY=new HashMap<>();
 private static final Map<UUID,TrapHit> STORM_HITS=new HashMap<>();
 private static final Map<UUID,Long> RESONANT=new HashMap<>();

 private static float resonance(LivingEntity target){
  return RESONANT.getOrDefault(target.getUuid(),0L)>target.getWorld().getTime()?1.10f:1;
 }

 private static void tickStorm(ServerPlayerEntity player,Runtime r){
  if(r.stormTicks<=0)return;
  int age=r.stormDuration-r.stormTicks--;
  if(age%20!=0)return;
  var world=player.getServerWorld();
  if(!world.isChunkLoaded(BlockPos.ofFloored(r.storm)))return;
  var box=new Box(r.storm,r.storm).expand(r.stormRadius,2,r.stormRadius);
  for(var target:world.getEntitiesByClass(LivingEntity.class,box,e->enemy(player,e)
      &&e.squaredDistanceTo(r.storm)<=r.stormRadius*r.stormRadius&&player.canSee(e)
      &&clipBreath(player,r.storm,e.getEyePos()).squaredDistanceTo(e.getEyePos())<.001
      &&!e.isFireImmune()&&!e.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)).stream().limit(16).toList()){
   var previous=STORM_HITS.get(target.getUuid());
   if(previous!=null&&previous.dimension().equals(world.getRegistryKey())&&previous.next()>world.getTime())continue;
   float budget=StageCombatBalance.signDamage(target,SignType.IGNI,SPECIAL,r.stormRank,r.stormMultiplier*resonance(target));
   // A full exposure receives one budget. Longer duration buys coverage, not more damage per target.
   if(target.damage(source(player,SignType.IGNI),budget/(r.stormDuration/20))){
    STORM_HITS.put(target.getUuid(),new TrapHit(world.getRegistryKey(),world.getTime()+20));
    awardCombat(player,target);
   }
  }
 }

 private static void applyPlayerAxii(ServerPlayerEntity caster,ServerPlayerEntity victim,int form,int duration,int effect,float focus){
  int now=caster.getServer().getTicks();
  int ticks=form==SPECIAL?Math.min(40,Math.round((24+duration*4+effect*2)*focus)):Math.min(32,Math.round((18+duration*3+effect*2)*focus));
  victim.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS,ticks,effect>=2?1:0,false,false,true),caster);
  if(form==SPECIAL){
   if (!victim.getMainHandStack().isEmpty() && victim.dropSelectedItem(true)) {
    var message = net.minecraft.text.Text.translatable("sign.axii.disarmed", victim.getDisplayName());
    victim.sendMessage(message, true);
    caster.sendMessage(message, true);
   }
   DISARMS.put(victim.getUuid(),new Disarm(caster,caster.getServerWorld(),now+ticks));
   if(victim.isUsingItem()&&offensiveItem(victim.getActiveItem()))victim.clearActiveItem();
  }
  AXII_IMMUNITY.put(victim.getUuid(),now+ticks+80);
  visual(caster.getServerWorld(),victim.getId(),SignType.AXII,form,ticks,caster.getEyePos(),victim.getEyePos(),.42f);
 }

 private static boolean offensiveItem(net.minecraft.item.ItemStack stack){
  var action=stack.getUseAction();
  return action==net.minecraft.util.UseAction.BOW||action==net.minecraft.util.UseAction.CROSSBOW
      ||action==net.minecraft.util.UseAction.SPEAR
      ||stack.getItem() instanceof net.minecraft.item.ProjectileItem&&!stack.isOf(net.minecraft.item.Items.EXPERIENCE_BOTTLE);
 }

 public static boolean disarmed(LivingEntity attacker){
  if(!(attacker instanceof ServerPlayerEntity player))return false;
  var disarm=DISARMS.get(player.getUuid());
  if(disarm==null||disarm.world()!=player.getWorld()||player.getServer().getTicks()>=disarm.until())return false;
  var caster=disarm.caster();
  return !caster.isRemoved()&&allowed(caster)&&enemy(caster,player);
 }
 private record Redirect(UUID owner,UUID target,long until){}
 private static final Map<UUID,Redirect> REDIRECTS=new HashMap<>();
 private static final class Runtime {UUID session=UUID.randomUUID();
  SignPackets.Mastery sentMastery;
  SignType pressedSign;
  int pressTick, holdLease, stormTicks, stormDuration;
  boolean firedHold;
  Vec3d storm;
  float stormMultiplier;
  double stormRadius;
  int stormRank;
  long axiiMissAfter;
  long sequence=-1;int requestWindow,requests;float shield,shieldMaximum;double castTrapRadius;int shieldTicks,trapTicks;Vec3d trap;List<Vec3d> traps=List.of();int trapForm,shieldForm,breathTicks,breathSlot,breathLease;net.minecraft.item.ItemStack breathMain,breathOff;net.minecraft.item.Item breathMainType,breathOffType;int breathSelectedSlot;float trapDamageMultiplier=1,breathDamageMultiplier=1;RegistryKey<net.minecraft.world.World> dimension;}
 private static Runtime runtime(ServerPlayerEntity p){var r=ACTIVE.computeIfAbsent(p.getUuid(),k->new Runtime());var dimension=p.getWorld().getRegistryKey();if(r.dimension!=null&&r.dimension!=dimension){r.shield=0;r.shieldTicks=0;r.trapTicks=0;r.trap=null;
   if(r.breathTicks>0)state(p).delayCooldown(SignType.IGNI,SignType.IGNI.cooldown);
   r.breathTicks=0;r.stormTicks=0;r.pressedSign=null;DISARMS.remove(p.getUuid());clearBurns(p.getServer(),p.getUuid());}r.dimension=dimension;return r;}
 public static SignPlayerState state(ServerPlayerEntity p){return SignLedger.get(p.getServer()).player(p.getUuid());}
 public static boolean calmed(LivingEntity e){Long until=CALM.get(e.getUuid());return until!=null&&until>e.getWorld().getTime();}
 public static boolean allowed(ServerPlayerEntity p){return p.isAlive()&&!p.isSpectator()&&!com.witchersbestiary.fist.FistFights.busy(p);}
 /** Hostility is a relationship/classification, never a mod-specific target whitelist. */
 public static boolean enemy(ServerPlayerEntity p,LivingEntity e){
  if(!com.witchersbestiary.quest.QuestServer.canTargetEncounter(p,e))return false;
  if(e==p||!e.isAlive()||e.getWorld()!=p.getWorld()||e.isInvulnerable()||p.isTeammate(e)||e.isTeammate(p)||com.witchersbestiary.fist.FistFights.busy(e)||e instanceof net.minecraft.village.Merchant||e instanceof net.minecraft.entity.Ownable owned&&owned.getOwner() instanceof net.minecraft.entity.player.PlayerEntity||e instanceof Tameable pet&&pet.getOwnerUuid()!=null||e instanceof AbstractHorseEntity horse&&horse.isTame()||e instanceof net.minecraft.entity.decoration.ArmorStandEntity)return false;
  if(e instanceof net.minecraft.entity.player.PlayerEntity other)return !other.isCreative()&&!other.isSpectator()&&p.getServer().isPvpEnabled()&&p.shouldDamagePlayer(other);
  if(e instanceof PassiveEntity&&!(e instanceof Monster)&&e.getType().getSpawnGroup()!=SpawnGroup.MONSTER&&(!(e instanceof MobEntity mob)||mob.getTarget()!=p))return false;
  boolean provoked=e.getAttacker()==p||e instanceof MobEntity m&&m.getTarget()==p;
  if(e instanceof EndermanEntity)return true;
  if(e instanceof Angerable angry)return provoked||angry.shouldAngerAt(p);
  if(e instanceof PiglinEntity)return provoked;
  return provoked||e instanceof Monster||e.getType().getSpawnGroup()==SpawnGroup.MONSTER||e instanceof com.witchersbestiary.combat.CategorizedMonster;
 }
 public static boolean controlSupported(LivingEntity e){return e instanceof MobEntity m&&!m.isAiDisabled()&&!e.getType().isIn(CONTROL_IMMUNE );}
 private static boolean large(LivingEntity e){return e.getType().isIn(CONTROL_IMMUNE)|| e.getWidth()>1.5||e.getMaxHealth()>=200;}
 private record TrapHit(RegistryKey<net.minecraft.world.World> dimension,long next){}
 private static final Map<UUID,TrapHit> TRAP_HITS=new HashMap<>();

 public static void intent(ServerPlayerEntity p,SignPackets.Intent packet){
  var r=runtime(p);
  int tick=p.getServer().getTicks();
  if(tick-r.requestWindow>=20){r.requests=0;r.requestWindow=tick;}
  if(packet.action()!=SignPackets.RELEASE&&packet.action()!=SignPackets.CANCEL&&++r.requests>12)return;
  if(!p.getWorld().getRegistryKey().getValue().toString().equals(packet.dimension())
     ||!r.session.equals(packet.session())||packet.sequence()<=r.sequence)return;
  r.sequence=packet.sequence();
  var sign=SignType.byIndex(packet.sign());
  switch(packet.action()){
   case 0 -> {
    stopInput(p,r);
    if(sign!=null&&state(p).select(sign))SignLedger.get(p.getServer()).markDirty();
   }
   case 2 -> {if(sign!=null)learnFromBestiary(p,sign);}
   case 3,4,5 -> updateLoadout(p,packet.action(),packet.sign());
   case SignPackets.PRESS -> {
    if(r.pressedSign==null&&sign==state(p).selected()&&state(p).knows(sign)&&canCastInput(p)){
     r.pressedSign=sign;r.pressTick=tick;r.holdLease=tick+16;r.firedHold=false;
     if(effectiveForm(p,sign,1)!=0)p.swingHand(Hand.OFF_HAND,true);
    }
   }
   case SignPackets.RELEASE -> {
    if(r.pressedSign!=null&&r.pressedSign==state(p).selected()&&canCastInput(p)&&!r.firedHold){
     if(tick-r.pressTick>=SignTechniques.HOLD_TICKS)fireInput(p,r,1,tick);
     else if(r.pressedSign==SignType.IGNI&&effectiveForm(p,r.pressedSign,0)==2){
      startBreath(p,0);
      r.breathLease=tick+10;
      r.pressedSign=null;
      return;
     }else fireInput(p,r,0,tick);
    }
    stopInput(p,r);
   }
   case SignPackets.KEEP_HOLD -> {
    if(r.pressedSign!=null){
     r.holdLease=tick+16;
     if(r.breathTicks>0)r.breathLease=r.holdLease;
    }
   }
   case SignPackets.CANCEL -> stopInput(p,r);
   case SignPackets.OPEN_TREE -> SignProgression.open(p);
   default -> {return;}
  }
  if(packet.action()!=SignPackets.KEEP_HOLD)sync(p);
 }

 private static boolean canCastInput(ServerPlayerEntity player){
  return allowed(player)&&player.currentScreenHandler==player.playerScreenHandler;
 }

 private static void stopInput(ServerPlayerEntity player,Runtime runtime){
  runtime.pressedSign=null;
  if(runtime.breathTicks>0){
   state(player).delayCooldown(SignType.IGNI,SignTechniques.cooldown(SignType.IGNI,2,
      (SignProgression.shared(player)&SignProgression.RECOVERY)!=0));
   runtime.breathTicks=0;
  }
  if(runtime.shieldForm==SPECIAL&&runtime.shieldTicks>0){
   runtime.shield=0;runtime.shieldTicks=0;
   syncQuen(player,SPECIAL,0);
  }
 }

 private static void fireInput(ServerPlayerEntity p,Runtime r,int slot,int tick){
  int form=effectiveForm(p,r.pressedSign,slot);
  if(form==2&&r.pressedSign==SignType.IGNI)startBreath(p,slot);
  else cast(p,tick,slot);
  r.firedHold=slot==1;
 }

 private static void updateLoadout(ServerPlayerEntity p,int action,int encoded){
  if(!allowed(p)||encoded<0)return;
  var sign=SignType.byIndex(encoded/16);
  if(sign==null||!state(p).knows(sign))return;
  int choice=encoded%16;
  var state=state(p);
  boolean changed=false;
  if(action==5){
   int slot=choice/5,form=choice%5;
   if(slot<2&&(unlocked(p,sign)&(1<<form))!=0&&validSlot(sign,slot,form)){
    state.assign(sign,slot,form);changed=true;
   }
  }else if(!SignProgression.active(p)&&hasBestiary(p)){
   changed=action==3?choice<6&&state.upgrade(sign,SignPlayerState.Upgrade.values()[choice]):state.unlock(sign,choice);
  }
  if(changed)SignLedger.get(p.getServer()).markDirty();
  syncMastery(p);
 }

 private static boolean validSlot(SignType sign,int slot,int form){
  return slot==1||form!=SPECIAL||sign!=SignType.QUEN;
 }

 private static int unlocked(ServerPlayerEntity p,SignType sign){
  int mask=state(p).unlocked(sign);
  if(!SignProgression.active(p))return mask|((mask&4)!=0?1<<SPECIAL:0);
  for(int form=1;form<=3;form++)
   if(SignProgression.unlocked(p,SignTechniques.specialization(sign)+"_"+form))mask|=1<<form;
  return SignProgression.unlocked(p,SignTechniques.specialization(sign))?mask|1<<SPECIAL:mask;
 }

 private static int effectiveForm(ServerPlayerEntity p,SignType sign,int slot){
  int form=state(p).form(sign,slot);
  return (unlocked(p,sign)&(1<<form))!=0&&validSlot(sign,slot,form)?form:0;
 }
 private static boolean hasBestiary(ServerPlayerEntity p){
  for(int i=0;i<p.getInventory().size();i++)if(p.getInventory().getStack(i).isOf(com.witchersbestiary.registry.ModItems.BESTIARY))return true;
  return false;
 }
 public static boolean learnFromBestiary(ServerPlayerEntity p,SignType sign){
  if(!hasBestiary(p)||!p.isAlive()||p.isSpectator())return false;
  if(state(p).learn(sign))SignLedger.get(p.getServer()).markDirty();sync(p);syncMastery(p);return true;
 }
 public static void awardContract(ServerPlayerEntity player){if(SignProgression.active(player))return;state(player).award(3);SignLedger.get(player.getServer()).markDirty();syncMastery(player);}
 private static void awardCombat(ServerPlayerEntity p,LivingEntity target){
  if(SignProgression.active(p)||!(target instanceof MobEntity mob)||!enemy(p,target)||mob.isAiDisabled()||mob.getTarget()!=p&&p.getAttacker()!=target)return;
  if(!state(p).awardCombat(target.getUuid(),p.getServer().getOverworld().getTime()))return;
  SignLedger.get(p.getServer()).markDirty();syncMastery(p);
 }
 public static void syncMastery(ServerPlayerEntity p){
  if(!ServerPlayNetworking.canSend(p,SignPackets.Mastery.ID))return;
  var player=state(p);var values=new ArrayList<Integer>(45);
  int shared=SignProgression.shared(p);
  boolean integrated=SignProgression.active(p);
  for(var sign:SignType.values()){
   for(var node:SignPlayerState.Upgrade.values())values.add(level(p,sign,node));
   values.add(unlocked(p,sign));values.add(effectiveForm(p,sign,0));values.add(effectiveForm(p,sign,1));
  }
  var packet=new SignPackets.Mastery(player.points(),values,shared,integrated);
  var runtime=runtime(p);
  if(!packet.equals(runtime.sentMastery)){
   runtime.sentMastery=packet;
   ServerPlayNetworking.send(p,packet);
  }
 }
 private static int level(ServerPlayerEntity p,SignType sign,SignPlayerState.Upgrade node){
  String key=sign.name().toLowerCase(Locale.ROOT)+"_"+node.name().toLowerCase(Locale.ROOT);
  int level=state(p).level(sign,node)+(SignProgression.unlocked(p,key)?1:0);
  if(SignProgression.unlocked(p,key+"_asc"))level++;
  if(node==SignPlayerState.Upgrade.RANGE&&(sign==SignType.AXII||sign==SignType.YRDEN)
     &&SignProgression.unlocked(p,sign.name().toLowerCase(Locale.ROOT)+"_reach_asc"))level++;
  int shared=SignProgression.shared(p);
  if(node==SignPlayerState.Upgrade.COST&&(shared&SignProgression.CONCENTRATION)!=0
     ||node==SignPlayerState.Upgrade.RANGE&&sign!=SignType.QUEN&&(shared&SignProgression.REACH)!=0
     ||node==SignPlayerState.Upgrade.POWER&&sign!=SignType.QUEN&&sign!=SignType.AXII&&(shared&SignProgression.INTENSITY)!=0)level++;
  if(node==SignPlayerState.Upgrade.RANGE&&SchoolSkills.has(p,"griffin_2"))level++;
  if(node==SignPlayerState.Upgrade.COST&&SchoolSkills.has(p,"wolf_2")&&p.getMainHandStack().getItem() instanceof net.minecraft.item.SwordItem)level++;
  return level;
 }
 private static double range(ServerPlayerEntity p,SignType sign){return (sign.range+.35*level(p,sign,SignPlayerState.Upgrade.RANGE))*SchoolArmor.signRange(p);}
 private static List<LivingEntity> targets(ServerPlayerEntity p,SignType sign,double radius,double angle,boolean ground){
  var origin=p.getEyePos();var look=p.getRotationVec(1);
  double minDot=Math.cos(Math.toRadians(angle));
  // A close target can fill the aim ray while its eyes sit outside the cone.
  var igniEnd=sign==SignType.IGNI?clipBreath(p,origin,origin.add(look.multiply(radius))):null;
  var found=p.getServerWorld().getEntitiesByClass(LivingEntity.class,p.getBoundingBox().expand(radius),e->enemy(p,e)
   &&(sign!=SignType.AXII||controlSupported(e)||e instanceof ServerPlayerEntity)&&(!ground||Math.abs(e.getY()-p.getY())<1.4)
   &&(igniEnd!=null&&(e.getBoundingBox().contains(origin)||e.getBoundingBox().raycast(origin,igniEnd).isPresent())
    ||p.canSee(e)&&(sign==SignType.QUEN?p.squaredDistanceTo(e)<=radius*radius:e.getEyePos().distanceTo(origin)<=radius)
    &&e.getEyePos().subtract(origin).normalize().dotProduct(look)>=minDot));
  found.sort(Comparator.comparingDouble(p::squaredDistanceTo));return found;
 }
 public static boolean cast(ServerPlayerEntity p,long request){return cast(p,request,0);}
 public static boolean cast(ServerPlayerEntity p,long request,int slot){
  if(com.witchersbestiary.alchemy.ArsenalBombs.magicSuppressed(p)){p.sendMessage(Text.translatable("sign.witchersbestiary.dimeritium"),true);return false;}
  if(!allowed(p)){p.sendMessage(Text.translatable("sign.witchersbestiary.unavailable"),true);return false;}
  var player=state(p);var sign=player.selected();if(slot<0||slot>1)return false;int form=effectiveForm(p,sign,slot);var w=p.getServerWorld();var r=runtime(p);
  if(sign==SignType.IGNI&&(form==2||form==SPECIAL&&r.stormTicks>0))return false;
  if(sign==SignType.QUEN&&form==SPECIAL&&(r.pressedSign!=sign||slot!=1))return false;
  r.breathTicks=0;
  if(sign==SignType.QUEN&&r.shieldTicks>0&&r.shield>0)return false;
  double angle=form==1&&(sign==SignType.IGNI||sign==SignType.AARD)?180:form==SPECIAL&&sign==SignType.AARD?62:sign==SignType.AXII&&(form==1||form==3)?65:halfAngle(sign);
  var targets=sign==SignType.QUEN||sign==SignType.YRDEN||sign==SignType.IGNI&&form==SPECIAL?List.<LivingEntity>of():targets(p,sign,range(p,sign),angle,sign==SignType.IGNI&&form==3);
  if(sign==SignType.AXII){targets.removeIf(e->e instanceof ServerPlayerEntity playerTarget&&AXII_IMMUNITY.getOrDefault(playerTarget.getUuid(),0)>p.getServer().getTicks()||CALM.getOrDefault(e.getUuid(),Long.MIN_VALUE)+80>w.getTime()||REDIRECTS.containsKey(e.getUuid()));if(targets.isEmpty()){
   if(player.cooldown(sign)==0&&w.getTime()>=r.axiiMissAfter){
    r.axiiMissAfter=w.getTime()+8;
    var eye=p.getEyePos();
    var tip=clipBreath(p,eye,eye.add(p.getRotationVec(1).multiply(Math.min(1.7,range(p,sign)))));
    visual(w,p.getId(),sign,SignPackets.AXII_MISS,8,eye,tip,.42f);
   }
   return false;
  }}
  Vec3d trap=p.getPos();
  if(sign==SignType.YRDEN&&!validTrap(w,trap))return false;
  int shared=SignProgression.shared(p);
  int cost=SignTechniques.cost(sign,form,level(p,sign,SignPlayerState.Upgrade.COST));
  cost=Math.max(8,(int)Math.floor(cost*(1-.01*SchoolSkills.ranks(p,"griffin_track3"))));
  if(!player.commit(sign,request,cost,SignTechniques.cooldown(sign,form,(shared&SignProgression.RECOVERY)!=0)))return false;
  SignLedger.get(p.getServer()).markDirty();r.dimension=w.getRegistryKey();p.swingHand(Hand.OFF_HAND,true);
  float combo=targets.isEmpty()&&sign!=SignType.QUEN&&sign!=SignType.YRDEN ? 1 : SchoolArmor.signCombo(p);
  float focus=SchoolWeaponEffects.signCast(p,sign);
  int duration=level(p,sign,SignPlayerState.Upgrade.DURATION);
  int power=level(p,sign,SignPlayerState.Upgrade.POWER),effect=level(p,sign,SignPlayerState.Upgrade.EFFECT);
  switch(sign){
   case IGNI,AARD->{
    float multiplier=SchoolArmor.signDamage(p)+combo-1+(sign==SignType.IGNI?focus-1:0);
    if(SchoolSkills.has(p,"griffin_3")&&r.trapTicks>0&&r.traps.stream().anyMatch(center->p.squaredDistanceTo(center)<=Math.pow(r.castTrapRadius,2)))multiplier*=1.2f;
    if(sign==SignType.IGNI&&form==SPECIAL){
     var centerStart=p.getPos().add(0,.65,0);
     var forward=Vec3d.fromPolar(0,p.getYaw());
     var centerEnd=clipBreath(p,centerStart,centerStart.add(forward.multiply(3)));
     r.storm=centerStart.add(forward.multiply(Math.max(0,centerStart.distanceTo(centerEnd)-.15)));
     r.stormDuration=SignTechniques.stormDuration(duration);
     r.stormTicks=r.stormDuration;
     r.stormRadius=SignTechniques.stormRadius(level(p,sign,SignPlayerState.Upgrade.RANGE))*SchoolArmor.signRange(p);
     r.stormRank=power;
     r.stormMultiplier=multiplier;
     visual(w,p.getId(),sign,SPECIAL,r.stormDuration,r.storm,r.storm,(float)r.stormRadius);
     break;
    }
    if(sign==SignType.IGNI){
     var eye=p.getEyePos();
     com.witchersbestiary.alchemy.DragonGas.ignite(p,eye,eye.add(p.getRotationVec(1).multiply(range(p,sign))),angle);
    }
    for(var target:targets.stream().limit(12).toList())hit(p,target,sign,form,StageCombatBalance.signDamage(target,sign,form,power,multiplier*resonance(target)),duration,effect,focus);
    var origin=sign==SignType.IGNI&&form==3?p.getPos().add(0,.2,0):p.getEyePos();
    visual(w,p.getId(),sign,form,9,origin,origin.add(p.getRotationVec(1).multiply(range(p,sign))),
        (float)angle,sign==SignType.AARD?multiplier+focus-1:multiplier);
   }
   case QUEN->{
    // Snapshot the passive at cast time. Keep legacy burst loadouts and held shields independent.
    boolean passive=form==0 && (unlocked(p,sign)&(1<<1))!=0;
    r.shieldForm=passive?1:form;
    float base=SignTechniques.shieldCapacity(power);
    r.shield=SchoolArmor.quenCapacity(p,base*combo)+base*(focus-1);
    r.shieldMaximum=r.shield;
    r.shieldTicks=form==SPECIAL?80+duration*20:240+duration*20;
    syncQuen(p,r.shieldForm,12);
   }
   case YRDEN->{
    r.trap=trap;r.trapForm=form;r.trapDamageMultiplier=SchoolArmor.signDamage(p)+combo-1;r.trapTicks=Math.round((200+duration*20)*combo);
    var centers=new ArrayList<Vec3d>();centers.add(trap);
    if(form==2)for(int side:new int[]{-1,1}){var edge=trap.add(p.getRotationVec(1).multiply(1,0,1).normalize().rotateY((float)(side*Math.PI/2)).multiply(2.7));if(validTrap(w,edge))centers.add(edge);}
    r.traps=List.copyOf(centers);
    r.castTrapRadius=trapRadius(p,r.trapForm)*focus;
    float radius=(float)r.castTrapRadius;
    for(var center:r.traps)visual(w,p.getId(),sign,form==SPECIAL?9:form,12,center,center,radius,r.trapDamageMultiplier);
   }
   case AXII->{
    int count=form==0||form==2||form==SPECIAL?1:Math.min(6,targets.size());
    for(int i=0;i<count;i++){
     var selected=targets.get(i);
     if(selected instanceof ServerPlayerEntity other){
      applyPlayerAxii(p,other,form,duration,effect,focus);
      continue;
     }
     var target=(MobEntity)selected;awardCombat(p,target);
     if(target instanceof com.witchersbestiary.entity.monster.HigherVampireEntity vampire){
      vampire.interruptCombat(9);
      visual(w,target.getId(),SignType.AXII,form,9,p.getEyePos(),target.getEyePos(),.42f);
      continue;
     }
     long until=w.getTime()+(large(target)?30:Math.round(((form==0?45:sign.duration)+duration*15+effect*6)*(combo+focus-1)*resonance(target)));
     MobEntity redirected=null;
     if((form==2||form==3)&&!large(target)){
      final int index=i;
      redirected=targets.stream().skip(index+1).filter(MobEntity.class::isInstance).map(MobEntity.class::cast).findFirst().orElseGet(()->
       w.getEntitiesByClass(MobEntity.class,target.getBoundingBox().expand(8),other->other!=target&&enemy(p,other)&&target.canSee(other)).stream().findFirst().orElse(null));
     }
     if(redirected!=null){REDIRECTS.put(target.getUuid(),new Redirect(p.getUuid(),redirected.getUuid(),until));target.setTarget(redirected);}
     else {CALM.put(target.getUuid(),until);target.setTarget(null);target.getNavigation().stop();}
     visual(w,target.getId(),SignType.AXII,form,(int)(until-w.getTime()),p.getEyePos(),target.getEyePos(),.42f);
    }
   }
  }
  w.playSound(null,p.getBlockPos(),switch(sign){case IGNI->SoundEvents.ITEM_FIRECHARGE_USE;case AARD->SoundEvents.ENTITY_BREEZE_SHOOT;case QUEN->SoundEvents.ITEM_SHIELD_BLOCK;case YRDEN->SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE;case AXII->SoundEvents.BLOCK_BEACON_AMBIENT;},SoundCategory.PLAYERS,.45f,1.15f);
  SchoolArmor.onCast(p);
  sync(p);return true;
 }
 private static boolean validTrap(ServerWorld world,Vec3d point){
  var pos=BlockPos.ofFloored(point);return world.isChunkLoaded(pos)&&world.getBlockState(pos).getCollisionShape(world,pos).isEmpty()
   &&world.getBlockState(pos.down()).isSideSolidFullSquare(world,pos.down(),Direction.UP);
 }
 private static DamageSource source(ServerPlayerEntity p,SignType sign){return new DamageSource(p.getWorld().getRegistryManager().get(RegistryKeys.DAMAGE_TYPE).entryOf(sign==SignType.IGNI?FIRE:DAMAGE),p);}
 private static void hit(ServerPlayerEntity p,LivingEntity target,SignType sign,int form,float damage,int duration,int effect,float focus){
  if(sign==SignType.IGNI&&(target.isFireImmune()||target.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)))return;
  if(!target.damage(source(p,sign),damage))return;
  awardCombat(p,target);
  burst(p.getServerWorld(),target.getPos().add(0,target.getHeight()*.6,0),sign,4);
  if(sign==SignType.IGNI){int seconds=3+duration/2+effect;target.setOnFireFor(seconds);BURNS.put(target.getUuid(),new Burn(p.getUuid(),p.getWorld().getRegistryKey(),p.getWorld().getTime()+seconds*20));}
  else {
   if(target instanceof com.witchersbestiary.entity.monster.HigherVampireEntity vampire)vampire.interruptCombat(6);
   if(target instanceof com.witchersbestiary.entity.monster.GriffinEntity griffin)griffin.interruptDive();
   if(target instanceof com.witchersbestiary.entity.monster.DrownerEntity drowner)drowner.interruptAttack();
   if(target instanceof com.witchersbestiary.entity.monster.WerewolfEntity wolf)wolf.interruptAttack();
   if(form==SPECIAL&&controlSupported(target)){
    var health=target.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH);
    boolean katakan=target instanceof com.witchersbestiary.entity.monster.KatakanEntity k&&!k.isBatForm();
    // Innate size and health determine resistance independently of calendar-day scaling.
    if(katakan || target.getWidth()<=1.5 && health!=null && health.getBaseValue()<200){
     int stagger=Math.round((12+duration*3)*resonance(target));
     com.witchersbestiary.combat.Stun.applyAard(target,katakan?stagger/2:stagger);
    }
   }
   double force=(form==SPECIAL?1.6:form==2?1.45:.85)*(large(target)?.3:1)*(focus+.1*effect);
   if(form==3){var pull=p.getPos().subtract(target.getPos()).multiply(1,0,1).normalize().multiply(force);target.addVelocity(pull.x,.1,pull.z);}
   else target.takeKnockback(force,p.getX()-target.getX(),p.getZ()-target.getZ());
   target.velocityModified=true;
  }
 }
 private static double halfAngle(SignType sign){return switch(sign){case IGNI->37.5;case AARD->45;case AXII->12;default->30;};}
 private static void castWave(ServerWorld world,Vec3d origin,Vec3d forward,SignType sign,int form,double radius){
  boolean fire=sign==SignType.IGNI;
  var core=dust(sign,fire?.82f:.64f);
  var flow=fire?ParticleTypes.SMALL_FLAME:ParticleTypes.POOF;
  int spokes=form==1?16:9;
  if(form==1)forward=forward.multiply(1,0,1).normalize();
  for(int spoke=0;spoke<spokes;spoke++){
   double angle=form==1?360.0*spoke/spokes:halfAngle(sign)*(2.0*spoke/(spokes-1)-1);
   var ray=forward.rotateY((float)Math.toRadians(angle));
   for(int band=1;band<=3;band++){
    var at=origin.add(ray.multiply(radius*(band*.28+.16)));
    var pos=BlockPos.ofFloored(at);
    if(!world.isChunkLoaded(pos)||world.raycast(new net.minecraft.world.RaycastContext(origin,at,
        net.minecraft.world.RaycastContext.ShapeType.COLLIDER,net.minecraft.world.RaycastContext.FluidHandling.NONE,
        net.minecraft.block.ShapeContext.absent())).getType()!=net.minecraft.util.hit.HitResult.Type.MISS)break;
    if(band==3||spoke%2==0)world.spawnParticles(core,at.x,at.y,at.z,1,0,0,0,0);
    if(band==2&&spoke%2==0){
     var motion=ray.multiply(!fire&&form==3?-.20:!fire&&form==2?.32:.16);
     world.spawnParticles(flow,at.x,at.y,at.z,0,motion.x,motion.y+.02,motion.z,1);
    }
   }
  }
 }
 private static void axiiThreads(ServerWorld world,Vec3d origin,Vec3d eye,int form){
  var core=dust(SignType.AXII,.65f);
  var direction=eye.subtract(origin);
  var side=direction.crossProduct(new Vec3d(0,1,0)).normalize();
  int points=form==0?6:form==1?4:8;
  for(int i=1;i<=points;i++){
   double progress=i/(double)points;
   var at=origin.add(direction.multiply(progress)).add(side.multiply(Math.sin(progress*Math.PI*2)*.18));
   world.spawnParticles(core,at.x,at.y,at.z,1,0,0,0,0);
  }
  for(int i=0;i<8;i++){
   double angle=i*Math.PI/4;
   var at=eye.add(.42*Math.cos(angle),.05+i*.053,.42*Math.sin(angle));
   world.spawnParticles(core,at.x,at.y,at.z,1,0,0,0,0);
  }
 }
 private static DustParticleEffect dust(SignType sign,float size){
  int rgb=sign.color;
  return new DustParticleEffect(new org.joml.Vector3f(((rgb>>16)&255)/255f,((rgb>>8)&255)/255f,(rgb&255)/255f),size);
 }
 private static void syncQuen(ServerPlayerEntity player,int form,int ticks){
  var shield=runtime(player);
  float integrity=shield.shieldMaximum>0?Math.clamp(shield.shield/shield.shieldMaximum,0,1):0;
  var packet=new SignPackets.QuenShell(player.getId(),form,ticks,integrity);
  if(ServerPlayNetworking.canSend(player,SignPackets.QuenShell.ID))ServerPlayNetworking.send(player,packet);
  for(var observer:net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(player))
   if(observer!=player&&observer.squaredDistanceTo(player)<=40*40&&ServerPlayNetworking.canSend(observer,SignPackets.QuenShell.ID))
    ServerPlayNetworking.send(observer,packet);
 }
 private static void burst(ServerWorld w,Vec3d at,SignType sign,int count){
  w.spawnParticles(dust(sign,.9f),at.x,at.y,at.z,count,.45,.5,.45,.01);
 }
 public static boolean permitsRedirectedAttack(LivingEntity attacker,LivingEntity victim){
  var redirect=REDIRECTS.get(attacker.getUuid());
  return redirect==null||redirect.until<=attacker.getWorld().getTime()||redirect.target.equals(victim.getUuid());
 }
 private static int quenDamageRank(ServerPlayerEntity player){
  return level(player,SignType.QUEN,SignPlayerState.Upgrade.EFFECT)
      +((SignProgression.shared(player)&SignProgression.INTENSITY)!=0?1:0);
 }

 public static float protect(LivingEntity victim,DamageSource damage,float amount){
  if(!(victim instanceof ServerPlayerEntity p)||!allowed(p)||!Float.isFinite(amount)||amount<=0||p.isInvulnerableTo(damage)
   ||p.blockedByShield(damage)||damage.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY))return amount;
  var owner=p;var shield=runtime(p);
  if(shield.shieldTicks<=0||shield.shield<=0){
   for(var ally:p.getServerWorld().getPlayers()){
    if(ally==p||!p.isTeammate(ally)||!allowed(ally)||p.squaredDistanceTo(ally)>16||!ally.canSee(p))continue;
    var candidate=runtime(ally);
    if(candidate.shieldForm==3&&candidate.shieldTicks>0&&candidate.shield>0){owner=ally;shield=candidate;break;}
   }
  }
  if(shield.shieldTicks<=0||shield.shield<=0)return amount;
  float taken=Math.min(shield.shield,amount);
  if(shield.shieldForm==0)shield.shield=0;
  else if(shield.shieldForm==SPECIAL){
   var energy=state(owner);
   double cost=Math.max(.5,1.5-.15*level(owner,SignType.QUEN,SignPlayerState.Upgrade.EFFECT));
   taken=(float)Math.min(taken,energy.concentration()/cost);
   energy.spend(Math.min(energy.concentration(),taken*cost));
   if(taken<amount||energy.concentration()<.01)shield.shield=0;
  }else shield.shield-=taken;
  SchoolWeaponEffects.quenAbsorbed(owner,taken);
  boolean broken=shield.shield<=0;
  if(broken){
   shield.shieldTicks=0;
   if(taken>0 && shield.shieldForm!=SPECIAL)SchoolMastery.bearTrigger(owner);
  }
  if(taken>0||broken)syncQuen(owner,shield.shieldForm,broken?0:Math.min(shield.shieldTicks,12));
  var world=owner.getServerWorld();
  var contact=p.getPos().add(0,p.getHeight()*.53,0);
  var direction=damage.getPosition()==null?contact:damage.getPosition();
  boolean burst=shield.shield<=0&&shield.shieldForm==1&&!signDamage(damage);
  float blastRadius=3+.35f*level(owner,SignType.QUEN,SignPlayerState.Upgrade.RANGE);
  if(taken>0)visual(world,p.getId(),SignType.QUEN,shield.shieldForm==2?6:4,8,contact,direction,
      shield.shieldForm==SPECIAL?1.36f:.81f);
  if(broken) {
   var center=owner.getPos().add(0,owner.getHeight()*.53,0);
   visual(world,owner.getId(),SignType.QUEN,SignPackets.QUEN_SHATTER,9,center,center,
       shield.shieldForm==SPECIAL?1.36f:.81f);
  }
  if(burst) {
   var feet=owner.getPos();
   visual(world,owner.getId(),SignType.QUEN,5,12,feet,feet,blastRadius);
  }
  if(damage.getAttacker() instanceof LivingEntity attacker&&enemy(owner,attacker)&&owner.canSee(attacker)){
   awardCombat(owner,attacker);
   if(shield.shieldForm==2&&!signDamage(damage)&&owner.squaredDistanceTo(attacker)<=64)
    attacker.damage(source(owner,SignType.QUEN),StageCombatBalance.signDamage(attacker,SignType.QUEN,2,quenDamageRank(owner),1));
  }
  if(burst)
   for(var target:targets(owner,SignType.QUEN,blastRadius,180,false).stream().limit(12).toList())
    target.damage(source(owner,SignType.QUEN),StageCombatBalance.signDamage(target,SignType.QUEN,1,quenDamageRank(owner),1));
  sync(owner);return amount-taken;
 }
 public static void restoreActiveQuen(ServerPlayerEntity player,float amount){
  var shield=runtime(player);
  if(shield.shieldTicks<=0||shield.shield<=0||shield.shieldForm==SPECIAL)return;
  shield.shield=Math.min(shield.shieldMaximum,shield.shield+amount);
  sync(player);
 }
 public static void sync(ServerPlayerEntity p){if(!ServerPlayNetworking.canSend(p,SignPackets.View.ID))return;var s=state(p);var r=runtime(p);ServerPlayNetworking.send(p,new SignPackets.View(r.session,s.learned(),s.selected().ordinal(),(float)s.concentration(),s.cooldown(s.selected()),r.shield,r.shieldTicks,r.trapTicks,s.cooldown(SignType.IGNI),s.cooldown(SignType.AARD),s.cooldown(SignType.QUEN),s.cooldown(SignType.YRDEN),s.cooldown(SignType.AXII)));}
 private static double trapRadius(ServerPlayerEntity player,int form){
  return ((form==SPECIAL?4:form==2?1.85:3)+.35*level(player,SignType.YRDEN,SignPlayerState.Upgrade.RANGE))*SchoolArmor.signRange(player);
 }
 private static void tickTrap(ServerPlayerEntity player,Runtime runtime){
  var world=player.getServerWorld();double radius=runtime.castTrapRadius;
  int effect=level(player,SignType.YRDEN,SignPlayerState.Upgrade.EFFECT);
  for(var center:runtime.traps){
   for(var target:world.getEntitiesByClass(LivingEntity.class,new Box(center.add(-radius,-1,-radius),center.add(radius,3,radius)),
      e->enemy(player,e)&&e.squaredDistanceTo(center)<=radius*radius&&player.canSee(e)).stream().limit(16).toList()){
    if(!target.getType().isIn(CONTROL_IMMUNE))target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS,15,large(target)?0:1+(runtime.trapForm==1||runtime.trapForm==SPECIAL?1:0)+(effect>=3?1:0)));
    if(effect>0)RESONANT.put(target.getUuid(),world.getTime()+12);
    if(runtime.trapForm==SPECIAL&&controlSupported(target)&&!large(target)
       &&CALM.getOrDefault(target.getUuid(),Long.MIN_VALUE)+60<=world.getTime())
     CALM.put(target.getUuid(),world.getTime()+8);
    var hit=TRAP_HITS.get(target.getUuid());
    if(hit==null||hit.dimension()!=world.getRegistryKey()||hit.next()<=world.getTime()){
     TRAP_HITS.put(target.getUuid(),new TrapHit(world.getRegistryKey(),world.getTime()+40));
     if(target.damage(source(player,SignType.YRDEN),StageCombatBalance.signDamage(target,SignType.YRDEN,runtime.trapForm,level(player,SignType.YRDEN,SignPlayerState.Upgrade.POWER),runtime.trapDamageMultiplier))){
      awardCombat(player,target);
      var impact=target.getPos().add(0,.55,0);
      visual(world,target.getId(),SignType.YRDEN,4+runtime.trapForm,10,impact,impact,1.3f);
     }
    }
    if(target instanceof com.witchersbestiary.combat.CategorizedMonster monster&&monster.getMonsterCategory()==com.witchersbestiary.combat.MonsterCategory.SPECTER){
     boolean incorporeal=incorporealSpecter(target);
     EXPOSED.put(target.getUuid(),world.getTime()+15);
     if(incorporeal&&!incorporealSpecter(target)){
      var feet=target.getPos();
      visual(world,target.getId(),SignType.YRDEN,SignPackets.YRDEN_MATERIALIZE,15,feet,feet,
          (float)Math.max(.43,target.getWidth()*.69));
     }
    }
   }
  }
 }
 private static boolean incorporealSpecter(LivingEntity target){
  var form=switch(target){
   case com.witchersbestiary.entity.monster.WraithEntity wraith -> wraith.currentForm();
   case com.witchersbestiary.entity.monster.NoonwraithEntity noon -> noon.noonwraithForm();
   default -> com.witchersbestiary.combat.SpectralPresence.Form.MATERIALIZED;
  };
  return form==com.witchersbestiary.combat.SpectralPresence.Form.INCORPOREAL;
 }
 private static void updateRedirects(net.minecraft.server.MinecraftServer server){
  REDIRECTS.entrySet().removeIf(entry->{
   var redirect=entry.getValue();var owner=server.getPlayerManager().getPlayer(redirect.owner());
   var world=owner==null?null:owner.getServerWorld();
   if(world==null||!(world.getEntity(entry.getKey()) instanceof MobEntity mob))return true;
   if(!allowed(owner)||world.getTime()>=redirect.until()||!(world.getEntity(redirect.target()) instanceof LivingEntity target)||!enemy(owner,target)){
    mob.setTarget(null);return true;
   }
   mob.setTarget(target);return false;
  });
 }
 private static void visual(ServerWorld world,int owner,SignType sign,int form,int ticks,Vec3d from,Vec3d to,float radius){
  visual(world,owner,sign,form,ticks,from,to,radius,1);
 }
 private static void visual(ServerWorld world,int owner,SignType sign,int form,int ticks,Vec3d from,Vec3d to,float radius,float intensity){
  var packet=new SignPackets.Visual(owner,sign.ordinal(),form,ticks,from,to,radius,intensity);
  for(var viewer:world.getPlayers(p->p.squaredDistanceTo(from)<48*48))
   if(ServerPlayNetworking.canSend(viewer,SignPackets.Visual.ID))ServerPlayNetworking.send(viewer,packet);
 }

 private static void startBreath(ServerPlayerEntity p,int slot){
  var r=runtime(p);var state=state(p);
  if(r.breathTicks>0||com.witchersbestiary.alchemy.ArsenalBombs.magicSuppressed(p)||!allowed(p)||p.currentScreenHandler!=p.playerScreenHandler
     ||state.selected()!=SignType.IGNI||!state.knows(SignType.IGNI)||effectiveForm(p,SignType.IGNI,slot)!=2
     ||state.cooldown(SignType.IGNI)>0||state.concentration()<SignTechniques.drain(SignType.IGNI,level(p,SignType.IGNI,SignPlayerState.Upgrade.COST),
        (SignProgression.shared(p)&SignProgression.SUSTAINED)!=0))return;
  r.breathTicks=1;r.breathSlot=slot;r.breathLease=p.getServer().getTicks()+16;
  r.breathMain=p.getMainHandStack();r.breathOff=p.getOffHandStack();
  r.breathMainType=r.breathMain.getItem();r.breathOffType=r.breathOff.getItem();
  r.breathSelectedSlot=p.getInventory().selectedSlot;

 }

 private static void tickBreath(ServerPlayerEntity p,Runtime r){
  if(r.breathTicks==0)return;
  var state=state(p);
  if(com.witchersbestiary.alchemy.ArsenalBombs.magicSuppressed(p)||!allowed(p)||p.currentScreenHandler!=p.playerScreenHandler||state.selected()!=SignType.IGNI
     ||effectiveForm(p,SignType.IGNI,r.breathSlot)!=2||p.getServer().getTicks()>=r.breathLease
     ||p.getInventory().selectedSlot!=r.breathSelectedSlot||p.getMainHandStack()!=r.breathMain
     ||p.getOffHandStack()!=r.breathOff||p.getMainHandStack().getItem()!=r.breathMainType
     ||p.getOffHandStack().getItem()!=r.breathOffType||!state.spend(SignTechniques.drain(SignType.IGNI,level(p,SignType.IGNI,SignPlayerState.Upgrade.COST),
        (SignProgression.shared(p)&SignProgression.SUSTAINED)!=0))){
   r.breathTicks=0;
   state.delayCooldown(SignType.IGNI,SignTechniques.cooldown(SignType.IGNI,2,
      (SignProgression.shared(p)&SignProgression.RECOVERY)!=0));
   return;
  }
  if(r.breathTicks==1){
   float focus=SchoolWeaponEffects.signCast(p,SignType.IGNI);
   r.breathDamageMultiplier=SchoolArmor.signDamage(p)+SchoolArmor.signCombo(p)+focus-2;
   SchoolArmor.onCast(p);
  }
  int elapsed=r.breathTicks++;
  if(elapsed%2!=1)return;
  var world=p.getServerWorld();
  var look=p.getRotationVec(1);var eye=p.getEyePos().add(0,-.12,0);
  var end=clipBreath(p,eye,eye.add(look.multiply(range(p,SignType.IGNI))));
  var start=eye.add(look.multiply(Math.min(.35,eye.distanceTo(end))));
  double length=start.distanceTo(end);
  visual(world,p.getId(),SignType.IGNI,2,4,start,end,.45f);
  if(elapsed%20==1)world.playSound(null,p.getBlockPos(),SoundEvents.ITEM_FIRECHARGE_USE,SoundCategory.PLAYERS,.35f,.68f);
  com.witchersbestiary.alchemy.DragonGas.ignite(p,start,end,0);
  if(elapsed%10!=1||length<.01)return;
  int power=level(p,SignType.IGNI,SignPlayerState.Upgrade.POWER);
  for(var target:world.getEntitiesByClass(LivingEntity.class,new Box(start,end).expand(.45),
      e->enemy(p,e)&&breathContact(p,e,start,end)).stream().limit(12).toList())
   hit(p,target,SignType.IGNI,2,StageCombatBalance.signDamage(target,SignType.IGNI,2,power,r.breathDamageMultiplier),0,0,1);
 }

 private static Vec3d clipBreath(ServerPlayerEntity p,Vec3d start,Vec3d end){
  return p.getServerWorld().raycast(new net.minecraft.world.RaycastContext(start,end,
      net.minecraft.world.RaycastContext.ShapeType.COLLIDER,net.minecraft.world.RaycastContext.FluidHandling.NONE,p)).getPos();
 }

 private static boolean breathContact(ServerPlayerEntity p,LivingEntity target,Vec3d start,Vec3d end){
  var box=target.getBoundingBox();
  var expanded=box.expand(.45);
  var entry=expanded.contains(start)?start:expanded.raycast(start,end).orElse(null);
  if(entry==null)return false;
  var contact=new Vec3d(Math.clamp(entry.x,box.minX,box.maxX),Math.clamp(entry.y,box.minY,box.maxY),
      Math.clamp(entry.z,box.minZ,box.maxZ));
  if(contact.subtract(end).dotProduct(end.subtract(start))>1e-8)return false;
  return clipBreath(p,start,contact).squaredDistanceTo(contact)<1e-8;
 }

 private static void tickShield(ServerPlayerEntity player, Runtime runtime){
   if(runtime.shieldTicks>0){
    if(--runtime.shieldTicks==0){
     if(runtime.shield>0)syncQuen(player,runtime.shieldForm,0);
     runtime.shield=0;
    }else if(runtime.shieldTicks%8==0&&runtime.shield>0){
     syncQuen(player,runtime.shieldForm,Math.min(runtime.shieldTicks,12));
    }
   }
 }
 private static void tick(net.minecraft.server.MinecraftServer server){
  for(var player:server.getPlayerManager().getPlayerList()){
   var runtime=runtime(player);
   int now=server.getTicks();
   if(runtime.pressedSign!=null){
    if(!canCastInput(player)||now>=runtime.holdLease||runtime.pressedSign!=state(player).selected())stopInput(player,runtime);
    else if(!runtime.firedHold&&now-runtime.pressTick>=SignTechniques.HOLD_TICKS)fireInput(player,runtime,1,now);
   }
   var selected=state(player).selected();
   double recovery=SignProgression.unlocked(player,selected.name().toLowerCase(Locale.ROOT)+"_regen_asc")?.12:0;
   if(now%10==0)SchoolMastery.updateAttributes(player);
   state(player).tick(1+recovery+SchoolMastery.recovery(player)+(SchoolSkills.has(player,"griffin_1")?.12:0)+.15*SchoolArmor.fraction(player,SchoolArmor.School.GRIFFIN));
   if(!allowed(player)){if(runtime.shield>0)syncQuen(player,runtime.shieldForm,0);runtime.shield=0;runtime.shieldTicks=0;runtime.trapTicks=0;runtime.breathTicks=0;runtime.stormTicks=0;stopInput(player,runtime);}
   if(runtime.shieldTicks>0&&runtime.shieldForm==SPECIAL&&
      (runtime.pressedSign!=SignType.QUEN||!state(player).spend(SignTechniques.drain(SignType.QUEN,
       level(player,SignType.QUEN,SignPlayerState.Upgrade.COST),(SignProgression.shared(player)&SignProgression.SUSTAINED)!=0))))
    stopInput(player,runtime);
   tickShield(player,runtime);
   if(runtime.trapTicks>0){
    runtime.trapTicks--;
    if(server.getTicks()%10==0) {
     tickTrap(player,runtime);
     float radius=(float)runtime.castTrapRadius;
     for(var center:runtime.traps)visual(player.getServerWorld(),player.getId(),SignType.YRDEN,runtime.trapForm==SPECIAL?9:runtime.trapForm,
         Math.min(runtime.trapTicks,12),center,center,radius,runtime.trapDamageMultiplier);
    }
   }
   tickBreath(player,runtime);
   tickStorm(player,runtime);
   if(server.getTicks()%10==0){sync(player);syncMastery(player);}
  }
  if(!REDIRECTS.isEmpty())updateRedirects(server);
  if(server.getTicks()%20==0){
   SignLedger.get(server).markDirty();
   int now=server.getTicks();
   DISARMS.values().removeIf(disarm->disarm.until()<=now);
   AXII_IMMUNITY.values().removeIf(until->until<=now);
   STORM_HITS.entrySet().removeIf(entry->entry.getValue().next()+20<server.getOverworld().getTime());
   RESONANT.values().removeIf(until->until<server.getOverworld().getTime());
   TRAP_HITS.entrySet().removeIf(e->{var world=server.getWorld(e.getValue().dimension());return world==null||e.getValue().next()+40<world.getTime();});
   BURNS.entrySet().removeIf(e->{var world=server.getWorld(e.getValue().dimension());return world==null||e.getValue().until<world.getTime();});
   EXPOSED.entrySet().removeIf(e->e.getValue()<server.getOverworld().getTime());
   CALM.entrySet().removeIf(e->e.getValue()+80<server.getOverworld().getTime());
  }
 }
 public static void initialize(){
  SchoolSkills.initialize();
  SignPackets.initialize();
  net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player,world,hand,target,hit)->
      disarmed(player)?ActionResult.FAIL:ActionResult.PASS);
  net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player,world,hand)->{
   var held=player.getStackInHand(hand);
   return disarmed(player)&&offensiveItem(held)?TypedActionResult.fail(held):TypedActionResult.pass(held);
  });
  SignSkillPointCommands.initialize();
  net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer,newPlayer,alive)->{ACTIVE.remove(newPlayer.getUuid());clearBurns(newPlayer.getServer(),newPlayer.getUuid());state(newPlayer).resetProtocol();sync(newPlayer);syncMastery(newPlayer);});
  net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((entity,source)->{if(entity instanceof ServerPlayerEntity player){
   var previous=ACTIVE.remove(player.getUuid());
   if(previous!=null&&previous.breathTicks>0)state(player).delayCooldown(SignType.IGNI,SignType.IGNI.cooldown);
   DISARMS.remove(player.getUuid());clearBurns(player.getServer(),player.getUuid());
  }});
  net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register(
      (player,origin,destination)->{DISARMS.remove(player.getUuid());runtime(player);});
  ServerPlayConnectionEvents.JOIN.register((h,sender,server)->{state(h.player).resetProtocol();ACTIVE.remove(h.player.getUuid());sync(h.player);syncMastery(h.player);});

  ServerPlayConnectionEvents.DISCONNECT.register((h,s)->{
   var previous=ACTIVE.remove(h.player.getUuid());
   if(previous!=null&&previous.breathTicks>0)state(h.player).delayCooldown(SignType.IGNI,SignType.IGNI.cooldown);DISARMS.entrySet().removeIf(entry->entry.getKey().equals(h.player.getUuid())||entry.getValue().caster()==h.player);clearBurns(s,h.player.getUuid());SignLedger.get(s).markDirty();});
  ServerLifecycleEvents.SERVER_STOPPING.register(server->clearBurns(server,null));
  ServerLifecycleEvents.SERVER_STOPPED.register(s->{ACTIVE.clear();CALM.clear();EXPOSED.clear();BURNS.clear();TRAP_HITS.clear();REDIRECTS.clear();STORM_HITS.clear();RESONANT.clear();DISARMS.clear();AXII_IMMUNITY.clear();});
  ServerTickEvents.END_SERVER_TICK.register(SignManager::tick);
 }
}
