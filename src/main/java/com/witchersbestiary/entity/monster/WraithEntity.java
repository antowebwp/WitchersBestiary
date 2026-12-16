package com.witchersbestiary.entity.monster;

import com.witchersbestiary.combat.*;
import com.witchersbestiary.signs.SignManager;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Ownable;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.entity.attribute.*;
import net.minecraft.entity.effect.*;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import software.bernie.geckolib.animation.*;

/** Ordinary specter shares the bounded pursuit/copy lifecycle, but has its own warned abilities. */
public final class WraithEntity extends NoonwraithEntity implements Ownable {
    private static final TrackedData<Boolean> MATERIALIZED=DataTracker.registerData(WraithEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Long> FORM_SINCE=DataTracker.registerData(WraithEntity.class,TrackedDataHandlerRegistry.LONG);
    private static final TrackedData<Boolean> PURSUING=DataTracker.registerData(WraithEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private static final int SUMMON_SCAN_INTERVAL = 10;
    private static final int OWNER_COMBAT_MEMORY = 100;
    private static final double SCAN_RADIUS = 12;
    private static final double LEASH_SQUARED = 18 * 18;

    private int stepCooldown=240, whisperCooldown=80, whisperWindup, reactionTicks;
    private Vec3d idlePoint;
    private UUID summoner;
    private long summonExpiry;

    @Override protected void initDataTracker(DataTracker.Builder builder){
        super.initDataTracker(builder);
        builder.add(MATERIALIZED,false);
        builder.add(FORM_SINCE,-8L);
        builder.add(PURSUING,false);
    }

    public boolean isMaterialized(){return dataTracker.get(MATERIALIZED);}

    public SpectralPresence.Form currentForm(){
        return SpectralPresence.form(this,usesSpectralPresence());
    }

    @Override protected boolean usesSpectralPresence(){return !isSummoned()&&!isIllusion();}

    @Override public void refreshSpectralPresence(ServerWorld world){
        if (SpectralPresence.suppressed(this) && isRetreating()) {
            stopTriggeredAnim("action",null);
            endPhase(false);
        }
        if (com.witchersbestiary.alchemy.MoonDust.active(this) && whisperWindup>0) {
            whisperWindup=0;
            stopTriggeredAnim("action",null);
        }
        updateSpectralForm();
    }

    private void updateSpectralForm(){
        boolean solid=currentForm()==SpectralPresence.Form.MATERIALIZED;
        if(solid==isMaterialized())return;
        dataTracker.set(FORM_SINCE,getWorld().getTime());
        dataTracker.set(MATERIALIZED,solid);
        if(isAlive()&&!isRetreating())triggerAnim("form",solid?"materialize":"dematerialize");
    }

    public float spectralAlpha(float partial){
        float t=Math.clamp((getWorld().getTime()-dataTracker.get(FORM_SINCE)+partial)/8f,0,1);
        return phaseAlpha(partial)*(.54f+.46f*(isMaterialized()?t:1-t));
    }

    @Override public boolean damage(DamageSource source,float amount){
        if(!getWorld().isClient && SpectralPresence.blocks(currentForm(),source))return false;
        return super.damage(source,amount);
    }

    public void bindSummon(ServerPlayerEntity owner, long expiry) {
        summoner = owner.getUuid();
        summonExpiry = expiry;
        experiencePoints = 0;
        targetSelector.clear(goal -> true);
        setTarget(null);
        getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(30);
        getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE).setBaseValue(7);
        setHealth(30);
        setPersistent();
        if (!getWorld().isClient) updateSpectralForm();
    }

    public UUID getOwnerUuid() { return summoner; }
    public boolean isSummoned() { return summoner != null; }

    @Override public ServerPlayerEntity getOwner() {
        return summoner != null && getWorld() instanceof ServerWorld world
                ? world.getServer().getPlayerManager().getPlayer(summoner) : null;
    }

    @Override public boolean shouldSave() { return summoner == null && super.shouldSave(); }
    @Override protected boolean isDisallowedInPeaceful() { return summoner == null && super.isDisallowedInPeaceful(); }

    public boolean permitsAttack(LivingEntity target) {
        if (summoner == null) return true;
        var owner = getOwner();
        return owner != null && owner.getWorld() == getWorld() && SignManager.allowed(owner)
                && getWorld().getTime() < summonExpiry && permitsSummonTarget(owner, target);
    }

    private boolean permitsSummonTarget(ServerPlayerEntity owner, LivingEntity target) {
        return target != null && target != this && !(target instanceof PlayerEntity)
                && !(target instanceof net.minecraft.entity.passive.VillagerEntity)
                && !(target instanceof com.witchersbestiary.merchant.ArcaneMerchant) && !isTeammate(target)
                && !(target instanceof WraithEntity wraith && wraith.isSummoned())
                && !com.witchersbestiary.quest.QuestServer.isBoundEncounter(target)
                && squaredDistanceTo(owner) <= LEASH_SQUARED && target.squaredDistanceTo(owner) <= LEASH_SQUARED
                && SignManager.enemy(owner, target);
    }

    @Override public boolean canTarget(LivingEntity target) {
        return super.canTarget(target) && permitsAttack(target);
    }

    @Override public void setTarget(LivingEntity target) {
        if (target == null || permitsAttack(target)) {
            if (isSummoned() && target != getTarget()) {
                suspendAttack(0);
                stopTriggeredAnim("action", "attack");
            }
            super.setTarget(target);
        }
    }

    @Override public int summonIllusions() { return summoner == null && super.getCombatState() != CombatState.ATTACK_RECOVERY ? super.summonIllusions() : 0; }
    @Override protected void dropLoot(DamageSource source, boolean player) {
        if (summoner == null) super.dropLoot(source, player);
    }

    @Override protected void idleFlight() {
        var owner = getOwner();
        if (owner == null || squaredDistanceTo(owner) <= 9) super.idleFlight();
        else if (age % SUMMON_SCAN_INTERVAL == 0) pursueFlight(owner);
    }

    // Close the last gap in open air without waiting for a bird path to finish
    // at a block centre. Retain normal navigation around solid obstacles.
    @Override public void travel(Vec3d input) {
        if (isSummoned() && getWorld() instanceof ServerWorld && isAlive() && !isAiDisabled()
                && !Stun.active(this) && !combatPaused() && !SignManager.calmed(this)) {
            var enemy = getTarget();
            LivingEntity goal = enemy != null ? enemy : getOwner();
            if (goal != null && goal.isAlive() && canSee(goal)) {
                Vec3d delta = goal.getPos().subtract(getPos());
                double range = enemy == null ? 2.5 : 1.25;
                double horizontal = delta.horizontalLength();
                double height = Math.min(.4, goal.getHeight() * .4);
                Vec3d approach = delta.multiply(1,0,1).normalize()
                        .multiply(Math.max(0, horizontal - range)).add(0, delta.y + height, 0);
                double speed = getAttributeValue(EntityAttributes.GENERIC_FLYING_SPEED);
                Vec3d step = approach.normalize().multiply(Math.min(speed, approach.length()));
                if (getWorld().isSpaceEmpty(this, getBoundingBox().offset(step))) {
                    getNavigation().stop();
                    if (enemy != null && horizontal > .1 && getCombatState() != CombatState.ATTACK_WINDUP)
                        com.witchersbestiary.entity.ai.CombatMotion.face(this, goal.getPos(), 18);
                    if (getCombatState() != CombatState.ATTACK_WINDUP)
                        setVelocity(getVelocity().lerp(step, .65));
                    super.travel(Vec3d.ZERO);
                    return;
                }
            }
        }
        super.travel(input);
    }

    private boolean prepareSummonTick(ServerWorld world) {
        var owner = getOwner();
        if (owner == null || owner.getWorld() != world || !SignManager.allowed(owner)
                || world.getTime() >= summonExpiry || squaredDistanceTo(owner) > 48 * 48) {
            discard();
            return false;
        }
        if (!isAlive() || isAiDisabled()) return true;
        var target = getTarget();
        if (target != null && !permitsSummonTarget(owner, target)) setTarget(null);

        // Use the latest valid combat event, not a stale attacker from the entire memory window.
        var victim = owner.getAttacking();
        var attacker = owner.getAttacker();
        int hitAge = owner.age - owner.getLastAttackTime();
        int hurtAge = owner.age - owner.getLastAttackedTime();
        boolean assist = hitAge >= 0 && hitAge <= OWNER_COMBAT_MEMORY && permitsSummonTarget(owner, victim);
        boolean defend = hurtAge >= 0 && hurtAge <= OWNER_COMBAT_MEMORY && permitsSummonTarget(owner, attacker);
        var preferred = assist && (!defend || hitAge < hurtAge) ? victim : defend ? attacker : null;
        if (preferred != null && preferred != getTarget()) setTarget(preferred);

        if (getTarget() == null && age % SUMMON_SCAN_INTERVAL == 0 && squaredDistanceTo(owner) <= LEASH_SQUARED) {
            world.getEntitiesByClass(LivingEntity.class, getBoundingBox().expand(SCAN_RADIUS),
                            mob -> (mob instanceof Monster || mob instanceof CategorizedMonster || mob.getType().getSpawnGroup() == SpawnGroup.MONSTER)
                                    && squaredDistanceTo(mob) <= SCAN_RADIUS * SCAN_RADIUS
                                    && permitsSummonTarget(owner, mob) && canSee(mob))
                    .stream().min(Comparator.comparingDouble(this::squaredDistanceTo)).ifPresent(this::setTarget);
        }
        return true;
    }
    public WraithEntity(EntityType<? extends HostileEntity> type,World world){super(type,world);experiencePoints=8;stepCooldown=200+random.nextInt(121);}
    @Override protected boolean healingRetreatEnabled(){return false;}
    @Override protected boolean ambientSparkles(){return false;}
    @Override protected boolean combatHopEnabled(){return false;}
    @Override protected int illusionLimit(){return 2;}
    @Override protected float illusionDamage(){return 2.4f;}
    @Override protected double chaseSpeed(){return .32;}
    @Override protected boolean doubleStrike(){return !isIllusion()&&!isSummoned();}
    @Override protected boolean legacyPhysicalResistance(){return false;}
    @Override protected String meleeClip(boolean followup){return followup?"followup":"attack";}
    @Override protected int pursuitInterval(){return isSummoned() ? SUMMON_SCAN_INTERVAL : 5;}
    @Override protected boolean combatPaused(){return whisperWindup>0||reactionTicks>0;}
    @Override public CombatState getCombatState(){return Stun.active(this)?CombatState.STUNNED:whisperWindup>0?CombatState.SPECIAL_ABILITY:super.getCombatState();}
    @Override public void cancelCombatForStun(){super.cancelCombatForStun();whisperWindup=0;setInvisible(false);}
    @Override protected void afterPhase(boolean completed){reactionTicks=completed?8:4;}
    @Override public boolean tryGhostDodge(){return false;}
    public int getStepCooldown(){return stepCooldown;}
    public boolean isStepping(){return isRetreating();}
    public boolean beginSpectralStep(){
        if(summoner!=null||getWorld().isClient||isIllusion()||com.witchersbestiary.alchemy.MoonDust.active(this)||Stun.active(this)||!isAlive()||stepCooldown>0||combatPaused()||getTarget()==null||!getTarget().isAlive())return false;
        if(isMaterialized()||!beginPhase(false))return false;
        stepCooldown=280+random.nextInt(121);return true;
    }
    @Override public boolean scream(){
        if(summoner!=null||getWorld().isClient||isIllusion()||com.witchersbestiary.alchemy.MoonDust.active(this)||Stun.active(this)||whisperCooldown>0||isRetreating()||combatPaused()||getTarget()==null||!getTarget().isAlive()||squaredDistanceTo(getTarget())<6.25)return false;
        whisperCooldown=400+random.nextInt(101);whisperWindup=12;suspendAttack(18);
        playSound(SoundEvents.ENTITY_ELDER_GUARDIAN_CURSE,.45f,.7f);triggerAnim("action","scream");cue(8);return true;
    }
    private void cue(int count){if(getWorld() instanceof ServerWorld w)w.spawnParticles(ParticleTypes.SMOKE,getX(),getY()+1,getZ(),count,.35,.5,.35,.015);}
    @Override public void tick(){
        if (summoner != null && getWorld() instanceof ServerWorld serverWorld && !prepareSummonTick(serverWorld)) return;
        super.tick();if(!(getWorld() instanceof ServerWorld world))return;
        dataTracker.set(PURSUING,getTarget()!=null&&getTarget().isAlive());
        if (summoner != null) {
            if (isAlive() && age % 10 == 0)
                world.spawnParticles(ParticleTypes.SOUL, getX(), getBodyY(.5), getZ(), 2, .2, .35, .2, .01);
            return;
        }
        if(!isAlive()){whisperWindup=0;setInvisible(false);return;}
        if(isIllusion())return;
        if(stepCooldown>0)stepCooldown--;if(whisperCooldown>0)whisperCooldown--;if(reactionTicks>0)reactionTicks--;
        if(Stun.active(this)||isAiDisabled())return;
        if(isRetreating())return;
        if(whisperWindup>0){if(--whisperWindup==0){var target=getTarget();if(target!=null&&target.isAlive()&&squaredDistanceTo(target)<=49&&canSee(target))target.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS,30,0));}return;}
        var target=getTarget();if(target!=null&&target.isAlive()){if(stepCooldown==0&&squaredDistanceTo(target)<256)beginSpectralStep();}
        else{
            if(age%100==0){idlePoint=getPos().add(random.nextDouble()*6-3,0,random.nextDouble()*6-3);if(!safeDestination(idlePoint))idlePoint=null;}
            if(idlePoint!=null&&age%20==0&&getNavigation().isIdle())getNavigation().startMovingTo(idlePoint.x,idlePoint.y,idlePoint.z,.7);
            if(age%180==0)playSound(SoundEvents.ENTITY_PHANTOM_AMBIENT,.35f,.65f);
        }
    }
    @Override public void writeCustomDataToNbt(NbtCompound n){super.writeCustomDataToNbt(n);n.putInt("SpectralStepCooldown",stepCooldown);n.putInt("WhisperCooldown",whisperCooldown);}
    @Override public void readCustomDataFromNbt(NbtCompound n){super.readCustomDataFromNbt(n);stepCooldown=Math.clamp(n.getInt("SpectralStepCooldown"),0,400);whisperCooldown=Math.clamp(n.getInt("WhisperCooldown"),0,500);whisperWindup=0;reactionTicks=8;setInvisible(false);}
    @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers){
        controllers.add(new AnimationController<>(this,"movement",3,state->state.setAndContinue(
                !isAlive()?RawAnimation.begin().thenPlayAndHold("animation.wraith.death"):
                RawAnimation.begin().thenLoop("animation.wraith."+(state.isMoving()?dataTracker.get(PURSUING)?"chase":"float":"idle")))));
        var action=new AnimationController<>(this,"action",0,state->PlayState.STOP);
        for(String name:new String[]{"attack","followup","summon_illusions","scream","hurt","vanish","appear"})action.triggerableAnim(name,RawAnimation.begin().thenPlay("animation.wraith."+name));
        controllers.add(action);
        var form=new AnimationController<>(this,"form",0,state->PlayState.STOP);
        for(String name:new String[]{"materialize","dematerialize"})
            form.triggerableAnim(name,RawAnimation.begin().thenPlay("animation.wraith."+name));
        controllers.add(form);
    }
    public static DefaultAttributeContainer.Builder createWraithAttributes(){return HostileEntity.createHostileAttributes().add(EntityAttributes.GENERIC_MAX_HEALTH,45).add(EntityAttributes.GENERIC_ATTACK_DAMAGE,6).add(EntityAttributes.GENERIC_MOVEMENT_SPEED,.32).add(EntityAttributes.GENERIC_FOLLOW_RANGE,32).add(EntityAttributes.GENERIC_FLYING_SPEED,com.witchersbestiary.config.ModConfig.speed(.22));}
    @Override public int getLimitPerChunk(){return com.witchersbestiary.config.ModConfig.groupMaximum("wraith",4);}
}
