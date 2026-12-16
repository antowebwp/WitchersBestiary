package com.witchersbestiary.equipment.armory;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.SwordItem;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import java.util.WeakHashMap;

import static com.witchersbestiary.signs.SchoolSkills.has;
import static com.witchersbestiary.signs.SchoolSkills.ranks;
import static com.witchersbestiary.equipment.armory.SchoolArmor.School.*;

public final class SchoolMastery {
    private static final WeakHashMap<ServerPlayerEntity, State> STATES = new WeakHashMap<>();
    private static final class State {
        long lastHit = -1, catUntil, bearUntil, bearReady, venomReady;
        int catHits;
    }

    private SchoolMastery() {}

    public static boolean full(ServerPlayerEntity player, SchoolArmor.School school) {
        return SchoolArmor.pieces(player, school) == 4 && SchoolArmor.averageTier(player, school) == 2;
    }

    public static float recovery(ServerPlayerEntity player) {
        return .02f * ranks(player, "griffin_track2");
    }

    public static float oilBonus(ServerPlayerEntity player) {
        return .01f * (ranks(player, "wolf_track2")+ranks(player, "manticore_track2"))
            + (full(player,MANTICORE) ? .06f : 0);
    }

    public static float bombDamage(ServerPlayerEntity player) {
        return .02f * ranks(player,"manticore_track3") + (full(player,MANTICORE) ? .12f : 0);
    }

    public static double bombRadius(ServerPlayerEntity player) {
        return 2.5 + (has(player,"manticore_expert") ? .25 : 0) + (has(player,"manticore_master") ? .25 : 0);
    }

    public static float attackBonus(ServerPlayerEntity player, LivingEntity target) {
        float bonus = .015f*ranks(player,"wolf_track1");
        if(player.fallDistance>0 && !player.isOnGround()){
            bonus += .02f*ranks(player,"cat_track3");
            var state=STATES.get(player);
            if(full(player,CAT) && state!=null && state.catUntil>player.getServer().getTicks())bonus+=.09f;
        }
        if(target.hasStatusEffect(StatusEffects.POISON)||SchoolVenom.active(target))bonus+=.015f*ranks(player,"viper_track1");
        return bonus;
    }

    public static float reduction(ServerPlayerEntity player) {
        var state=STATES.get(player);
        boolean protection=state!=null && state.bearUntil>player.getServer().getTicks()
            && (full(player,BEAR)||has(player,"bear_master"));
        return .01f*ranks(player,"bear_track1") + (protection ? .12f : 0);
    }

    public static void bearTrigger(ServerPlayerEntity player) {
        if(!full(player,BEAR)&&!has(player,"bear_master"))return;
        var state=STATES.computeIfAbsent(player,key->new State());
        long now=player.getServer().getTicks();
        if(now<state.bearReady)return;
        state.bearReady=now+200;
        state.bearUntil=now+60+(has(player,"bear_master")?40:0);
    }

    /** Called after confirmed HP loss. Damage from effects and projectiles never advances a sword streak. */
    public static void afterDamage(LivingEntity victim, DamageSource source, float dealt, float incoming) {
        if(victim instanceof ServerPlayerEntity player && source.getAttacker() instanceof com.witchersbestiary.combat.CategorizedMonster && incoming>=8 && !com.witchersbestiary.fist.FistFights.busy(player))
            bearTrigger(player);
        if(!ArmoryCombat.monster(victim) || !victim.isAlive() || !(source.getAttacker() instanceof ServerPlayerEntity player)
            || source.getSource()!=player || !source.isOf(DamageTypes.PLAYER_ATTACK)
            || !(player.getMainHandStack().getItem() instanceof SwordItem) || dealt<=0)return;
        boolean cat=full(player,CAT) || has(player,"cat_expert");
        boolean viper=full(player,VIPER) || has(player,"viper_master");
        if(!cat&&!viper)return;
        long now=player.getServer().getTicks();
        var state=STATES.computeIfAbsent(player,key->new State());
        if(state.lastHit==now)return; // A sweep shares the same swing.
        if(cat){
            int window=has(player,"cat_expert")?100:40;
            if(state.lastHit<0 || now-state.lastHit>window || state.catUntil>now)state.catHits=0;

            if(state.catUntil<=now && ++state.catHits>=3){
                state.catHits=0;
                state.catUntil=now+60;
            }
        }
        if(viper && now>=state.venomReady && SchoolVenom.apply(player,victim,1))
            state.venomReady=now+160;
        state.lastHit=now;
    }

    public static void updateAttributes(ServerPlayerEntity player) {
        var state=STATES.get(player);
        boolean grace=state!=null && state.catUntil>player.getServer().getTicks()
            && (full(player,CAT)||has(player,"cat_expert"));
        double speed=.01*ranks(player,"cat_track1");
        if(grace)speed+=.08+(has(player,"cat_master")?.05:0);
        update(player,EntityAttributes.GENERIC_MOVEMENT_SPEED,"school_movement",speed,true);
        update(player,EntityAttributes.GENERIC_ATTACK_SPEED,"school_attack_speed",.015*ranks(player,"cat_track2"),true);
        update(player,EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE,"school_knockback",.025*ranks(player,"bear_track2"),false);
        update(player,EntityAttributes.GENERIC_MAX_HEALTH,"school_health",ranks(player,"bear_track3"),false);
        if(player.getHealth()>player.getMaxHealth())player.setHealth(player.getMaxHealth());
    }

    private static void update(ServerPlayerEntity player, RegistryEntry<EntityAttribute> type, String key,
                               double value, boolean multiplied) {
        var attribute=player.getAttributeInstance(type);
        if(attribute==null)return;
        var id=Identifier.of("witchersbestiary",key);
        var previous=attribute.getModifier(id);
        if(previous!=null && previous.value()==value)return;
        if(previous!=null)attribute.removeModifier(id);
        if(value!=0)attribute.addTemporaryModifier(new EntityAttributeModifier(id,value,multiplied
            ? EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE : EntityAttributeModifier.Operation.ADD_VALUE));
    }
}
