package com.witchersbestiary.entity.monster;

import com.witchersbestiary.combat.CategorizedMonster;
import com.witchersbestiary.combat.MonsterCategory;
import com.witchersbestiary.entity.ai.GhoulLeapGoal;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import com.witchersbestiary.entity.ai.ResponsiveMeleeGoal;
import com.witchersbestiary.world.GhoulSpawns;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.EntityData;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.world.LocalDifficulty;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.world.World;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/** Fast, hunched necrophage with deliberate melee and leap attack cooldowns. */
public final class GhoulEntity extends HostileEntity implements com.witchersbestiary.entity.ai.LocalAggression.Member,GeoEntity, CategorizedMonster, com.witchersbestiary.combat.Stunnable {
    private static final net.minecraft.entity.data.TrackedData<Boolean> STUN_FLAG=net.minecraft.entity.data.DataTracker.registerData(GhoulEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Float> GROUND_SPEED =
            DataTracker.registerData(GhoulEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Boolean> GROUND_PURSUIT =
            DataTracker.registerData(GhoulEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    @Override protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(STUN_FLAG, false);
        builder.add(GROUND_SPEED, 0f);
        builder.add(GROUND_PURSUIT, false);
    }
    @Override public boolean trackedStun(){return dataTracker.get(STUN_FLAG);}
    @Override public void setTrackedStun(boolean value){dataTracker.set(STUN_FLAG,value);}

    public com.witchersbestiary.contracts.procedural.ProceduralCombat procedural;
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.ghoul.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.ghoul.walk");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("animation.ghoul.run");
    private static final RawAnimation DEATH = RawAnimation.begin().thenPlayAndHold("animation.ghoul.death");
    private static final RawAnimation HURT = RawAnimation.begin().thenPlay("animation.ghoul.hurt");
    private static final String ACTION = "action";
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    public java.util.UUID huntContract;
    public int huntLeap, huntRage, huntFeed;
    public boolean huntRageUsed;
    public float huntHealed;
    private int leapCooldown;
    private boolean pouncing;
    private int groundedMotionTicks;
    private String pounceClip;

    public void preparePounce(boolean contract) {
        pouncing = true;
        leapCooldown = com.witchersbestiary.config.ModConfig.abilityTicks(55 + random.nextInt(21));
        pounceClip = contract ? "grave_leap" : "leap";
        triggerAnim(ACTION, pounceClip);
    }

    public void finishPounce() {
        if (pounceClip != null) stopTriggeredAnim(ACTION, pounceClip);
        pounceClip = null;
        pouncing = false;
    }

    public GhoulEntity(EntityType<? extends HostileEntity> type, World world) {
        super(type, world);
        experiencePoints = 5;
    }

    private ResponsiveMeleeGoal melee;
    @Override public com.witchersbestiary.combat.CombatState getCombatState(){return com.witchersbestiary.combat.Stun.active(this)?com.witchersbestiary.combat.CombatState.STUNNED:pouncing?com.witchersbestiary.combat.CombatState.SPECIAL_ABILITY:melee==null?com.witchersbestiary.combat.CombatState.IDLE:melee.state();}
    @Override public void cancelCombatForStun(){finishPounce();if(melee!=null)melee.stop();}
    @Override protected void initGoals() {
        goalSelector.add(0, new com.witchersbestiary.entity.ai.GravePounceGoal(this));
        goalSelector.add(1, new GhoulLeapGoal(this));
        goalSelector.add(2, melee = new ResponsiveMeleeGoal(this, true) {
            @Override protected String swingAnimation(boolean followup) {
                return followup ? "attack_follow" : "attack";
            }
        });
        goalSelector.add(7, new WanderAroundFarGoal(this, .9));
        goalSelector.add(8, new LookAtEntityGoal(this, PlayerEntity.class, 12));
        goalSelector.add(9, new LookAroundGoal(this));
        targetSelector.add(1, new ActiveTargetGoal<>(this,PlayerEntity.class,0,true,false,null));
    }

    @Override public void tick() {
        double x = getX(), z = getZ();
        super.tick();
        if (!getWorld().isClient) {
            float speed = (float) Math.hypot(getX() - x, getZ() - z);
            if (!isOnGround()) groundedMotionTicks = 0;
            else if (speed > .015f) groundedMotionTicks = 3;
            else groundedMotionTicks = Math.max(0, groundedMotionTicks - 1);
            dataTracker.set(GROUND_PURSUIT, getTarget() != null && groundedMotionTicks > 0);
            if (groundedMotionTicks == 0) dataTracker.set(GROUND_SPEED, 0f);
            else if (speed > .015f) dataTracker.set(GROUND_SPEED, Math.round(speed * 100) * .01f);
        }
        com.witchersbestiary.entity.ai.LocalAggression.tick(this);
        if (leapCooldown > 0) leapCooldown--;
        com.witchersbestiary.contracts.hunt.GraveDevourer.tick(this);
    }

    public boolean canLeap() { return (huntContract==null||procedural!=null&&!procedural.profile.has(com.witchersbestiary.contracts.procedural.ContractAbility.CHARGE)) && !com.witchersbestiary.combat.Stun.active(this) && leapCooldown == 0 && isOnGround() && getTarget() != null; }

    @Override public MonsterCategory getMonsterCategory() { return MonsterCategory.NECROPHAGE; }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }

    @Override
    public EntityData initialize(ServerWorldAccess world, LocalDifficulty difficulty, SpawnReason reason, EntityData data) {
        if (reason == SpawnReason.NATURAL) leapCooldown = random.nextInt(21);
        return super.initialize(world, difficulty, reason, data);
    }

    public float groundSpeed() {
        return dataTracker.get(GROUND_SPEED);
    }

    @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        var controller = new AnimationController<>(this, ACTION, 0, state -> {
            var active = state.getController();
            float speed = groundSpeed();
            var triggered = active.getTriggeredAnimation();
            if (triggered != null && isAlive() && (!HURT.equals(triggered) || speed == 0)) {
                active.transitionLength(0);
                active.setAnimationSpeed(1);
                return PlayState.CONTINUE;
            }
            if (triggered != null) stopTriggeredAnim(ACTION, isAlive() ? "hurt" : null);
            active.transitionLength(3);
            boolean running = speed >= .16f && dataTracker.get(GROUND_PURSUIT);
            active.setAnimationSpeed(speed == 0 || !isAlive() ? 1 :
                    Math.clamp(speed / (running ? .26 : .18), .55, 1.8));
            if (!isAlive()) return state.setAndContinue(DEATH);
            if (speed == 0) return state.setAndContinue(IDLE);
            return state.setAndContinue(running ? RUN : WALK);
        });
        controller.receiveTriggeredAnimations();
        for (String action : new String[]{"attack", "attack_follow", "leap", "grave_leap"}) {
            controller.triggerableAnim(action, RawAnimation.begin().thenPlay("animation.ghoul." + action));
        }
        controller.triggerableAnim("hurt", HURT);
        controllers.add(controller);
    }


