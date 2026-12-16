package com.witchersbestiary.entity.monster;

import com.witchersbestiary.combat.CategorizedMonster;
import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.entity.ai.CombatMotion;
import net.minecraft.entity.LivingEntity;
import com.witchersbestiary.combat.MonsterCategory;
import com.witchersbestiary.combat.Stun;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.control.AquaticMoveControl;
import net.minecraft.entity.ai.control.MoveControl;
import net.minecraft.sound.SoundEvents;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.DrownedEntity;
import net.minecraft.world.LocalDifficulty;
import net.minecraft.world.World;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/** Утопец использует ванильную навигацию и водные цели утопленника, но свою геометрию и анимации. */
public final class DrownerEntity extends DrownedEntity implements com.witchersbestiary.entity.ai.LocalAggression.Member,GeoEntity, CategorizedMonster, com.witchersbestiary.combat.Stunnable {
    private static final net.minecraft.entity.data.TrackedData<Boolean> STUN_FLAG=net.minecraft.entity.data.DataTracker.registerData(DrownerEntity.class,net.minecraft.entity.data.TrackedDataHandlerRegistry.BOOLEAN);
    private static final net.minecraft.entity.data.TrackedData<Byte> WATER_POSE =
            net.minecraft.entity.data.DataTracker.registerData(DrownerEntity.class, net.minecraft.entity.data.TrackedDataHandlerRegistry.BYTE);

    public enum WaterPose { DRY, GROUND, STROKE, TREAD }
    private static final WaterPose[] WATER_POSES = WaterPose.values();
    private int strokeHold;

    @Override protected void initDataTracker(net.minecraft.entity.data.DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(STUN_FLAG, false);
        builder.add(WATER_POSE, (byte) WaterPose.DRY.ordinal());
    }

    public WaterPose waterPose() {
        return WATER_POSES[dataTracker.get(WATER_POSE)];
    }

    private void updateWaterPose() {
        WaterPose pose;
        if (!isSwimming()) {
            strokeHold = 0;
            pose = WaterPose.DRY;
        } else if (isOnGround() && getFluidHeight(FluidTags.WATER) < getHeight() * .62) {
            strokeHold = 0;
            pose = WaterPose.GROUND;
        } else {
            // Aquatic path intent survives transient zero limb speed and melee braking on clients.
            var velocity = getVelocity();
            if (!getNavigation().isIdle() || velocity.horizontalLengthSquared() > .0025 || Math.abs(velocity.y) > .045)
                strokeHold = 9;
            else if (strokeHold > 0)
                strokeHold--;
            pose = strokeHold > 0 ? WaterPose.STROKE : isOnGround() ? WaterPose.GROUND : WaterPose.TREAD;
        }
        dataTracker.set(WATER_POSE, (byte) pose.ordinal());
    }
    @Override public boolean trackedStun(){return dataTracker.get(STUN_FLAG);}
    @Override public void setTrackedStun(boolean value){dataTracker.set(STUN_FLAG,value);}

    private static final RawAnimation IDLE=RawAnimation.begin().thenLoop("animation.drowner.idle");
    private static final RawAnimation WALK=RawAnimation.begin().thenLoop("animation.drowner.walk");
    private static final RawAnimation RUN=RawAnimation.begin().thenLoop("animation.drowner.run");
    private static final RawAnimation SWIM=RawAnimation.begin().thenLoop("animation.drowner.swim");
    private static final RawAnimation TREAD = RawAnimation.begin().thenLoop("animation.drowner.tread");
    private static final RawAnimation WADE = RawAnimation.begin().thenLoop("animation.drowner.wade");
    private static final RawAnimation STAGGER = RawAnimation.begin().thenLoop("animation.drowner.stun");
    private static final RawAnimation DEATH=RawAnimation.begin().thenPlayAndHold("animation.drowner.death");
    private boolean threatened;
    private int threatCooldown;
    private final AnimatableInstanceCache cache=GeckoLibUtil.createInstanceCache(this);

