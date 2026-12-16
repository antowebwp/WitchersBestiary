package com.witchersbestiary.equipment.armory;

import com.witchersbestiary.alchemy.InventoryOils;
import com.witchersbestiary.combat.CategorizedMonster;
import com.witchersbestiary.enchantment.SwordEnchantments;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignType;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageType;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

public final class SchoolWeaponEffects {
    public static final RegistryKey<DamageType> SECONDARY = RegistryKey.of(RegistryKeys.DAMAGE_TYPE,
            Identifier.of("witchersbestiary:signature_weapon"));
    private static final Identifier CAT_SPEED = Identifier.of("witchersbestiary:blade_dance");
    private static final Map<ServerPlayerEntity, State> STATES = new WeakHashMap<>();
    private static final Map<LivingEntity, Map<UUID,Long>> BOMBS = new WeakHashMap<>();

    // Per-school tuning seam for future tree integration. Time is measured in ticks.
    public record Tuning(int maxCharges, int gain, int duration, float power, float radius, float effect) {}
    public static Tuning tuning(ServerPlayerEntity player, SchoolArmor.School school) {
        return switch (school) {
            case WOLF -> new Tuning(1,1,100,2.5f,0,.7f);
            case CAT -> new Tuning(4,1,65,.04f,2,.035f);
            case BEAR -> new Tuning(1,1,160,6,2.25f,.40f);
            case GRIFFIN -> new Tuning(4,1,180,.06f,0,1);
            case VIPER -> new Tuning(3,1,120,1,0,.10f);
            case MANTICORE -> new Tuning(1,1,100,.10f,0,.08f);
        };
    }

    private static final class State {
        ServerWorld world;
        ItemStack weapon;
        SchoolArmor.School school;
        SignType resonantSign;
        long expires, alchemyReady, lastHit = Long.MIN_VALUE;
        int charges;
        float quenEnergy;
        boolean catSpeed;
    }

    public record Strike(ServerPlayerEntity player, SchoolArmor.School school, Tuning tuning, float flat, float multiplier, float oilBonus) {
        public float damage(float amount) {
            return amount * multiplier + flat;
        }
    }

