package com.witchersbestiary.signs;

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

public final class Verify07 implements ClientModInitializer {
    private boolean windowHidden; private volatile int horse;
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
            if (Boolean.getBoolean("witchersbestiary.stage22xReview") && !windowHidden) {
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
                client.createIntegratedServerLoader().createAndStart("Merchant-" + System.currentTimeMillis(),
                        new LevelInfo("Village Merchant Review", GameMode.SURVIVAL, false, Difficulty.NORMAL,
                                false, new GameRules(), DataConfiguration.SAFE_MODE),
                        new GeneratorOptions(220719L, true, false),
                        r -> r.get(net.minecraft.registry.RegistryKeys.WORLD_PRESET).get(WorldPresets.DEFAULT)
                                .createDimensionsRegistryHolder(), null);
                return;
            }
            if (client.player == null) return;
            if (phase==1 && client.currentScreen==null && client.getOverlay()==null) {
                phase=2; ticks=0; client.options.hudHidden=true;
                client.getServer().execute(()->{
                    try {
                        var w=client.getServer().getOverworld();
                        var p=w.getPlayers().getFirst();
                        var pos=p.getBlockPos().up(6);
                        for(var b:BlockPos.iterate(pos.add(-10,-1,-6),pos.add(10,5,16)))
                            w.setBlockState(b,b.getY()<pos.getY()?net.minecraft.block.Blocks.GRASS_BLOCK.getDefaultState():net.minecraft.block.Blocks.AIR.getDefaultState(),2);
                        w.setTimeOfDay(2400000L+5000);
                        p.teleport(w,pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,6);
                        var u=com.witchersbestiary.unicorn.Unicorns.TYPE.create(w);
                        u.refreshPositionAndAngles(p.getX(),p.getY(),p.getZ()+4,112,0);
                        u.setBodyYaw(112); u.setHeadYaw(112); u.setAiDisabled(true);
                        w.spawnEntity(u); horse=u.getId();
                    } catch(Throwable e){failure=e;}
                });
            }
            if(phase==2 && ticks>110 && horse!=0 && client.world.getEntityById(horse)!=null && client.currentScreen==null){
                capture(client,"unicorn"); phase=3; ticks=0; client.options.hudHidden=false;
                client.getServer().execute(()->{
                    try {
                        var w=client.getServer().getOverworld();
                        var p=w.getPlayers().getFirst();
                        w.getEntityById(horse).discard();
                        var z=net.minecraft.entity.EntityType.ZOMBIE.create(w);
                        z.refreshPositionAndAngles(p.getX(),p.getY(),p.getZ()+3,180,0);
                        w.spawnEntity(z);
                        com.witchersbestiary.combat.ProgressiveDifficulty.refresh(z);
                        System.out.println("WB07 "+com.witchersbestiary.combat.ProgressiveDifficulty.describe(z));
                        var s=SignManager.state(p);
                        s.learn(SignType.AARD); s.select(SignType.AARD); s.award(200);
                        for(var a:SignPlayerState.Upgrade.values())s.upgrade(SignType.AARD,a);
                        s.unlock(SignType.AARD,2); s.assign(SignType.AARD,0,SignTechniques.REFORGED);
                        boolean venom=com.witchersbestiary.equipment.armory.SchoolVenom.apply(p,z,3);
                        boolean cast=SignManager.cast(p,1);
                        System.out.println("WB07 venom="+venom+" cast="+cast+" stun="+com.witchersbestiary.combat.Stun.active(z)+" motion="+z.getVelocity()+" attack="+z.tryAttack(p));
                        z.discard();
                        var m=ArcaneMerchants.TYPE.create(w);
                        m.refreshPositionAndAngles(p.getX(),p.getY(),p.getZ()+2.4,180,0);
                        m.setAiDisabled(true); w.spawnEntity(m);
                        System.out.println("WB07 merchant="+m.mode()+" offers="+m.offers().size()+" buy="+m.offers().stream().filter(o->!o.payout).count());
                        merchantId=m.getId();
                    }catch(Throwable e){failure=e;}
                });
            }
            if(phase==3 && ticks>30 && merchantId!=0 && client.world.getEntityById(merchantId)!=null){
                phase=4; client.interactionManager.interactEntity(client.player,client.world.getEntityById(merchantId),Hand.MAIN_HAND);
            }
            if(phase>=4 && client.currentScreen instanceof com.witchersbestiary.client.merchant.MerchantScreen screen && ++pageFrames>=30){
                if(phase==4){
                    capture(client,"merchant");
                    for(var child:java.util.List.copyOf(screen.children())) if(child instanceof net.minecraft.client.gui.widget.ButtonWidget b && b.getMessage().getString().equals(net.minecraft.text.Text.translatable("merchant.witchersbestiary.sell").getString())) b.onPress();
                    phase=5; pageFrames=0;
                }else{capture(client,"sell");phase=6;client.scheduleStop();}
            }
        }catch(Throwable e){e.printStackTrace();client.scheduleStop();}
    }
    private void capture(MinecraftClient client,String name)throws Exception{
        try(var image=ScreenshotRecorder.takeScreenshot(client.getFramebuffer())){image.writeTo(Path.of("..",name+".png"));}
    }
}