    public DrownerEntity(EntityType<? extends DrownedEntity> type, World world) { super(type,world); experiencePoints=5; navigation=amphibiousNavigation(world); moveControl=amphibiousMoveControl(); setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.WATER,0); }
    private net.minecraft.entity.ai.pathing.EntityNavigation amphibiousNavigation(World world){var nav=new net.minecraft.entity.ai.pathing.AmphibiousSwimNavigation(this,world);nav.setCanSwim(true);return nav;}
    private net.minecraft.entity.ai.control.MoveControl amphibiousMoveControl() {
        return new AquaticMoveControl(this, 85, 10, 1.5f, 1f, false) {
            private final MoveControl land = new MoveControl(DrownerEntity.this);
            private boolean wet;
            private double nextX, nextY, nextZ, nextSpeed;

            @Override public void moveTo(double x, double y, double z, double speed) {
                nextX = x;
                nextY = y;
                nextZ = z;
                nextSpeed = speed;
                wet = isTouchingWater();
                dispatch();
            }

            private void dispatch() {
                if (wet) super.moveTo(nextX, nextY, nextZ, nextSpeed);
                else land.moveTo(nextX, nextY, nextZ, nextSpeed);
            }

            @Override public void tick() {
                if (wet != isTouchingWater()) {
                    wet = isTouchingWater();
                    if (!getNavigation().isIdle()) dispatch();
                    else if (!wet) land.moveTo(getX(), getY(), getZ(), 0);
                }
                if (wet) {
                    super.tick();
                    if (!getNavigation().isIdle() && horizontalCollision && nextY > getY())
                        liftOverBank(nextX, nextZ);
                } else land.tick();
            }
        };
    }

    private void liftOverBank(double x, double z) {
        var forward = new Vec3d(x - getX(), 0, z - getZ()).normalize().multiply(.28);
        var ahead = getBoundingBox().offset(forward);
        double rise = 0;
        for (var shape : getWorld().getBlockCollisions(this, ahead)) {
            rise = Math.max(rise, shape.getMax(net.minecraft.util.math.Direction.Axis.Y) - getY());
        }
        if (rise <= 0 || rise > getStepHeight() + .01) return;
        double clearance = rise + .025;
        var landing = BlockPos.ofFloored(getX() + forward.x + forward.normalize().x * getWidth() / 2,
                getY() + clearance, getZ() + forward.z + forward.normalize().z * getWidth() / 2);
        if (!getWorld().getFluidState(landing).isEmpty()
                || !getWorld().isSpaceEmpty(this, getBoundingBox().stretch(0, clearance, 0))
                || !getWorld().isSpaceEmpty(this, ahead.offset(0, clearance, 0))) return;
        // The swimming route reaches this bank, but vanilla's feet remain below the lip.
        var motion = getVelocity();
        setVelocity(motion.x, Math.max(motion.y, Math.min(.18, rise + .035)), motion.z);
    }

    @Override public void updateSwimming() {
        setSwimming(isTouchingWater() && !hasVehicle());
    }

    @Override public void travel(Vec3d input) {
        if (isLogicalSideForUpdatingMovement() && isTouchingWater()) {
            updateVelocity(.14f, input);
            move(net.minecraft.entity.MovementType.SELF, getVelocity());
            setVelocity(getVelocity().multiply(.86));
        } else super.travel(input);
    }

    private com.witchersbestiary.entity.ai.ResponsiveMeleeGoal melee;
    @Override public CombatState getCombatState() {
        if (Stun.active(this)) return CombatState.STUNNED;
        if (huntWindup > 0) return CombatState.ATTACK_WINDUP;
        if (huntFlight > 0) return huntFlight <= 11 && huntFlight >= 5
                ? CombatState.ATTACK_ACTIVE : CombatState.ATTACK_RECOVERY;
        return melee == null ? CombatState.IDLE : melee.state();
    }

    public boolean isClawSwinging() {
        return melee != null && melee.isSwinging();
    }

    @Override public void cancelCombatForStun() {
        interruptAttack();
    }

    public void interruptAttack() {
        if (isClawSwinging()) melee.stop();
        if (huntWindup > 0 || huntFlight > 0) {
            huntWindup = huntFlight = 0;
            huntPrey = null;
            huntDash = 120;
            stopTriggeredAnim("action", "hunt_dash");
        }
    }

    public boolean startHuntLunge(LivingEntity target) {
        if (huntContract == null || huntDash != 0 || huntFlight > 0 || isClawSwinging()
                || squaredDistanceTo(target) <= 9 || squaredDistanceTo(target) >= 64 || !clearLunge(target)) return false;
        huntPrey = target;
        huntWindup = 15;
        huntContact = false;
        getNavigation().stop();
        triggerAnim("action", "hunt_dash");
        return true;
    }

    public boolean tickHuntLunge() {
        if (huntWindup == 0 && huntFlight == 0) return false;
        var target = huntPrey;
        if (target == null || target != getTarget() || !target.isAlive() || !canTarget(target)) {
            interruptAttack();
            return true;
        }
        getNavigation().stop();
        if (huntWindup > 0) {
            CombatMotion.face(this, target.getPos(), 20);
            setVelocity(0, getVelocity().y, 0);
            if (huntWindup == 1 && !clearLunge(target)) {
                interruptAttack();
                return true;
            }
            if (--huntWindup == 0) {
                huntDirection = target.getPos().subtract(getPos()).multiply(1, 0, 1).normalize();
                CombatMotion.holdFacing(this, huntDirection);
                setVelocity(huntDirection.x * .8, .32, huntDirection.z * .8);
                velocityModified = true;
                huntDash = 120;
                huntFlight = 13;
            }
        } else {
            CombatMotion.holdFacing(this, huntDirection);
            if (--huntFlight <= 11 && huntFlight >= 5 && !huntContact
                    && !horizontalCollision && CombatMotion.contact(this, target, huntDirection, 1.25, .15)) {
                huntContact = true;
                // Spend one normal melee damage event on the pounce.
                tryAttack(target);
            }
            if (horizontalCollision || isOnGround() && huntFlight <= 8) {
                huntContact = true;
                setVelocity(getVelocity().multiply(.4, 1, .4));
            }
            if (huntFlight == 0) huntPrey = null;
        }
        return true;
    }

    private boolean clearLunge(LivingEntity target) {
        if (isTouchingWater() || Math.abs(getY() - target.getY()) > 1.15 || !canSee(target)) return false;
        if (!isOnGround() && getWorld().isSpaceEmpty(this, getBoundingBox().offset(0, -.08, 0))) return false;
        var direction = target.getPos().subtract(getPos()).multiply(1, 0, 1).normalize().multiply(.75);
        return getWorld().isSpaceEmpty(this, getBoundingBox().stretch(0, .35, 0))
                && getWorld().isSpaceEmpty(this, getBoundingBox().offset(direction.x, .28, direction.z));
    }

    // NaturalSpawns owns habitat/density/geometry. PathAwareEntity's negative
    // daylight path favor must not silently veto these two day-active necrophages.
    @Override public boolean canSpawn(net.minecraft.world.WorldAccess world,net.minecraft.entity.SpawnReason reason){return world.getDifficulty()!=net.minecraft.world.Difficulty.PEACEFUL;}
    @Override public boolean canSpawn(net.minecraft.world.WorldView world){
        return world.doesNotIntersectEntities(this)&&world.isSpaceEmpty(getBoundingBox());
    }
    @Override protected void initGoals(){
        // Keep Bestiary pursuit active on both sides of the shoreline, including daylight.
        melee = new com.witchersbestiary.entity.ai.ResponsiveMeleeGoal(this, true) {
            @Override public boolean canStart() {
                return huntWindup == 0 && huntFlight == 0 && super.canStart();
            }

            @Override protected String swingAnimation(boolean followup) {
                return followup ? "attack_followup" : "attack";
            }
        };
        goalSelector.add(1, melee);
        goalSelector.add(7,new net.minecraft.entity.ai.goal.WanderAroundFarGoal(this,.9));
        targetSelector.add(1,new net.minecraft.entity.ai.goal.ActiveTargetGoal<>(this,net.minecraft.entity.player.PlayerEntity.class,0,true,false,null));
    }
    @Override protected void initEquipment(net.minecraft.util.math.random.Random random,LocalDifficulty difficulty) { }
    @Override public MonsterCategory getMonsterCategory() { return MonsterCategory.NECROPHAGE; }
    @Override public boolean isFireImmune() { return true; }
    @Override public boolean canDrownedAttackTarget(net.minecraft.entity.LivingEntity target) {
        return target != null && target.isAlive();
    }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
    @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "movement", 5, state -> {
            if (!isAlive()) return state.setAndContinue(DEATH);
            if (trackedStun()) return state.setAndContinue(STAGGER);
            switch (waterPose()) {
                case STROKE: return state.setAndContinue(SWIM);
                case TREAD: return state.setAndContinue(TREAD);
                case GROUND: return state.setAndContinue(state.isMoving() ? WADE : IDLE);
                case DRY: break;
            }
            if (!state.isMoving()) return state.setAndContinue(IDLE);
            return state.setAndContinue(limbAnimator.getSpeed() > .52f ? RUN : WALK);
        }));
        AnimationController<DrownerEntity> action = new AnimationController<>(this, "action", 0, state -> PlayState.STOP);
        for (String name : new String[]{"attack", "attack_followup", "hurt", "snarl", "hunt_dash"})
            action.triggerableAnim(name, RawAnimation.begin().thenPlay("animation.drowner." + name));
        controllers.add(action);
    }

    @Override public boolean damage(DamageSource source,float amount) {
        boolean hit=super.damage(source,amount);if(hit&&source.getAttacker() instanceof net.minecraft.entity.player.PlayerEntity p)com.witchersbestiary.entity.ai.LocalAggression.alert(this,p);
        if(hit&&!getWorld().isClient&&isAlive()&&getTarget()==null&&(melee==null||!melee.isSwinging())&&age>=16) triggerAnim("action","hurt");
        return hit;
    }
    public static DefaultAttributeContainer.Builder createDrownerAttributes() {
        // Keep Zombie/Drowned age and scale attributes so vanilla spawn-egg baby rolls
        // can safely initialize the entity; override only the Bestiary's combat stats.
        return DrownedEntity.createDrownedAttributes().add(EntityAttributes.GENERIC_MAX_HEALTH,36)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE,6).add(EntityAttributes.GENERIC_MOVEMENT_SPEED,com.witchersbestiary.config.ModConfig.speed(.25))
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE,32).add(EntityAttributes.GENERIC_STEP_HEIGHT,1);
    }

    public com.witchersbestiary.contracts.procedural.ProceduralCombat procedural;
    @Override public boolean tryAttack(net.minecraft.entity.Entity target){float before=target instanceof net.minecraft.entity.LivingEntity l?l.getHealth()+l.getAbsorptionAmount():0;boolean hit=super.tryAttack(target);if(hit&&target instanceof net.minecraft.entity.LivingEntity l&&l.getHealth()+l.getAbsorptionAmount()<before)com.witchersbestiary.contracts.procedural.ProceduralHunts.hit(this,l);return hit;}
    public java.util.UUID huntContract,huntParent;
    public final java.util.UUID[] huntHelpers=new java.util.UUID[2];
    public int huntDash=80,huntSummon=100,huntWindup;
    private int huntFlight;
    private boolean huntContact;
    private LivingEntity huntPrey;
    private Vec3d huntDirection = Vec3d.ZERO;
    @Override public void writeCustomDataToNbt(net.minecraft.nbt.NbtCompound n){super.writeCustomDataToNbt(n);if(procedural!=null)n.put("WbProcedural",procedural.write());if(huntContract!=null||huntParent!=null)com.witchersbestiary.contracts.hunt.SwampLord.write(this,n);}
    @Override public void readCustomDataFromNbt(net.minecraft.nbt.NbtCompound n){super.readCustomDataFromNbt(n);procedural=n.contains("WbProcedural")?com.witchersbestiary.contracts.procedural.ProceduralCombat.read(n.getCompound("WbProcedural")):null;com.witchersbestiary.contracts.hunt.SwampLord.read(this,n);}
    @Override public void tick() {
        super.tick();
        com.witchersbestiary.entity.ai.LocalAggression.tick(this);
        if (huntContract != null || huntParent != null)
            com.witchersbestiary.contracts.hunt.SwampLord.tick(this);
        if (!getWorld().isClient && isAlive()) {
            updateWaterPose();
            tickThreat();
        }
    }

    private void tickThreat() {
        if (threatCooldown > 0) threatCooldown--;
        var prey = getTarget();
        if (prey == null || !prey.isAlive()) {
            threatened = false;
            return;
        }
        if (threatened || threatCooldown > 0 || Stun.active(this) || huntWindup > 0 || huntFlight > 0 || !canSee(prey)) return;
        threatened = true;
        threatCooldown = 160;
        // Play over the approach. An immediate claw windup takes priority.
        if (!isClawSwinging() && squaredDistanceTo(prey) >= 16) {
            triggerAnim("action", "snarl");
            playSound(isTouchingWater() ? SoundEvents.ENTITY_DROWNED_AMBIENT_WATER : SoundEvents.ENTITY_DROWNED_AMBIENT,
                    .7f, .72f + random.nextFloat() * .12f);
        }
    }

    @Override public void onDeath(DamageSource source) {
        if (!getWorld().isClient) stopTriggeredAnim("action", null);
        super.onDeath(source);
    }
    private java.util.UUID sharedTarget;
    public java.util.UUID sharedGroupTarget(){return sharedTarget;}
    public void sharedGroupTarget(java.util.UUID target){sharedTarget=target;}
    @Override public int getLimitPerChunk(){return com.witchersbestiary.config.ModConfig.groupMaximum("drowner",4);}
}
