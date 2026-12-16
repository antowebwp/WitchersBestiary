package com.witchersbestiary.entity.monster;

import com.witchersbestiary.alchemy.BleedingEffect;
import com.witchersbestiary.alchemy.MoonDust;
import com.witchersbestiary.combat.*;
import com.witchersbestiary.config.ModConfig;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import com.witchersbestiary.entity.ai.CombatMotion;
import com.witchersbestiary.quest.QuestServer;
import com.witchersbestiary.signs.SignManager;
import net.minecraft.block.Blocks;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.goal.*;
import net.minecraft.entity.ai.NoPenaltyTargeting;
import net.minecraft.entity.attribute.*;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.*;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;
import java.util.Locale;
import java.util.UUID;

public final class WerewolfEntity extends HostileEntity implements GeoEntity, CategorizedMonster, InterruptibleAttack, Stunnable {
    public enum Attack {
        NONE(0, 0), LEFT(21, 8), RIGHT(21, 8), DOUBLE(36, 8), SWEEP(32, 13),
        LEAP(38, 12), REND(37, 16), HOWL(34, 0), RAGE(38, 0),
        RETREAT(32, 0), REGENERATE(60, 0), HURT(12, 0), LAND(12, 0);

        final int length;
        final int contact;
        final RawAnimation animation;

        Attack(int length, int contact) {
            this.length = length;
            this.contact = contact;
            this.animation = RawAnimation.begin().thenPlayAndHold("animation.werewolf." + name().toLowerCase(Locale.ROOT));
        }

        boolean offensive() { return contact > 0; }
    }

