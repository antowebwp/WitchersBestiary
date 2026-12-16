package com.witchersbestiary.equipment.armory;

import com.witchersbestiary.combat.StageCombatBalance;
import net.minecraft.item.Item;
import net.minecraft.registry.*;
import net.minecraft.util.Identifier;
import java.util.*;

public final class SchoolBlades {
    private static final Map<Item,SchoolArmor.School> BLADES=new IdentityHashMap<>();

    static void register(List<Item> items){
        for(var school:SchoolArmor.School.values()){
            double speed=switch(school){
                case CAT -> 1.85;
                case BEAR -> 1.45;
                case VIPER -> 1.8;
                case WOLF -> 1.7;
                case GRIFFIN -> 1.65;
                case MANTICORE -> 1.6;
            };
            for(boolean silver:new boolean[]{false,true}){
                String path=school.name().toLowerCase(Locale.ROOT)+(silver?"_silver_sword":"_steel_sword");
                var blade=new WitcherSwordItem(silver?WitcherSwordItem.Kind.SILVER:WitcherSwordItem.Kind.STEEL,
                    silver?StageCombatBalance.Sword.SILVER:StageCombatBalance.Sword.STEEL,
                    speed-(silver?.1:0),silver?850:950);
                Registry.register(Registries.ITEM,Identifier.of("witchersbestiary",path),blade);
                BLADES.put(blade,school);
                items.add(blade);
            }
        }
    }

    static SchoolArmor.School of(Item item){return BLADES.get(item);}

    public static final Identifier GLOW_ID = Identifier.of("witchersbestiary:signature_glow");
    private static final net.minecraft.component.ComponentType<Integer> GLOW = Registry.register(
            Registries.DATA_COMPONENT_TYPE,GLOW_ID,
            net.minecraft.component.ComponentType.<Integer>builder()
                .packetCodec(net.minecraft.network.codec.PacketCodecs.VAR_INT).build());

    public static int glow(net.minecraft.item.ItemStack stack) { return stack.getOrDefault(GLOW,0); }

    static void setGlow(net.minecraft.item.ItemStack stack,int glow) {
        if (glow == glow(stack)) return;
        if (glow == 0) stack.remove(GLOW);
        else stack.set(GLOW,glow);
    }

    public static java.util.Set<Item> items() { return java.util.Set.copyOf(BLADES.keySet()); }
}
