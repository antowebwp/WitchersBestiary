package com.witchersbestiary.combat;

import com.mojang.serialization.Codec;
import com.witchersbestiary.registry.ModEffects;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.minecraft.util.Identifier;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.mob.MobEntity;

/** Expiring server control with animation state for monsters that track it. */
public final class Stun {
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Long> AARD_READY =
            AttachmentRegistry.createPersistent(Identifier.of("witchersbestiary", "aard_stun_ready"), Codec.LONG);

    private Stun() { }

    public static void applyAard(LivingEntity entity, int ticks) {
        long now = entity.getWorld().getTime();
        if (!entity.isAlive() || now < entity.getAttachedOrElse(AARD_READY, 0L)) return;
        apply(entity, ticks);
        if (active(entity)) entity.setAttached(AARD_READY, now + ticks + 60);
    }
    public static boolean active(LivingEntity entity) {
        return entity instanceof MobEntity && entity.isAlive() && (entity.getWorld().isClient ? entity instanceof Stunnable s && s.trackedStun() : entity.hasStatusEffect(ModEffects.STUNNED));
    }
    public static void apply(LivingEntity entity, int ticks) {
        if (entity.getWorld().isClient || !(entity instanceof MobEntity) || !entity.isAlive()) return;
        entity.addStatusEffect(new StatusEffectInstance(ModEffects.STUNNED, Math.clamp(ticks, 1, 100), 0, false, false, true));
    }

    public static final class Effect extends net.minecraft.entity.effect.StatusEffect {
        public Effect() { super(net.minecraft.entity.effect.StatusEffectCategory.HARMFUL, 0xada6cd); }

        @Override public void onApplied(LivingEntity entity, int amplifier) {
            super.onApplied(entity, amplifier);
            if (entity instanceof MobEntity mob && !entity.getWorld().isClient) interrupt(mob);
        }

        @Override public boolean canApplyUpdateEffect(int duration, int amplifier) { return duration % 5 == 0; }

        @Override public boolean applyUpdateEffect(LivingEntity entity, int amplifier) {
            if (entity instanceof MobEntity && entity.getWorld() instanceof net.minecraft.server.world.ServerWorld world) {
                double angle = entity.age * .35;
                world.spawnParticles(net.minecraft.particle.ParticleTypes.END_ROD,
                        entity.getX()+.27*Math.cos(angle), entity.getBodyY(1)+.18,
                        entity.getZ()+.27*Math.sin(angle), 1, .02, .015, .02, .002);
            }
            return true;
        }
    }

    public interface Control { void wb$interruptGoals(); }

    private static void interrupt(MobEntity entity) {
        ((Control)entity).wb$interruptGoals();
        entity.stopUsingItem();
        entity.setAttacking(false);
        entity.handSwinging = false;
        if (entity instanceof Stunnable interrupted) {interrupted.cancelCombatForStun();interrupted.setTrackedStun(true);}
        if(entity instanceof software.bernie.geckolib.animatable.GeoEntity geo)geo.stopTriggeredAnim("action",null);
        stop(entity);
    }
    public static void sync(LivingEntity entity) {
        if(!entity.getWorld().isClient && entity instanceof Stunnable s && s.trackedStun()!=active(entity))s.setTrackedStun(active(entity));
    }
    public static void stop(LivingEntity entity) {
        if (entity instanceof MobEntity mob) { mob.getNavigation().stop(); mob.setJumping(false); mob.setForwardSpeed(0); mob.setUpwardSpeed(0); mob.setSidewaysSpeed(0); }
    }
}
