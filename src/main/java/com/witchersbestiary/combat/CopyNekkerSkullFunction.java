package com.witchersbestiary.combat;

import com.mojang.serialization.MapCodec;
import com.witchersbestiary.block.NekkerTrophyBlock;
import com.witchersbestiary.entity.monster.NekkerEntity;
import com.witchersbestiary.registry.ModLoot;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContext;
import net.minecraft.loot.context.LootContextParameter;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.loot.function.LootFunction;
import net.minecraft.loot.function.LootFunctionType;

import java.util.Set;

public record CopyNekkerSkullFunction() implements LootFunction {
    public static final MapCodec<CopyNekkerSkullFunction> CODEC = MapCodec.unit(new CopyNekkerSkullFunction());

    @Override public LootFunctionType<CopyNekkerSkullFunction> getType() { return ModLoot.COPY_NEKKER_SKULL; }
    @Override public Set<LootContextParameter<?>> getRequiredParameters() { return Set.of(LootContextParameters.THIS_ENTITY); }

    @Override public ItemStack apply(ItemStack stack, LootContext context) {
        if (context.get(LootContextParameters.THIS_ENTITY) instanceof NekkerEntity nekker)
            return NekkerTrophyBlock.withHead(stack, nekker.headVariant());
        return stack;
    }
}
