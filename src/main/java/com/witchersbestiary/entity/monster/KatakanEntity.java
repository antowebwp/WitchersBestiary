package com.witchersbestiary.entity.monster;

import com.witchersbestiary.combat.*;
import com.witchersbestiary.entity.ai.CombatMotion;
import com.witchersbestiary.signs.SignManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.goal.*;
import net.minecraft.entity.attribute.*;
import net.minecraft.entity.damage.*;
import net.minecraft.entity.data.*;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import net.minecraft.world.Heightmap;
import software.bernie.geckolib.animatable.*;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;
import java.util.EnumSet;

/** A controlled bat form of this same persistent entity: no second owner, temporary drops or orphan UUIDs. */
public final class KatakanEntity extends HostileEntity implements GeoEntity,CategorizedMonster, Stunnable {
    private static final net.minecraft.entity.data.TrackedData<Boolean> STUN_FLAG=net.minecraft.entity.data.DataTracker.registerData(KatakanEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
    @Override public boolean trackedStun(){return dataTracker.get(STUN_FLAG);}
    @Override public void setTrackedStun(boolean value){dataTracker.set(STUN_FLAG,value);}

    private static final TrackedData<Boolean> BAT=DataTracker.registerData(KatakanEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private final AnimatableInstanceCache cache=GeckoLibUtil.createInstanceCache(this);
    private static final float[] BAT_THRESHOLDS = {.55f, .35f, .19f};
    private static final float BAT_RECOVERY = .10f;
    private static final int BAT_DURATION = 100;
    private static final int ESCAPE_LOCKOUT = 85;
    private int escapesUsed, escapeCooldown, transformTicks;
    private long batUntil, attackStartedAt;
    private float beastHealth;
    private Vec3d batOrigin=Vec3d.ZERO,chargeDirection=Vec3d.ZERO;
    private int attackAge,cooldown,chargeCooldown,stunTicks,batHurtTicks;
    private Attack attack;
    private LivingEntity attackTarget;
    private boolean firstHit, secondHit;

    private enum Attack {
        SWIPE("swipe", 13, 6, 7, 0, 0, 8, 2.74),
        COMBO("claws", 24, 7, 8, 18, 19, 8, 2.74),
        BITE("bite", 15, 8, 9, 0, 0, 10, 1.75),
        CHARGE("charge", 18, 8, 13, 0, 0, 8, 2.65);

        private final String clip;
        private final int duration, first, firstEnd, followup, followupEnd;
        private final float damage;
        private final double reach;

        Attack(String clip, int duration, int first, int firstEnd, int followup, int followupEnd,
               float damage, double reach) {
            this.clip=clip;
            this.duration=duration;
            this.first=first;
            this.firstEnd=firstEnd;
            this.followup=followup;
            this.followupEnd=followupEnd;
            this.damage=damage;
            this.reach=reach;
        }

        boolean firstWindow(int tick) {return tick>=first&&tick<=firstEnd;}
        boolean followupWindow(int tick) {return followup!=0&&tick>=followup&&tick<=followupEnd;}
    }
    public KatakanEntity(EntityType<? extends HostileEntity> type,World world){super(type,world);experiencePoints=20;}
    @Override protected void initDataTracker(DataTracker.Builder builder){super.initDataTracker(builder);builder.add(STUN_FLAG,false);builder.add(BAT,false);}
    public boolean isBatForm(){return dataTracker.get(BAT);}
    public boolean hasUsedBatForm(){return escapesUsed > 0;}
    public int getStunTicks(){return stunTicks;}
    public float getStoredBeastHealth(){return beastHealth;}
    @Override public MonsterCategory getMonsterCategory(){return MonsterCategory.VAMPIRE;}
    @Override public EntityDimensions getBaseDimensions(EntityPose pose){return isBatForm()?EntityDimensions.changing(.5f,.65f):super.getBaseDimensions(pose);}
    @Override public void onTrackedDataSet(TrackedData<?> data){super.onTrackedDataSet(data);if(BAT.equals(data))calculateDimensions();}
    @Override protected void initGoals(){
        goalSelector.add(1,new Goal(){
            private final CombatMotion motion=new CombatMotion();
            private int repath;
            {setControls(EnumSet.of(Control.MOVE,Control.LOOK));}
            @Override public boolean shouldRunEveryTick(){return true;}
            @Override public boolean canStart(){return !isBatForm()&&transformTicks==0&&stunTicks==0&&!Stun.active(KatakanEntity.this)&&getTarget()!=null&&getTarget().isAlive();}
            @Override public void stop(){getNavigation().stop();}
            @Override public void tick(){
                var target=getTarget();
                if(target==null)return;
                getLookControl().lookAt(target,35,35);
                if(attack!=null)return;
                if(canEscape()&&safeBeastPosition(getPos()))return;
                CombatMotion.face(KatakanEntity.this,target.getPos(),25);
                double distance=CombatMotion.distance(KatakanEntity.this,target);
                if(cooldown==0&&canSee(target)&&withinStrikeHeight(target)){
                    if(distance<=2.7){
                        float choice=random.nextFloat();
                        Attack next=distance<=2.02&&choice<.27f?Attack.BITE:choice<.60f?Attack.SWIPE:Attack.COMBO;
                        if(startAttack(next))return;
                    }
                    if(distance>2.7&&distance<=7.1&&isOnGround()&&startAttack(Attack.CHARGE))return;
                }
                if(--repath<=0){repath=3;motion.pursue(KatakanEntity.this,target,1.3);}
            }
        });
        goalSelector.add(7,new WanderAroundFarGoal(this,.8){
            @Override public boolean canStart(){return getTarget()==null&&attack==null&&!isBatForm()&&transformTicks==0&&super.canStart();}
        });
        targetSelector.add(1,new ActiveTargetGoal<>(this,PlayerEntity.class,0,true,false,null));
    }

    public boolean startAttack(String action){
        for(Attack candidate:Attack.values())if(candidate.clip.equals(action))return startAttack(candidate);
        return false;
    }

    private boolean startAttack(Attack action){
        var target=getTarget();
        if(getWorld().isClient||!isAlive()||isBatForm()||transformTicks>0||stunTicks>0||Stun.active(this)
                ||cooldown>0||attack!=null||target==null||!target.isAlive())return false;
        if(action==Attack.CHARGE&&chargeCooldown>0)return false;
        attack=action;
        attackTarget=target;
        attackAge=0;
        attackStartedAt=getWorld().getTime();
        firstHit=secondHit=false;
        getNavigation().stop();
        brakeAttack();
        chargeDirection=CombatMotion.face(this,target.getPos(),35);
        if(action==Attack.CHARGE)chargeCooldown=com.witchersbestiary.config.ModConfig.abilityTicks(58);
        triggerAnim("action",action.clip);
        return true;
    }

    private void brakeAttack(){
        Vec3d velocity=getVelocity();
        if(velocity.horizontalLengthSquared()<1.0e-6)return;
        setVelocity(0,velocity.y,0);
        velocityModified=true;
    }

    private void endAttack(int nextCooldown, boolean interrupted){
        if(interrupted&&attack!=null)stopTriggeredAnim("action",attack.clip);
        attack=null;
        attackTarget=null;
        attackAge=0;
        cooldown=nextCooldown;
        brakeAttack();
    }

    private boolean canEscape() {
        return isAlive()&&!isBatForm()&&escapesUsed<BAT_THRESHOLDS.length&&escapeCooldown==0
                &&getHealth()<getMaxHealth()*BAT_THRESHOLDS[escapesUsed]
                &&!com.witchersbestiary.alchemy.MoonDust.active(this)&&!Stun.active(this);
    }

    public boolean beginBatForm(){
        if(!(getWorld() instanceof ServerWorld world)||!canEscape())return false;
        escapesUsed++;
        beastHealth=getHealth();
        batOrigin=getPos();
        batUntil=world.getTime()+BAT_DURATION;
        transformTicks=0;
        endAttack(0,true);
        stopTriggeredAnim("action","transform");
        getNavigation().stop();
        dataTracker.set(BAT,true);
        getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(8);
        com.witchersbestiary.combat.ProgressiveDifficulty.refresh(this);
        setHealth(8);
        setNoGravity(true);
        setVelocity(0,.24,0);
        velocityModified=true;
        world.spawnParticles(ParticleTypes.POOF,getX(),getY()+1,getZ(),16,.4,.5,.4,.02);
        playSound(SoundEvents.ENTITY_BAT_TAKEOFF,1,.8f);
        return true;
    }
    private boolean safeBeastPosition(Vec3d pos){
        var world=getWorld();var feet=BlockPos.ofFloored(pos);double half=getType().getWidth()/2;var box=new Box(pos.x-half,pos.y,pos.z-half,pos.x+half,pos.y+getType().getHeight(),pos.z+half);
        return world.isChunkLoaded(feet)&&world.getWorldBorder().contains(box)&&world.isSpaceEmpty(this,box)&&!world.containsFluid(box)
                &&world.getBlockState(feet.down()).isSolidBlock(world,feet.down())&&!world.getBlockState(feet.down()).isOf(net.minecraft.block.Blocks.MAGMA_BLOCK);
    }
    private void endBatForm(boolean interrupted, boolean recovered){
        Vec3d destination=safeBeastPosition(getPos())?getPos():batOrigin;
        if(!safeBeastPosition(destination)){
            search:for(int y=-2;y<=2;y++)for(int i=0;i<8;i++){
                double angle=i*Math.PI/4;Vec3d candidate=batOrigin.add(Math.cos(angle)*3,y,Math.sin(angle)*3);
                if(safeBeastPosition(candidate)){destination=candidate;break search;}
            }
        }
        dataTracker.set(BAT,false);getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(com.witchersbestiary.contracts.procedural.ProceduralHunts.combat(this)==null?80:com.witchersbestiary.contracts.procedural.ProceduralHunts.combat(this).profile.health());com.witchersbestiary.combat.ProgressiveDifficulty.refresh(this);setHealth(Math.clamp(beastHealth+(recovered?getMaxHealth()*BAT_RECOVERY:0),.01f,getMaxHealth()));setNoGravity(false);calculateDimensions();
        if(safeBeastPosition(destination))refreshPositionAndAngles(destination.x,destination.y,destination.z,getYaw(),getPitch());
        setVelocity(Vec3d.ZERO);velocityModified=true;cooldown=interrupted?12:9;escapeCooldown=ESCAPE_LOCKOUT;stunTicks=interrupted?12:0;if(interrupted)Stun.apply(this,12);batHurtTicks=0;
        triggerAnim("action",interrupted?"return_hurt":"return");playSound(SoundEvents.ENTITY_BAT_TAKEOFF,.8f,.6f);
    }
    private float beastHealthCap(){var contract=com.witchersbestiary.contracts.procedural.ProceduralHunts.combat(this);return (float)com.witchersbestiary.combat.ProgressiveDifficulty.scaledHealth(this,contract==null?80:contract.profile.health());}
    private void tickBat(ServerWorld world){
        if(com.witchersbestiary.alchemy.MoonDust.active(this)){endBatForm(true,false);return;}
        if(world.getTime()>=batUntil){endBatForm(false,true);return;}
        if(age%4==0&&!Stun.active(this)){
            var target=getTarget();
            Vec3d away=target==null?Vec3d.fromPolar(0,getYaw()):getPos().subtract(target.getPos());
            Vec3d forward=away.multiply(1,0,1).normalize();
            double weave=Math.sin(age*.17)*.13;
            Vec3d desired=forward.multiply(.36).add(forward.z*weave,0,-forward.x*weave);
            if(getPos().squaredDistanceTo(batOrigin)>49)desired=batOrigin.subtract(getPos()).multiply(1,0,1).normalize().multiply(.39);
            double vertical=getY()<batOrigin.y+1.8?.19:getY()>batOrigin.y+3.6?-.16:Math.cos(age*.2)*.07;
            Vec3d velocity=desired.add(0,vertical,0);
            if(!safeBatStep(world,velocity))velocity=new Vec3d(-desired.z,.08,desired.x);
            if(!safeBatStep(world,velocity))velocity=new Vec3d(desired.z,-.08,-desired.x);
            if(!safeBatStep(world,velocity))velocity=Vec3d.ZERO;
            setVelocity(velocity);
            if(velocity.horizontalLengthSquared()>.001)CombatMotion.face(this,getPos().add(velocity),35);
            velocityModified=true;
        }
    }
    private boolean safeBatStep(ServerWorld world,Vec3d velocity) {
        var box=getBoundingBox().stretch(velocity.multiply(3));
        return world.getWorldBorder().contains(box)&&world.isSpaceEmpty(this,box)&&!world.containsFluid(box);
    }
    private boolean withinStrikeHeight(LivingEntity target){
        Box box=target.getBoundingBox();
        return box.maxY>=getY()+.65&&box.minY<=getY()+2.75;
    }
    private boolean strike(){
        if(!withinStrikeHeight(attackTarget)||!CombatMotion.contact(this,attackTarget,chargeDirection,attack.reach,.35))return false;
        return attackTarget.damage(getDamageSources().mobAttack(this),attack.damage);
    }
    public boolean exposedToSun(){long time=Math.floorMod(getWorld().getTimeOfDay(),24000);return getWorld().getDimension().hasSkyLight()&&!getWorld().getDimension().hasFixedTime()&&(time<13000||time>=23000)&&!getWorld().isRaining()&&getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING,getBlockX(),getBlockZ())<=getBlockY()&&getWorld().isSkyVisible(getBlockPos());}
    @Override public CombatState getCombatState(){
        if(isBatForm()||transformTicks>0)return CombatState.SPECIAL_ABILITY;
        if(stunTicks>0||Stun.active(this))return CombatState.STUNNED;
        if(attack==null)return getTarget()==null?CombatState.IDLE:CombatState.CHASE;
        if(attack.firstWindow(attackAge)||attack.followupWindow(attackAge))return CombatState.ATTACK_ACTIVE;
        if(attackAge<attack.first||attack.followup>0&&attackAge<attack.followup)return CombatState.ATTACK_WINDUP;
        return CombatState.ATTACK_RECOVERY;
    }
    @Override public void cancelCombatForStun(){
        if(attack!=null)endAttack(8,true);
        if(transformTicks>0)stopTriggeredAnim("action","transform");
        transformTicks=0;
        cooldown=Math.max(cooldown,8);
    }
    @Override public void onDeath(DamageSource source){
        if(!getWorld().isClient){
            endAttack(0,true);
            stopTriggeredAnim("action",null);
        }
        super.onDeath(source);
    }
    @Override public void tick(){
        super.tick();if(!(getWorld() instanceof ServerWorld world)||!isAlive())return;
        if(batHurtTicks>0)batHurtTicks--;if(cooldown>0)cooldown--;if(chargeCooldown>0)chargeCooldown--;if(escapeCooldown>0)escapeCooldown--;
        if(isBatForm()){tickBat(world);return;}
        if(Stun.active(this)){cancelCombatForStun();if(stunTicks>0)stunTicks--;return;}
        if(stunTicks>0){stunTicks--;getNavigation().stop();setVelocity(0,getVelocity().y,0);return;}
        if(age%20==0&&exposedToSun())setOnFireFor(8);
        if(transformTicks>0){
            if(!canEscape()){
                stopTriggeredAnim("action","transform");
                transformTicks=0;cooldown=4;return;
            }
            if(--transformTicks==0)beginBatForm();
            return;
        }
        if(attack==null&&canEscape()&&getTarget()!=null&&getTarget().isAlive()&&safeBeastPosition(getPos())){
            transformTicks=8;
            getNavigation().stop();
            setVelocity(0,getVelocity().y,0);
            triggerAnim("action","transform");
            return;
        }
        if(attack!=null)tickAttack();
    }

    private void tickAttack(){
        if(getWorld().getTime()==attackStartedAt)return;
        if(attackTarget!=getTarget()||!attackTarget.isAlive()){
            endAttack(4,true);
            return;
        }
        attackAge++;
        // Retarget only during the telegraph. Contact uses the same direction as the animation.
        int lock=attack==Attack.CHARGE?5:attack.first-2;
        if(attackAge<lock||attack==Attack.COMBO&&attackAge>=13&&attackAge<16)
            chargeDirection=CombatMotion.face(this,attackTarget.getPos(),attack==Attack.CHARGE?16:21);
        else CombatMotion.holdFacing(this,chargeDirection);

        if(attack==Attack.CHARGE&&attackAge>=6&&attackAge<=13){
            if(!CombatMotion.safeStep(this,chargeDirection.multiply(.62),true)){
                endAttack(5,true);
                return;
            }
        }else if(attack!=Attack.CHARGE&&(attackAge==attack.first-1||attack==Attack.COMBO&&attackAge==17)){
            double distance=CombatMotion.distance(this,attackTarget);
            if(isOnGround()&&distance>(attack==Attack.BITE?1.25:1.45))
                CombatMotion.safeStep(this,chargeDirection.multiply(attack==Attack.BITE?.43:.24),true);
        }else brakeAttack();

        // Reflected damage can end this attack or kill the Katakan before strike() returns.
        Attack active=attack;
        if(!firstHit&&active.firstWindow(attackAge)){
            boolean hit=strike();
            if(attack!=active)return;
            firstHit=hit;
            if(hit&&active==Attack.BITE)heal(4);
        }
        if(!secondHit&&active.followupWindow(attackAge)){
            boolean hit=strike();
            if(attack!=active)return;
            secondHit=hit;
        }
        if(attackAge>=active.duration)endAttack(2,false);
    }
    @Override public boolean damage(DamageSource source,float amount){
        if(isBatForm()&&!source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)){
            if(getWorld().isClient||isInvulnerableTo(source)||batHurtTicks>0||amount<=0)return false;
            // The bat's separate HP path skips LivingEntity.damage, including Igni's owner validation.
            DamageSource resolved=SignManager.resolveBurn(this,source);
            if(resolved==null)return false;
            if(resolved!=source&&resolved.getAttacker() instanceof ServerPlayerEntity owner)
                amount=SignManager.burnDamage(this,owner);
            source=resolved;
            var oil=com.witchersbestiary.alchemy.InventoryOils.prepare(this,source);float modified=AlchemyDamage.withOil(this,source,com.witchersbestiary.combat.ProgressiveDifficulty.damage(source,amount),oil);batHurtTicks=10;
            if(modified>=getHealth())endBatForm(true,false);else setHealth(getHealth()-modified);
            if(modified>0)com.witchersbestiary.alchemy.InventoryOils.commit(oil);getWorld().sendEntityStatus(this,(byte)2);return true;
        }
        if(isBatForm())endBatForm(false,false);
        boolean result=super.damage(source,amount);if(result&&isAlive()&&!getWorld().isClient&&attack==null&&transformTicks==0)triggerAnim("action","hurt");return result;
    }
    @Override public void writeCustomDataToNbt(NbtCompound n){
        super.writeCustomDataToNbt(n);
        n.putInt("EscapesUsed",escapesUsed);
        n.putInt("EscapeCooldown",escapeCooldown);
        n.putBoolean("BatForm",isBatForm());
        n.putFloat("BeastHealth",beastHealth);
        n.putLong("BatUntil",batUntil);
        n.putDouble("BatX",batOrigin.x);
        n.putDouble("BatY",batOrigin.y);
        n.putDouble("BatZ",batOrigin.z);
        n.putInt("StunTicks",stunTicks);
        n.putInt("ChargeCooldown",chargeCooldown);
    }