    private static final TrackedData<Integer> ACTION = DataTracker.registerData(WerewolfEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> GAIT = DataTracker.registerData(WerewolfEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> ENRAGED = DataTracker.registerData(WerewolfEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> STUNNED = DataTracker.registerData(WerewolfEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> HUMAN = DataTracker.registerData(WerewolfEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> FORM_TICKS = DataTracker.registerData(WerewolfEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final EntityDimensions HUMAN_SIZE = EntityDimensions.changing(.6f, 1.95f).withEyeHeight(1.62f);
    private static final int TRANSFORM_TIME = 26;
    private static final int COMBAT_GRACE = 120;
    private static final double GALLOP_ENTER = 5.2, GALLOP_EXIT = 3.2;
    private static final double PURSUIT_WALK_SPEED = .92;
    private static final double GALLOP_SPEED = 1.18, RAGE_GALLOP_SPEED = 1.23;
    private static final Attack[] ACTIONS = Attack.values();
    private static final RawAnimation[] GAITS = {
            loop("idle"), loop("stalk"), loop("walk"), loop("run"), loop("stun")
    };
    private static final RawAnimation RETREAT_GAIT = loop("retreat");
    private static final RawAnimation DEATH = RawAnimation.begin().thenPlayAndHold("animation.werewolf.death");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final CombatMotion motion = new CombatMotion();
    private LivingEntity quarry;
    private LivingEntity committedTarget;
    private UUID savedQuarry;
    private Vec3d direction = Vec3d.ZERO;
    private boolean nextLeft = true;
    private boolean leaping;
    private boolean retreatSpent;
    private boolean formInitialized, pursuing, connected;
    private Attack lastStrike = Attack.NONE;
    private int actionAge, repath, recovery, leapReady, rendReady, interruptReady, unseenTicks;
    private long nextHeal, fireSuppressedUntil, combatUntil, formReady;

    public WerewolfEntity(EntityType<? extends HostileEntity> type, World world) {
        super(type, world);
        experiencePoints = 30;
        nextHeal = world.getTime() + 100;
    }

    @Override protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(ACTION, 0);
        builder.add(GAIT, 0);
        builder.add(ENRAGED, false);
        builder.add(STUNNED, false);
        builder.add(HUMAN, false);
        builder.add(FORM_TICKS, 0);
    }

    @Override protected void initGoals() {
        goalSelector.add(0, new SwimGoal(this));
        goalSelector.add(1, new Goal() {
            { setControls(EnumSet.of(Control.MOVE, Control.LOOK)); }
            @Override public boolean shouldRunEveryTick() { return true; }
            @Override public boolean canStart() {
                return canFight() && (valid(getTarget()) || getAttack() != Attack.NONE || Stun.active(WerewolfEntity.this));
            }
            @Override public boolean shouldContinue() { return canStart(); }
            @Override public void tick() { hunt(); }
            @Override public void stop() { clearQuarry(); }
        });
        goalSelector.add(2, new EscapeDangerGoal(this, .85) {
            @Override public boolean canStart() { return isHumanForm() && !isTransforming() && super.canStart(); }
            @Override public boolean shouldContinue() { return isHumanForm() && !isTransforming() && super.shouldContinue(); }
        });
        goalSelector.add(7, new WanderAroundFarGoal(this, .55) {
            @Override public boolean canStart() { return !isTransforming() && super.canStart(); }
        });
        goalSelector.add(8, new LookAtEntityGoal(this, PlayerEntity.class, 12));
        targetSelector.add(1, new RevengeGoal(this) {
            @Override public boolean canStart() { return !valid(getTarget()) && super.canStart(); }
        });
        targetSelector.add(2, new ActiveTargetGoal<>(this, PlayerEntity.class, 6, true, false,
                target -> !daytime() || contractBeast() || target == getTarget() && getWorld().getTime() < combatUntil));
    }

    private boolean valid(LivingEntity target) {
        return target != null && target.isAlive() && target.getWorld() == getWorld()
                && !target.isSpectator() && !(target instanceof PlayerEntity player && player.isCreative())
                && !isTeammate(target) && eligibleQuarry(target);
    }

    private boolean eligibleQuarry(LivingEntity target) {
        return !QuestServer.isBoundEncounter(this)
                || target instanceof net.minecraft.server.network.ServerPlayerEntity player && QuestServer.canTargetEncounter(player, this);
    }

    @Override public boolean canTarget(LivingEntity target) {
        return canFight() && super.canTarget(target) && eligibleQuarry(target);
    }

    private void clearQuarry() {
        quarry = null;
        pursuing = false;
        unseenTicks = 0;
        motion.resetRoute();
        getNavigation().stop();
        dataTracker.set(GAIT, 0);
    }

    private void hunt() {
        var target = getTarget();
        if (!valid(target)) return;
        motion.sample(this, target);
        if (Stun.active(this) || getAttack() != Attack.NONE) return;
        if (quarry != target) {
            quarry = target;
            unseenTicks = 0;
            playSound(WerewolfSounds.GROWL, .75f, .98f);
            motion.resetRoute();
            repath = 0;
        }
        getLookControl().lookAt(target, 25, 20);
        double distance = CombatMotion.distance(this, target);
        boolean visible = canSee(target);
        if (visible) unseenTicks = 0;
        else if (++unseenTicks > 65) {
            setTarget(null);
            clearQuarry();
            return;
        }
        boolean wasPursuing = pursuing;
        pursuing = distance > (pursuing ? GALLOP_EXIT : GALLOP_ENTER);
        if (recovery == 0 && visible && CombatMotion.meleeHeight(this, target)) {
            if (distance <= 2.45 && startAttack(chooseMelee(target))) return;
            if (wasPursuing && distance >= 3.8 && distance < 5 && leapReady == 0 && isOnGround()
                    && !motion.retreatingFrom(this)
                    && motion.lead(target, 6, 1.15).squaredDistanceTo(target.getPos()) > .25
                    && startAttack(Attack.LEAP)) return;
        }
        boolean gallop = pursuing && !isTouchingWater();
        double speed = gallop ? (isEnraged() ? RAGE_GALLOP_SPEED : GALLOP_SPEED) : PURSUIT_WALK_SPEED;
        getNavigation().setSpeed(speed);
        if (--repath <= 0) {
            motion.pursue(this, target, speed);
            repath = getNavigation().isIdle() ? 4 : 7;
        }
        dataTracker.set(GAIT, gallop && !getNavigation().isIdle() ? 3 : 2);
    }

    private Attack chooseMelee(LivingEntity target) {
        var ahead = target.getPos().subtract(getPos()).multiply(1, 0, 1).normalize();
        if (lastStrike != Attack.SWEEP && !getWorld().getEntitiesByClass(PlayerEntity.class, getBoundingBox().expand(3),
                player -> player != target && valid(player) && CombatMotion.contact(this, player, ahead, 2.85, .22)).isEmpty()) {
            return Attack.SWEEP;
        }
        float roll = random.nextFloat();
        if (lastStrike != Attack.SWEEP && CombatMotion.distance(this, target) > 2.15 && roll > .78f) return Attack.SWEEP;
        if (rendReady == 0 && roll < (isEnraged() ? .35f : .20f)) return Attack.REND;
        if (lastStrike != Attack.DOUBLE && roll < (isEnraged() ? .72f : .45f)) return Attack.DOUBLE;
        return nextLeft ? Attack.LEFT : Attack.RIGHT;
    }

    public boolean startAttack(Attack next) {
        var target = getTarget();
        if (getWorld().isClient || !isAlive() || !canFight() || !valid(target) || !canSee(target)
                || !next.offensive() || getAttack() != Attack.NONE || recovery > 0 || Stun.active(this)) return false;
        if (next == Attack.REND && rendReady > 0) return false;
        direction = CombatMotion.face(this, next == Attack.LEAP ? motion.lead(target, 6, 1.15) : target.getPos(), 360);
        if (next == Attack.LEAP) {
            if (!hasLaunchSurface() || leapReady > 0 || !leapClear()) return false;
            leapReady = ModConfig.abilityTicks(105);
        }
        if (next == Attack.REND) rendReady = ModConfig.abilityTicks(92);
        if (next == Attack.LEFT || next == Attack.RIGHT) nextLeft = next == Attack.RIGHT;
        committedTarget = target;
        lastStrike = next;
        begin(next);
        return true;
    }

    private void begin(Attack attack) {
        dataTracker.set(ACTION, attack.ordinal());
        actionAge = 0;
        leaping = false;
        connected = false;
        dataTracker.set(GAIT, 0);
        getNavigation().stop();
        motion.resetRoute();
        repath = 0;
        if (attack == Attack.HOWL || attack == Attack.RAGE) {
            playSound(attack == Attack.RAGE ? WerewolfSounds.RAGE : WerewolfSounds.HOWL, 3.1f, 1);
        } else if (attack.offensive() && attack != Attack.LEFT && attack != Attack.RIGHT) {
            playSound(WerewolfSounds.GROWL, .88f, 1);
        }
    }

    @Override public void tick() {
        if (getWorld() instanceof ServerWorld world && isAlive()) tickForm(world);
        super.tick();
        if (!(getWorld() instanceof ServerWorld world) || !isAlive()) return;
        if (recovery > 0) recovery--;
        if (leapReady > 0) leapReady--;
        if (rendReady > 0) rendReady--;
        if (interruptReady > 0) interruptReady--;
        if (!canFight() || Stun.active(this)) return;

        if (!isEnraged() && getHealth() <= getMaxHealth() * .30f) {
            finish(0);
            dataTracker.set(ENRAGED, true);
            begin(Attack.RAGE);
            dust(world, 13);
        }
        if (getAttack() != Attack.NONE) tickAction(world);
        long now = world.getTime();
        if (getHealth() < getMaxHealth() && now >= nextHeal && !regenerationSuppressed()) {
            boolean active = getAttack() == Attack.REGENERATE;
            heal(active ? 3 : 1);
            nextHeal = now + 20;
            if (active) world.spawnParticles(ParticleTypes.POOF, getX(), getY() + 1.25, getZ(), 5, .28, .4, .25, .012);
        }
        if (dataTracker.get(GAIT) == 3 && getAttack() == Attack.NONE && isOnGround()
                && age % 7 == 0 && getVelocity().horizontalLengthSquared() > .035) dust(world, 3);
    }

    private void tickAction(ServerWorld world) {
        Attack attack = getAttack();
        actionAge++;
        if (attack.offensive()) {
            if (!valid(committedTarget)) {
                finish(10);
                return;
            }
            if (actionAge < attack.contact - 3) {
                var aim = attack == Attack.LEAP ? motion.lead(committedTarget, 6, 1.15) : committedTarget.getPos();
                direction = CombatMotion.face(this, aim, 18);
            }
            else CombatMotion.holdFacing(this, direction);
        }
        if (attack == Attack.LEAP) tickLeap(world);
        else if (attack == Attack.RETREAT) tickRetreat();
        else if (attack == Attack.REGENERATE && regenerationSuppressed()) finish(12);
        else if (attack.offensive() && (actionAge == attack.contact || attack == Attack.DOUBLE && actionAge == 21)) strike(world, attack);

        if (getAttack() != attack || actionAge < attack.length) return;
        if (attack == Attack.RAGE && !retreatSpent && valid(getTarget()) && !regenerationSuppressed()) {
            retreatSpent = true;
            begin(Attack.RETREAT);
        } else {
            boolean missed = attack.offensive() && !connected;
            finish(attack.offensive() ? (missed ? 3 : isEnraged() ? 4 : 6) : 4);
            if (missed) reposition();
        }
    }

    private void reposition() {
        var target = getTarget();
        if (isAiDisabled() || !valid(target) || !isOnGround() || CombatMotion.distance(this, target) > 3.1) return;
        var facing = target.getPos().subtract(getPos()).multiply(1, 0, 1).normalize();
        var side = facing.rotateY((nextLeft ? 1 : -1) * (float) Math.PI / 2);
        var destination = BlockPos.ofFloored(getPos().add(side.multiply(1.4)));
        var path = getNavigation().findPathTo(destination, 0);
        if (path != null && path.reachesTarget() && getNavigation().startMovingAlong(path, 1)) repath = 6;
    }

    private void tickRetreat() {
        var target = getTarget();
        if (!valid(target) || regenerationSuppressed()) {
            finish(12);
            return;
        }
        if (actionAge == 1 || actionAge == 17) {
            var escape = NoPenaltyTargeting.findFrom(this, 9, 3, target.getPos());
            if (escape != null) getNavigation().startMovingTo(escape.x, escape.y, escape.z, 1.24);
        }
        if (actionAge >= 16 && CombatMotion.distance(this, target) >= 5.5) {
            begin(Attack.REGENERATE);
            nextHeal = getWorld().getTime() + 8;
        }
    }

    private void strike(ServerWorld world, Attack attack) {
        playSound(WerewolfSounds.CLAW, .93f, attack == Attack.REND ? .88f : 1.05f);
        if (attack == Attack.SWEEP || attack == Attack.REND) {
            Vec3d claws = getPos().add(direction.multiply(1.45)).add(0, 1.25, 0);
            world.spawnParticles(ParticleTypes.SWEEP_ATTACK, claws.x, claws.y, claws.z, 1, 0, 0, 0, 0);
        }
        switch (attack) {
            case SWEEP -> {
                hit(committedTarget, 11, 2.85, .22);
                for (var player : world.getEntitiesByClass(PlayerEntity.class, getBoundingBox().expand(3),
                        player -> player != committedTarget && valid(player) && !isTeammate(player))) hit(player, 11, 2.85, .22);
            }
            case REND -> {
                if (hit(committedTarget, 14, 2.45, .55)) BleedingEffect.inflict(committedTarget, 1);
            }
            case DOUBLE -> hit(committedTarget, actionAge == attack.contact ? 8 : 10, 2.55, .4);
            case LEFT, RIGHT -> hit(committedTarget, 9, 2.5, .4);
            default -> { }
        }
    }

    private boolean hasLaunchSurface() {
        return isOnGround() || getWorld().getBlockCollisions(this,
                getBoundingBox().offset(0, -.12, 0)).iterator().hasNext();
    }

    private boolean leapClear() {
        // Check the swept body near launch and along the high point. Vanilla resolves the actual collision.
        return CombatMotion.safeClearance(this, direction.multiply(1.6).add(0, .85, 0))
                && CombatMotion.safeClearance(this, direction.multiply(3.9).add(0, .65, 0));
    }

    private void tickLeap(ServerWorld world) {
        if (actionAge == Attack.LEAP.contact) {
            if (!hasLaunchSurface() || !leapClear()) {
                finish(18);
                return;
            }
            leaping = true;
            setVelocity(direction.multiply(.62).add(0, .46, 0));
            velocityModified = true;
            playSound(WerewolfSounds.LEAP, .96f, 1);
        } else if (leaping && isOnGround() && actionAge > Attack.LEAP.contact + 1) {
            dust(world, 12);
            playSound(WerewolfSounds.LAND, 1.1f, 1);
            boolean connected = hit(committedTarget, 15, 2.3, .15);
            finish(connected ? 6 : 3);
            begin(Attack.LAND);
        }
    }

    private boolean hit(LivingEntity target, float damage, double reach, double sector) {
        if (!valid(target) || isTeammate(target) || !CombatMotion.contact(this, target, direction, reach, sector)) return false;
        float scaled = damage * ((float) getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE) / 9f);
        boolean damaged = target.damage(getDamageSources().mobAttack(this), scaled * (isEnraged() ? 1.15f : 1));
        connected |= damaged;
        return damaged;
    }

    private void dust(ServerWorld world, int count) {
        var state = world.getBlockState(getBlockPos().down());
        if (state.isAir()) state = Blocks.DIRT.getDefaultState();
        world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state), getX(), getY() + .12,
                getZ(), count, .42, .15, .38, .08);
    }

    private void finish(int cooldown) {
        dataTracker.set(ACTION, Attack.NONE.ordinal());
        committedTarget = null;
        actionAge = 0;
        leaping = false;
        if (cooldown > 0) recovery = Math.max(recovery, ModConfig.attackTicks(cooldown));
        getNavigation().stop();
    }

    public Attack getAttack() { return ACTIONS[dataTracker.get(ACTION)]; }
    public boolean isEnraged() { return dataTracker.get(ENRAGED); }
    public boolean isHumanForm() { return dataTracker.get(HUMAN); }
    public boolean isTransforming() { return dataTracker.get(FORM_TICKS) > 0; }
    public boolean isGalloping() { return canFight() && dataTracker.get(GAIT) == 3 && getAttack() == Attack.NONE; }

    private boolean canFight() { return !isHumanForm() && !isTransforming(); }

    private boolean daytime() {
        var world = getWorld();
        long time = Math.floorMod(world.getTimeOfDay(), 24000);
        return world.getDimension().hasSkyLight() && !world.getDimension().hasFixedTime()
                && (time < 13000 || time >= 23000);
    }

    // Both encounter systems stage an initial beast fight, including daylight activations.
    private boolean contractBeast() {
        return QuestServer.isBoundEncounter(this) || ProceduralHunts.binding(this) != null;
    }

    private void tickForm(ServerWorld world) {
        long now = world.getTime();
        if (savedQuarry != null) {
            if (now >= combatUntil || !canFight() || valid(getTarget())) savedQuarry = null;
            else if (world.getEntity(savedQuarry) instanceof LivingEntity previous && valid(previous) && canSee(previous)) {
                setTarget(previous);
                savedQuarry = null;
            }
        }
        var target = getTarget();
        boolean scheduledHuman = daytime();
        if (!formInitialized) {
            formInitialized = true;
            if (contractBeast()) combatUntil = now + COMBAT_GRACE;
            dataTracker.set(HUMAN, scheduledHuman && now >= combatUntil && !valid(target));
        }
        double followRange = getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE);
        if (canFight() && valid(target) && canSee(target) && squaredDistanceTo(target) <= followRange * followRange) {
            combatUntil = now + COMBAT_GRACE;
        }
        boolean wantHuman = scheduledHuman && now >= combatUntil && getAttack() == Attack.NONE;
        int remaining = dataTracker.get(FORM_TICKS);
        if (wantHuman == isHumanForm() || !wantHuman && !hasBeastClearance(world)) {
            if (remaining > 0) dataTracker.set(FORM_TICKS, 0);
            return;
        }
        if (remaining == 0) {
            if (now < formReady || Stun.active(this)) return;
            finish(0);
            setTarget(null);
            clearQuarry();
            dataTracker.set(FORM_TICKS, TRANSFORM_TIME);
            playSound(WerewolfSounds.GROWL, 1.25f, wantHuman ? .73f : .91f);
            return;
        }
        getNavigation().stop();
        setVelocity(getVelocity().multiply(.28, 1, .28));
        dataTracker.set(FORM_TICKS, --remaining);
        if (remaining % 4 == 0) {
            world.spawnParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1.1, getZ(), 6, .32, .55, .32, .024);
        }
        if (remaining > 0) return;
        dataTracker.set(HUMAN, wantHuman);
        if (!wantHuman) com.witchersbestiary.combat.ProgressiveDifficulty.refresh(this);
        formReady = now + 40;
        playSound(wantHuman ? SoundEvents.ENTITY_VILLAGER_HURT : WerewolfSounds.HOWL, 1.25f, wantHuman ? .84f : 1);
        world.spawnParticles(ParticleTypes.POOF, getX(), getY() + 1.05, getZ(), 22, .45, .55, .45, .05);
    }

