package com.witchersbestiary.test;

import com.witchersbestiary.client.signs.SignsClient;
import com.witchersbestiary.entity.monster.KatakanEntity;
import com.witchersbestiary.signs.*;
import java.nio.file.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;

final class IntegrationNetworkClient {
    void start(String address) {
        ClientTickEvents.END_CLIENT_TICK.register(new ClientTickEvents.EndTick(){
            boolean connecting, sent, bat, saved;
            int ticks, ready, id;
            @Override public void onEndTick(net.minecraft.client.MinecraftClient client){
                if(saved&&client.world==null){client.scheduleStop();return;}
                if(++ticks>2600)throw new IllegalStateException("Integration network client timed out");
                if(!connecting&&client.currentScreen instanceof TitleScreen&&client.getOverlay()==null){
                    connecting=true;
                    client.options.pauseOnLostFocus=false;
                    client.options.getMaxFps().setValue(30);
                    client.options.getViewDistance().setValue(4);
                    ConnectScreen.connect(client.currentScreen,client,ServerAddress.parse(address),
                        new ServerInfo("Integration localhost",address,ServerInfo.ServerType.OTHER),false,null);
                }
                if(saved||client.player==null||client.world==null||SignsClient.mastery==null
                        ||!SignsClient.mastery.integrated()||!Files.exists(Path.of("../ready.txt")))return;
                String name=client.getSession().getUsername();
                boolean caster=name.equals("KatakanCaster");
                try {
                    if(++ready==10&&caster){
                        var constructor=Class.forName("com.witchersbestiary.client.signs.SignsClient$Radial").getDeclaredConstructor();
                        constructor.setAccessible(true);
                        client.setScreen((net.minecraft.client.gui.screen.Screen)constructor.newInstance());
                        if(client.currentScreen==null||!client.currentScreen.getClass().getSimpleName().equals("Radial"))
                            throw new IllegalStateException("Radial menu not available");
                    }
                    if(ready==12&&caster)client.setScreen(null);
                    if(ready==22&&caster)SignsClient.send(SignPackets.PRESS,SignType.IGNI.ordinal());
                    if(ready==24&&caster){
                        SignsClient.send(SignPackets.RELEASE,SignType.IGNI.ordinal());
                        sent=true;
                    }
                    for(var e:client.world.getEntities()){
                        if(!(e instanceof KatakanEntity k))continue;
                        if(k.isBatForm()){bat=true;id=k.getId();}
                        if(bat&&!k.isBatForm()&&k.getId()==id&&(!caster||sent)){
                            Files.writeString(Path.of("../"+name+".txt"),"Client saw the same entity transform and return. Mastery state synchronized.");
                            saved=true;
                        }
                    }
                }catch(Exception error){throw new IllegalStateException(error);}
            }
        });
    }
}