    @Override public void readCustomDataFromNbt(NbtCompound n){
        super.readCustomDataFromNbt(n);
        boolean bat=n.getBoolean("BatForm");
        int used=n.contains("EscapesUsed")?n.getInt("EscapesUsed"):n.getBoolean("BatUsed")||bat?1:0;
        escapesUsed=MathHelper.clamp(used,bat?1:0,BAT_THRESHOLDS.length);
        escapeCooldown=MathHelper.clamp(n.getInt("EscapeCooldown"),0,ESCAPE_LOCKOUT);
        dataTracker.set(BAT,bat);
        beastHealth=Math.clamp(n.getFloat("BeastHealth"),.01f,beastHealthCap());
        batUntil=n.getLong("BatUntil");
        batOrigin=new Vec3d(n.getDouble("BatX"),n.getDouble("BatY"),n.getDouble("BatZ"));
        stunTicks=MathHelper.clamp(n.getInt("StunTicks"),0,12);
        chargeCooldown=MathHelper.clamp(n.getInt("ChargeCooldown"),0,140);
        attack=null;
        attackTarget=null;
        transformTicks=0;
        cooldown=20;
        setNoGravity(bat);
        calculateDimensions();
        if(bat&&getWorld() instanceof ServerWorld){
            getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(8);
            com.witchersbestiary.combat.ProgressiveDifficulty.refresh(this);
            setHealth(Math.clamp(n.getFloat("Health"),.01f,8));
        }
    }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache(){return cache;}
    @Override public void registerControllers(AnimatableManager.ControllerRegistrar registrar){
        registrar.add(new AnimationController<>(this,"movement",3,state->{
            if(!isAlive())return state.setAndContinue(RawAnimation.begin().thenPlayAndHold("animation.katakan.death"));
            String clip=isBatForm()?"bat_fly":state.isMoving()?(getVelocity().horizontalLengthSquared()>.023?"run":"walk"):"idle";
            return state.setAndContinue(RawAnimation.begin().thenLoop("animation.katakan."+clip));
        }));
        var action=new AnimationController<>(this,"action",0,state->PlayState.STOP);
        for(Attack clip:Attack.values())action.triggerableAnim(clip.clip,RawAnimation.begin().thenPlay("animation.katakan."+clip.clip));
        for(String name:new String[]{"transform","return","return_hurt","hurt"})
            action.triggerableAnim(name,RawAnimation.begin().thenPlay("animation.katakan."+name));
        registrar.add(action);
    }
    public static DefaultAttributeContainer.Builder createAttributes(){return HostileEntity.createHostileAttributes().add(EntityAttributes.GENERIC_MAX_HEALTH,80).add(EntityAttributes.GENERIC_ATTACK_DAMAGE,8).add(EntityAttributes.GENERIC_MOVEMENT_SPEED,com.witchersbestiary.config.ModConfig.speed(.44)).add(EntityAttributes.GENERIC_FOLLOW_RANGE,36).add(EntityAttributes.GENERIC_STEP_HEIGHT,1);}
}
