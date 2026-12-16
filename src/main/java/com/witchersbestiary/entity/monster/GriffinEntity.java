package com.witchersbestiary.entity.monster;

import com.witchersbestiary.combat.*;
import com.witchersbestiary.config.ModConfig;
import com.witchersbestiary.entity.ai.CombatMotion;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.goal.*;
import net.minecraft.entity.attribute.*;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

/** One persistent hitbox; finite aerial circuit, committed dive, damage-forced grounding. */
public final class GriffinEntity extends HostileEntity implements GeoEntity,CategorizedMonster,Stunnable {
 private static final net.minecraft.entity.data.TrackedData<Boolean> STUN=net.minecraft.entity.data.DataTracker.registerData(GriffinEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
 private static final net.minecraft.entity.data.TrackedData<Boolean> AIR=net.minecraft.entity.data.DataTracker.registerData(GriffinEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
 private static final net.minecraft.entity.data.TrackedData<Boolean> GLIDE=net.minecraft.entity.data.DataTracker.registerData(GriffinEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
 private static final net.minecraft.entity.data.TrackedData<Boolean> RAGE=net.minecraft.entity.data.DataTracker.registerData(GriffinEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
 private static final net.minecraft.entity.data.TrackedData<Boolean> GROUND_MOVING=net.minecraft.entity.data.DataTracker.registerData(GriffinEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
 private static final RawAnimation HURT=RawAnimation.begin().thenPlay("animation.griffin.hurt");
 private int groundMotionTicks;
 private final AnimatableInstanceCache cache=GeckoLibUtil.createInstanceCache(this);
 private static final double BASE_SCALE=2;
 private final CombatMotion motion=new CombatMotion();
 public enum Action {
  NONE,CLAW_ATTACK,BITE,WING_ATTACK,WING_RIGHT,WING_SPIN,WING_SPIN_RIGHT,LUNGE,ROAR,INTIMIDATE,
  TAKEOFF_PREPARE,TAKEOFF,AIR_CHASE,CIRCLE,DIVE_GRAB_WARNING,DIVE_BEAK_WARNING,DIVE_GRAB,DIVE_BEAK,LANDING,TOUCHDOWN,STAGGER;

  public boolean isDive(){return this==DIVE_GRAB||this==DIVE_BEAK;}
  public boolean isDiveWarning(){return this==DIVE_GRAB_WARNING||this==DIVE_BEAK_WARNING;}
 }
 private static final int GRAB_CONTACT_START=9, GRAB_CONTACT_END=15;
 private static final int BEAK_CONTACT_START=8, BEAK_CONTACT_END=13;
 private LivingEntity groundTarget,diveTarget;
 private boolean preferBeak;
 private Action action=Action.NONE;
 private int actionTick,attackCooldown=20,flightCooldown=35,groundRepath,airTicks,vulnerableTicks,attackChoice,lungeCooldown;
 private static final String ANIMATION_CONTROLLER = "griffin";
 private static final int THREAT_COOLDOWN = 360;
 private int threatCooldown,landingBlockedTicks;
 private final java.util.Set<Vec3d> blockedLandings=new java.util.HashSet<>();
 private final java.util.Set<Integer> wingContacts = new java.util.HashSet<>();
 private float aerialDamage;
 private boolean contact,forcedLanding;
 private Vec3d direction=Vec3d.ZERO,landingPoint=Vec3d.ZERO,divePoint=Vec3d.ZERO;
 public GriffinEntity(EntityType<? extends HostileEntity> type,World world){super(type,world);experiencePoints=35;}
 @Override protected void initDataTracker(net.minecraft.entity.data.DataTracker.Builder b){super.initDataTracker(b);b.add(STUN,false);b.add(AIR,false);b.add(GLIDE,false);b.add(RAGE,false);b.add(GROUND_MOVING,false);}
 @Override public boolean trackedStun(){return dataTracker.get(STUN);}
 @Override public void setTrackedStun(boolean v){dataTracker.set(STUN,v);}
 @Override public MonsterCategory getMonsterCategory(){return MonsterCategory.HYBRID;}
 @Override public int getLimitPerChunk(){return 1;}
 // PathAwareEntity also checks this during natural spawning; HostileEntity rejects bright open ground.
 @Override public float getPathfindingFavor(BlockPos pos,WorldView world){return 0;}
 public boolean isFlying(){return dataTracker.get(AIR);}
 public boolean isEnraged(){return dataTracker.get(RAGE);}
 public Action getAction(){return action;}
 public int getVulnerableTicks(){return vulnerableTicks;}
 public float getAerialDamage(){return aerialDamage;}
 public int getAirTicks(){return airTicks;}
 @Override protected void initGoals(){targetSelector.add(1,new RevengeGoal(this));targetSelector.add(2,new ActiveTargetGoal<>(this,PlayerEntity.class,0,true,false,null));goalSelector.add(6,new WanderAroundFarGoal(this,.7){@Override public boolean canStart(){return getTarget()==null&&action==Action.NONE&&!isFlying()&&super.canStart();}});}
 @Override public CombatState getCombatState(){return Stun.active(this)?CombatState.STUNNED:action==Action.NONE?getTarget()==null?CombatState.IDLE:attackCooldown>0?CombatState.ATTACK_RECOVERY:CombatState.CHASE:CombatState.SPECIAL_ABILITY;}
 @Override public void cancelCombatForStun(){if(action!=Action.NONE)stopTriggeredAnim(ANIMATION_CONTROLLER,null);if(isFlying())vulnerableTicks=60;dataTracker.set(AIR,false);dataTracker.set(GLIDE,false);setNoGravity(false);action=Action.NONE;groundTarget=null;diveTarget=null;attackCooldown=20;flightCooldown=Math.max(flightCooldown,300);getNavigation().stop();setVelocity(Vec3d.ZERO);}
 private void start(Action next){if(!next.isDive()&&!next.isDiveWarning())diveTarget=null;groundTarget=null;groundRepath=0;action=next;actionTick=0;contact=false;wingContacts.clear();getNavigation().stop();setVelocity(Vec3d.ZERO);String clip=switch(next){case CIRCLE,AIR_CHASE->null;case WING_ATTACK->"sweep_left";case WING_RIGHT->"sweep_right";default->next.name().toLowerCase(java.util.Locale.ROOT);};if(clip!=null)triggerAnim(ANIMATION_CONTROLLER,clip);}
 private void finish(){action=Action.NONE;groundTarget=null;diveTarget=null;attackCooldown=ModConfig.attackTicks(isEnraged()?7:11);stopTriggeredAnim(ANIMATION_CONTROLLER,null);}
 private boolean ready(){return !getWorld().isClient&&isAlive()&&!isAiDisabled()&&!Stun.active(this)&&action==Action.NONE&&getTarget()!=null&&getTarget().isAlive();}
 /** Open wings require room before a takeoff. Every touched chunk must already be loaded. */
 public boolean hasFlightClearance(){
  var box=getBoundingBox().expand(getScale()*3.6,0,getScale()*3.6).offset(0,1,0).stretch(0,8.5,0);var w=getWorld();
  if(!w.isSkyVisible(getBlockPos().up(3))||!w.getWorldBorder().contains(box))return false;
  for(int x=MathHelper.floor(box.minX)>>4;x<=MathHelper.floor(box.maxX)>>4;x++)for(int z=MathHelper.floor(box.minZ)>>4;z<=MathHelper.floor(box.maxZ)>>4;z++)if(!w.isChunkLoaded(new BlockPos(x<<4,getBlockY(),z<<4)))return false;
  return w.isSpaceEmpty(this,box)&&!w.containsFluid(box);
 }
 public boolean beginTakeoff(){if(!ready()||flightCooldown>0||!isOnGround()||!canSee(getTarget())||squaredDistanceTo(getTarget())>1600||!hasFlightClearance())return false;landingPoint=getPos();aerialDamage=0;airTicks=0;forcedLanding=false;flightCooldown=ModConfig.abilityTicks(300);start(Action.TAKEOFF_PREPARE);return true;}
 public boolean beginGroundAttack(Action next){
  boolean valid=next==Action.CLAW_ATTACK||next==Action.BITE||next==Action.LUNGE||isWingAction(next);
  if(!valid||!ready()||isFlying()||attackCooldown>0)return false;
  var target=getTarget();
  double maxReach=next==Action.LUNGE?8.5:isWingAction(next)?3.9:2.8;
  if(!canSee(target)||!CombatMotion.meleeHeight(this,target)||CombatMotion.distance(this,target)>reach(maxReach))return false;
  direction=Vec3d.fromPolar(0,getYaw());
  start(next);
  if(threatCooldown==0)threatCooldown=THREAT_COOLDOWN;
  groundTarget=target;
  return true;
 }
 private void beginThreat(Action threat,LivingEntity target){
  threatCooldown=THREAT_COOLDOWN;
  direction=Vec3d.fromPolar(0,getYaw());
  start(threat);
  groundTarget=target;
 }
 private static boolean isSpin(Action action){
  return action==Action.WING_SPIN||action==Action.WING_SPIN_RIGHT;
 }
 private static boolean isWingAction(Action action){
  return isSpin(action)||action==Action.WING_ATTACK||action==Action.WING_RIGHT;
 }
 /** Sample the leading edge from shoulder to primary feathers as the committed wing crosses its arc. */
 private void sweepWing(int first){
  boolean spin=isSpin(action);
  int side=action==Action.WING_RIGHT||action==Action.WING_SPIN_RIGHT?1:-1;
  double radius=reach(spin?3.65:3.85);
  double start=spin?70:24, step=spin?23:22;
  double angle=start+(actionTick-first)*step;
  double scale=getScale();
  Vec3d shoulder=getPos().add(direction.multiply(.25*scale)).add(0,1.34*scale,0);
  testWingContact(groundTarget,shoulder,radius,angle,step,side,scale,spin);
  var bystanders=getWorld().getEntitiesByClass(PlayerEntity.class,
          getBoundingBox().expand(radius,.25,radius),victim->victim!=groundTarget);
  for(var victim:bystanders)testWingContact(victim,shoulder,radius,angle,step,side,scale,spin);
 }
 private void testWingContact(LivingEntity victim,Vec3d shoulder,double radius,double angle,double step,
                             int side,double scale,boolean spin){
  if(victim==null||!canTarget(victim)||isTeammate(victim)||wingContacts.contains(victim.getId())
          ||!CombatMotion.meleeHeight(this,victim)||!canSee(victim))return;
  var box=victim.getBoundingBox().expand(.28*scale);
  for(int sample=0;sample<=3;sample++){
   Vec3d radial=direction.rotateY((float)Math.toRadians(side*(angle-step*sample/3)));
   Vec3d inner=shoulder.add(radial.multiply(.6*scale));
   Vec3d tip=shoulder.add(radial.multiply(radius)).add(0,-.77*scale,0);
   if(!box.contains(inner)&&box.raycast(inner,tip).isEmpty())continue;
   wingContacts.add(victim.getId());
   if(victim.damage(getDamageSources().mobAttack(this),spin?11:9))
    victim.takeKnockback(1.2,getX()-victim.getX(),getZ()-victim.getZ());
   return;
  }
 }
 private double reach(double base){return base*(1+Math.max(0,getScale()-1)*.65);}
 private boolean hit(LivingEntity target,float damage,double reach,double sector,double knockback){if(!CombatMotion.contact(this,target,direction,reach(reach),sector))return false;boolean hit=target.damage(getDamageSources().mobAttack(this),damage);if(hit&&knockback>0)target.takeKnockback(knockback,getX()-target.getX(),getZ()-target.getZ());return hit||target.isBlocking();}
 private boolean flyStep(Vec3d step){if(!CombatMotion.safeStep(this,step,false))return false;setVelocity(step);velocityModified=true;return true;}
 private boolean safeLanding(Vec3d pos){var w=getWorld();var box=getBoundingBox().offset(pos.subtract(getPos()));int support=Math.max(1,MathHelper.floor(getWidth()*.5));if(!w.getWorldBorder().contains(box))return false;for(int x=MathHelper.floor(box.minX)>>4;x<=MathHelper.floor(box.maxX)>>4;x++)for(int z=MathHelper.floor(box.minZ)>>4;z<=MathHelper.floor(box.maxZ)>>4;z++)if(!w.isChunkLoaded(new BlockPos(x<<4,MathHelper.floor(pos.y),z<<4)))return false;for(BlockPos foot:BlockPos.iterate(BlockPos.ofFloored(pos).add(-support,-1,-support),BlockPos.ofFloored(pos).add(support,-1,support))){if(!w.isChunkLoaded(foot)||!w.getBlockState(foot).isSolidBlock(w,foot))return false;}return w.isSpaceEmpty(this,box)&&!w.containsFluid(box);}
 /** Lure requests reuse the existing collision-checked landing state; combat always takes precedence. */
 public boolean approachLureLanding(Vec3d point){if(getTarget()!=null||!isFlying()||Stun.active(this)||!safeLanding(point))return false;landingPoint=point;if(action!=Action.LANDING){blockedLandings.clear();landingBlockedTicks=0;start(Action.LANDING);}return true;}
 private Vec3d findLanding(boolean preferHome){
  if(preferHome&&!blockedLandings.contains(landingPoint)&&safeLanding(landingPoint))return landingPoint;
  var world=getWorld();
  for(int ring=0;ring<=12;ring+=3)for(int i=0;i<(ring==0?1:8);i++){
   var column=BlockPos.ofFloored(getX()+Math.cos(i*Math.PI/4)*ring,getY(),getZ()+Math.sin(i*Math.PI/4)*ring);
   if(!world.isChunkLoaded(column))continue;
   Vec3d point=new Vec3d(column.getX()+.5,world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,column.getX(),column.getZ()),column.getZ()+.5);
   if(!blockedLandings.contains(point)&&Math.abs(point.y-getY())<20&&safeLanding(point))return point;
  }
  return !blockedLandings.contains(landingPoint)&&safeLanding(landingPoint)?landingPoint:null;
 }
 private void beginLanding(boolean forced){
  if(action==Action.LANDING){forcedLanding|=forced;return;}
  forcedLanding|=forced;
  blockedLandings.clear();
  Vec3d point=findLanding(forcedLanding);
  if(point==null){touchDown();return;}
  landingPoint=point;
  landingBlockedTicks=0;
  start(Action.LANDING);
 }
 private void touchDown(){if(getWorld() instanceof ServerWorld world&&safeLanding(landingPoint)&&getPos().squaredDistanceTo(landingPoint)<4){
  world.spawnParticles(new net.minecraft.particle.BlockStateParticleEffect(net.minecraft.particle.ParticleTypes.BLOCK,world.getBlockState(getBlockPos().down())),getX(),getY()+.12,getZ(),18,1,.08,1,.12);
 }dataTracker.set(AIR,false);dataTracker.set(GLIDE,false);setNoGravity(false);setVelocity(Vec3d.ZERO);airTicks=0;flightCooldown=ModConfig.abilityTicks(forcedLanding?220:100);if(forcedLanding){vulnerableTicks=60;start(Action.STAGGER);}else {
  motion.resetRoute();
  stopTriggeredAnim(ANIMATION_CONTROLLER,null);
  start(Action.TOUCHDOWN);
 }playSound(SoundEvents.ENTITY_RAVAGER_STEP,1,.7f);}
 private void aerialTick(LivingEntity target){
  boolean committed=action.isDiveWarning()||action.isDive();
  if(committed)target=diveTarget;
  if(++airTicks>180&&action!=Action.LANDING)beginLanding(false);
  if((target==null||!target.isAlive()||(committed&&(target.getWorld()!=getWorld()||!canTarget(target))))&&action!=Action.LANDING)beginLanding(false);
  if(!isFlying())return;
  actionTick++;getNavigation().stop();
  switch(action){
   case TAKEOFF->{
    if(actionTick==2||actionTick==13)playSound(SoundEvents.ENTITY_ENDER_DRAGON_FLAP,.75f,.92f);
    if(!flyStep(new Vec3d(0,.46,0))){beginLanding(false);break;}
    if(actionTick>=20){stopTriggeredAnim(ANIMATION_CONTROLLER,null);start(Action.AIR_CHASE);}
   }
   case AIR_CHASE,CIRCLE->{
    if(airTicks%16==4&&!dataTracker.get(GLIDE))playSound(SoundEvents.ENTITY_ENDER_DRAGON_FLAP,.45f,1.1f);
    double orbit=airTicks*.105;
    Vec3d goal=target.getPos().add(Math.cos(orbit)*5.7,10,Math.sin(orbit)*5.7);
    Vec3d delta=goal.subtract(getPos());
    Vec3d horizontal=delta.multiply(1,0,1);
    if(horizontal.lengthSquared()>.54*.54)horizontal=horizontal.normalize().multiply(.54);
    double climb=MathHelper.clamp(delta.y*.18,-.27,.36);
    direction=CombatMotion.face(this,getPos().add(horizontal),12);
    dataTracker.set(GLIDE,airTicks%42>=21);
    if(!flyStep(horizontal.add(0,climb,0))
        &&!flyStep(horizontal.rotateY(.95f).add(0,.16,0))
        &&!flyStep(horizontal.rotateY(-.95f).add(0,.16,0))
        &&!flyStep(new Vec3d(0,.24,0))){beginLanding(false);break;}
    if(actionTick>=72&&canSee(target)&&squaredDistanceTo(target)<=18*18){
     double horizontalDistance=target.getPos().subtract(getPos()).horizontalLength();
     boolean beak=horizontalDistance>=3&&preferBeak;
     preferBeak=!beak;
     dataTracker.set(GLIDE,false);
     diveTarget=target;
     start(beak?Action.DIVE_BEAK_WARNING:Action.DIVE_GRAB_WARNING);
     playSound(SoundEvents.ENTITY_ENDER_DRAGON_GROWL,1,.96f);
    }
   }
   case DIVE_GRAB_WARNING,DIVE_BEAK_WARNING->{
    setVelocity(0,-.03,0);
    if(actionTick<=7)divePoint=motion.lead(target,10,1.4).add(0,.3,0);
    // Aim through the whole warning, then keep the locked path and the rig aligned.
    CombatMotion.face(this,divePoint,18);
    if(actionTick>=11){
     boolean grab=action==Action.DIVE_GRAB_WARNING;
     Vec3d approach=divePoint.subtract(getPos()).multiply(1,0,1);
     double standoff=Math.min(approach.horizontalLength()*.65,(grab?.65:1.43)*getScale());
     divePoint=divePoint.subtract(approach.normalize().multiply(standoff));
     start(grab?Action.DIVE_GRAB:Action.DIVE_BEAK);
     direction=divePoint.subtract(getPos()).normalize();
     CombatMotion.holdFacing(this,direction);
    }
   }
   case DIVE_GRAB,DIVE_BEAK->{
    CombatMotion.holdFacing(this,direction);
    Vec3d step=direction.multiply(isEnraged()?1.05:.95);
    if(!contact)tryDiveContact(target);
    if(!flyStep(step)||actionTick>=22||getY()<=divePoint.y+.25)beginLanding(false);
   }
   case LANDING->{
    if(actionTick>80){touchDown();break;}
    Vec3d delta=landingPoint.subtract(getPos());
    if(delta.horizontalLengthSquared()<1&&getY()<=landingPoint.y+.3&&safeLanding(landingPoint)){
     touchDown();
     break;
    }
    Vec3d horizontal=delta.multiply(1,0,1);
    if(horizontal.horizontalLengthSquared()>.32*.32)horizontal=horizontal.normalize().multiply(.32);
    double y=MathHelper.clamp(delta.y*.15,-.23,.18);
    if(flyStep(horizontal.add(0,y,0)))landingBlockedTicks=0;
    else{
     setVelocity(Vec3d.ZERO);
     if(++landingBlockedTicks>=6){
      blockedLandings.add(landingPoint);
      Vec3d alternative=findLanding(false);
      if(alternative==null){touchDown();break;}
      landingPoint=alternative;
      landingBlockedTicks=0;
     }
    }
   }
   default->beginLanding(false);
  }
 }
 @Override public void tick(){
  double previousX=getX(),previousZ=getZ();
  super.tick();
  if(!(getWorld() instanceof ServerWorld)||!isAlive())return;
  boolean displaced=horizontalDisplacement(previousX,previousZ)>.000225;
  groundMotionTicks=!isFlying()&&isOnGround()?(displaced?3:Math.max(0,groundMotionTicks-1)):0;
  dataTracker.set(GROUND_MOVING,groundMotionTicks>0);
  if(attackCooldown>0)attackCooldown--;if(flightCooldown>0)flightCooldown--;if(vulnerableTicks>0)vulnerableTicks--;if(lungeCooldown>0)lungeCooldown--;if(threatCooldown>0)threatCooldown--;if(Stun.active(this)){cancelCombatForStun();return;}if(isAiDisabled()){if(action!=Action.NONE||isFlying())cancelCombatForStun();return;}var target=action.isDiveWarning()||action.isDive()?diveTarget:getTarget()==null||groundTarget==null?getTarget():groundTarget;motion.sample(this,target);setAttacking(target!=null&&target.isAlive());
  if(!isEnraged()&&getHealth()<getMaxHealth()*.3f){dataTracker.set(RAGE,true);getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(ModConfig.speed(.37));if(!isFlying()&&action==Action.NONE&&target!=null&&target.isAlive()
        &&CombatMotion.distance(this,target)<reach(6))beginThreat(Action.ROAR,target);}
  if(isFlying()){aerialTick(target);return;}
  if(action!=Action.NONE){actionTick++;getNavigation().stop();setVelocity(0,getVelocity().y,0);if(action==Action.STAGGER){
    if(!isOnGround()&&!isTouchingWater()){
     if(vulnerableTicks>0)actionTick=0;
     else finish();
    }else if(actionTick>=30)finish();
    return;
   }if(action==Action.ROAR||action==Action.INTIMIDATE){
    if(target==null||!target.isAlive()||!canTarget(target)){finish();return;}
    if(actionTick<=5)direction=CombatMotion.face(this,target.getPos(),15);
    else CombatMotion.holdFacing(this,direction);
    if(actionTick==7)playSound(SoundEvents.ENTITY_RAVAGER_ROAR,1.45f,action==Action.ROAR?.72f:.88f);
    if(actionTick>=(action==Action.ROAR?18:22)){finish();attackCooldown=0;}
    return;
   }if(target==null||!target.isAlive()||target.getWorld()!=getWorld()||!canTarget(target)){finish();return;}
   if(action==Action.TAKEOFF_PREPARE){
    direction=CombatMotion.face(this,target.getPos(),10);
    if(actionTick>=14){
     if(!isOnGround()||!hasFlightClearance()){finish();return;}
     dataTracker.set(AIR,true);
     setNoGravity(true);
     start(Action.TAKEOFF);
    }
    return;
   }
   boolean wing=isWingAction(action);
   int windup=switch(action){case CLAW_ATTACK->7;case BITE->11;default->8;};
   if(!wing&&actionTick<=windup-3)direction=CombatMotion.face(this,motion.lead(target,action==Action.LUNGE?7:0,1.8),22);
   else CombatMotion.holdFacing(this,direction);
   if(wing){
    int first=isSpin(action)?9:7;
    if(actionTick==first)playSound(SoundEvents.ENTITY_ENDER_DRAGON_FLAP,.95f,.79f);
    if(actionTick>=first&&actionTick<=first+4)sweepWing(first);
   }else if(action==Action.LUNGE&&actionTick>=4&&actionTick<=10&&!contact){
    CombatMotion.safeStep(this,direction.multiply(.91),true);
    if(actionTick>=windup)contact=hit(target,10,2.5,.44,.66);
   }else if(actionTick==windup){
    if(action==Action.BITE)playSound(SoundEvents.ENTITY_FOX_BITE,.9f,.67f);
    hit(target,action==Action.BITE?13:7,2.8,.25,action==Action.BITE?.35:0);
   }
   if(action==Action.CLAW_ATTACK&&actionTick==windup+11){
    direction=CombatMotion.face(this,target.getPos(),25);
    hit(target,7,2.8,.25,.35);
   }
   int duration=switch(action){
    case CLAW_ATTACK->23;
    case BITE->28;
    case LUNGE,WING_SPIN,WING_SPIN_RIGHT->20;
    default->19;
   };
   if(actionTick>=duration){
    finish();
    attackCooldown=0;
   }
   return;
  }
  if(target==null||!target.isAlive()||target.getWorld()!=getWorld()||!canTarget(target))return;
  double distance=CombatMotion.distance(this,target);
  if((age+getId())%(isEnraged()?49:82)==0&&distance<reach(6))
   playSound(SoundEvents.ENTITY_RAVAGER_AMBIENT,.35f,.84f);
  Vec3d forward=Vec3d.fromPolar(0,getYaw());
  Vec3d offset=target.getPos().subtract(getPos()).multiply(1,0,1).normalize();
  double front=forward.dotProduct(offset);
  boolean left=forward.rotateY(-MathHelper.HALF_PI).dotProduct(offset)>=0;
  if(threatCooldown==0&&isOnGround()&&distance<=reach(5)&&canSee(target)){
   beginThreat(Action.INTIMIDATE,target);
   return;
  }
  if(attackCooldown==0&&front>-.94&&distance<=reach(3.75)&&canSee(target)){
   boolean favorWing=front<.55||distance>reach(2.8);
   Action next;
   if(favorWing&&front<.93&&(distance>reach(2.8)||random.nextInt(5)!=0)){
    next=front<-.25?(left?Action.WING_SPIN:Action.WING_SPIN_RIGHT):(left?Action.WING_ATTACK:Action.WING_RIGHT);
    if(beginGroundAttack(next))return;
   }else if(distance<=reach(2.8)&&front>=.25){
    next=attackChoice++%2==0?Action.CLAW_ATTACK:Action.BITE;
    if(beginGroundAttack(next))return;
   }
  }
  direction=CombatMotion.face(this,target.getPos(),12);
  getLookControl().lookAt(target,30,30);
  if(flightCooldown==0&&squaredDistanceTo(target)>81&&beginTakeoff())return;
  if(lungeCooldown==0&&distance>=reach(3)&&distance<=reach(8.5)&&(motion.retreatingFrom(this)||distance>reach(5.5))
      &&beginGroundAttack(Action.LUNGE)){lungeCooldown=50;return;}
  if(--groundRepath<=0){
   groundRepath=4;
   boolean close=distance<=reach(1.8)&&CombatMotion.meleeHeight(this,target)&&canSee(target);
   if(close)getNavigation().stop();
   else motion.pursue(this,target,isEnraged()?1.2:1.1);
   if(getNavigation().isIdle()&&isOnGround()&&getVelocity().horizontalLengthSquared()<.0064){
    // Keep a usable path when it exists; otherwise test a short-supported flank step.
    Vec3d lateral=direction.rotateY((getId()&1)==0?MathHelper.HALF_PI:-MathHelper.HALF_PI).multiply(.25);
    if(!close&&CombatMotion.safeStep(this,direction.multiply(.25),true))return;
    if(!CombatMotion.safeStep(this,lateral,true))CombatMotion.safeStep(this,lateral.negate(),true);
   }
  }
 }
 /** The same locked heading drives the pose, approach and the two local-space strike volumes. */
 private void tryDiveContact(LivingEntity target){
  boolean grab=action==Action.DIVE_GRAB;
  int first=grab?GRAB_CONTACT_START:BEAK_CONTACT_START;
  int last=grab?GRAB_CONTACT_END:BEAK_CONTACT_END;
  if(actionTick<first||actionTick>last||!canSee(target))return;

  double scale=getScale();
  Vec3d forward=direction.multiply(1,0,1).normalize();
  Vec3d origin=getPos();
  var bounds=target.getBoundingBox();
  boolean touches;
  if(grab){
   Vec3d flank=forward.rotateY(MathHelper.HALF_PI).multiply(.67*scale);
   Vec3d base=origin.add(forward.multiply(.18*scale)).add(0,.98*scale,0);
   Vec3d paws=origin.add(forward.multiply(1.84*scale)).add(0,.52*scale,0);
   var catchBox=bounds.expand(.52*scale,.33*scale,.52*scale);
   touches=diveContactOnSegment(catchBox,base.add(flank),paws.add(flank),target)
       ||diveContactOnSegment(catchBox,base.subtract(flank),paws.subtract(flank),target);
  }else{
   Vec3d head=origin.add(forward.multiply(1.24*scale)).add(0,.31*scale,0);
   Vec3d bill=origin.add(forward.multiply((1.66+.064*(actionTick-BEAK_CONTACT_START))*scale)).add(0,-.23*scale,0);
   touches=diveContactOnSegment(bounds.expand(.19*scale,.21*scale,.19*scale),head,bill,target);
  }
  if(!touches)return;
  contact=true;
  if(target.damage(getDamageSources().mobAttack(this),15)&&grab)
   target.takeKnockback(.8,getX()-target.getX(),getZ()-target.getZ());
 }

 private boolean diveContactOnSegment(Box bounds,Vec3d from,Vec3d to,LivingEntity target){
  Vec3d contactPoint=bounds.contains(from)?from:bounds.raycast(from,to).orElse(null);
  if(contactPoint==null)return false;
  var targetBox=target.getBoundingBox();
  var nearest=new Vec3d(MathHelper.clamp(contactPoint.x,targetBox.minX,targetBox.maxX),
          MathHelper.clamp(contactPoint.y,targetBox.minY,targetBox.maxY),
          MathHelper.clamp(contactPoint.z,targetBox.minZ,targetBox.maxZ));
  return clearDiveLine(from,contactPoint)&&clearDiveLine(contactPoint,nearest);
 }

 private boolean clearDiveLine(Vec3d from,Vec3d to){
  return from.squaredDistanceTo(to)<1.0e-8||getWorld().raycast(new net.minecraft.world.RaycastContext(from,to,
          net.minecraft.world.RaycastContext.ShapeType.COLLIDER,net.minecraft.world.RaycastContext.FluidHandling.NONE,this))
          .getType()==net.minecraft.util.hit.HitResult.Type.MISS;
 }

 /** Called only after a successful server-side Aard hit with its normal range and line-of-sight checks. */
 public void interruptDive(){
  if(getWorld().isClient||!action.isDive()||!isFlying())return;
  dataTracker.set(AIR,false);
  dataTracker.set(GLIDE,false);
  setNoGravity(false);
  airTicks=0;
  forcedLanding=true;
  vulnerableTicks=65;
  flightCooldown=ModConfig.abilityTicks(220);
  start(Action.STAGGER);
  setVelocity(0,-.48,0);
 }
 public boolean hasTakeoffMeleeProtection(){return !getWorld().isClient&&isAlive()&&!isAiDisabled()&&!Stun.active(this)&&isFlying()&&action==Action.TAKEOFF&&actionTick<20;}
 public static boolean ordinaryMelee(DamageSource source){return source.getAttacker() instanceof LivingEntity&&source.getSource()==source.getAttacker()&&!source.isIn(net.minecraft.registry.tag.DamageTypeTags.IS_PROJECTILE)&&!source.isIn(net.minecraft.registry.tag.DamageTypeTags.IS_EXPLOSION)&&!source.isIn(net.minecraft.registry.tag.DamageTypeTags.BYPASSES_INVULNERABILITY)&&source.isIn(net.minecraft.registry.tag.TagKey.of(net.minecraft.registry.RegistryKeys.DAMAGE_TYPE,net.minecraft.util.Identifier.of("witchersbestiary","takeoff_melee")));}
 @Override public void takeKnockback(double strength,double x,double z){if(!hasTakeoffMeleeProtection())super.takeKnockback(strength,x,z);}
 @Override public boolean damage(DamageSource source,float amount){if(hasTakeoffMeleeProtection()&&ordinaryMelee(source))return false;float before=getHealth();boolean hit=super.damage(source,vulnerableTicks>0?amount*1.3f:amount);if(hit&&isAlive()&&!getWorld().isClient){if(isFlying()){aerialDamage+=Math.max(0,before-getHealth());if(aerialDamage>=18)beginLanding(true);}else if(action==Action.NONE&&!dataTracker.get(GROUND_MOVING))triggerAnim(ANIMATION_CONTROLLER,"hurt");}return hit;}
 @Override public boolean handleFallDamage(float distance,float multiplier,DamageSource source){return false;}
 @Override public void onDeath(DamageSource source){dataTracker.set(AIR,false);dataTracker.set(GLIDE,false);setNoGravity(false);action=Action.NONE;groundTarget=null;diveTarget=null;stopTriggeredAnim(ANIMATION_CONTROLLER,null);super.onDeath(source);}
 @Override public void writeCustomDataToNbt(NbtCompound n){super.writeCustomDataToNbt(n);n.putBoolean("GriffinLargeRig",true);n.putBoolean("GriffinRage",isEnraged());n.putInt("GriffinFlightCooldown",flightCooldown);n.putInt("GriffinThreatCooldown",threatCooldown);n.putBoolean("GriffinPreferBeak",preferBeak);}
 @Override public void readCustomDataFromNbt(NbtCompound n){super.readCustomDataFromNbt(n);preferBeak=n.getBoolean("GriffinPreferBeak");diveTarget=null;var scale=getAttributeInstance(EntityAttributes.GENERIC_SCALE);if(!n.getBoolean("GriffinLargeRig")&&scale.getBaseValue()==1)scale.setBaseValue(BASE_SCALE);dataTracker.set(RAGE,n.getBoolean("GriffinRage"));getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(ModConfig.speed(isEnraged()?.37:.32));threatCooldown=Math.clamp(n.getInt("GriffinThreatCooldown"),0,THREAT_COOLDOWN);flightCooldown=n.contains("GriffinFlightCooldown")?Math.clamp(n.getInt("GriffinFlightCooldown"),40,600):180;dataTracker.set(AIR,false);dataTracker.set(GLIDE,false);setNoGravity(false);action=Action.NONE;attackCooldown=20;}
 @Override public AnimatableInstanceCache getAnimatableInstanceCache(){return cache;}
 private double horizontalDisplacement(double x,double z){
  double dx=getX()-x,dz=getZ()-z;
  return dx*dx+dz*dz;
 }
 @Override public void registerControllers(AnimatableManager.ControllerRegistrar registrar){
  var controller=new AnimationController<>(this,ANIMATION_CONTROLLER,0,state->{
   var active=state.getController();
   boolean moving=dataTracker.get(GROUND_MOVING)
           || !isFlying()&&isOnGround()&&horizontalDisplacement(prevX,prevZ)>.000225;
   var triggered=active.getTriggeredAnimation();
   if(triggered!=null&&(!HURT.equals(triggered)||!moving)){
    active.transitionLength(0);
    return PlayState.CONTINUE;
   }
   if(triggered!=null)stopTriggeredAnim(ANIMATION_CONTROLLER,"hurt");
   active.transitionLength(3);
   if(!isAlive())return state.setAndContinue(RawAnimation.begin().thenPlayAndHold("animation.griffin.death"));
   String gait=isFlying()?dataTracker.get(GLIDE)?"glide":"fly":moving?isAttacking()?"run":"walk":isEnraged()?"rage_idle":"idle";
   return state.setAndContinue(RawAnimation.begin().thenLoop("animation.griffin."+gait));
  });
  controller.receiveTriggeredAnimations();
  for(String clip:new String[]{"claw_attack","bite","sweep_left","sweep_right","wing_spin","wing_spin_right",
      "lunge","roar","intimidate","takeoff_prepare","takeoff","dive_grab_warning","dive_beak_warning","landing","touchdown",
      "dive_grab","dive_beak","stagger"})controller.triggerableAnim(clip,RawAnimation.begin().thenPlay("animation.griffin."+clip));
  controller.triggerableAnim("hurt",HURT);
  registrar.add(controller);
 }
 public static DefaultAttributeContainer.Builder createAttributes(){return HostileEntity.createHostileAttributes().add(EntityAttributes.GENERIC_SCALE,BASE_SCALE).add(EntityAttributes.GENERIC_MAX_HEALTH,180).add(EntityAttributes.GENERIC_ATTACK_DAMAGE,11).add(EntityAttributes.GENERIC_MOVEMENT_SPEED,ModConfig.speed(.32)).add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE,.85).add(EntityAttributes.GENERIC_FOLLOW_RANGE,48).add(EntityAttributes.GENERIC_STEP_HEIGHT,1);}
}
