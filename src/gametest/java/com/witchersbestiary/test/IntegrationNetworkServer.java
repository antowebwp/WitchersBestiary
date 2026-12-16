package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.KatakanEntity;
import com.witchersbestiary.signs.*;
import java.nio.file.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.GameRules;

public final class IntegrationNetworkServer implements ModInitializer {
    private KatakanEntity katakan;
    private ServerPlayerEntity caster, observer;
    private int ticks, battle;
    private boolean transformed, returned;
    private float previousHealth;

    @Override public void onInitialize() {
        if(!Boolean.getBoolean("witchersbestiary.integrationNetworkServer"))return;
        ServerTickEvents.END_SERVER_TICK.register(server->{
            try {
                if(++ticks>3000)throw new IllegalStateException("Two-client integration timed out");
                if(katakan==null){
                    caster=server.getPlayerManager().getPlayer("KatakanCaster");
                    observer=server.getPlayerManager().getPlayer("KatakanObserver");
                    if(caster==null||observer==null)return;
                    var world=server.getOverworld();
                    world.setTimeOfDay(14000);
                    world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false,server);
                    world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false,server);
                    caster.teleport(world,.5,-60,.5,0,0);
                    observer.teleport(world,3.5,-60,.5,35,0);
                    for(var p:new ServerPlayerEntity[]{caster,observer}){
                        for(var sign:SignType.values())SignManager.state(p).learn(sign);
                        SignManager.sync(p);
                        SignManager.syncMastery(p);
                    }
                    katakan=ModEntities.KATAKAN.create(world);
                    katakan.setAiDisabled(true);
                    katakan.setPersistent();
                    katakan.refreshPositionAndAngles(.5,-60,3.2,180,0);
                    world.spawnEntity(katakan);
                    previousHealth=katakan.getMaxHealth()*.57f;
                    katakan.setHealth(previousHealth);
                    Files.writeString(Path.of("../ready.txt"),"Two distinct clients, mounted arena ready.");
                    return;
                }
                if(!transformed&&katakan.getHealth()<previousHealth){
                    if(SignManager.state(caster).concentration()>=100||SignManager.state(observer).concentration()!=100)
                        throw new IllegalStateException("Sign costs were not isolated by player");
                    if(net.puffish.skillsmod.api.SkillsAPI.getCategory(net.minecraft.util.Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow().streamSkills().count()!=45)
                        throw new IllegalStateException("Dedicated server did not register all 45 nodes");
                    katakan.extinguish();
                    transformed=katakan.beginBatForm();
                    previousHealth=katakan.getStoredBeastHealth();
                }
                if(transformed&&!katakan.isBatForm()&&!returned){
                    if(Math.abs(katakan.getHealth()-previousHealth-katakan.getMaxHealth()*.10f)>.01)
                        throw new IllegalStateException("Katakan did not recover exactly 10 percent");
                    returned=true;
                }
                if(++battle>420&&!returned)throw new IllegalStateException("Igni or the transformation was not observed");
                if(returned&&Files.exists(Path.of("../KatakanCaster.txt"))&&Files.exists(Path.of("../KatakanObserver.txt"))){
                    Files.writeString(Path.of("../server-pass.txt"),"Real Igni input hit Katakan. 45 nodes, independent sign resources and exact 10% recovery confirmed.");
                    server.stop(false);
                }
            } catch (Exception error) { throw new IllegalStateException(error); }
        });
    }
}
