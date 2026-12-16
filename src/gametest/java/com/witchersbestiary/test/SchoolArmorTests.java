package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.equipment.armory.SchoolArmor;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.test.*;
import net.minecraft.util.Identifier;

public final class SchoolArmorTests implements FabricGameTest {
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
    public void recipesAndSetEffects(TestContext c) {
        var world=c.getWorld();
        var player=c.createMockCreativeServerPlayerInWorld();
        var fiend=ModEntities.FIEND.create(world);
        for(var school:SchoolArmor.School.values()){
            String name=school.name().toLowerCase(java.util.Locale.ROOT);
            for(String tier:new String[]{"","enhanced_","mastercrafted_"})
                for(String piece:new String[]{"helmet","chestplate","leggings","boots"}){
                    var id=Identifier.of("witchersbestiary",name+"_"+tier+piece);
                    c.assertTrue(Registries.ITEM.get(id) instanceof SchoolArmor && world.getRecipeManager().get(id).isPresent(),
                        "Armor and survival recipe registered: "+id);
                }
            for(String tier:new String[]{"enhanced","mastercrafted"}){
                String template=name+"_"+tier+"_template";
                var templateId=Identifier.of("witchersbestiary",template);
                c.assertTrue(Registries.ITEM.get(templateId)!=Items.AIR && world.getRecipeManager().get(templateId).isPresent(),
                    "Template and acquisition recipe "+template);
                var entry=world.getRecipeManager().get(Identifier.of("witchersbestiary",name+"_"+tier+"_helmet")).orElseThrow();
                var recipe=(net.minecraft.recipe.SmithingTransformRecipe)entry.value();
                String materialId=tier.equals("enhanced")?switch(school){
                    case WOLF -> "drowner_claw";
                    case CAT,VIPER -> "venom_gland";
                    case BEAR -> "gravebound_steel_fragment";
                    case GRIFFIN,MANTICORE -> "drowner_essence";
                }:switch(school){
                    case WOLF,BEAR -> "fiend_horn";
                    case CAT,GRIFFIN,MANTICORE -> "fiend_eye";
                    case VIPER -> "gravebound_steel_fragment";
                };
                var material=Registries.ITEM.get(Identifier.of("witchersbestiary",materialId));
                var helm=Registries.ITEM.get(Identifier.of("witchersbestiary",name+
                    (tier.equals("enhanced")?"_helmet":"_enhanced_helmet"))).getDefaultStack();
                var custom=net.minecraft.text.Text.literal("Named hunter helm");
                helm.set(net.minecraft.component.DataComponentTypes.CUSTOM_NAME,custom);
                var protection=world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.ENCHANTMENT)
                    .entryOf(net.minecraft.enchantment.Enchantments.PROTECTION);
                helm.addEnchantment(protection,2);
                var input=new net.minecraft.recipe.input.SmithingRecipeInput(Registries.ITEM.get(templateId).getDefaultStack(),
                    helm,material.getDefaultStack());
                c.assertTrue(recipe.matches(input,world),"School template matches "+template);
                var upgraded=recipe.craft(input,world.getRegistryManager());
                c.assertTrue(custom.equals(upgraded.get(net.minecraft.component.DataComponentTypes.CUSTOM_NAME)),
                    "Smithing keeps custom name "+template);
                c.assertTrue(net.minecraft.enchantment.EnchantmentHelper.getLevel(protection,upgraded)==2,
                    "Smithing keeps enchantment "+template);
            }
            for(String metal:new String[]{"steel","silver"}){
                var blade=Identifier.of("witchersbestiary",name+"_"+metal+"_sword");
                c.assertTrue(Registries.ITEM.get(blade) instanceof net.minecraft.item.SwordItem
                    && world.getRecipeManager().get(blade).isPresent(),"Blade and recipe "+blade);
            }
            equip(player,name);
            c.assertTrue(SchoolArmor.pieces(player,school)==4,"Full school recognized");
            player.equipStack(EquipmentSlot.MAINHAND,Items.IRON_SWORD.getDefaultStack());
            float sword=SchoolArmor.damage(fiend,world.getDamageSources().playerAttack(player),10);
            float expected=switch(school){case GRIFFIN->10;case BEAR->10.5f;case CAT->12;case WOLF->11;case VIPER->11.2f;case MANTICORE->10.6f;};
            c.assertTrue(Math.abs(sword-expected)<.001,"Expected sword modifier");
            if(school==SchoolArmor.School.GRIFFIN){
                c.assertTrue(SchoolArmor.signDamage(player)==1.25f&&SchoolArmor.signRange(player)==1.15f,"Sign power and range");
                for(int i=0;i<3;i++)c.assertTrue(SchoolArmor.signCombo(player)==1,"First three casts charge combo");
                c.assertTrue(SchoolArmor.signCombo(player)==1.2f&&SchoolArmor.signCombo(player)==1,"Combo consumes charge once");
            }
            if(school==SchoolArmor.School.BEAR){
                float incoming=SchoolArmor.damage(player,world.getDamageSources().mobAttack(fiend),10);
                float next=SchoolArmor.damage(player,world.getDamageSources().mobAttack(fiend),10);
                c.assertTrue(Math.abs(incoming-7)<.001&&Math.abs(next-4.55f)<.001,"Bear defense and follow-up absorption");
            }
            if(school==SchoolArmor.School.GRIFFIN){
                player.equipStack(EquipmentSlot.HEAD,Registries.ITEM.get(Identifier.of("witchersbestiary:griffin_mastercrafted_helmet")).getDefaultStack());
                player.equipStack(EquipmentSlot.CHEST,Registries.ITEM.get(Identifier.of("witchersbestiary:griffin_mastercrafted_chestplate")).getDefaultStack());
                c.assertTrue(Math.abs(SchoolArmor.signDamage(player)-1.35f)<.001f,"Mixed armor grants 35 percent");
                player.equipStack(EquipmentSlot.LEGS,Registries.ITEM.get(Identifier.of("witchersbestiary:griffin_mastercrafted_leggings")).getDefaultStack());
                player.equipStack(EquipmentSlot.FEET,Registries.ITEM.get(Identifier.of("witchersbestiary:griffin_mastercrafted_boots")).getDefaultStack());
                c.assertTrue(Math.abs(SchoolArmor.signDamage(player)-1.45f)<.001f,"Mastercrafted armor grants 45 percent");
            }
            player.equipStack(EquipmentSlot.HEAD,Items.IRON_HELMET.getDefaultStack());
            c.assertTrue(SchoolArmor.pieces(player,school)==3&&SchoolArmor.fraction(player,school)==.7f,
                "Equipment swap recomputes partial bonus");
        }
        c.assertTrue(SchoolArmor.damage(player,world.getDamageSources().outOfWorld(),10)==10,"Void cannot be dodged");
        equip(player,"bear");
        player.equipStack(EquipmentSlot.MAINHAND,com.witchersbestiary.registry.ModItems.IRIS.getDefaultStack());
        c.assertTrue(Math.abs(SchoolArmor.quenCapacity(player,12)-14.4f)<.001f,"Bear 4 with Iris");
        player.equipStack(EquipmentSlot.HEAD,Items.IRON_HELMET.getDefaultStack());
        player.equipStack(EquipmentSlot.CHEST,Items.IRON_CHESTPLATE.getDefaultStack());
        c.assertTrue(Math.abs(SchoolArmor.quenCapacity(player,12)-12.96f)<.001f,"Bear 2 after swap");
        fiend.discard();player.discard();c.complete();
    }

    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
    public void mastercraftedEffects(TestContext c){
        var player=c.createMockCreativeServerPlayerInWorld();
        var target=ModEntities.FIEND.create(c.getWorld());
        var sword=Items.IRON_SWORD.getDefaultStack();
        player.equipStack(EquipmentSlot.MAINHAND,sword);
        var hit=c.getWorld().getDamageSources().playerAttack(player);
        equip(player,"wolf_mastercrafted");
        SchoolArmor.onCast(player);
        float empowered=SchoolArmor.damage(target,hit,10);
        c.assertTrue(Math.abs(empowered-SchoolArmor.damage(target,hit,10)-3.5)<.001,
            "Wolf consumes one sword follow-through");
        equip(player,"griffin_mastercrafted");
        for(int i=0;i<3;i++)c.assertTrue(SchoolArmor.signCombo(player)==1,"No early Griffin bonus");
        c.assertTrue(Math.abs(SchoolArmor.signCombo(player)-1.4)<.001,"Griffin fourth sign");
        equip(player,"bear_mastercrafted");
        com.witchersbestiary.equipment.armory.SchoolMastery.bearTrigger(player);
        c.assertTrue(com.witchersbestiary.equipment.armory.SchoolMastery.reduction(player)>.11f,"Bear protection");
        equip(player,"manticore_mastercrafted");
        c.assertTrue(com.witchersbestiary.equipment.armory.SchoolMastery.oilBonus(player)>.05f
            && com.witchersbestiary.equipment.armory.SchoolMastery.bombDamage(player)>.11f
            && SchoolArmor.elixirDuration(player,100)==150,"Manticore three alchemy bonuses");
        equip(player,"cat_mastercrafted");
        var speed=player.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MOVEMENT_SPEED);
        double initial=speed.getValue();
        for(int tick=1;tick<=3;tick++)c.runAtTick(tick,()->
            com.witchersbestiary.equipment.armory.SchoolMastery.afterDamage(target,hit,1,1));
        c.runAtTick(4,()->{
            com.witchersbestiary.equipment.armory.SchoolMastery.updateAttributes(player);
            c.assertTrue(speed.getValue()>initial,"Cat speed after three confirmations");
            equip(player,"viper_mastercrafted");
        });
        for(int tick=5;tick<=7;tick++)c.runAtTick(tick,()->
            com.witchersbestiary.equipment.armory.SchoolMastery.afterDamage(target,hit,1,1));
        c.runAtTick(8,()->{
            c.assertTrue(com.witchersbestiary.equipment.armory.SchoolVenom.active(target)
                    && !target.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.POISON),"Master armor uses the shared witcher venom");
            target.discard();player.discard();c.complete();
        });
    }

    private void equip(net.minecraft.server.network.ServerPlayerEntity player,String school){
        var slots=new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
        var names=new String[]{"helmet","chestplate","leggings","boots"};
        for(int i=0;i<slots.length;i++)player.equipStack(slots[i],
            Registries.ITEM.get(Identifier.of("witchersbestiary",school+"_"+names[i])).getDefaultStack());
    }
}
