package com.witchersbestiary.equipment.armory;

import com.witchersbestiary.signs.SignManager;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

/** One buildup and one periodic effect per target, shared by sword and armor producers. */
public final class SchoolVenom {
    private static final Map<LivingEntity, Venom> TARGETS = new WeakHashMap<>();

    private static final class Venom {
        UUID owner;
        int charges, limit;
        long lastSword = Long.MIN_VALUE, lastArmor = Long.MIN_VALUE, expires, nextPulse, immuneUntil;
        boolean active;
        float damage, vulnerability;
    }

    private SchoolVenom() {}

    public static boolean apply(ServerPlayerEntity player, LivingEntity victim, int charges) {
        return apply(player,victim,charges,false);
    }

    static void applyFromSword(ServerPlayerEntity player, LivingEntity victim, int charges) {
        apply(player,victim,charges,true);
    }

    private static boolean apply(ServerPlayerEntity player, LivingEntity victim,int charges,boolean sword) {
        if (charges <= 0 || com.witchersbestiary.alchemy.ArsenalBombs.bombPoisoned(victim) || victim instanceof net.minecraft.entity.player.PlayerEntity ||
                !SignManager.enemy(player,victim)) return false;
        var world = player.getServerWorld();
        long now = world.getTime();
        var venom = TARGETS.computeIfAbsent(victim,unseen -> new Venom());
        if ((sword?venom.lastSword:venom.lastArmor) == now || venom.immuneUntil > now || venom.active && venom.expires > now) return false;
        var tuning = SchoolWeaponEffects.tuning(player,SchoolArmor.School.VIPER);
        if (venom.expires <= now) {
            venom.charges = 0;
            venom.active = false;
        }
        if (sword) venom.lastSword=now;
        else venom.lastArmor=now;
        venom.owner = player.getUuid();
        venom.limit = tuning.maxCharges();
        venom.charges = Math.min(tuning.maxCharges(),venom.charges+charges);
        venom.expires = now+tuning.duration();
        boolean boss = SchoolWeaponEffects.boss(victim);
        if (venom.charges >= tuning.maxCharges()) {
            venom.active = true;
            if (com.witchersbestiary.signs.SchoolSkills.has(player,"viper_2")
                    && com.witchersbestiary.signs.SchoolSkills.has(player,"viper_expert")
                    && victim instanceof com.witchersbestiary.entity.monster.HigherVampireEntity vampire)
                vampire.suppressRegeneration(40);
            int duration = tuning.duration()+5*com.witchersbestiary.signs.SchoolSkills.ranks(player,"viper_track2");
            venom.expires = now+(boss?duration/2:duration);
            venom.nextPulse = now+20;
            venom.immuneUntil = venom.expires+(boss?160:40);
            venom.damage = tuning.power()*(boss?.5f:1);
            venom.vulnerability = tuning.effect()*(boss?.4f:1);
        }
        SchoolWeaponEffects.dust(world,victim.getPos().add(0,.75,0),0x719944,2+venom.charges);
        return venom.active;
    }

    public static void tick(LivingEntity victim) {
        if (!(victim.getWorld() instanceof ServerWorld world)) return;
        var venom = TARGETS.get(victim);
        if (venom == null) return;
        long now = world.getTime();
        if (now >= Math.max(venom.expires,venom.immuneUntil) || !victim.isAlive()) {
            TARGETS.remove(victim);
            return;
        }
        if (!venom.active || now >= venom.expires || now < venom.nextPulse) return;
        // A melee hit can mask every pulse when the attack and poison periods coincide.
        // Wait for the normal damage window instead of resetting invulnerability.
        if (victim.timeUntilRegen > 10) return;
        venom.nextPulse = now+20;
        var owner = world.getPlayerByUuid(venom.owner) instanceof ServerPlayerEntity player ? player : null;
        if (owner == null || !SignManager.allowed(owner) || !SignManager.enemy(owner,victim)) {
            TARGETS.remove(victim);
            return;
        }
        float hp = victim.getHealth();
        if (victim.damage(SchoolWeaponEffects.source(world,owner),venom.damage) && victim.getHealth() < hp)
            SchoolWeaponEffects.dust(world,victim.getPos().add(0,.75,0),0x719944,12);
    }

    public static int meter(LivingEntity victim) {
        var v = TARGETS.get(victim);
        if (v == null || v.expires <= victim.getWorld().getTime()) return 0;
        return (v.limit << 8) | v.charges;
    }

    public static boolean active(LivingEntity victim) {
        if (victim.getWorld().isClient) return false;
        var venom = TARGETS.get(victim);
        return venom != null && venom.active && venom.expires > victim.getWorld().getTime();
    }

    public static float healing(LivingEntity victim, float amount) {
        return active(victim) && amount > 0 ? amount*(SchoolWeaponEffects.boss(victim)?.85f:.55f) : amount;
    }

    public static float damage(LivingEntity victim, DamageSource source, float amount) {
        if (!(source.getAttacker() instanceof ServerPlayerEntity) || source.isOf(SchoolWeaponEffects.SECONDARY)
                || source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY) || !active(victim)) return amount;
        return amount*(1+TARGETS.get(victim).vulnerability);
    }
}
