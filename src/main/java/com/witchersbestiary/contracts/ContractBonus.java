package com.witchersbestiary.contracts;

import com.witchersbestiary.contracts.procedural.LegendaryHunts;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import com.witchersbestiary.contracts.procedural.ProceduralProfile.Tier;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;

public final class ContractBonus {
    private static final List<RegistryKey<Enchantment>> BOOKS = List.of(
            Enchantments.PROTECTION, Enchantments.SHARPNESS, Enchantments.EFFICIENCY,
            Enchantments.UNBREAKING, Enchantments.FORTUNE, Enchantments.LOOTING, Enchantments.POWER,
            Enchantments.FEATHER_FALLING, Enchantments.RESPIRATION);

    private ContractBonus() {}

    public static NbtCompound roll(ContractDefinition definition, long seed, RegistryWrapper.WrapperLookup registries) {
        if (definition == null || !LegendaryHunts.onLegendsTab(definition.id()) && !ProceduralHunts.regular(definition.id())) return null;
        Tier tier = LegendaryHunts.onLegendsTab(definition.id()) ? Tier.LEGENDARY : ProceduralHunts.profile(definition, seed).tier();
        var random = new Random(seed ^ 0x5c925a319dcf7a4dL);
        int roll = random.nextInt(100);
        ItemStack primary = switch (tier) {
            case COMMON -> switch (roll / 20) {
                case 0 -> stack(Items.IRON_INGOT, random, 2, 4);
                case 1 -> stack(Items.GOLD_INGOT, random, 1, 2);
                case 2 -> stack(Items.ARROW, random, 8, 14);
                case 3 -> stack(Items.EMERALD, random, 1, 2);
                default -> stack(Items.COOKED_BEEF, random, 3, 5);
            };
            case RARE -> roll < 5 ? new ItemStack(Items.DIAMOND)
                    : roll < 16 ? book(registries, random, tier)
                    : roll < 24 ? new ItemStack(Items.GOLDEN_APPLE)
                    : switch (roll % 5) {
                        case 0 -> stack(Items.GOLD_INGOT, random, 2, 4);
                        case 1 -> stack(Items.REDSTONE, random, 5, 10);
                        case 2 -> stack(Items.LAPIS_LAZULI, random, 4, 8);
                        case 3 -> new ItemStack(Items.NAME_TAG);
                        default -> stack(Items.EMERALD, random, 2, 4);
                    };
            case EPIC -> roll < 19 ? new ItemStack(Items.DIAMOND)
                    : roll < 43 ? book(registries, random, tier)
                    : switch (roll % 5) {
                        case 0 -> stack(Items.BLAZE_ROD, random, 2, 4);
                        case 1 -> stack(Items.GOLD_INGOT, random, 4, 6);
                        case 2 -> new ItemStack(Items.SADDLE);
                        case 3 -> new ItemStack(Items.GOLDEN_APPLE);
                        default -> stack(Items.ENDER_PEARL, random, 3, 5);
                    };
            case LEGENDARY -> roll < 1 ? new ItemStack(Items.ENCHANTED_GOLDEN_APPLE)
                    : roll < 38 ? book(registries, random, tier)
                    : roll < 59 ? stack(Items.DIAMOND, random, 1, 3)
                    : switch (roll % 4) {
                        case 0 -> stack(Items.ENDER_PEARL, random, 4, 7);
                        case 1 -> stack(Items.GOLDEN_APPLE, random, 1, 2);
                        case 2 -> stack(Items.EXPERIENCE_BOTTLE, random, 4, 7);
                        default -> new ItemStack(Items.NAME_TAG);
                    };
        };
        int bundleChance = switch (tier) {
            case COMMON -> 45;
            case RARE, EPIC -> 48;
            case LEGENDARY -> 55;
        };
        if (random.nextInt(100) >= bundleChance) return (NbtCompound) primary.encode(registries);
        var secondary = supplement(primary, random, tier, registries);
        var items = new NbtList();
        items.add(primary.encode(registries));
        items.add(secondary.encode(registries));
        var bundle = new NbtCompound();
        bundle.put("Items", items);
        return bundle;
    }

    private static ItemStack supplement(ItemStack primary, Random random, Tier tier, RegistryWrapper.WrapperLookup registries) {
        if (tier == Tier.LEGENDARY && primary.isOf(Items.DIAMOND) && random.nextInt(12) == 0)
            return book(registries, random, tier);
        var supplies = List.of(Items.IRON_INGOT, Items.ARROW, Items.COOKED_BEEF, Items.EMERALD, Items.BREAD)
                .stream().filter(item -> !primary.isOf(item)).toList();
        var item = supplies.get(random.nextInt(supplies.size()));
        int count = item == Items.ARROW ? 6 : item == Items.EMERALD ? 1 : 2;
        return new ItemStack(item, count);
    }

    private static ItemStack stack(Item item, Random random, int min, int max) {
        return new ItemStack(item, random.nextInt(min, max + 1));
    }

    private static ItemStack book(RegistryWrapper.WrapperLookup registries, Random random, Tier tier) {
        boolean mending = tier == Tier.LEGENDARY && random.nextInt(32) == 0;
        var key = mending ? Enchantments.MENDING : BOOKS.get(random.nextInt(BOOKS.size()));
        var entry = registries.getWrapperOrThrow(RegistryKeys.ENCHANTMENT).getOrThrow(key);
        int level = switch (tier) {
            case LEGENDARY -> 3 + random.nextInt(2);
            case EPIC -> 2 + random.nextInt(2);
            default -> 1 + random.nextInt(2);
        };
        var enchantments = new ItemEnchantmentsComponent.Builder(ItemEnchantmentsComponent.DEFAULT);
        enchantments.add(entry, Math.clamp(level, entry.value().getMinLevel(), entry.value().getMaxLevel()));
        var stack = new ItemStack(Items.ENCHANTED_BOOK);
        stack.set(DataComponentTypes.STORED_ENCHANTMENTS, enchantments.build());
        return stack;
    }

    public static List<ItemStack> decodeAll(NbtCompound bonus, RegistryWrapper.WrapperLookup registries) {
        if (bonus == null) return List.of();
        if (!bonus.contains("Items")) return List.of(readStack(bonus, registries));
        var items = bonus.getList("Items", NbtElement.COMPOUND_TYPE);
        if (items.size() != 2) throw new IllegalStateException("reward_unavailable");
        var result = new ArrayList<ItemStack>(items.size());
        for (int i = 0; i < items.size(); i++) result.add(readStack(items.getCompound(i), registries));
        return List.copyOf(result);
    }

    public static ItemStack decode(NbtCompound bonus, RegistryWrapper.WrapperLookup registries) {
        var items = decodeAll(bonus, registries);
        return items.isEmpty() ? ItemStack.EMPTY : items.getFirst();
    }

    private static ItemStack readStack(NbtCompound stack, RegistryWrapper.WrapperLookup registries) {
        return ItemStack.fromNbt(registries, stack).filter(item -> !item.isEmpty())
                .orElseThrow(() -> new IllegalStateException("reward_unavailable"));
    }
}
