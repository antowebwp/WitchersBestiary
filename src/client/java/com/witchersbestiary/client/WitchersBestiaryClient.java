package com.witchersbestiary.client;

import com.witchersbestiary.entity.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.render.entity.WolfEntityRenderer;
import net.minecraft.client.render.entity.DrownedEntityRenderer;

public final class WitchersBestiaryClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        TargetStatusHud.register();
        com.witchersbestiary.client.quest.DialogueScreen.initialize();
        com.witchersbestiary.client.quest.VillageMarkerRenderer.initialize();
        com.witchersbestiary.client.quest.StoryNpcModel.initialize();
        com.witchersbestiary.client.notes.NoteScreen.initialize();
        com.witchersbestiary.client.merchant.MerchantClient.initialize();
        com.witchersbestiary.client.board.NoticeBoardClient.initialize();
        com.witchersbestiary.client.economy.WalletScreen.initialize();
        com.witchersbestiary.client.fist.FistClient.initialize();
        com.witchersbestiary.client.unicorn.UnicornRenderer.initialize();
        com.witchersbestiary.client.compat.SkillTreeKeyCompat.initialize();
        var glow = com.witchersbestiary.equipment.armory.SchoolBlades.GLOW_ID;
        for(var sword:com.witchersbestiary.equipment.armory.SchoolBlades.items())
            net.minecraft.client.item.ModelPredicateProviderRegistry.register(sword,glow,
                (stack,world,entity,seed) -> com.witchersbestiary.equipment.armory.SchoolBlades.glow(stack)/5f);
        net.minecraft.client.item.ModelPredicateProviderRegistry.register(
                com.witchersbestiary.registry.ModItems.NEKKER_HEAD,
                net.minecraft.util.Identifier.of("witchersbestiary", "nekker_skull"),
                (stack, world, entity, seed) -> com.witchersbestiary.block.NekkerTrophyBlock.skull(stack) / 4f);
        net.minecraft.client.item.ModelPredicateProviderRegistry.register(
                com.witchersbestiary.registry.ModItems.CRIMSON_PHYLACTERY,
                net.minecraft.util.Identifier.of("witchersbestiary", "sealed"),
                (stack, world, entity, seed) ->
                        com.witchersbestiary.contracts.hunt.VampireHunt.isSealed(stack) ? 1 : 0);
        net.minecraft.client.item.ModelPredicateProviderRegistry.register(
                com.witchersbestiary.registry.ModItems.IRIS, net.minecraft.util.Identifier.of("witchersbestiary", "iris_charge"),
                (stack, world, entity, seed) -> com.witchersbestiary.equipment.armory.IrisItem.charge(stack) / 4f);
        com.witchersbestiary.client.vfx.IrisFx.initialize();
        SchoolArmorTooltip.initialize();
        com.witchersbestiary.client.signs.SignsClient.initialize();
        com.witchersbestiary.client.LegendaryAbilityClient.initialize();
        com.witchersbestiary.client.tracking.WitcherSensesClient.initialize();
        com.witchersbestiary.client.config.ProgressiveConfigClient.initialize();
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(com.witchersbestiary.nekker.NekkerHandler.TYPE,NekkerScreen::new);
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(com.witchersbestiary.workshop.ModWorkshop.ALCHEMY_SCREEN,com.witchersbestiary.client.workshop.AlchemyScreen::new);
        net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin.register(context->context.addModels(com.witchersbestiary.workshop.ModWorkshop.id("block/witcher_chest_lid"),
                net.minecraft.util.Identifier.of("witchersbestiary", "item/unicorn_whistle_icon"),
                net.minecraft.util.Identifier.of("witchersbestiary", "item/noonwraith_head_icon")));
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(com.witchersbestiary.workshop.ModWorkshop.URN_SCREEN,com.witchersbestiary.client.workshop.WorkshopContainerScreen::new);
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(com.witchersbestiary.workshop.ModWorkshop.EQUIPMENT_SCREEN,com.witchersbestiary.client.workshop.WorkshopContainerScreen::new);
        net.minecraft.client.render.block.entity.BlockEntityRendererFactories.register(com.witchersbestiary.workshop.ModWorkshop.INVENTORY,com.witchersbestiary.client.workshop.WorkshopRenderer::new);
        net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(com.witchersbestiary.decor.ModRemains.MONSTER_ORGAN_JAR,net.minecraft.client.render.RenderLayer.getTranslucent());
        EntityRendererRegistry.register(ModEntities.GRAVE_HAG,GraveHagRenderer::new);
        EntityRendererRegistry.register(ModEntities.WATER_HAG,WaterHagRenderer::new);
        net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin.register(context ->
                context.addModels(java.util.stream.Stream.concat(
                        com.witchersbestiary.alchemy.WitcherBombItem.IDS.stream(),
                        java.util.stream.Stream.of("dimeritium_ingot", "dimeritium_dust"))
                        .map(id -> net.minecraft.util.Identifier.of("witchersbestiary", "item/arsenal_icons/" + id)).toList()));
        EntityRendererRegistry.register(ModEntities.WITCHER_BOMB, context -> new net.minecraft.client.render.entity.FlyingItemEntityRenderer<>(context,.8f,false));
        EntityRendererRegistry.register(ModEntities.MUD_CLOD,context->new net.minecraft.client.render.entity.FlyingItemEntityRenderer<>(context,.8f,false));
        EntityRendererRegistry.register(ModEntities.INFERNAL_BASILISK,InfernalBasiliskRenderer::new);
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((c,w)->{if(w!=null)com.witchersbestiary.alchemy.AlchemyTooltips.rebuild(w);});
        net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type,renderer,helper,context)->{if(renderer instanceof net.minecraft.client.render.entity.PlayerEntityRenderer player){helper.register(new RootFeatureRenderer(player));helper.register(new SchoolArmorDetails<>(player));}else if(renderer instanceof net.minecraft.client.render.entity.ArmorStandEntityRenderer stand){helper.register(new SchoolArmorDetails<>(stand));}});
        EntityRendererRegistry.register(ModEntities.LESHEN, LeshenRenderer::new);
        EntityRendererRegistry.register(ModEntities.LESHEN_WOLF, WolfEntityRenderer::new);
        EntityRendererRegistry.register(ModEntities.DROWNER,DrownerRenderer::new);
        EntityRendererRegistry.register(ModEntities.GHOUL, GhoulRenderer::new);
        EntityRendererRegistry.register(ModEntities.FOGLET, FogletRenderer::new);
        EntityRendererRegistry.register(ModEntities.NOONWRAITH, NoonwraithRenderer::new);
        EntityRendererRegistry.register(ModEntities.WRAITH,WraithRenderer::new);
        EntityRendererRegistry.register(ModEntities.ENDREGA_WARRIOR,EndregaWarriorRenderer::new);
        EntityRendererRegistry.register(ModEntities.FIEND,FiendRenderer::new);
        EntityRendererRegistry.register(ModEntities.GRIFFIN,GriffinRenderer::new);
        EntityRendererRegistry.register(ModEntities.NEKKER,NekkerRenderer::new);
        EntityRendererRegistry.register(ModEntities.BONECRUSHER,BonecrusherRenderer::new);
        EntityRendererRegistry.register(ModEntities.HIGHER_VAMPIRE,HigherVampireRenderer::new);
        EntityRendererRegistry.register(ModEntities.KATAKAN,KatakanRenderer::new);
        EntityRendererRegistry.register(ModEntities.WEREWOLF, WerewolfRenderer::new);
    }
}
