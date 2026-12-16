package com.witchersbestiary.combat;

import com.mojang.serialization.MapCodec;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import com.witchersbestiary.contracts.procedural.ProceduralProfile;
import com.witchersbestiary.entity.monster.InfernalBasiliskEntity;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.registry.ModLoot;
import java.util.Set;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.loot.condition.LootCondition;
import net.minecraft.loot.condition.LootConditionType;
import net.minecraft.loot.context.LootContext;
import net.minecraft.loot.context.LootContextParameter;
import net.minecraft.loot.context.LootContextParameters;

public record InfernalBasiliskTrophyCondition() implements LootCondition {
    public static final MapCodec<InfernalBasiliskTrophyCondition> CODEC =
            MapCodec.unit(new InfernalBasiliskTrophyCondition());

    private static final PlayerOrTamedKillCondition DIRECT_KILL = new PlayerOrTamedKillCondition();

    @Override
    public LootConditionType getType() {
        return ModLoot.INFERNAL_BASILISK_TROPHY;
    }

    @Override
    public Set<LootContextParameter<?>> getRequiredParameters() {
        return Set.of(LootContextParameters.THIS_ENTITY, LootContextParameters.DAMAGE_SOURCE,
                LootContextParameters.ATTACKING_ENTITY, LootContextParameters.LAST_DAMAGE_PLAYER);
    }

    @Override
    public boolean test(LootContext context) {
        if (!(context.get(LootContextParameters.THIS_ENTITY) instanceof InfernalBasiliskEntity basilisk)
                || basilisk.isTamed()) return false;

        var source = context.get(LootContextParameters.DAMAGE_SOURCE);
        boolean creditedBleeding = source != null && source.getAttacker() == null
                && source.isOf(DamageTypes.GENERIC) && basilisk.hasStatusEffect(ModEffects.BLEEDING)
                && context.hasParameter(LootContextParameters.LAST_DAMAGE_PLAYER);
        if (!DIRECT_KILL.test(context) && !creditedBleeding) return false;

        if (ProceduralHunts.binding(basilisk) == null) return context.getRandom().nextFloat() < .15f;

        var combat = ProceduralHunts.combat(basilisk);
        return (combat != null && combat.profile.tier() == ProceduralProfile.Tier.LEGENDARY)
                || context.getRandom().nextFloat() < .25f;
    }
}
