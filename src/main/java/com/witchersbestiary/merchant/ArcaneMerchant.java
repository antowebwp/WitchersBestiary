package com.witchersbestiary.merchant;

import com.witchersbestiary.combat.MonsterCategory;
import com.witchersbestiary.registry.ModItems;
import net.minecraft.entity.*;import net.minecraft.entity.mob.PathAwareEntity;import net.minecraft.entity.player.PlayerEntity;import net.minecraft.entity.data.*;import net.minecraft.item.*;import net.minecraft.nbt.*;import net.minecraft.util.*;import net.minecraft.util.math.BlockPos;import net.minecraft.world.World;
import software.bernie.geckolib.animatable.GeoEntity;import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;import software.bernie.geckolib.animation.*;
import java.util.*;

public final class ArcaneMerchant extends PathAwareEntity implements GeoEntity {
 public enum Mode { VILLAGE, WANDERING }
 public enum Outfit {
  NORTHERN, HERBALIST, RELIC;
  private static final Outfit[] VALUES = values();
  static Outfit byId(int id) { return id >= 0 && id < VALUES.length ? VALUES[id] : NORTHERN; }
 }
 private static final TrackedData<Byte> OUTFIT = DataTracker.registerData(ArcaneMerchant.class, TrackedDataHandlerRegistry.BYTE);
 private static final TrackedData<Float> GROUND_SPEED = DataTracker.registerData(ArcaneMerchant.class, TrackedDataHandlerRegistry.FLOAT);
 private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.merchant.idle");
 private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.merchant.walk");
 private static final RawAnimation GREET = RawAnimation.begin().thenPlay("animation.merchant.greet");
 private int groundMotionTicks;
 public static final class Offer {public final String id;public final ItemStack result;public final long price;public int stock;public final boolean payout;public final String category;Offer(String id,ItemStack result,long price,int stock,boolean payout,String category){this.payout=payout;this.category=category;this.id=id;this.result=result;this.price=price;this.stock=stock;}}
 private static final TrackedData<Boolean> TRADING=DataTracker.registerData(ArcaneMerchant.class,TrackedDataHandlerRegistry.BOOLEAN);
 private final AnimatableInstanceCache cache=software.bernie.geckolib.util.GeckoLibUtil.createInstanceCache(this);
 public static final long VILLAGE_ROTATION = 72000L;
 static final long WANDERING_STAY = 4 * 24000L;
 private Mode mode=Mode.WANDERING;private String village="";private BlockPos home;private long departureAt,restockAt;private final List<Offer> offers=new ArrayList<>();
 public ArcaneMerchant(EntityType<? extends PathAwareEntity> type,World world){super(type,world);setPersistent();if(!world.isClient)chooseOutfit();}
 private void chooseOutfit() {
  // Use the spawn UUID so selecting clothes does not consume the economy's RNG.
  dataTracker.set(OUTFIT, (byte)Math.floorMod(getUuid().hashCode(), Outfit.VALUES.length));
 }
 public Outfit outfit() { return Outfit.byId(dataTracker.get(OUTFIT)); }
 public float groundSpeed() { return dataTracker.get(GROUND_SPEED); }
 @Override public EntityData initialize(net.minecraft.world.ServerWorldAccess world, net.minecraft.world.LocalDifficulty difficulty,
                                       SpawnReason reason, EntityData data) {
  chooseOutfit();
  return super.initialize(world, difficulty, reason, data);
 }
 public Mode mode(){return mode;}public String village(){return village;}public List<Offer> offers(){if(offers.isEmpty()&&!getWorld().isClient)generateOffers();return Collections.unmodifiableList(offers);}
 public void village(String identity,BlockPos pos){mode=Mode.VILLAGE;village=identity;home=pos.toImmutable();offers.clear();generateOffers();restockAt=getWorld().getTime()+TradeCatalog.rotation;}
 public boolean trading(){return getWorld() instanceof net.minecraft.server.world.ServerWorld w&&w.getPlayers(p->p.currentScreenHandler instanceof MerchantHandler h&&h.merchant()==this).size()>0;}
 @Override protected void initDataTracker(DataTracker.Builder b){super.initDataTracker(b);b.add(TRADING,false);b.add(OUTFIT,(byte)0);b.add(GROUND_SPEED,0f);}
 @Override protected void initGoals(){goalSelector.add(0,new net.minecraft.entity.ai.goal.SwimGoal(this));goalSelector.add(4,new net.minecraft.entity.ai.goal.WanderAroundFarGoal(this,.5){public boolean canStart(){return !trading()&&(home==null||getPos().squaredDistanceTo(home.toCenterPos())<144)&&super.canStart();}public boolean shouldContinue(){return !trading()&&(home==null||getPos().squaredDistanceTo(home.toCenterPos())<196)&&super.shouldContinue();}});goalSelector.add(3,new net.minecraft.entity.ai.goal.LookAtEntityGoal(this,PlayerEntity.class,6));goalSelector.add(6,new net.minecraft.entity.ai.goal.LookAroundGoal(this));}
 @Override protected ActionResult interactMob(PlayerEntity player,Hand hand){if(player instanceof net.minecraft.server.network.ServerPlayerEntity p&&p.isSneaking()){com.witchersbestiary.fist.Tournaments.open(p,this);return ActionResult.SUCCESS;}if(player instanceof net.minecraft.server.network.ServerPlayerEntity p&&!com.witchersbestiary.fist.FistFights.busy(p)){p.sendMessage(net.minecraft.text.Text.translatable("tournament.witchersbestiary.hint"),false);getNavigation().stop();var opened=p.openHandledScreen(new net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory<Integer>(){public Integer getScreenOpeningData(net.minecraft.server.network.ServerPlayerEntity player){return getId();}public net.minecraft.text.Text getDisplayName(){return getName();}public net.minecraft.screen.ScreenHandler createMenu(int sync,net.minecraft.entity.player.PlayerInventory inventory,PlayerEntity owner){return new MerchantHandler(sync,inventory,getId());}});if(opened.isPresent())triggerAnim("merchant","greet");}return ActionResult.SUCCESS;}
 @Override public void tick(){double x=getX(), z=getZ();
  super.tick();if(getWorld().isClient)return;
  double dx=getX()-x, dz=getZ()-z, traveled=dx*dx+dz*dz;
  if (!isOnGround() || traveled>1) groundMotionTicks=0;
  else if (traveled>.000144) groundMotionTicks=3;
  else groundMotionTicks=Math.max(0,groundMotionTicks-1);
  if (groundMotionTicks==0) dataTracker.set(GROUND_SPEED,0f);
  else if (traveled>.000144) dataTracker.set(GROUND_SPEED,Math.round(Math.sqrt(traveled)*200)*.005f);
  if(mode==Mode.WANDERING&&departureAt==0)departureAt=getWorld().getTime()+WANDERING_STAY;boolean active=trading();dataTracker.set(TRADING,active);if(mode==Mode.VILLAGE&&getWorld().getTime()>=restockAt)rotateOffers();if(active){getNavigation().stop();return;}if(mode==Mode.VILLAGE&&home!=null&&age%100==0&&getPos().squaredDistanceTo(home.toCenterPos())>100)getNavigation().startMovingTo(home.getX()+.5,home.getY(),home.getZ()+.5,.65);if(mode==Mode.WANDERING&&getWorld().getTime()>=departureAt){
  MerchantSpawns.depart((net.minecraft.server.world.ServerWorld)getWorld(),this);
  discard();
 }}
 long departureAt(){return departureAt==0?getWorld().getTime()+WANDERING_STAY:departureAt;}
 void arrive(){departureAt=getWorld().getTime()+WANDERING_STAY;}
 long capital;
 private void generateOffers(){TradeCatalog.populate(this,offers);}
 private void rotateOffers(){
  offers.clear();
  generateOffers();
  restockAt=getWorld().getTime()+TradeCatalog.rotation;
 }
 @Override public void writeCustomDataToNbt(NbtCompound n){super.writeCustomDataToNbt(n);n.putByte("MerchantOutfit",dataTracker.get(OUTFIT));offers();n.putLong("Capital",capital);n.putString("MerchantMode",mode.name());n.putString("MerchantVillage",village);if(home!=null)n.putLong("MerchantHome",home.asLong());if(mode==Mode.WANDERING)n.putLong("MerchantDeparture",departureAt());if(mode==Mode.VILLAGE)n.putLong("MerchantRotation",restockAt);var list=new NbtList();for(var o:offers){var row=new NbtCompound();row.putString("Id",o.id);row.put("Item",o.result.encode(getRegistryManager()));row.putLong("Price",o.price);row.putInt("Stock",o.stock);row.putBoolean("Payout",o.payout);row.putString("Category",o.category);list.add(row);}n.put("MerchantOffers",list);}
 @Override public void readCustomDataFromNbt(NbtCompound n){super.readCustomDataFromNbt(n);dataTracker.set(OUTFIT,(byte)Outfit.byId(n.getInt("MerchantOutfit")).ordinal());mode=n.getString("MerchantMode").equals("VILLAGE")?Mode.VILLAGE:Mode.WANDERING;village=n.getString("MerchantVillage");home=n.contains("MerchantHome")?BlockPos.fromLong(n.getLong("MerchantHome")):null;departureAt=n.contains("MerchantDeparture")?n.getLong("MerchantDeparture"):getWorld().getTime()+Math.max(0,WANDERING_STAY-Math.max(0,n.getLong("MerchantAge")));restockAt=n.contains("MerchantRotation")?n.getLong("MerchantRotation"):getWorld().getTime()+TradeCatalog.rotation;offers.clear();if(!n.contains("Capital")){generateOffers();return;}capital=Math.max(0,n.getLong("Capital"));var list=n.getList("MerchantOffers",10);for(int i=0;i<Math.min(160,list.size());i++){var row=list.getCompound(i);var stack=ItemStack.fromNbt(getRegistryManager(),row.getCompound("Item")).orElse(ItemStack.EMPTY);if(!stack.isEmpty()&&row.getLong("Price")>0&&row.getInt("Stock")>=0)offers.add(new Offer(row.getString("Id"),stack,row.getLong("Price"),Math.min(64,row.getInt("Stock")),row.getBoolean("Payout"),row.getString("Category")));}}
 @Override public void registerControllers(AnimatableManager.ControllerRegistrar registrar) {
  var controller=new AnimationController<>(this,"merchant",4,state->{
   var active=state.getController();
   float speed=groundSpeed();
   boolean moving=!dataTracker.get(TRADING)&&speed>0;
   if (active.getTriggeredAnimation()!=null) {
    active.setAnimationSpeed(1);
    active.transitionLength(0);
    return PlayState.CONTINUE;
   }
   active.transitionLength(3);
   active.setAnimationSpeed(moving?Math.clamp(speed/.047,.55,2.8):1);
   return state.setAndContinue(moving?WALK:IDLE);
  });
  controller.receiveTriggeredAnimations();
  controller.triggerableAnim("greet",GREET);
  registrar.add(controller);
 }
 @Override public AnimatableInstanceCache getAnimatableInstanceCache(){return cache;}
}
