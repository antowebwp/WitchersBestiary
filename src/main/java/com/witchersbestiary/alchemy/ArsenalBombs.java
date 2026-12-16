package com.witchersbestiary.alchemy;

import com.mojang.serialization.Codec;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.entity.monster.FiendEntity;
import com.witchersbestiary.entity.monster.FogletEntity;
import com.witchersbestiary.entity.monster.GraveHagEntity;
import com.witchersbestiary.entity.monster.NoonwraithEntity;
import com.witchersbestiary.equipment.armory.SchoolVenom;
import com.witchersbestiary.equipment.armory.SchoolWeaponEffects;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.signs.SignManager;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.minecraft.entity.AreaEffectCloudEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Additional bombs use tracked vanilla clouds for zone lifetime and the existing combat states for control. */
public final class ArsenalBombs {
    private static final String FIRE = "witchersbestiary.bomb_fire";
    private static final String POISON = "witchersbestiary.bomb_poison";
    private static final String ANTIMAGIC = "witchersbestiary.bomb_antimagic";
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Long> FROST =
            AttachmentRegistry.createPersistent(Identifier.of("witchersbestiary", "bomb_frost_recovery"), Codec.LONG);
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Long> MAGIC =
            AttachmentRegistry.createPersistent(Identifier.of("witchersbestiary", "bomb_magic_lock"), Codec.LONG);
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Long> TOXIN =
            AttachmentRegistry.createPersistent(Identifier.of("witchersbestiary", "bomb_toxin"), Codec.LONG);

    private ArsenalBombs() {}

    static void detonate(int type, ServerWorld world, ServerPlayerEntity owner, Vec3d center, double radius) {
        switch (type) {
            case 4 -> {
                for (var target : targets(world, owner, center, radius, false)) {
                    if (target.isFireImmune()) continue;
                    if (target.damage(world.getDamageSources().thrown(null, owner),
                            4 * WitcherBombItem.damageMultiplier(owner))) SchoolWeaponEffects.bombHit(owner, target);
                    target.setOnFireFor(2);
                }
                release(world, owner, center, radius, 100, FIRE);
            }
            case 5 -> release(world, owner, center, radius, 120, POISON);
            case 6 -> {
                BombVfx.emit(world, BombVfx.Kind.FROST, center, -1, 24, radius);
                for (var target : targets(world, owner, center, radius, false)) {
                    if (SchoolWeaponEffects.boss(target) || Stun.active(target)
                            || target.getAttachedOrElse(FROST, 0L) > world.getTime()) continue;
                    Stun.apply(target, 45);
                    if (!target.hasStatusEffect(ModEffects.STUNNED)) continue;
                    target.setAttached(FROST, world.getTime() + 165);
                    BombVfx.mark(world, target, BombVfx.Kind.FROZEN, 45);
                    SchoolWeaponEffects.bombHit(owner, target);
                }
            }
            case 7 -> release(world, owner, center, radius, 80, ANTIMAGIC);
            default -> throw new IllegalArgumentException("Unknown bomb " + type);
        }
    }

    private static void release(ServerWorld world, ServerPlayerEntity owner, Vec3d center, double radius,
                                int duration, String tag) {
        if (world.getEntitiesByType(EntityType.AREA_EFFECT_CLOUD, cloud -> zoneKind(cloud) != null).size() >= 32) return;
        var cloud = new AreaEffectCloudEntity(world, center.x, center.y, center.z);
        cloud.addCommandTag(tag);
        cloud.setOwner(owner);
        cloud.setRadius((float)radius);
        cloud.setDuration(duration);
        cloud.setWaitTime(0);
        cloud.setParticleType(BombVfx.GAS);
        if (world.spawnEntity(cloud)) pulse(world, cloud, owner);
    }

    static BombVfx.Kind zoneKind(AreaEffectCloudEntity cloud) {
        var tags = cloud.getCommandTags();
        if (tags.contains(FIRE)) return BombVfx.Kind.FIRE;
        if (tags.contains(POISON)) return BombVfx.Kind.POISON;
        if (tags.contains(ANTIMAGIC)) return BombVfx.Kind.ANTIMAGIC;
        return null;
    }

    public static void tick(AreaEffectCloudEntity cloud) {
        if (cloud.age % 10 == 0 && !cloud.isRemoved() && cloud.getWorld() instanceof ServerWorld world
                && zoneKind(cloud) != null && cloud.getOwner() instanceof ServerPlayerEntity owner)
            pulse(world, cloud, owner);
    }

    private static void pulse(ServerWorld world, AreaEffectCloudEntity cloud, ServerPlayerEntity owner) {
        var kind = zoneKind(cloud);
        for (var target : targets(world, owner, cloud.getPos(), cloud.getRadius(), kind == BombVfx.Kind.POISON)) {
            switch (kind) {
                case FIRE -> {
                    if (!target.isFireImmune()) {
                        target.setOnFireFor(2);
                        SchoolWeaponEffects.bombHit(owner, target);
                    }
                }
                case POISON -> {
                    if (SchoolVenom.active(target) || SchoolWeaponEffects.boss(target)) continue;
                    if (!target.hasStatusEffect(StatusEffects.POISON)
                            && target.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, 50), owner)) {
                        target.setAttached(TOXIN, world.getTime() + 50);
                        if (target != owner) SchoolWeaponEffects.bombHit(owner, target);
                    }
                }
                case ANTIMAGIC -> {
                    if (!(target instanceof FiendEntity || target instanceof GraveHagEntity
                            || target instanceof NoonwraithEntity || target instanceof FogletEntity
                            || target instanceof ServerPlayerEntity)
                            || magicSuppressed(target)) continue;
                    int duration = SchoolWeaponEffects.boss(target) ? 30 : 60;
                    target.setAttached(MAGIC, world.getTime() + duration);
                    BombVfx.mark(world, target, BombVfx.Kind.MAGIC_LOCK, duration);
                    SchoolWeaponEffects.bombHit(owner, target);
                }
                default -> throw new IllegalStateException("Invalid bomb cloud");
            }
        }
    }

    private static java.util.List<LivingEntity> targets(ServerWorld world, ServerPlayerEntity owner, Vec3d center,
                                                        double radius, boolean exposeOwner) {
        return world.getEntitiesByClass(LivingEntity.class, new Box(center, center).expand(radius),
                entity -> entity.isAlive() && !entity.isSpectator() && entity.squaredDistanceTo(center) <= radius * radius
                        && (exposeOwner && entity == owner || SignManager.enemy(owner, entity))
                        && world.raycast(new RaycastContext(center, entity.getEyePos(), RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE, owner)).getType() == HitResult.Type.MISS);
    }

    public static boolean bombPoisoned(LivingEntity target) {
        return target.hasStatusEffect(StatusEffects.POISON)
                && target.getAttachedOrElse(TOXIN, 0L) > target.getWorld().getTime();
    }

    public static boolean magicSuppressed(LivingEntity target) {
        return magicRemaining(target) > 0;
    }

    static int magicRemaining(LivingEntity target) {
        return (int)Math.clamp(target.getAttachedOrElse(MAGIC, 0L) - target.getWorld().getTime(), 0, 60);
    }

    static int frostRemaining(LivingEntity target) {
        var stun = target.getStatusEffect(ModEffects.STUNNED);
        return stun == null ? 0 : (int)Math.clamp(target.getAttachedOrElse(FROST, 0L)
                - target.getWorld().getTime() - 120, 0, Math.max(0, stun.getDuration()));
    }
}
