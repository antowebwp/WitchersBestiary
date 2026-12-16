package com.witchersbestiary.combat;

import com.mojang.serialization.MapCodec;
import com.witchersbestiary.contracts.procedural.ProceduralProfile;
import com.witchersbestiary.entity.monster.DrownerEntity;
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

public record DrownerTrophyCondition() implements LootCondition {
    public static final MapCodec<DrownerTrophyCondition> CODEC = MapCodec.unit(new DrownerTrophyCondition());
    private static final PlayerOrTamedKillCondition DIRECT_KILL = new PlayerOrTamedKillCondition();

    @Override public LootConditionType getType() {
        return ModLoot.DROWNER_TROPHY;
    }

    @Override public Set<LootContextParameter<?>> getRequiredParameters() {
        return Set.of(LootContextParameters.THIS_ENTITY, LootContextParameters.DAMAGE_SOURCE,
                LootContextParameters.ATTACKING_ENTITY, LootContextParameters.LAST_DAMAGE_PLAYER);
    }

    @Override public boolean test(LootContext context) {
        if (!(context.get(LootContextParameters.THIS_ENTITY) instanceof DrownerEntity drowner)) return false;
        var source = context.get(LootContextParameters.DAMAGE_SOURCE);
        boolean creditedLingering = source != null && source.getAttacker() == null
                && context.hasParameter(LootContextParameters.LAST_DAMAGE_PLAYER)
                && (source.isIn(DamageTypeTags.IS_FIRE)
                    || source.isOf(DamageTypes.GENERIC) && drowner.hasStatusEffect(ModEffects.BLEEDING));
        if (!DIRECT_KILL.test(context) && !creditedLingering) return false;

        if (drowner.huntContract == null || drowner.huntParent != null)
            return context.getRandom().nextFloat() < .15f;
        // The legacy binding belongs to the fixed legendary Swamp Lord. Modern hunts carry a tier.
        return drowner.procedural == null || drowner.procedural.profile.tier() == ProceduralProfile.Tier.LEGENDARY
                || context.getRandom().nextFloat() < .25f;
    }
}
