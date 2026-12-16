package com.witchersbestiary.test;

import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.block.NekkerTrophyBlock;
import com.witchersbestiary.client.merchant.MerchantScreen;
import com.witchersbestiary.economy.Currency;
import com.witchersbestiary.entity.monster.NekkerEntity.HeadVariant;
import com.witchersbestiary.merchant.ArcaneMerchant;
import com.witchersbestiary.merchant.ArcaneMerchants;
import com.witchersbestiary.merchant.MerchantHandler;
import com.witchersbestiary.merchant.MerchantPackets;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModItems;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.Hand;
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
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

final class Stage23B8Review {
    private static final Vec3d CENTER = new Vec3d(.5,-60,.5);
    private static final Vec3d MERCHANTS = CENTER.add(0,0,9);
    private static final BlockPos WALL = new BlockPos(6,-59,2);
    private static final int PLAYER_CROWNS = 48;

    private final ArcaneMerchant[] merchants = new ArcaneMerchant[3];
    private final Set<String> photos = new HashSet<>();
    private final Set<String> animations = new HashSet<>();
    private boolean requested, ready, complete, opened, buySent, tradeVerified;
    private int tick, timeout;
    private String shot;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            var client=MinecraftClient.getInstance();
            if (shot!=null) { capture(client,shot);shot=null; }
            if (!ready||client.world==null||!(client.world.getEntityById(merchants[0].getId()) instanceof ArcaneMerchant merchant)) return;
            var controller=merchant.getAnimatableInstanceCache().getManagerForId(merchant.getId()).getAnimationControllers().get("merchant");
            var playing=controller==null?null:controller.getCurrentAnimation();
            if (playing==null) return;
            String name=playing.animation().name();
            animations.add(name);
            if (tick>=125&&tick<153&&name.equals("animation.merchant.walk")) capture(client,"merchant-walk");
        });
    }

    private void tick(MinecraftClient client) {
        if (complete) return;
        if (++timeout>1800) throw new IllegalStateException("Stage 23B.8 client review timed out");
        if (!requested&&client.getOverlay()==null) {
            requested=true;
            client.options.hudHidden=true;
            client.options.pauseOnLostFocus=false;
            client.options.getViewDistance().setValue(5);
            client.createIntegratedServerLoader().createAndStart("Stage23B8Review",
                    new LevelInfo("Trophy and merchant review",GameMode.CREATIVE,false,Difficulty.NORMAL,
                            true,new GameRules(),DataConfiguration.SAFE_MODE),new GeneratorOptions(238,false,false),
                    registry->registry.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),null);
            return;
        }
        if (client.world==null||client.player==null||client.getServer()==null) return;
        var server=client.getServer();
        if (!ready) {
            server.submit(()->{
                var observer=server.getPlayerManager().getPlayerList().getFirst();
                var world=observer.getServerWorld();
                world.setTimeOfDay(3200);
                world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false,server);
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false,server);
                observer.teleport(world,.5,-56,7,180,0);
                for (var head:HeadVariant.values()) {
                    var feet=floor(head.ordinal());
                    world.setBlockState(feet.down(),Blocks.DARK_OAK_PLANKS.getDefaultState());
                    world.setBlockState(feet,ModBlocks.NEKKER_HEAD.getDefaultState().with(NekkerTrophyBlock.SKULL,head.ordinal()));
                }
                for(int x=5;x<=7;x++) for(int y=-60;y<=-58;y++)
                    world.setBlockState(new BlockPos(x,y,3),Blocks.SPRUCE_PLANKS.getDefaultState());
                world.setBlockState(WALL,ModBlocks.NEKKER_HEAD.getDefaultState()
                        .with(WallMountedBlock.FACE,BlockFace.WALL).with(WallMountedBlock.FACING,Direction.NORTH)
                        .with(NekkerTrophyBlock.SKULL,HeadVariant.HORNED.ordinal()));
                for (var outfit:ArcaneMerchant.Outfit.values()) {
                    var merchant=ArcaneMerchants.TYPE.create(world);
                    var tag=new NbtCompound();
                    tag.putByte("MerchantOutfit",(byte)outfit.ordinal());
                    merchant.readCustomDataFromNbt(tag);
                    var pos=MERCHANTS.add((outfit.ordinal()-1)*2.15,0,0);
                    merchant.refreshPositionAndAngles(pos,0,0);
                    merchant.setBodyYaw(0);
                    merchant.setHeadYaw(0);
                    merchant.setAiDisabled(true);
                    world.spawnEntity(merchant);
                    merchants[outfit.ordinal()]=merchant;
                }
            }).join();
            ready=true;
            return;
        }
        if (!(client.world.getEntityById(merchants[0].getId()) instanceof ArcaneMerchant)) return;
        switch (++tick) {
            case 23 -> photo(client,"trophy-collection",CENTER.add(0,.38,0),new Vec3d(.30,1.50,-5.8));
            case 38 -> photo(client,"trophy-floor",Vec3d.ofCenter(floor(2)).add(0,-.06,0),new Vec3d(.64,.42,-1.63));
            case 53 -> photo(client,"trophy-wall-horned",Vec3d.ofCenter(WALL).add(0,.03,0),new Vec3d(.86,.28,-1.59));
            case 67 -> outfit(client,0,"merchant-northern");
            case 82 -> outfit(client,1,"merchant-herbalist");
            case 97 -> outfit(client,2,"merchant-relic");
            case 111 -> photo(client,"merchant-lineup",MERCHANTS.add(0,1.06,0),new Vec3d(.18,.26,4.70));
            case 120 -> server.submit(()->merchants[0].setAiDisabled(false)).join();
            case 154 -> {
                client.setCameraEntity(client.player);
                client.options.hudHidden=false;
                server.submit(()->{
                    var observer=server.getPlayerManager().getPlayerList().getFirst();
                    observer.changeGameMode(GameMode.SURVIVAL);
                    observer.teleport(server.getOverworld(),.5,-60,-3.5,0,0);
                    for (var head:HeadVariant.values()) observer.getInventory().setStack(head.ordinal(),
                            NekkerTrophyBlock.withHead(new ItemStack(ModItems.NEKKER_HEAD),head));
                    observer.getInventory().setStack(8,new ItemStack(Currency.CROWN,PLAYER_CROWNS));
                    observer.getInventory().selectedSlot=1;
                    observer.playerScreenHandler.sendContentUpdates();
                    merchants[0].setAiDisabled(true);
                    merchants[0].getNavigation().stop();
                    merchants[0].setVelocity(Vec3d.ZERO);
                }).join();
                client.player.getInventory().selectedSlot=1;
            }
            case 163 -> capture(client,"trophy-held");
            case 168 -> client.setScreen(new InventoryScreen(client.player));
            case 175 -> capture(client,"trophy-inventory");
            case 183 -> {
                client.setScreen(null);
                client.options.hudHidden=true;
                server.submit(()->{
                    var observer=server.getPlayerManager().getPlayerList().getFirst();
                    var pos=merchants[0].getPos();
                    observer.teleport(server.getOverworld(),pos.x,pos.y,pos.z+2.4,180,10);
                }).join();
            }
            case 190 -> {
                if(client.world.getEntityById(merchants[0].getId()) instanceof ArcaneMerchant merchant)
                    client.interactionManager.interactEntity(client.player,merchant,Hand.MAIN_HAND);
            }
            case 264 -> {
                complete=true;
                WitchersBestiary.LOGGER.info("Stage23B8 photos={}, merchant clips={}, GUI={}, bought={}",photos,animations,opened,tradeVerified);
                if (!animations.containsAll(Set.of("animation.merchant.idle","animation.merchant.walk","animation.merchant.greet"))
                        ||!opened||!tradeVerified||!photos.containsAll(Set.of("trophy-collection","trophy-floor","trophy-wall-horned",
                        "merchant-northern","merchant-herbalist","merchant-relic","merchant-lineup","trophy-inventory","trophy-held")))
                    throw new IllegalStateException("Stage23B8 review missed requested visuals, animations or trade");
                client.scheduleStop();
            }
            default -> {
                if(tick>120&&tick<154){
                    server.submit(()->{
                        var mover=merchants[0];
                        mover.setYaw(0);
                        mover.setVelocity(0,mover.getVelocity().y,.10);
                    }).join();
                    if(client.world.getEntityById(merchants[0].getId()) instanceof ArcaneMerchant merchant)
                        GriffinReview.camera(client,merchant.getPos().add(0,1.05,0),new Vec3d(2.05,.22,2.30));
                }
            }
        }
        if(tick>190&&client.currentScreen instanceof MerchantScreen&&client.player.currentScreenHandler instanceof MerchantHandler menu){
            opened=true;
            if(menu.session!=null&&!buySent){
                buySent=true;
                capture(client,"merchant-trade");
                ClientPlayNetworking.send(new MerchantPackets.Buy(menu.syncId,menu.session,menu.nonce,"minecraft:glass_bottle"));
            }
            if(buySent&&client.player.getInventory().count(Items.GLASS_BOTTLE)==1
                    && client.player.getInventory().count(Currency.CROWN)==PLAYER_CROWNS-2) tradeVerified=true;
        }
    }

    private static BlockPos floor(int index) { return new BlockPos(2*(index-2),-60,0); }

    private void outfit(MinecraftClient client,int index,String name){
        if (!(client.world.getEntityById(merchants[index].getId()) instanceof ArcaneMerchant target)
                ||target.outfit().ordinal()!=index) throw new IllegalStateException("Missing outfit sync "+index);
        photo(client,name,target.getPos().add(0,1.02,0),new Vec3d(.84,.18,2.45));
    }

    private void photo(MinecraftClient client,String name,Vec3d focus,Vec3d offset) {
        GriffinReview.camera(client,focus,offset);
        shot=name;
    }

    private void capture(MinecraftClient client,String name) {
        if(!photos.add(name))return;
        try(var frame=ScreenshotRecorder.takeScreenshot(client.getFramebuffer())){
            frame.writeTo(Path.of("..",name+".png"));
        }catch(IOException error){throw new UncheckedIOException(error);}
    }
}