    private boolean hasBeastClearance(ServerWorld world) {
        return !isHumanForm() || !world.getBlockCollisions(this, super.getBaseDimensions(getPose()).getBoxAt(getPos()))
                .iterator().hasNext();
    }

    @Override public EntityDimensions getBaseDimensions(EntityPose pose) {
        return isHumanForm() ? HUMAN_SIZE : super.getBaseDimensions(pose);
    }

    @Override public void onTrackedDataSet(TrackedData<?> key) {
        super.onTrackedDataSet(key);
        if (HUMAN.equals(key)) calculateDimensions();
    }

    @Override protected void dropLoot(DamageSource source, boolean playerKill) {
        if (!isHumanForm()) super.dropLoot(source, playerKill);
    }

    public boolean regenerationSuppressed() { return getWorld().getTime() < fireSuppressedUntil || MoonDust.active(this); }

    @Override public boolean trackedStun() { return dataTracker.get(STUNNED); }
    @Override public void setTrackedStun(boolean value) { dataTracker.set(STUNNED, value); }
    @Override public void cancelCombatForStun() { finish(12); }
    @Override public boolean canInterruptAttack() {
        var attack = getAttack();
        return isAlive() && interruptReady == 0 && (attack.offensive() && actionAge < attack.contact
                || attack == Attack.RETREAT || attack == Attack.REGENERATE);
    }

