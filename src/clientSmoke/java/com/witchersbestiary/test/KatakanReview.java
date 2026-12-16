package com.witchersbestiary.test;

import com.witchersbestiary.client.KatakanRenderer;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.KatakanEntity;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModItems;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.LightBlock;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.passive.CowEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

final class KatakanReview {
    private static final Vec3d STAGE = new Vec3d(.5,-60,.5);
    private static final Vec3d TROPHIES = STAGE.add(-4,0,5);
    private final Set<String> animations = new TreeSet<>();
    private boolean requested, complete, ready;
    private int elapsed, tick;
    private KatakanEntity beast;
    private CowEntity target;
    private String shot;
    private int renderDelay;
    private float minBreath=2, maxBreath, lidTravel;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            var client = MinecraftClient.getInstance();
            if (beast!=null && client.world!=null
                    && client.world.getEntityById(beast.getId()) instanceof KatakanEntity entity) {
                if(tick>=22&&tick<=105){
                    var renderer=(KatakanRenderer)client.getEntityRenderDispatcher().getRenderer(entity);
                    var processor=renderer.getGeoModel().getAnimationProcessor();
                    var chest=processor.getBone("chest");
                    var lid=processor.getBone("lid_left");
                    if(chest!=null&&lid!=null){
                        minBreath=Math.min(minBreath,chest.getScaleX());
                        maxBreath=Math.max(maxBreath,chest.getScaleX());
                        lidTravel=Math.max(lidTravel,Math.abs(lid.getPosY()));
                    }
                }
                for (var controller:entity.getAnimatableInstanceCache().getManagerForId(entity.getId()).getAnimationControllers().values()) {
                    var animation=controller.getCurrentAnimation();
                    if (animation!=null) animations.add(animation.animation().name().replace("animation.katakan.",""));
                }
            }
            if (shot==null||renderDelay-->0) return;
            capture(client,shot);
            shot=null;
        });
    }

    private static void capture(MinecraftClient client,String name) {
        try (var frame=ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            frame.writeTo(Path.of("..",name+".png"));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private void tick(MinecraftClient client) {
        if (complete) return;
        if (++elapsed>1550) throw new IllegalStateException("Katakan review timed out");
        if (!requested&&client.getOverlay()==null) {
            requested=true;
            client.options.hudHidden=true;
            client.options.pauseOnLostFocus=false;
            client.options.getViewDistance().setValue(5);
            client.createIntegratedServerLoader().createAndStart("KatakanReforgeFix",
                    new LevelInfo("Katakan Reforge Fix",GameMode.CREATIVE,false,Difficulty.NORMAL,true,
                            new GameRules(),DataConfiguration.SAFE_MODE),new GeneratorOptions(239,false,false),
                    lookup->lookup.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),null);
            return;
        }
        var server=client.getServer();
        if (server==null||client.world==null||client.player==null) return;
        if (!ready) {
            server.submit(()->{
                var observer=server.getPlayerManager().getPlayerList().getFirst();
                var world=observer.getServerWorld();
                observer.teleport(world,.5,-58,10,180,0);
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false,server);
                world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false,server);
                world.setTimeOfDay(13200);
                stage(world);
            }).join();
            ready=true;
            return;
        }
        KatakanEntity entity=(KatakanEntity)client.world.getEntityById(beast.getId());
        if (entity==null&&tick<576) return;
        tick++;
        switch(tick){
            case 18 -> portrait(client,"face-front",new Vec3d(.025,.14,2.09));
            case 40 -> portrait(client,"face-profile",new Vec3d(2.55,.14,.32));
            case 63 -> portrait(client,"face-three-quarter",new Vec3d(1.64,.24,1.99));
            case 84 -> photo(client,"katakan-scale",STAGE.add(0,1.98,.24),new Vec3d(2.48,.68,4.30));
            case 105 -> photo(client,"trophy-floor-wall-item",TROPHIES.add(0,.76,0),new Vec3d(1.36,.69,-3.05));
            case 115 -> {
                client.setCameraEntity(client.player);
                client.options.hudHidden=false;
                server.submit(()->{
                    var observer=server.getPlayerManager().getPlayerList().getFirst();
                    observer.changeGameMode(GameMode.SURVIVAL);
                    observer.getInventory().setStack(0,ModItems.KATAKAN_HEAD.getDefaultStack());
                    observer.getInventory().selectedSlot=0;
                    observer.playerScreenHandler.sendContentUpdates();
                    observer.teleport(server.getOverworld(),TROPHIES.x,-59.3,TROPHIES.z-2.6,0,6);
                }).join();
                client.player.getInventory().selectedSlot=0;
            }
            case 121 -> capture(client,"trophy-held");
            case 125 -> client.setScreen(new InventoryScreen(client.player));
            case 132 -> capture(client,"trophy-inventory");
            case 136 -> {
                client.setScreen(null);
                client.options.hudHidden=true;
                server.submit(()->{
                    server.getPlayerManager().getPlayerList().getFirst().changeGameMode(GameMode.CREATIVE);
                    beast.setAiDisabled(false);
                }).join();
            }
            case 168 -> server.submit(()->attackScene("swipe",2.18)).join();
            case 202 -> server.submit(()->attackScene("claws",2.18)).join();
            case 235 -> server.submit(()->attackScene("bite",1.75)).join();
            case 267 -> server.submit(()->attackScene("charge",5.12)).join();
            case 303 -> server.submit(()->beast.damage(beast.getDamageSources().generic(),2)).join();
            case 326 -> server.submit(()->{
                resetBeast(4);
                beast.setHealth(beast.getMaxHealth()*.50f);
            }).join();
            case 525 -> server.submit(()->{
                resetBeast(4);
                beast.setHealth(beast.getMaxHealth()*.30f);
            }).join();
            case 548 -> server.submit(()->beast.damage(beast.getDamageSources().generic(),20)).join();
            case 577 -> server.submit(()->beast.damage(beast.getDamageSources().genericKill(),1000)).join();
            case 587 -> shot="death";
            case 607 -> finish(client);
        }
        if(tick>=137&&tick<=164)server.submit(()->{
            beast.setVelocity(tick<151?.12:-.24,0,0);
            beast.velocityModified=true;
        }).join();
        if(tick>=137&&tick<577) {
            Vec3d focus=entity.getPos().add(0,1.91,0);
            Vec3d view=new Vec3d(2.73,.94,4.07);
            if(entity.isBatForm()){
                Vec3d front=Vec3d.fromPolar(0,entity.getYaw());
                focus=entity.getPos().add(0,.42,0);
                view=front.multiply(1.64).add(front.z*.72,.42,-front.x*.72);
            }
            camera(client,focus,view);
            switch(tick) {
                case 146 -> shot="walk";
                case 158 -> shot="run";
                case 175 -> shot="claw-swipe";
                case 210 -> shot="combo-first-contact";
                case 221 -> shot="combo-second-contact";
                case 244 -> shot="bite-contact";
                case 277 -> shot="charge-contact";
                case 334 -> shot="transform";
                case 373 -> shot="bat-flight";
                case 438 -> shot="bat-return";
                case 552 -> shot="bat-intercepted";
            }
        }
    }

    private void finish(MinecraftClient client) {
        var required=Set.of("idle","walk","run","swipe","claws","bite","charge","hurt","transform","bat_fly","return","return_hurt","death");
        try {
            Files.writeString(Path.of("..","animation-review.txt"),String.join(", ",animations)
                    +"\nIdle chest scale "+minBreath+".."+maxBreath+", eyelid travel "+lidTravel+"\n");
        }catch(IOException ex){throw new UncheckedIOException(ex);}
        var missing=new TreeSet<>(required);
        missing.removeAll(animations);
        if(!missing.isEmpty()||maxBreath-minBreath<.015||lidTravel<.12)
            throw new IllegalStateException("Missing Katakan review animation "+missing+" or idle detail (see animation-review.txt)");
        complete=true;
        client.scheduleStop();
    }

    private void attackScene(String clip,double reach) {
        resetBeast(reach);
        if(!beast.startAttack(clip))throw new IllegalStateException("Couldn't stage Katakan clip "+clip);
    }

    private void resetBeast(double reach) {
        beast.setAiDisabled(true);
        beast.getNavigation().stop();
        beast.setVelocity(Vec3d.ZERO);
        beast.refreshPositionAndAngles(STAGE,0,0);
        beast.setHeadYaw(0);
        beast.setBodyYaw(0);
        target.refreshPositionAndAngles(STAGE.add(0,0,reach),0,0);
        beast.setTarget(target);
    }

    private void stage(ServerWorld world) {
        for(int x=-8;x<=8;x++) for(int z=-5;z<=16;z++) {
            var floor = (x+z*3)%6==0?Blocks.TUFF:Blocks.DEEPSLATE_TILES;
            world.setBlockState(new BlockPos(x,-61,z),floor.getDefaultState());
        }
        for(int x=-7;x<=7;x++) for(int y=-60;y<=-56;y++) {
            var stone=y==-60||x%4==0?Blocks.DEEPSLATE_BRICKS:Blocks.CRACKED_DEEPSLATE_BRICKS;
            world.setBlockState(new BlockPos(x,y,-4),stone.getDefaultState());
        }
        for(int x=-6;x<=6;x+=3) for(int z=-2;z<=13;z+=3)
            world.setBlockState(new BlockPos(x,-57,z),Blocks.LIGHT.getDefaultState().with(LightBlock.LEVEL_15,15));
        beast=ModEntities.KATAKAN.create(world);
        beast.refreshPositionAndAngles(STAGE,0,0);
        beast.setHeadYaw(0);
        beast.setBodyYaw(0);
        beast.setAiDisabled(true);
        beast.setPersistent();
        world.spawnEntity(beast);
        target=EntityType.COW.create(world);
        target.refreshPositionAndAngles(STAGE.add(0,0,6),0,0);
        target.setAiDisabled(true);
        target.setInvulnerable(true);
        world.spawnEntity(target);

        BlockPos floor=BlockPos.ofFloored(TROPHIES.add(-1.15,0,0));
        BlockPos wall=BlockPos.ofFloored(TROPHIES.add(.15,1,0));
        world.setBlockState(wall.south(),Blocks.DEEPSLATE_BRICKS.getDefaultState());
        var state=ModBlocks.KATAKAN_HEAD.getDefaultState().with(WallMountedBlock.FACING,Direction.NORTH);
        world.setBlockState(floor,state.with(WallMountedBlock.FACE,BlockFace.FLOOR));
        world.setBlockState(wall,state.with(WallMountedBlock.FACE,BlockFace.WALL));
        Vec3d item=TROPHIES.add(1.45,.4,-.12);
        var dropped=new ItemEntity(world,item.x,item.y,item.z,ModItems.KATAKAN_HEAD.getDefaultStack());
        dropped.setNoGravity(true);
        dropped.setVelocity(Vec3d.ZERO);
        dropped.setPickupDelay(32767);
        world.spawnEntity(dropped);
    }

    private void portrait(MinecraftClient client,String name,Vec3d offset) {
        photo(client,name,STAGE.add(0,3.28,.62),offset);
    }

    private void photo(MinecraftClient client,String name,Vec3d focus,Vec3d offset) {
        camera(client,focus,offset);
        shot=name;
        renderDelay=2;
    }
    private void camera(MinecraftClient client,Vec3d focus,Vec3d offset) {
        GriffinReview.camera(client,focus,offset);
        var position=client.getCameraEntity();
        position.prevYaw=position.getYaw();
    }
}
