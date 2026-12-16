package com.witchersbestiary.entity.monster;

import com.witchersbestiary.combat.CategorizedMonster;
import com.witchersbestiary.combat.CombatIllusions;
import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.combat.MonsterCategory;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.ai.ResponsiveMeleeGoal;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.LocalDifficulty;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.EntityData;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/** Tall, fast necrophage. Combat copies share the renderer and AI but never run special abilities or loot. */
public final class FogletEntity extends HostileEntity implements GeoEntity, CategorizedMonster, com.witchersbestiary.combat.Stunnable {
    private static final TrackedData<Boolean> STUN_FLAG =
            DataTracker.registerData(FogletEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> CHASING =
            DataTracker.registerData(FogletEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> ILLUSION =
            DataTracker.registerData(FogletEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Long> FOG_DEPARTURE =
            DataTracker.registerData(FogletEntity.class, TrackedDataHandlerRegistry.LONG);
    private static final TrackedData<BlockPos> FOG_ORIGIN =
            DataTracker.registerData(FogletEntity.class, TrackedDataHandlerRegistry.BLOCK_POS);
    private static final TrackedData<Vector3f> FOG_ORIGIN_FRACTION =
            DataTracker.registerData(FogletEntity.class, TrackedDataHandlerRegistry.VECTOR3F);
    private static final int DEPARTURE_TICKS = 6;
    private static final int VANISH_TICKS = 20;
    private static final int ARRIVAL_TICKS = 12;

    @Override protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(STUN_FLAG, false);
        builder.add(CHASING, false);
        builder.add(ILLUSION, false);
        builder.add(FOG_DEPARTURE, Long.MIN_VALUE);
        builder.add(FOG_ORIGIN, BlockPos.ORIGIN);
        builder.add(FOG_ORIGIN_FRACTION, new Vector3f());
    }

    @Override public boolean trackedStun() { return dataTracker.get(STUN_FLAG); }
    @Override public void setTrackedStun(boolean value) { dataTracker.set(STUN_FLAG, value); }

    public com.witchersbestiary.contracts.procedural.ProceduralCombat procedural;
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.foglet.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.foglet.walk");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("animation.foglet.run");
    private static final RawAnimation VANISH = RawAnimation.begin().thenPlayAndHold("animation.foglet.vanish");
    private static final RawAnimation APPEAR = RawAnimation.begin().thenPlayAndHold("animation.foglet.appear");
    private static final RawAnimation DEATH = RawAnimation.begin().thenPlayAndHold("animation.foglet.death");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int illusionAge;
    private long illusionExpiry;
    public java.util.UUID huntContract,huntIllusionParent;
    private final CombatIllusions copies=new CombatIllusions(3);
    public void clearContractCopies(ServerWorld w){copies.clear(w);}
    public int contractCopiesAvailable(ServerWorld w){return copies.available(w,3);}
    private int fogCooldown = 40;
    private int vanishCooldown = 70;
    private int illusionCooldown = 60;
    private int vanishTicks;

    public FogletEntity(EntityType<? extends HostileEntity> type, World world) {
        super(type, world);
        experiencePoints = 7;
    }

    private ResponsiveMeleeGoal melee;
    @Override public com.witchersbestiary.combat.CombatState getCombatState(){return com.witchersbestiary.combat.Stun.active(this)?com.witchersbestiary.combat.CombatState.STUNNED:melee==null?com.witchersbestiary.combat.CombatState.IDLE:melee.state();}
    @Override public void cancelCombatForStun(){if(melee!=null)melee.stop();}
    @Override protected void initGoals() {
        goalSelector.add(2, melee = new ResponsiveMeleeGoal(this, false) {
            private boolean rake;

            @Override protected String swingAnimation(boolean followup) {
                return rake ? "attack_rake" : "attack";
            }

            @Override public void tick() {
                boolean swinging = isSwinging();
                super.tick();
                if (swinging && !isSwinging()) rake = !rake;
            }

            @Override public boolean canStart() { return vanishTicks == 0 && super.canStart(); }
        });
        goalSelector.add(7, new WanderAroundFarGoal(this, 1.05));
        goalSelector.add(8, new LookAtEntityGoal(this, PlayerEntity.class, 16));
        goalSelector.add(9, new LookAroundGoal(this));
        targetSelector.add(1, new ActiveTargetGoal<>(this,PlayerEntity.class,0,true,false,null));
    }

    @Override public void tick() {
        super.tick();
        if (getWorld().isClient) return;
        dataTracker.set(CHASING, isAlive() && !isAiDisabled() && getCombatState() == CombatState.CHASE);
        if(procedural!=null){com.witchersbestiary.contracts.procedural.ProceduralHunts.tick(this);if(isRemoved())return;}
        if (isIllusion()) {
            if(huntIllusionParent!=null&&age%20==0){var c=com.witchersbestiary.contracts.ContractState.get(((ServerWorld)getWorld()).getServer()).find(huntIllusionParent);if(c==null||c.status()!=com.witchersbestiary.contracts.ContractInstance.Status.ACCEPTED){discard();return;}}
            if (++illusionAge >= CombatIllusions.LIFETIME || illusionExpiry>0 && getWorld().getTime()>=illusionExpiry || getWorld().getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) discard();
            return;
        }
        if (fogCooldown > 0) fogCooldown--;
        if (vanishCooldown > 0) vanishCooldown--;
        if (illusionCooldown > 0) illusionCooldown--;
        if (vanishTicks > 0 && --vanishTicks == 0) {
            removeStatusEffect(StatusEffects.INVISIBILITY);
            emitFog(.58, 8);
        }
        if (com.witchersbestiary.combat.Stun.active(this)||!isAlive()||isAiDisabled()) return;
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive() || target.getWorld() != getWorld()) return;
        double distance = squaredDistanceTo(target);
        if (canSee(target) && fogCooldown == 0 && distance < 12 * 12) {
            createFogVeil(target);
            fogCooldown = com.witchersbestiary.config.ModConfig.abilityTicks(140);
        }
        if (vanishTicks > 0 || melee.isSwinging()) return;
        if (canSee(target) && vanishCooldown == 0 && distance < 9 * 9 && tryVanishNear(target)) {
            vanishCooldown = com.witchersbestiary.config.ModConfig.abilityTicks(procedural!=null&&procedural.profile.has(com.witchersbestiary.contracts.procedural.ContractAbility.PHASE_SHIFT)?100:160);
            return;
        }
        if (canSee(target) && illusionCooldown == 0 && distance < 18 * 18) {
            summonIllusions(target);
            illusionCooldown = com.witchersbestiary.config.ModConfig.abilityTicks(procedural!=null&&procedural.profile.has(com.witchersbestiary.contracts.procedural.ContractAbility.ILLUSIONIST)?160:220);
        }
    }

    /** Applies a short sight-obscuring veil and cloud burst around the target. */
    public void createFogVeil(LivingEntity target) {
        if (!(getWorld() instanceof ServerWorld world) || com.witchersbestiary.alchemy.MoonDust.active(this) || isIllusion() || target.isRemoved()) return;
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 70, 0, false, true, true));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 35, 0, false, true, true));
        world.spawnParticles(ParticleTypes.CLOUD, target.getX(), target.getBodyY(.55), target.getZ(),
                42, 1.0, .8, 1.0, .045);
        world.spawnParticles(ParticleTypes.LARGE_SMOKE, target.getX(), target.getBodyY(.55), target.getZ(),
                18, .8, .65, .8, .015);
    }

    /** Teleports only to a dry, supported, collision-free block near the target. */
    public boolean tryVanishNear(LivingEntity target) {
        if (!(getWorld() instanceof ServerWorld world) || com.witchersbestiary.alchemy.MoonDust.active(this) || isIllusion() || target.isRemoved()) return false;
        for (int attempt = 0; attempt < 18; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double radius = 3.2 + random.nextDouble() * 3.0;
            double x = target.getX() + Math.cos(angle) * radius;
            double z = target.getZ() + Math.sin(angle) * radius;
            int y = MathHelper.clamp(MathHelper.floor(target.getY()), world.getBottomY() + 1, world.getTopY() - 3);
            BlockPos feet = BlockPos.ofFloored(x, y, z);
            BlockPos below = feet.down();
            if(procedural!=null){boolean loaded=true;for(int dx=-2;dx<=2;dx+=4)for(int dz=-2;dz<=2;dz+=4)if(world.getChunkManager().getWorldChunk((feet.getX()+dx)>>4,(feet.getZ()+dz)>>4)==null)loaded=false;if(!loaded)continue;}
            if (!world.getWorldBorder().contains(feet) || !world.isInBuildLimit(feet)
                    || !world.getBlockState(below).isSolidBlock(world, below)
                    || !world.getBlockState(feet).isAir()
                    || !world.getBlockState(feet.up()).isAir()
                    || !world.getFluidState(feet).isEmpty()
                    || !world.getFluidState(feet.up()).isEmpty()) continue;
            double dx = feet.getX() + .5 - getX();
            double dy = feet.getY() - getY();
            double dz = feet.getZ() + .5 - getZ();
            Box destination = getBoundingBox().offset(dx, dy, dz);
            if (!world.isSpaceEmpty(this, destination)) continue;
            Vec3d origin = getPos();
            BlockPos originBlock = getBlockPos();
            requestTeleport(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
            addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, 28, 0, false, false, true));
            stopTriggeredAnim("action", null);
            vanishTicks = VANISH_TICKS;
            // The server relocates immediately. Observers briefly render the outgoing pose here.
            dataTracker.set(FOG_ORIGIN, originBlock);
            dataTracker.set(FOG_ORIGIN_FRACTION, origin.subtract(Vec3d.of(originBlock)).toVector3f());
            dataTracker.set(FOG_DEPARTURE, world.getTime());
            world.spawnParticles(ParticleTypes.SMOKE, origin.x, origin.y + .62, origin.z,
                    12, .43, .49, .43, .022);
            world.spawnParticles(ParticleTypes.CLOUD, origin.x, origin.y + .36, origin.z,
                    3, .50, .22, .50, .022);
            emitFog(.29, 4);
            return true;
        }
        return false;
    }

    /** Creates up to two combat copies; persisted slots prevent accumulation and recursion. */
    public int summonIllusions(LivingEntity target) {
        if (com.witchersbestiary.alchemy.ArsenalBombs.magicSuppressed(this)) return 0;
        if (!(getWorld() instanceof ServerWorld world) || com.witchersbestiary.alchemy.MoonDust.active(this) || isIllusion() || target.isRemoved()) return 0;
        int count = Math.min(1 + random.nextInt(2),copies.available(world,procedural!=null&&procedural.profile.has(com.witchersbestiary.contracts.procedural.ContractAbility.ILLUSIONIST)?3:2));
        int created = 0;
        for (int i = 0; i < count; i++) {
            double angle = Math.PI * 2 * (i + 1) / (count + 1.0) + random.nextDouble() * .3;
            double radius = 2.6 + random.nextDouble() * .8;
            FogletEntity copy = ModEntities.FOGLET.create(world);
            if (copy == null) continue;
            copy.refreshPositionAndAngles(getX() + Math.cos(angle) * radius, getY(),
                    getZ() + Math.sin(angle) * radius, getYaw(), 0);
            copy.setIllusion(true);
            if(procedural!=null){copy.huntIllusionParent=huntContract;var at=copy.getBlockPos();boolean loaded=true;for(int dx=-2;dx<=2;dx+=4)for(int dz=-2;dz<=2;dz+=4)if(world.getChunkManager().getWorldChunk((at.getX()+dx)>>4,(at.getZ()+dz)>>4)==null)loaded=false;if(!loaded||!world.isSpaceEmpty(copy,copy.getBoundingBox())||!world.getFluidState(at).isEmpty()||!world.getBlockState(at.down()).isSolidBlock(world,at.down()))continue;}
            copy.setAiDisabled(false);
            copy.setTarget(target);
            copy.setGlowing(false);
            copy.setHealth(Math.min(copy.getMaxHealth(), 8));
            if (world.spawnEntity(copy)) {
                created++;
                copies.add(copy, copy.illusionExpiry);
                copy.emitFog(.35, 5);
            }
            else copy.discard();
        }
        if (created > 0) {
            triggerAnim("action", "summon_illusions");
            emitFog(.50, 7);
        }
        return created;
    }

    @Override public boolean canSpawn(net.minecraft.world.WorldAccess world, net.minecraft.entity.SpawnReason reason) {
        // PathAwareEntity also applies HostileEntity's negative daylight preference after the spawn restriction.
        boolean allowed = (reason == SpawnReason.NATURAL
                && world.getBiome(getBlockPos()).isIn(com.witchersbestiary.world.FogletSpawns.SWAMPS))
                || super.canSpawn(world, reason);
        if (reason == SpawnReason.NATURAL && world instanceof ServerWorld server)
            com.witchersbestiary.world.FogletSpawnProbe.record(server, getBlockPos(),
                    allowed ? "instance-pass" : "inherited-phototaxis");
        return allowed;
    }

    @Override public boolean canSpawn(net.minecraft.world.WorldView world) {
        boolean allowed = super.canSpawn(world);
        if (world instanceof ServerWorld server)
            com.witchersbestiary.world.FogletSpawnProbe.record(server, getBlockPos(),
                    allowed ? "entity-space-pass" : "entity-space");
        return allowed;
    }

    public boolean isIllusion() { return dataTracker.get(ILLUSION); }

    public void setIllusion(boolean illusion) {
        dataTracker.set(ILLUSION, illusion);
        if (illusion) {
            experiencePoints = 0;
            illusionAge = 0;
            illusionExpiry=getWorld().getTime()+CombatIllusions.LIFETIME;
            getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE).setBaseValue(3);
            setGlowing(false);
            setPersistent();
        }
    }

    @Override public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);if(procedural!=null){nbt.put("WbProcedural",procedural.write());nbt.putUuid("WbProceduralHunt",huntContract);nbt.putInt("WbFogCooldown",fogCooldown);nbt.putInt("WbVanishCooldown",vanishCooldown);nbt.putInt("WbIllusionCooldown",illusionCooldown);nbt.putInt("WbVanishTicks",vanishTicks);}if(huntIllusionParent!=null)nbt.putUuid("WbIllusionContract",huntIllusionParent);nbt.putBoolean("CombatIllusion",isIllusion());nbt.putInt("IllusionAge",illusionAge);
        nbt.putLong("IllusionExpiry",illusionExpiry);copies.save(nbt);
    }
    @Override public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);procedural=nbt.contains("WbProcedural")?com.witchersbestiary.contracts.procedural.ProceduralCombat.read(nbt.getCompound("WbProcedural")):null;huntContract=nbt.containsUuid("WbProceduralHunt")?nbt.getUuid("WbProceduralHunt"):null;huntIllusionParent=nbt.containsUuid("WbIllusionContract")?nbt.getUuid("WbIllusionContract"):null;if(procedural!=null){fogCooldown=Math.clamp(nbt.getInt("WbFogCooldown"),0,140);vanishCooldown=Math.clamp(nbt.getInt("WbVanishCooldown"),0,160);illusionCooldown=Math.clamp(nbt.getInt("WbIllusionCooldown"),0,220);vanishTicks=Math.clamp(nbt.getInt("WbVanishTicks"),0,28);}setIllusion(nbt.getBoolean("CombatIllusion"));
        illusionAge=nbt.getInt("IllusionAge");if(nbt.contains("IllusionExpiry"))illusionExpiry=nbt.getLong("IllusionExpiry");
        if(isIllusion())setAiDisabled(false);copies.load(nbt);
    }

    private void emitFog(double spread, int count) {
        if (getWorld() instanceof ServerWorld world) {
            world.spawnParticles(ParticleTypes.SMOKE, getX(), getY() + .54, getZ(), count,
                    spread, .40, spread, .022);
        }
    }

    private float fogAge(float partialTick) {
        long departure = dataTracker.get(FOG_DEPARTURE);
        return departure == Long.MIN_VALUE ? Float.POSITIVE_INFINITY
                : Math.max(0, getWorld().getTime() - departure + partialTick);
    }

    public boolean isDissolving(float partialTick) {
        return isAlive() && isInvisible() && fogAge(partialTick) < DEPARTURE_TICKS;
    }

    public boolean isReappearing(float partialTick) {
        return isAlive() && !isInvisible() && fogAge(partialTick) < VANISH_TICKS + ARRIVAL_TICKS;
    }

    public Vec3d fogOrigin() {
        var fraction = dataTracker.get(FOG_ORIGIN_FRACTION);
        return Vec3d.of(dataTracker.get(FOG_ORIGIN)).add(fraction.x, fraction.y, fraction.z);
    }

    public float fogAlpha(float partialTick) {
        if (isDissolving(partialTick)) return 1 - fogAge(partialTick) / DEPARTURE_TICKS;
        if (isReappearing(partialTick))
            return MathHelper.clamp(.18f + (fogAge(partialTick) - VANISH_TICKS) / 8, .18f, 1);
        return 1;
    }

    @Override protected void dropLoot(DamageSource damageSource, boolean causedByPlayer) {
        if (!isIllusion()) super.dropLoot(damageSource, causedByPlayer);
    }


    @Override public boolean damage(DamageSource source, float amount) {
        boolean hit = super.damage(source, amount);
        if (hit && !getWorld().isClient && isAlive() && vanishTicks == 0
                && (melee == null || !melee.isSwinging())) triggerAnim("action", "hurt");
        return hit;
    }

    @Override public void onDeath(DamageSource source) {
        if (!getWorld().isClient) stopTriggeredAnim("action", null);
        super.onDeath(source);
    }

    @Override public MonsterCategory getMonsterCategory() { return MonsterCategory.NECROPHAGE; }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }

    @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "movement", 3, state -> {
            if (!isAlive()) {
                state.getController().transitionLength(0);
                return state.setAndContinue(DEATH);
            }
            if (isInvisible() && fogAge(0) < VANISH_TICKS) {
                state.getController().transitionLength(0);
                return state.setAndContinue(VANISH);
            }
            if (isReappearing(state.getPartialTick())) {
                state.getController().transitionLength(0);
                return state.setAndContinue(APPEAR);
            }
            state.getController().transitionLength(3);
            if (!state.isMoving()) return state.setAndContinue(IDLE);
            return state.setAndContinue(dataTracker.get(CHASING) ? RUN : WALK);
        }));
        AnimationController<FogletEntity> action = new AnimationController<>(this, "action", 0,
                state -> PlayState.STOP);
        for (String name : new String[]{"attack", "attack_rake", "summon_illusions", "hurt"})
            action.triggerableAnim(name, RawAnimation.begin().thenPlay("animation.foglet." + name));
        controllers.add(action);
    }

    public static DefaultAttributeContainer.Builder createFogletAttributes() {
        return HostileEntity.createHostileAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 45)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 7)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, com.witchersbestiary.config.ModConfig.speed(.42))
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 40)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.0);
    }

    public static boolean canSpawnInWetDark(EntityType<FogletEntity> type, ServerWorldAccess world,
                                             SpawnReason reason, BlockPos pos,
                                             net.minecraft.util.math.random.Random random) {
        return HostileEntity.canSpawnInDark(type, world, reason, pos, random)
                && world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) <= pos.getY() + 1;
    }
}