    @Override public void interruptAttack() {
        if (!canInterruptAttack() || getWorld().isClient) return;
        interruptReady = 132;
        nextHeal = Math.max(nextHeal, getWorld().getTime() + 100);
        Stun.apply(this, 18);
    }

    @Override public CombatState getCombatState() {
        if (isTransforming()) return CombatState.PHASE_TRANSITION;
        if (isHumanForm()) return CombatState.IDLE;
        var attack = getAttack();
        if (Stun.active(this)) return CombatState.STUNNED;
        if (attack == Attack.HOWL || attack == Attack.RAGE) return CombatState.PHASE_TRANSITION;
        if (attack.offensive()) {
            if (actionAge < attack.contact) return CombatState.ATTACK_WINDUP;
            if (actionAge == attack.contact || attack == Attack.DOUBLE && actionAge == 21 || leaping) return CombatState.ATTACK_ACTIVE;
            return CombatState.ATTACK_RECOVERY;
        }
        if (attack == Attack.RETREAT || attack == Attack.REGENERATE) return CombatState.SPECIAL_ABILITY;
        if (recovery > 0) return CombatState.ATTACK_RECOVERY;
        return getTarget() == null ? CombatState.IDLE : CombatState.CHASE;
    }

    @Override public boolean damage(DamageSource source, float amount) {
        float before = getHealth();
        boolean hit = super.damage(source, amount);
        if (getWorld().isClient || !isAlive()) return hit;
        long now = getWorld().getTime();
        if (source.isOf(SignManager.FIRE)) {
            fireSuppressedUntil = Math.max(fireSuppressedUntil, now + 120);
            if (getAttack() == Attack.REGENERATE || getAttack() == Attack.RETREAT) finish(12);
        }
        if (getHealth() < before) {
            nextHeal = now + 100;
            if (!canFight()) return hit;
            if (source.getAttacker() instanceof LivingEntity attacker && valid(attacker)) combatUntil = now + COMBAT_GRACE;
            if (getAttack() == Attack.REGENERATE) finish(12);
            AttackInterruptions.attempt(this, source, before - getHealth());
            if (before - getHealth() >= 10 && getAttack() == Attack.NONE && !Stun.active(this)) begin(Attack.HURT);
        }
        return hit;
    }

