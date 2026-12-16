package com.witchersbestiary.combat;

import com.mojang.serialization.MapCodec;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import com.witchersbestiary.contracts.procedural.ProceduralProfile;
import com.witchersbestiary.entity.monster.NekkerEntity;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.registry.ModLoot;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.loot.condition.LootCondition;
import net.minecraft.loot.condition.LootConditionType;
import net.minecraft.loot.context.LootContext;
import net.minecraft.loot.context.LootContextParameter;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.registry.tag.DamageTypeTags;

import java.util.Set;

public record NekkerTrophyCondition() implements LootCondition {
    public static final MapCodec<NekkerTrophyCondition> CODEC = MapCodec.unit(new NekkerTrophyCondition());
    private static final PlayerOrTamedKillCondition DIRECT_KILL = new PlayerOrTamedKillCondition();

    @Override public LootConditionType getType() { return ModLoot.NEKKER_TROPHY; }
    @Override public Set<LootContextParameter<?>> getRequiredParameters() {
        return Set.of(LootContextParameters.THIS_ENTITY, LootContextParameters.DAMAGE_SOURCE,
                LootContextParameters.ATTACKING_ENTITY, LootContextParameters.LAST_DAMAGE_PLAYER);
    }

    @Override public boolean test(LootContext context) {
        if (!(context.get(LootContextParameters.THIS_ENTITY) instanceof NekkerEntity nekker)) return false;
        var damage = context.get(LootContextParameters.DAMAGE_SOURCE);
        boolean lingering = damage != null && damage.getAttacker() == null
                && context.hasParameter(LootContextParameters.LAST_DAMAGE_PLAYER)
                && (damage.isIn(DamageTypeTags.IS_FIRE)
                    || damage.isOf(DamageTypes.GENERIC) && nekker.hasStatusEffect(ModEffects.BLEEDING));
        if (!DIRECT_KILL.test(context) && !lingering) return false;
        if (ProceduralHunts.binding(nekker) == null) return context.getRandom().nextFloat() < .15f;
        var combat = ProceduralHunts.combat(nekker);
        return combat != null && combat.profile.tier() == ProceduralProfile.Tier.LEGENDARY
                || context.getRandom().nextFloat() < .25f;
    }
}
