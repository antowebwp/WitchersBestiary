package com.witchersbestiary.test;

import com.witchersbestiary.merchant.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.registry.tag.StructureTags;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.gen.*;
import net.minecraft.world.level.LevelInfo;
import java.nio.file.Path;

public final class VerifyGrave implements ClientModInitializer {
    private boolean windowHidden;
    private int phase, ticks;
    private volatile Throwable failure;
    private volatile boolean positioned;
    private volatile int merchantId;
    private String previous;
    private int pageFrames;

    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        try {
            if (!windowHidden) {
            org.lwjgl.glfw.GLFW.glfwHideWindow(client.getWindow().getHandle());
            windowHidden = true;
        }
        if (failure != null) throw new IllegalStateException(failure);
            if (++ticks > 1800) throw new IllegalStateException("Merchant review timed out in phase " + phase);
            if (phase == 0 && client.getOverlay() == null) {
                phase++;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(6);
                client.options.getSimulationDistance().setValue(5);
                client.createIntegratedServerLoader().createAndStart("Grave-" + System.currentTimeMillis(),
                        new LevelInfo("Grave Blade Review", GameMode.SURVIVAL, false, Difficulty.NORMAL,
                                false, new GameRules(), DataConfiguration.SAFE_MODE),
                        new GeneratorOptions(220719L, true, false),
                        r -> r.get(net.minecraft.registry.RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT)
                                .createDimensionsRegistryHolder(), null);
                return;
            }
            if (client.player == null) return;
            if(phase==1 && client.currentScreen==null && client.getOverlay()==null){
                phase=2;
                net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server->{
                    if(done || server.getPlayerManager().getPlayerList().isEmpty())return;
                    try{
                        var w=server.getOverworld();
                        var p=w.getPlayers().getFirst();
                        if(age++==0){
                            w.setTimeOfDay(18000);
                            var at=p.getBlockPos().up(8);
                            for(var b:BlockPos.iterate(at.add(-12,-1,-12),at.add(12,-1,12)))
                                w.setBlockState(b,net.minecraft.block.Blocks.STONE.getDefaultState(),2);
                            p.teleport(w,at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
                            p.setStackInHand(Hand.MAIN_HAND,com.witchersbestiary.registry.ModItems.GRAVE_BLADE.getDefaultStack());
                            if(!com.witchersbestiary.equipment.armory.LegendaryAbilities.activate(p))throw new AssertionError("summon");
                            ghost=w.getEntitiesByClass(com.witchersbestiary.entity.monster.WraithEntity.class,p.getBoundingBox().expand(4),g->g.getOwner()==p).getFirst();
                            pet=net.minecraft.entity.EntityType.WOLF.create(w);
                            pet.setOwner(p); pet.setTamed(true,true); pet.setAiDisabled(true);
                            pet.refreshPositionAndAngles(p.getX()+1,p.getY(),p.getZ(),0,0); w.spawnEntity(pet);
                            petHP=pet.getHealth(); playerHP=p.getHealth();
                            first=net.minecraft.entity.EntityType.ZOMBIE.create(w);
                            second=net.minecraft.entity.EntityType.SKELETON.create(w);
                            first.refreshPositionAndAngles(p.getX(),p.getY(),p.getZ()+6,180,0);
                            second.refreshPositionAndAngles(p.getX()+6,p.getY(),p.getZ()+8,180,0);
                            first.setAiDisabled(true); second.setAiDisabled(true);
                            first.setHealth(4); w.spawnEntity(first); w.spawnEntity(second);
                            System.out.println("GRAVE summoned hp="+ghost.getHealth()+" first=4 second="+second.getHealth());
                        }
                        if(ghost.getOwner()!=p || ghost.permitsAttack(p)||ghost.permitsAttack(pet)||ghost.getTarget()==pet||ghost.getTarget()==p
                                ||p.getHealth()<playerHP||pet.getHealth()<petHP)throw new AssertionError("friendly fire");
                        if(age%40==0)System.out.println("GRAVE tick="+age+" state="+ghost.getCombatState()+" pos="+ghost.getPos()+" hp="+first.getHealth()+","+second.getHealth());
                        if(!killed && !first.isAlive() && first.getAttacker()==ghost){
                            killed=true; System.out.println("GRAVE first killed by summon tick="+age);
                        }
                        if(killed && !hit && second.getHealth()<second.getMaxHealth() && second.getAttacker()==ghost){
                            hit=true; System.out.println("GRAVE second hit by summon hp="+second.getHealth()+" tick="+age);
                            second.discard(); far=ghost.distanceTo(p);
                        }
                        if(hit && ghost.getTarget()==null && ghost.distanceTo(p)<3 && far>4){
                            System.out.println("GRAVE PASS owner="+p.getHealth()+" pet="+pet.getHealth()+" follow="+far+" -> "+ghost.distanceTo(p));
                            done=true; client.execute(client::scheduleStop);
                        }
                        if(age>420)throw new AssertionError("timeout");
                    }catch(Throwable e){done=true;failure=e;}
                });
            }
        }catch(Throwable e){e.printStackTrace();client.scheduleStop();}
    }
    private boolean done,killed,hit;
    private int age;
    private float petHP,playerHP,far;
    private net.minecraft.entity.passive.WolfEntity pet;
    private com.witchersbestiary.entity.monster.WraithEntity ghost;
    private net.minecraft.entity.mob.MobEntity first,second;
}
