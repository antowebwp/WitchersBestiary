package com.witchersbestiary.combat;

import com.mojang.serialization.MapCodec;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import com.witchersbestiary.contracts.procedural.ProceduralProfile;
import com.witchersbestiary.entity.monster.GriffinEntity;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.registry.ModLoot;
import java.util.Set;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.loot.condition.LootCondition;
import net.minecraft.loot.condition.LootConditionType;
import net.minecraft.loot.context.LootContext;
import net.minecraft.loot.context.LootContextParameter;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.registry.tag.DamageTypeTags;

public record GriffinTrophyCondition() implements LootCondition {
    public static final MapCodec<GriffinTrophyCondition> CODEC = MapCodec.unit(new GriffinTrophyCondition());

    private static final PlayerOrTamedKillCondition DIRECT_KILL = new PlayerOrTamedKillCondition();

    @Override public LootConditionType getType() {
        return ModLoot.GRIFFIN_TROPHY;
    }

    @Override public Set<LootContextParameter<?>> getRequiredParameters() {
        return Set.of(LootContextParameters.THIS_ENTITY, LootContextParameters.DAMAGE_SOURCE,
                LootContextParameters.ATTACKING_ENTITY, LootContextParameters.LAST_DAMAGE_PLAYER);
    }

    @Override public boolean test(LootContext context) {
        if (!(context.get(LootContextParameters.THIS_ENTITY) instanceof GriffinEntity griffin)) return false;
        var source = context.get(LootContextParameters.DAMAGE_SOURCE);
        boolean credited = DIRECT_KILL.test(context);
        if (!credited && source != null && source.getAttacker() == null
                && context.hasParameter(LootContextParameters.LAST_DAMAGE_PLAYER)) {
            credited = source.isIn(DamageTypeTags.IS_FIRE)
                    || (source.isOf(DamageTypes.GENERIC) && griffin.hasStatusEffect(ModEffects.BLEEDING));
        }
        if (!credited) return false;
        if (ProceduralHunts.binding(griffin) == null) return context.getRandom().nextFloat() < .15f;
        var combat = ProceduralHunts.combat(griffin);
        return (combat != null && combat.profile.tier() == ProceduralProfile.Tier.LEGENDARY)
                || context.getRandom().nextFloat() < .25f;
    }
}
