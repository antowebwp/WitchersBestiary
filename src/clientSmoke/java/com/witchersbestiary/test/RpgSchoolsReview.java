package com.witchersbestiary.test;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.SmithingScreen;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.screen.SmithingScreenHandler;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.*;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class RpgSchoolsReview {
    private int ticks, joined;
    private boolean started, finished;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        if(finished)return;
        try {
            if(++ticks>1600)throw new IllegalStateException("RPG review timed out");
            if(!started&&client.getOverlay()==null){
                started=true;
                client.options.pauseOnLostFocus=false;
                client.options.getGuiScale().setValue(2);
                client.options.getViewDistance().setValue(4);
                client.createIntegratedServerLoader().createAndStart("Rpg02Review",
                    new LevelInfo("Schools RPG",GameMode.CREATIVE,false,Difficulty.PEACEFUL,true,
                        new GameRules(),DataConfiguration.SAFE_MODE),new GeneratorOptions(53,false,false),
                    lookup->lookup.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),null);
            }
            if(client.player==null||client.getServer()==null)return;
            switch(++joined){
                case 25 -> client.getNetworkHandler().sendChatCommand("wb schools");
                case 45 -> {
                    if(client.currentScreen==null||!client.currentScreen.getClass().getName().startsWith("net.puffish.skillsmod"))
                        throw new IllegalStateException("School tree did not open");
                    screenshot(client,"schools");
                    client.setScreen(null);
                }
                case 55 -> client.getServer().execute(()->openSmithing(client));
                case 75 -> {
                    if(!(client.currentScreen instanceof SmithingScreen smithing)
                        ||smithing.getScreenHandler().getSlot(3).getStack().isEmpty())
                        throw new IllegalStateException("No smithing preview");
                    screenshot(client,"smithing");
                    Files.writeString(Path.of("..","complete.txt"),"School category opened and smithing displayed an output.");
                    finished=true;
                    client.scheduleStop();
                }
                default -> {}
            }
        } catch(Exception error){
            error.printStackTrace();
            finished=true;
            client.scheduleStop();
        }
    }

    private static void openSmithing(MinecraftClient client){
        var player=client.getServer().getPlayerManager().getPlayerList().getFirst();
        var world=player.getServerWorld();
        var pos=player.getBlockPos().east();
        world.setBlockState(pos,Blocks.SMITHING_TABLE.getDefaultState());
        player.openHandledScreen(new SimpleNamedScreenHandlerFactory(
            (id,inventory,ignored)->new SmithingScreenHandler(id,inventory,ScreenHandlerContext.create(world,pos)),
            Text.translatable("container.upgrade")));
        var handler=player.currentScreenHandler;
        var ids=new String[]{"wolf_enhanced_template","wolf_chestplate","drowner_claw"};
        for(int i=0;i<ids.length;i++)
            handler.getSlot(i).setStack(Registries.ITEM.get(Identifier.of("witchersbestiary",ids[i])).getDefaultStack());
    }

    private static void screenshot(MinecraftClient client,String name) throws Exception {
        try(var image=ScreenshotRecorder.takeScreenshot(client.getFramebuffer())){
            image.writeTo(Path.of("..",name+".png"));
        }
    }
}