    @Override protected SoundEvent getAmbientSound() { return isHumanForm() ? SoundEvents.ENTITY_VILLAGER_AMBIENT : WerewolfSounds.BREATH; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return isHumanForm() ? SoundEvents.ENTITY_VILLAGER_HURT : WerewolfSounds.HURT; }
    @Override protected SoundEvent getDeathSound() { return isHumanForm() ? SoundEvents.ENTITY_VILLAGER_DEATH : WerewolfSounds.DEATH; }
    @Override public int getMinAmbientSoundDelay() { return 200; }
    @Override protected void playStepSound(BlockPos pos, net.minecraft.block.BlockState state) {
        if (isHumanForm()) {
            super.playStepSound(pos, state);
            return;
        }
        boolean running = getAttack() == Attack.RETREAT || dataTracker.get(GAIT) == 3;
        playSound(running ? WerewolfSounds.GALLOP : WerewolfSounds.FOOT, running ? .60f : .48f,
                .94f + random.nextFloat() * .13f);
    }
    @Override public MonsterCategory getMonsterCategory() { return MonsterCategory.CURSED; }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }

    private static RawAnimation loop(String name) { return RawAnimation.begin().thenLoop("animation.werewolf." + name); }

    @Override public void registerControllers(AnimatableManager.ControllerRegistrar registrar) {
        registrar.add(new AnimationController<>(this, "movement", 5, state -> {
            if (isHumanForm()) return PlayState.STOP;
            var controller = state.getController();
            controller.setAnimationSpeed(1);
            if (!isAlive()) return state.setAndContinue(DEATH);
            if (Stun.active(this)) return state.setAndContinue(GAITS[4]);
            int gait = !state.isMoving() || isTransforming() ? 0 : isGalloping() ? 3 : 2;
            if (gait == 3) controller.setAnimationSpeed(Math.clamp(limbAnimator.getSpeed() / .76, .65, 1.35));
            return state.setAndContinue(GAITS[gait]);
        }));
        registrar.add(new AnimationController<>(this, "action", 0, state -> {
            var attack = getAttack();
            return !isAlive() || !canFight() || Stun.active(this) || attack == Attack.NONE ? PlayState.STOP : state.setAndContinue(attack == Attack.RETREAT ? RETREAT_GAIT : attack.animation);
        }));
    }

    @Override public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putBoolean("WerewolfEnraged", isEnraged());
        nbt.putBoolean("WerewolfRetreatSpent", retreatSpent);
        nbt.putLong("WerewolfNextHeal", nextHeal);
        nbt.putLong("WerewolfFireSuppressedUntil", fireSuppressedUntil);
        nbt.putInt("WerewolfInterruptReady", interruptReady);
        nbt.putBoolean("WerewolfFormInitialized", formInitialized);
        nbt.putBoolean("WerewolfHuman", isHumanForm());
        nbt.putInt("WerewolfFormTicks", dataTracker.get(FORM_TICKS));
        nbt.putLong("WerewolfFormReady", formReady);
        nbt.putLong("WerewolfCombatUntil", combatUntil);
        if (getWorld().getTime() < combatUntil) {
            if (valid(getTarget())) nbt.putUuid("WerewolfQuarry", getTarget().getUuid());
            else if (savedQuarry != null) nbt.putUuid("WerewolfQuarry", savedQuarry);
        }
    }

    @Override public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (!nbt.contains("WerewolfHuman") && nbt.getBoolean("HumanForm")) {
            float oldHealth = nbt.getFloat("Health");
            getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(120);
            getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(ModConfig.speed(.37));
            getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE).setBaseValue(9);
            setHealth(Math.clamp(oldHealth / 20f, 0f, 1f) * getMaxHealth());
        }
        boolean legacyRage = nbt.getInt("WerewolfPhase") >= 3;
        dataTracker.set(ENRAGED, legacyRage || nbt.getBoolean("WerewolfEnraged"));
        retreatSpent = legacyRage || nbt.getBoolean("WerewolfRetreatSpent");
        long now = getWorld().getTime();
        nextHeal = Math.clamp(nbt.getLong("WerewolfNextHeal"), now + 20, now + 100);
        fireSuppressedUntil = Math.clamp(nbt.getLong("WerewolfFireSuppressedUntil"), now, now + 120);
        interruptReady = Math.clamp(nbt.getInt("WerewolfInterruptReady"), 0, 132);
        formInitialized = nbt.getBoolean("WerewolfFormInitialized");
        dataTracker.set(HUMAN, nbt.getBoolean("WerewolfHuman"));
        dataTracker.set(FORM_TICKS, Math.clamp(nbt.getInt("WerewolfFormTicks"), 0, TRANSFORM_TIME));
        formReady = Math.clamp(nbt.getLong("WerewolfFormReady"), now, now + 40);
        combatUntil = Math.clamp(nbt.getLong("WerewolfCombatUntil"), now, now + COMBAT_GRACE);
        savedQuarry = nbt.containsUuid("WerewolfQuarry") ? nbt.getUuid("WerewolfQuarry") : null;
        finish(20);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return HostileEntity.createHostileAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 120)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 9)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, ModConfig.speed(.37))
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 36)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, .35);
    }
}
