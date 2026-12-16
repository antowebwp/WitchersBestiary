package com.witchersbestiary.test;

import com.witchersbestiary.signs.SignType;
import com.witchersbestiary.equipment.armory.SchoolWeaponEffects;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.Perspective;
import net.minecraft.util.Arm;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

/** Isolated native-client render capture. Better Combat is supplied by the existing run profile. */
final class SignatureWeaponReview {
    private static final String[] SCHOOLS = {"wolf","cat","bear","griffin","viper","manticore"};
    private static final String[] SCHOOL_LABELS = {"Wolf","Cat","Bear","Griffin","Viper","Manticore"};
    private record Scene(String name, String weapon, Perspective perspective, boolean resonance) {}
    private static final Scene[] SCENES = {
            new Scene("wolf-silver-resonance","wolf_silver_sword",Perspective.FIRST_PERSON,true),
            new Scene("viper-steel-first-person","viper_steel_sword",Perspective.FIRST_PERSON,false),
            new Scene("bear-silver-third-person","bear_silver_sword",Perspective.THIRD_PERSON_FRONT,false),
            new Scene("griffin-steel-third-person","griffin_steel_sword",Perspective.THIRD_PERSON_FRONT,false)
    };
    private boolean requested, galleryShown, done;
    private int ticks, age, scene;
    private volatile boolean ready;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        if (done) return;
        try {
            if (++ticks > 1400) throw new IllegalStateException("Signature capture timed out");
            if (!requested && client.getOverlay() == null) {
                requested = true;
                client.options.pauseOnLostFocus = false;
                client.options.getGuiScale().setValue(2);
                client.getTutorialManager().setStep(net.minecraft.client.tutorial.TutorialStep.NONE);
                client.options.getViewDistance().setValue(5);
                client.createIntegratedServerLoader().createAndStart("SignatureReview",
                    new LevelInfo("Signature Weapons",GameMode.CREATIVE,false,Difficulty.NORMAL,
                        true,new GameRules(),DataConfiguration.SAFE_MODE),new GeneratorOptions(22,false,false),
                    r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),null);
                return;
            }
            if (client.player == null || client.getOverlay() != null) return;
            if (!galleryShown) {
                if (client.currentScreen != null) return;
                if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("bettercombat")) checkWeaponRegistry();
                galleryShown = true;
                client.setScreen(new Gallery());
                return;
            }
            if (client.currentScreen instanceof Gallery) {
                if (++age == 12) {
                    capture(client,"all-twelve");
                    client.setScreen(null);
                    age = 0;
                }
                return;
            }
            if (scene == SCENES.length) {
                done = true;
                client.scheduleStop();
                return;
            }
            var view = SCENES[scene];
            if (age == 0) {
                client.setCameraEntity(client.player);
                client.options.hudHidden = view.perspective != Perspective.FIRST_PERSON;
                client.options.getMainArm().setValue(scene == 1 ? Arm.LEFT : Arm.RIGHT);
                client.options.setPerspective(view.perspective);
                client.options.getFov().setValue(70);
                ready = false;
                boolean first = scene == 0;
                client.getServer().execute(() -> {
                    var player = client.getServer().getPlayerManager().getPlayerList().getFirst();
                    if (first) courtyard(player);
                    player.getInventory().setStack(player.getInventory().selectedSlot,stack(view.weapon));
                    if (view.resonance) SchoolWeaponEffects.signCast(player,SignType.IGNI);
                    ready = true;
                });
            }
            age++;
            if (ready) {
                var player = client.player;
                player.setYaw(0);
                player.setPitch(view.perspective == Perspective.FIRST_PERSON ? 2 : 5);
                player.prevYaw = player.getYaw();
                player.prevPitch = player.getPitch();
                player.setHeadYaw(0);
                player.prevHeadYaw=0;
                if (view.perspective != Perspective.FIRST_PERSON) {
                    player.setBodyYaw(scene==2 ? -50 : -62);
                    player.prevBodyYaw=player.bodyYaw;
                }
            }
            if (ready && age >= 28 && client.player.getMainHandStack().isOf(stack(view.weapon).getItem())) {
                capture(client,view.name);
                scene++;
                age = 0;
            }
        } catch (Exception error) {
            error.printStackTrace();
            done = true;
            client.scheduleStop();
        }
    }

    private static void checkWeaponRegistry() throws ReflectiveOperationException {
        var registry = Class.forName("net.bettercombat.logic.WeaponRegistry");
        var lookup = registry.getMethod("getAttributes",ItemStack.class);
        for (String school : SCHOOLS) for(String metal : new String[]{"steel","silver"}) {
            String id = school+"_"+metal+"_sword";
            var attributes=lookup.invoke(null,stack(id));
            if (attributes==null || ((Object[])attributes.getClass().getMethod("attacks").invoke(attributes)).length==0)
                throw new IllegalStateException("Better Combat missing attack profile for "+id);
        }
        com.mojang.logging.LogUtils.getLogger().info("Verified Better Combat attack profiles for all twelve school swords");
    }

    private static void courtyard(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        var pos = player.getBlockPos().up();
        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false,world.getServer());
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false,world.getServer());
        world.setTimeOfDay(3250);
        for (int x=-10;x<=10;x++) for(int z=-9;z<=9;z++) {
            var floor = (x+z*3)%7==0 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS;
            if (Math.abs(x)<=1) floor = Blocks.POLISHED_ANDESITE;
            world.setBlockState(pos.add(x,-1,z),floor.getDefaultState());
        }
        for (int side : new int[]{-1,1}) {
            int z=side*7;
            for (int x=-9;x<=9;x++) for(int y=0;y<=4;y++) {
                boolean arch = Math.abs(x)<= (y<3?2:y==3?1:0) && y<4;
                var material = Math.abs(x)%4==1 ? Blocks.DEEPSLATE_BRICKS : Blocks.STONE_BRICKS;
                if (!arch) world.setBlockState(pos.add(x,y,z),material.getDefaultState());
            }
            for(int x : new int[]{-4,4}) {
                world.setBlockState(pos.add(x,0,z-side),Blocks.BARREL.getDefaultState());
                world.setBlockState(pos.add(x,1,z-side),Blocks.LANTERN.getDefaultState());
            }
        }
        player.teleport(world,pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,2);
    }

    private static ItemStack stack(String path) {
        return Registries.ITEM.get(Identifier.of("witchersbestiary",path)).getDefaultStack();
    }

    private static void capture(MinecraftClient client,String name) throws java.io.IOException {
        try (var image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            image.writeTo(Path.of("../"+name+".png"));
        }
    }

    private static final class Gallery extends Screen {
        Gallery() { super(Text.literal("School weapons")); }

        @Override public void render(DrawContext draw,int mouseX,int mouseY,float delta) {
            draw.fill(0,0,width,height,0xff151b20);
            int col = Math.min(110,(width-44)/SCHOOLS.length);
            int left = (width-col*SCHOOLS.length)/2;
            int top = Math.max(0,(height-365)/2);
            draw.drawText(textRenderer,"WITCHER'S BESTIARY  /  SIGNATURE WEAPONS",left,top+25,0xffd4b37f,false);
            draw.fill(left,top+44,width-left,top+45,0xff6c6253);
            int art = Math.min(95,col-9);
            for(int school=0;school<SCHOOLS.length;school++) {
                int x = left+school*col;
                draw.drawCenteredTextWithShadow(textRenderer,SCHOOL_LABELS[school],x+col/2,top+60,0xffe9e4da);
                for(int metal=0;metal<2;metal++) {
                    int y=top+78+metal*(art+28);
                    draw.fill(x+3,y,x+col-3,y+art,metal==0?0xff242b31:0xff2c353a);
                    var sword = stack(SCHOOLS[school]+(metal==0?"_steel_sword":"_silver_sword"));
                    var matrix=draw.getMatrices();
                    matrix.push();
                    matrix.translate(x+(col-art)/2f,y,0);
                    matrix.scale(art/16f,art/16f,1);
                    draw.drawItem(sword,0,0);
                    matrix.pop();
                    draw.drawCenteredTextWithShadow(textRenderer,metal==0?"Steel":"Silver",x+col/2,y+art+5,
                        metal==0?0xffadbac2:0xffcee2e9);
                }
            }
        }

        @Override public boolean shouldPause() { return false; }
    }
}
