package com.witchersbestiary.alchemy;

import java.util.List;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Rarity;

public final class DimeritiumMaterial extends Item {
    public DimeritiumMaterial() {
        super(new Settings().rarity(Rarity.UNCOMMON));
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable(getTranslationKey() + ".description").formatted(Formatting.GRAY));
    }
}
