package com.witchersbestiary.combat;

import com.witchersbestiary.config.ModConfig;
import com.witchersbestiary.entity.monster.*;
import com.witchersbestiary.fist.RockTrollEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Tameable;
import net.minecraft.entity.attribute.*;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

/** Per-instance persistent modifier; no entity scans, global attributes or damage recursion. */
public final class ProgressiveDifficulty {
    public static final Identifier HEALTH=Identifier.of("witchersbestiary","progressive_health");
    private ProgressiveDifficulty(){}
    public static void initialize(){
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((e,w)->{
            if (!(e instanceof LivingEntity living) || !supports(living)) return;
            if (e instanceof ProgressiveEntityAccess saved && !saved.witcher$progressiveHasHealth()) {
                saved.witcher$progressiveMarkLoaded();
                freshSpawn(living);
            } else {
                refresh(living);
            }
        });
    }
    private static boolean supports(LivingEntity e){
        return e instanceof CategorizedMonster || e instanceof RockTrollEntity;
    }
    public static boolean eligible(LivingEntity e){
        if(!supports(e)||!Registries.ENTITY_TYPE.getId(e.getType()).getNamespace().equals("witchersbestiary"))return false;
        if(!(e instanceof net.minecraft.entity.mob.HostileEntity) && !(e instanceof InfernalBasiliskEntity) && !(e instanceof RockTrollEntity))return false;
        if(e instanceof TameableEntity pet && pet.isTamed())return false;
        if(e instanceof Tameable pet && pet.getOwnerUuid()!=null)return false;
        if(e instanceof WerewolfEntity w && w.isHumanForm())return false;
        if(e instanceof FogletEntity f && f.isIllusion())return false;
        if(e instanceof NoonwraithEntity w && w.isIllusion() || e instanceof WraithEntity wraith && wraith.isSummoned())return false;
        return !ModConfig.progressive().excluded().contains(Registries.ENTITY_TYPE.getId(e.getType()).toString());
    }
    // Persisted game time is shared across dimensions and unaffected by /time or sleep.
    private static long worldPhase(ServerWorld world) {
        return ModConfig.progressive().steps(world.getServer().getOverworld().getTime() / 24000L);
    }
    public static long steps(LivingEntity e){
        if(!(e.getWorld() instanceof ServerWorld w)||!eligible(e)||!ModConfig.progressive().enabled())return 0;
        long current=worldPhase(w);
        if(com.witchersbestiary.contracts.procedural.ProceduralHunts.binding(e)!=null&&e instanceof ProgressiveEntityAccess saved){
            if(saved.witcher$progressivePhase()<0)saved.witcher$progressivePhase(current);
            return saved.witcher$progressivePhase();
        }
        return current;
    }
    public static double scaledHealth(LivingEntity e,double base){return ModConfig.progressive().health(base,steps(e),ModConfig.progressive().elites().contains(Registries.ENTITY_TYPE.getId(e.getType()).toString()));}
    public static String describe(LivingEntity e){var contract=com.witchersbestiary.contracts.procedural.ProceduralHunts.combat(e);var health=e.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);return Registries.ENTITY_TYPE.getId(e.getType())+" source="+(com.witchersbestiary.contracts.procedural.ProceduralHunts.binding(e)==null?"natural":"contract")+" phase="+steps(e)+" rarity="+(contract==null?"none/legendary":contract.profile.tier())+" maxHealth="+e.getMaxHealth()+" effectiveAttack="+((e.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE)==null?0:e.getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE))*ModConfig.progressive().damage(steps(e)))+" modifiers="+(health==null?"none":health.getModifiers());}
    public static void tick(LivingEntity e){
        if(!e.getWorld().isClient && supports(e) && (e.age+e.getId())%20==0)refresh(e);
    }
    public static void refresh(LivingEntity e){refresh(e,steps(e));}
    /** Explicit phase also permits deterministic tests without changing shared world clocks. */
    public static void refresh(LivingEntity e,long phase){
        if(e.getWorld().isClient || !supports(e))return;
        // The dormant werewolf keeps the same health pool across forms and chunk reloads.
        if(e instanceof WerewolfEntity wolf && wolf.isHumanForm())return;
        var attribute=e.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);if(attribute==null)return;
        // The bat's 8HP decoy pool is intentionally fixed; its beast pool retains progression.
        boolean active=ModConfig.progressive().enabled()&&eligible(e)&&!(e instanceof KatakanEntity k&&k.isBatForm());
        double base=attribute.getBaseValue();
        boolean elite=ModConfig.progressive().elites().contains(Registries.ENTITY_TYPE.getId(e.getType()).toString());
        double bonus=active?ModConfig.progressive().health(base,phase,elite)-base:0;
        var old=attribute.getModifier(HEALTH);
        boolean needsModifier=bonus>0 || active&&base>1024;
        if(old!=null && needsModifier && Double.compare(old.value(),bonus)==0)return;
        if(old==null && !needsModifier)return;
        float previousMax=e.getMaxHealth();
        float hp=e.getHealth();
        if(old!=null)attribute.removeModifier(HEALTH);
        if(needsModifier)attribute.addPersistentModifier(new EntityAttributeModifier(HEALTH,bonus,EntityAttributeModifier.Operation.ADD_VALUE));
        // Preserve injuries across world age and configuration changes, including removal on taming.
        if(hp>0 && previousMax>0 && previousMax!=e.getMaxHealth())e.setHealth((hp/previousMax)*e.getMaxHealth());
    }
    /** Fill a new full-health pool after scaling, including spawns that bypass MobEntity.initialize. */
    public static void freshSpawn(LivingEntity e){
        if(!supports(e))return;
        if(e.getWorld() instanceof ServerWorld world&&com.witchersbestiary.contracts.procedural.ProceduralHunts.binding(e)!=null&&e instanceof ProgressiveEntityAccess saved&&saved.witcher$progressivePhase()<0)saved.witcher$progressivePhase(eligible(e)?worldPhase(world):0);
        boolean full=e.getHealth()>=e.getMaxHealth();refresh(e);if(full)e.setHealth(e.getMaxHealth());
    }
    public static float damage(DamageSource source,float amount){
        return source.getAttacker() instanceof LivingEntity attacker?(float)(amount*ModConfig.progressive().damage(steps(attacker))):amount;
    }
    /** Armor points only: toughness, enchantments, Resistance and downstream hooks remain intact. */
    public static float armor(DamageSource source,float armor){
        return source.getAttacker() instanceof LivingEntity attacker?(float)(armor*(1-ModConfig.progressive().bypass(steps(attacker)))):armor;
    }
}