    private SchoolWeaponEffects() {}

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var player : server.getPlayerManager().getPlayerList()) {
                var state = STATES.get(player);
                if (state != null) {
                    var current = held(player);
                    if (current != null && current.school == SchoolArmor.School.CAT) syncCat(player,current);
                }
            }
        });
    }

    private static State held(ServerPlayerEntity player) {
        var weapon = player.getMainHandStack();
        var school = SchoolBlades.of(weapon.getItem());
        var state = STATES.get(player);
        if (state != null && (state.weapon != weapon || state.world != player.getServerWorld() || !SignManager.allowed(player))) {
            clear(player,state);
            state.weapon = null;
            state = null;
        }
        if (school == null || !SignManager.allowed(player)) return null;
        if (state == null) {
            state = STATES.computeIfAbsent(player, unused -> new State());
            state.weapon = weapon;
            state.school = school;
            state.world = player.getServerWorld();
        }
        if (state.expires <= state.world.getTime()) clear(player,state);
        return state;
    }

    private static void clear(ServerPlayerEntity player, State state) {
        state.charges = 0;
        state.quenEnergy = 0;
        state.resonantSign = null;
        rune(state,0);
        if (state.catSpeed) syncCat(player,state);
    }

    private static void syncCat(ServerPlayerEntity player, State state) {
        var speed = player.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_SPEED);
        double value = state.charges * tuning(player,SchoolArmor.School.CAT).effect();
        var current = speed.getModifier(CAT_SPEED);
        if (current != null && current.value() == value) return;
        speed.removeModifier(CAT_SPEED);
        if (value > 0) speed.addTemporaryModifier(new EntityAttributeModifier(CAT_SPEED,value,
                EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        state.catSpeed = value > 0;
    }

    public static Strike prepare(LivingEntity victim, SwordEnchantments.Hit hit, InventoryOils.Use oil, float amount) {
        if (hit == null || !(hit.player() instanceof ServerPlayerEntity player) || !hit.attack().isPrimary(victim)
                || !Float.isFinite(amount) || amount <= 0 || !SignManager.enemy(player,victim)
                || SchoolBlades.of(hit.weapon().getItem()) == null) return null;
        var state = held(player);
        if (state == null || state.weapon != hit.weapon() || state.lastHit == state.world.getTime()) return null;
        var tuning = tuning(player,state.school);
        float multiplier = 1;
        float flat = 0;
        float oilBonus = 0;
        switch (state.school) {
            case CAT -> {
                if (hit.attack().critical()) multiplier += state.charges * tuning.power();
                if (state.charges >= tuning.maxCharges()) flat = 3;
            }
            case BEAR -> flat = state.quenEnergy;
            case MANTICORE -> {
                oilBonus = oil == null ? 0 : tuning.effect();
                var marks = BOMBS.get(victim);
                if (marks != null && marks.getOrDefault(player.getUuid(),0L) > state.world.getTime())
                    flat += tuning.power() * amount;
                if (player.hasStatusEffect(ModEffects.CLEAR_MIND)) flat += .04f * amount;
                if (hunterElixir(player,victim)!=null) flat += .06f * amount;
            }
            default -> { }
        }
        return new Strike(player,state.school,tuning,flat,multiplier,oilBonus);
    }

    public static void confirm(LivingEntity victim, Strike strike, float actual) {
        if (strike == null || !Float.isFinite(actual) || actual <= 0) return;
        var player = strike.player;
        var state = held(player);
        if (state == null || state.school != strike.school || state.lastHit == state.world.getTime()) return;
        var tuning = strike.tuning;
        long now = state.world.getTime();
        state.lastHit = now;
        switch (state.school) {
            case WOLF -> {
                var sign = state.resonantSign;
                if (sign == null) return;
                clear(player,state);
                if (sign == SignType.QUEN) SignManager.restoreActiveQuen(player,tuning.power());
                if (victim.isAlive()) switch (sign) {
                    case IGNI -> { if (!victim.isFireImmune()) victim.setOnFireFor(3); }
                    case AARD -> push(player,victim,tuning.effect());
                    case YRDEN -> debuff(player,victim,StatusEffects.SLOWNESS,65);
                    case AXII -> debuff(player,victim,StatusEffects.WEAKNESS,65);
                    default -> { }
                }
                dust(state.world,victim.getPos().add(0,.8,0),sign.color,10);
            }
            case CAT -> {
                if (state.charges >= tuning.maxCharges()) {
                    clear(player,state);
                    wave(player,victim,tuning.radius(),3,0,0xcac5de);
                } else {
                    gain(state,tuning);
                    syncCat(player,state);
                    state.world.spawnParticles(ParticleTypes.SWEEP_ATTACK,victim.getX(),victim.getBodyY(.58),
                            victim.getZ(),state.charges,.18,.16,.18,0);
                }
            }
            case BEAR -> {
                if (state.quenEnergy <= 0) return;
                float energy = state.quenEnergy;
                clear(player,state);
                push(player,victim,.65);
                wave(player,victim,tuning.radius(),energy*.55f,.5,SignType.QUEN.color);
            }
            case GRIFFIN -> gain(state,tuning);
            case VIPER -> { if (victim.isAlive()) SchoolVenom.applyFromSword(player,victim,tuning.gain()); }
            case MANTICORE -> {
                if (strike.flat > 0 || strike.oilBonus > 0) dust(state.world,victim.getPos().add(0,.65,0),0xcda16c,5);
                var elixir = hunterElixir(player,victim);
                if (elixir == null || state.alchemyReady > now) return;
                state.alchemyReady = now+60;
                switch (elixir) {
                    case RELICT -> push(player,victim,.24);
                    case NECROPHAGE -> player.heal(1);
                    case SPECTER -> { if (victim.isAlive()) debuff(player,victim,StatusEffects.SLOWNESS,30); }
                    case CURSED -> { if (victim.isAlive()) debuff(player,victim,StatusEffects.WEAKNESS,30); }
                    case VAMPIRE -> {
                        if (victim instanceof com.witchersbestiary.entity.monster.HigherVampireEntity vampire)
                            vampire.suppressRegeneration(30);
                        else if (victim.isAlive()) debuff(player,victim,StatusEffects.WEAKNESS,20);
                    }
                    default -> { }
                }
            }
        }
    }

    private static void gain(State state,Tuning tuning) {
        state.charges = Math.min(tuning.maxCharges(),state.charges+tuning.gain());
        state.expires = state.world.getTime()+tuning.duration();
    }

    public static void damaged(LivingEntity victim, float actual) {
        if (actual < 3 || !(victim instanceof ServerPlayerEntity player)) return;
        var state = STATES.get(player);
        if (state != null && state.school == SchoolArmor.School.CAT) clear(player,state);
    }

    public static void quenAbsorbed(ServerPlayerEntity player, float amount) {
        if (amount <= 0) return;
        var state = held(player);
        if (state == null || state.school != SchoolArmor.School.BEAR) return;
        var tuning = tuning(player,state.school);
        state.quenEnergy = Math.min(tuning.power(),state.quenEnergy+amount*tuning.effect());
        state.expires = state.world.getTime()+tuning.duration();
        rune(state,SignType.QUEN.ordinal()+1);
    }

    public static float signCast(ServerPlayerEntity player, SignType sign) {
        var state = held(player);
        if (state == null) return 1;
        if (state.school == SchoolArmor.School.WOLF) {
            state.resonantSign = sign;
            state.expires = state.world.getTime()+tuning(player,state.school).duration();
            rune(state,sign.ordinal()+1);
        }
        if (state.school != SchoolArmor.School.GRIFFIN || state.charges == 0) return 1;
        float bonus = state.charges*tuning(player,state.school).power();
        clear(player,state);
        return 1+bonus;
    }

    private static com.witchersbestiary.combat.MonsterCategory hunterElixir(ServerPlayerEntity player,LivingEntity target) {
        if (!(target instanceof CategorizedMonster monster)) return null;
        var category = monster.getMonsterCategory();
        var effect = switch(category) {
            case RELICT -> ModEffects.RELICT_HUNTER;
            case NECROPHAGE -> ModEffects.NECROPHAGE_HUNTER;
            case SPECTER -> ModEffects.SPECTER_HUNTER;
            case CURSED -> ModEffects.CURSED_HUNTER;
            case VAMPIRE -> ModEffects.VAMPIRE_HUNTER;
            default -> null;
        };
        return effect != null && player.hasStatusEffect(effect) ? category : null;
    }

    public static void bombHit(ServerPlayerEntity owner, LivingEntity target) {
        long now = owner.getWorld().getTime();
        var marks = BOMBS.computeIfAbsent(target, unseen -> new HashMap<>());
        marks.values().removeIf(until -> until <= now);
        marks.put(owner.getUuid(),now+tuning(owner,SchoolArmor.School.MANTICORE).duration());
    }

    public static boolean boss(LivingEntity target) {
        return target.getType().isIn(SignManager.CONTROL_IMMUNE) || target.getMaxHealth() >= 150
                || com.witchersbestiary.contracts.procedural.ProceduralHunts.combat(target) != null;
    }

    static DamageSource source(ServerWorld world,ServerPlayerEntity player) {
        return new DamageSource(world.getRegistryManager().get(RegistryKeys.DAMAGE_TYPE).entryOf(SECONDARY),player);
    }

    private static void wave(ServerPlayerEntity player, LivingEntity primary, float radius, float amount, double force, int color) {
        var world = player.getServerWorld();
        var center = primary.getPos();
        for (int i=0;i<16;i++) {
            double angle = i*Math.PI/8;
            dust(world,center.add(Math.cos(angle)*radius,.25,Math.sin(angle)*radius),color,1);
        }
        var source = source(world,player);
        for (var target : world.getEntitiesByClass(LivingEntity.class,primary.getBoundingBox().expand(radius),
                e -> e != primary && !(e instanceof net.minecraft.entity.player.PlayerEntity) && SignManager.enemy(player,e)
                     && e.squaredDistanceTo(center) <= radius*radius && primary.canSee(e)).stream().limit(5).toList()) {
            if (target.damage(source,amount) && force > 0) push(player,target,force);
        }
    }

    private static void push(ServerPlayerEntity player, LivingEntity target, double force) {
        if (!target.isAlive()) return;
        target.takeKnockback(force*(boss(target)?.3:1),player.getX()-target.getX(),player.getZ()-target.getZ());
        target.velocityModified = true;
    }

    private static void debuff(ServerPlayerEntity player, LivingEntity target,
            net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> effect, int ticks) {
        if (!target.getType().isIn(SignManager.CONTROL_IMMUNE))
            target.addStatusEffect(new StatusEffectInstance(effect,boss(target)?ticks/2:ticks,0),player);
    }

    private static void rune(State state,int glow) {
        if (state.weapon != null) SchoolBlades.setGlow(state.weapon,glow);
    }

    static void dust(ServerWorld world, Vec3d pos, int color, int count) {
        var rgb = new org.joml.Vector3f(((color>>16)&255)/255f,((color>>8)&255)/255f,(color&255)/255f);
        world.spawnParticles(new DustParticleEffect(rgb,.78f),pos.x,pos.y,pos.z,count,.16,.14,.16,.01);
    }
}