    @Override public boolean damage(DamageSource source, float amount) {
        boolean hit = super.damage(source, amount);if(hit&&source.getAttacker() instanceof PlayerEntity p)com.witchersbestiary.entity.ai.LocalAggression.alert(this,p);
        if (hit && !getWorld().isClient && isAlive() && !pouncing && getTarget()==null && (melee==null || !melee.isSwinging())) triggerAnim("action", "hurt");
        return hit;
    }

    @Override public boolean tryAttack(net.minecraft.entity.Entity victim){
        float before=victim instanceof net.minecraft.entity.LivingEntity l?l.getHealth()+l.getAbsorptionAmount():0;
        boolean hit=super.tryAttack(victim);
        if(hit&&victim instanceof net.minecraft.entity.LivingEntity l&&l.getHealth()+l.getAbsorptionAmount()<before){com.witchersbestiary.contracts.hunt.GraveDevourer.feed(this);com.witchersbestiary.contracts.procedural.ProceduralHunts.hit(this,l);}
        return hit;
    }
    @Override public void writeCustomDataToNbt(net.minecraft.nbt.NbtCompound n){super.writeCustomDataToNbt(n);if(procedural!=null)n.put("WbProcedural",procedural.write());com.witchersbestiary.contracts.hunt.GraveDevourer.write(this,n);}
    @Override public void readCustomDataFromNbt(net.minecraft.nbt.NbtCompound n){super.readCustomDataFromNbt(n);procedural=n.contains("WbProcedural")?com.witchersbestiary.contracts.procedural.ProceduralCombat.read(n.getCompound("WbProcedural")):null;com.witchersbestiary.contracts.hunt.GraveDevourer.read(this,n);}

    public static DefaultAttributeContainer.Builder createGhoulAttributes() {
        return HostileEntity.createHostileAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 30)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 5)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, com.witchersbestiary.config.ModConfig.speed(.40))
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 32)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.0);
    }

    private java.util.UUID sharedTarget;
    public java.util.UUID sharedGroupTarget(){return sharedTarget;}
    public void sharedGroupTarget(java.util.UUID target) {
        if (target != null && !target.equals(sharedTarget) && leapCooldown == 0 && !pouncing) {
            leapCooldown = 4 + random.nextInt(11);
        }
        sharedTarget = target;
    }
    @Override public int getLimitPerChunk(){return GhoulSpawns.packLimit();}
}
