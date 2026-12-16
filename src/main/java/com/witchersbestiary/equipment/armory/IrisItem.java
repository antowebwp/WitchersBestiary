package com.witchersbestiary.equipment.armory;

import com.witchersbestiary.registry.ModDataComponents;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.item.ToolMaterials;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Rarity;

public final class IrisItem extends SwordItem {
    public static final int FULL = 4;

    public IrisItem() {
        super(ToolMaterials.NETHERITE, new Settings().rarity(Rarity.EPIC).maxDamage(1250)
                .attributeModifiers(SwordItem.createAttributeModifiers(ToolMaterials.NETHERITE, 7, -2.35f)));
    }

    public static int charge(ItemStack stack) {
        return Math.clamp(stack.getOrDefault(ModDataComponents.IRIS_CHARGE, 0), 0, FULL);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        super.appendTooltip(stack, context, tooltip, type);
        tooltip.add(Text.translatable("ability.witchersbestiary.iris.charge", charge(stack) * 25)
                .formatted(charge(stack) == FULL ? Formatting.RED : Formatting.GRAY));
        tooltip.add(Text.translatable("tooltip.witchersbestiary.iris",
                Text.keybind("key.witchersbestiary.legendary_ability")).formatted(Formatting.DARK_RED));
    }
}
