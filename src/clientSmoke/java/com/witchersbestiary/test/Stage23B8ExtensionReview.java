package com.witchersbestiary.test;

import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.client.merchant.MerchantScreen;
import com.witchersbestiary.client.notes.NoteScreen;
import com.witchersbestiary.merchant.ArcaneMerchant;
import com.witchersbestiary.merchant.ArcaneMerchants;
import com.witchersbestiary.notes.NoteContent;
import com.witchersbestiary.notes.NoteStyle;
import com.witchersbestiary.notes.TornPageItem;
import com.witchersbestiary.registry.ModDataComponents;
import com.witchersbestiary.registry.ModItems;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ScrollableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;
import org.lwjgl.glfw.GLFW;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

final class Stage23B8ExtensionReview {
    private static final String TITLE = "Letter from the crossing";
    private static final String FIRST = "The crossing is closed until dawn.\nTake the north road around the ford.";
    private static final String SECOND = "Deliver the sealed order to the gatekeeper.";
    private static final int PORTRAIT_TICKS = 166;
    private static final String[] WALK_BONES = {"leg_left","leg_right","boot_left","boot_right"};
    private final ArcaneMerchant[] merchants = new ArcaneMerchant[3];
    private final Sample[] samples = {new Sample(),new Sample(),new Sample()};
    private final Set<String> captures = new HashSet<>();
    private boolean requested, ready, done, trade;
    private int clock, notePhase, nextAt, merchantTick;
    private String shot;

    private static final class Sample {
        private float low = 2, high;
        private boolean closed, reopened, plantedStop;
        private final float[] min = {10,10,10,10}, max = {-10,-10,-10,-10};

        boolean moved() {
            for (int i=0;i<min.length;i++) if(max[i]-min[i]<.14) return false;
            return true;
        }
    }

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            if (merchantTick<=0) return;
            var client=MinecraftClient.getInstance();
            if (shot!=null) { capture(client,shot);shot=null; }
            int id=(merchantTick-1)/PORTRAIT_TICKS;
            if (id>=merchants.length||client.world==null
                    ||!(client.world.getEntityById(merchants[id].getId()) instanceof ArcaneMerchant entity)) return;
            if (!(client.getEntityRenderDispatcher().getRenderer(entity) instanceof GeoEntityRenderer<?> renderer)) return;
            var rig=renderer.getGeoModel().getAnimationProcessor();
            var torso=rig.getBone("torso");
            if (torso==null) return;
            var ctrl=entity.getAnimatableInstanceCache().getManagerForId(entity.getId()).getAnimationControllers().get("merchant");
            var animation=ctrl==null?null:ctrl.getCurrentAnimation();
            if (animation==null) return;
            var sample=samples[id];
            int now=(merchantTick-1)%PORTRAIT_TICKS;
            if(now<111&&animation.animation().name().endsWith(".idle")){
                sample.low=Math.min(sample.low,torso.getScaleZ());
                sample.high=Math.max(sample.high,torso.getScaleZ());
                var lid=rig.getBone("lid_left");
                if(!lid.isHidden()&&lid.getScaleY()>.80f){
                    sample.closed=true;
                    capture(client,"merchant-blink-"+name(id));
                } else if(sample.closed&&lid.isHidden()) sample.reopened=true;
            }
            if(now>=112&&now<151&&animation.animation().name().endsWith(".walk")){
                for(int i=0;i<WALK_BONES.length;i++){
                    float angle=rig.getBone(WALK_BONES[i]).getRotX();
                    sample.min[i]=Math.min(sample.min[i],angle);
                    sample.max[i]=Math.max(sample.max[i],angle);
                }
                if(sample.moved()) capture(client,"merchant-walk-"+name(id));
            }
            if(now>=159&&entity.groundSpeed()==0&&animation.animation().name().endsWith(".idle")) sample.plantedStop=true;
        });
    }

    private void tick(MinecraftClient client) {
        if(done)return;
        if(++clock>1650)throw new IllegalStateException("Stage 23B.8 extension timed out at note "+notePhase+" merchant "+merchantTick);
        if(!requested&&client.getOverlay()==null){
            requested=true;
            client.options.pauseOnLostFocus=false;
            client.options.getViewDistance().setValue(5);
            client.options.getGuiScale().setValue(2);
            client.createIntegratedServerLoader().createAndStart("Stage23B8Extension",
                    new LevelInfo("Document and merchant motion review",GameMode.CREATIVE,false,Difficulty.NORMAL,
                            true,new GameRules(),DataConfiguration.SAFE_MODE),new GeneratorOptions(2838,false,false),
                    r->r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),null);
            return;
        }
        if(client.player==null||client.getServer()==null||client.world==null)return;
        var server=client.getServer();
        if(!ready){
            server.submit(()->{
                var observer=server.getPlayerManager().getPlayerList().getFirst();
                var world=observer.getServerWorld();
                world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false,server);
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false,server);
                world.setTimeOfDay(3300);
                observer.teleport(world,.5,-59,3,180,0);
                observer.getInventory().setStack(0,ModItems.TORN_PAGE.getDefaultStack());
                var sample=ModItems.TORN_PAGE.getDefaultStack();
                sample.set(ModDataComponents.NOTE_CONTENT,new NoteContent("Notes on moonwort",
                        List.of("Dried moonwort keeps its scent when stored in a dark flask.\nAdd the sprig last to avoid clouding the extract."),
                        true,Optional.empty(),NoteStyle.ALCHEMIST));
                observer.getInventory().setStack(1,sample);
                observer.playerScreenHandler.sendContentUpdates();
                for(int i=0;i<merchants.length;i++){
                    var market=ArcaneMerchants.TYPE.create(world);
                    var tag=new NbtCompound();
                    tag.putByte("MerchantOutfit",(byte)i);
                    market.readCustomDataFromNbt(tag);
                    market.refreshPositionAndAngles((i-1)*11+.5,-60,9.5,0,0);
                    market.setBodyYaw(0);market.setHeadYaw(0);market.setAiDisabled(true);
                    world.spawnEntity(market);
                    merchants[i]=market;
                }
            }).join();
            ready=true;
            return;
        }
        if(notePhase<16){
            if(clock>=nextAt) stageNote(client);
            return;
        }
        int now=merchantTick%PORTRAIT_TICKS;
        int id=merchantTick/PORTRAIT_TICKS;
        if(id<merchants.length){
            if(!(client.world.getEntityById(merchants[id].getId()) instanceof ArcaneMerchant entity))return;
            if(entity.outfit().ordinal()!=id)throw new IllegalStateException("Outfit was not tracked");
            if(now==1)client.options.hudHidden=true;
            if(now==28)shot="merchant-idle-"+name(id);
            if(now==109)server.submit(()->merchants[id].setAiDisabled(false)).join();
            if(now>=110&&now<151)server.submit(()->merchants[id].setVelocity(0,merchants[id].getVelocity().y,.09)).join();
            if(now==151)server.submit(()->{
                var target=merchants[id];
                target.getNavigation().stop();target.setAiDisabled(true);target.setVelocity(Vec3d.ZERO);
            }).join();
            if(now<108)GriffinReview.camera(client,entity.getPos().add(0,1.52,.04),new Vec3d(.43,.13,1.46));
            else GriffinReview.camera(client,entity.getPos().add(0,1.00,0),new Vec3d(2.13,.14,2.30));
        }
        merchantTick++;
        int tail=merchantTick-PORTRAIT_TICKS*merchants.length;
        if(tail==4)server.submit(()->{
            for(int i=0;i<merchants.length;i++){
                var merchant=merchants[i];
                merchant.refreshPositionAndAngles((i-1)*2.2+.5,-60,11.5,0,0);
                merchant.setBodyYaw(0);merchant.setHeadYaw(0);
            }
            var observer=server.getPlayerManager().getPlayerList().getFirst();
            observer.teleport(server.getOverworld(),-1.7,-60,13.9,180,0);
        }).join();
        if(tail==12) {
            GriffinReview.camera(client,new Vec3d(.5,-59,11.5),new Vec3d(.45,.25,4.85));
            shot="merchant-lineup";
        }
        if(tail==24&&client.world.getEntityById(merchants[0].getId()) instanceof ArcaneMerchant entity){
            client.setCameraEntity(client.player);
            client.interactionManager.interactEntity(client.player,entity,Hand.MAIN_HAND);
        }
        if(tail>24&&client.currentScreen instanceof MerchantScreen)trade=true;
        if(tail==61){
            done=true;
            WitchersBestiary.LOGGER.info("Extension screenshots={}, merchant trade={}, motion={}",captures,trade,
                    Arrays.stream(samples).map(s->"blink="+s.reopened+" breath="+(s.high-s.low)+" gait="+s.moved()+" stop="+s.plantedStop).toList());
            if(!trade||Arrays.stream(samples).anyMatch(s->!s.reopened||s.high-s.low<.024||!s.moved()||!s.plantedStop))
                throw new IllegalStateException("Merchant motion or trade was missed");
            client.scheduleStop();
        }
    }

    private void stageNote(MinecraftClient client) {
        var held=TornPageItem.content(client.player.getMainHandStack());
        if(notePhase==0||notePhase==13){
            if(!client.player.getMainHandStack().isOf(ModItems.TORN_PAGE)
                    ||notePhase==13&&held.style()!=NoteStyle.ALCHEMIST)return;
            client.interactionManager.interactItem(client.player,Hand.MAIN_HAND);
            advance();
            return;
        }
        if(!(client.currentScreen instanceof NoteScreen screen)){
            if(notePhase==7){
                client.interactionManager.interactItem(client.player,Hand.MAIN_HAND);
                advance();
            }
            return;
        }
        switch(notePhase){
            case 1 -> {
                screen.children().stream().filter(TextFieldWidget.class::isInstance).map(TextFieldWidget.class::cast)
                        .findFirst().orElseThrow().setText(TITLE);
                type(screen,FIRST);
                press(screen,"add");
                type(screen,SECOND);
                press(screen,"appearance");
            }
            case 2 -> capture(client,"note-appearance");
            case 3 -> { press(screen,"style.torn"); press(screen,"save"); }
            case 4 -> {
                if(held.style()!=NoteStyle.TORN||!held.pages().equals(List.of(FIRST,SECOND))||!held.title().equals(TITLE))return;
                capture(client,"note-torn");
            }
            case 5 -> screen.close();
            case 8 -> { press(screen,"appearance"); press(screen,"style.sealed"); press(screen,"finish"); }
            case 9 -> press(screen,"finish");
            case 10 -> {
                if(!held.finished()||held.style()!=NoteStyle.SEALED)return;
                if(!held.pages().equals(List.of(FIRST,SECOND))||!held.title().equals(TITLE)
                        ||screen.children().stream().anyMatch(TextFieldWidget.class::isInstance)
                        ||screen.children().stream().filter(ButtonWidget.class::isInstance).map(ButtonWidget.class::cast)
                                .anyMatch(button->button.getMessage().equals(label("appearance"))))
                    throw new IllegalStateException("Sealed note lost text or remained editable");
                capture(client,"note-sealed");
            }
            case 11 -> {screen.close();client.player.getInventory().selectedSlot=1;}
            case 14 -> capture(client,"note-alchemist");
            case 15 -> screen.close();
            default -> { }
        }
        advance();
    }

    private void advance(){
        notePhase=switch(notePhase){case 5->7;case 11->13;default->notePhase+1;};
        nextAt=clock+9;
    }

    private static void type(NoteScreen screen,String value){
        var area=screen.children().stream().filter(ScrollableWidget.class::isInstance)
                .map(ScrollableWidget.class::cast).findFirst().orElseThrow();
        screen.mouseClicked(area.getX()+6,area.getY()+6,0);
        for(char character:value.toCharArray()){
            if(character=='\n') screen.keyPressed(GLFW.GLFW_KEY_ENTER,0,0);
            else screen.charTyped(character,0);
        }
    }

    private static void press(NoteScreen screen,String key){
        var label=label(key).getString();
        var button=screen.children().stream().filter(ButtonWidget.class::isInstance).map(ButtonWidget.class::cast)
                .filter(b->b.active&&b.visible&&b.getMessage().getString().equals(label)).findFirst().orElseThrow();
        screen.mouseClicked(button.getX()+4,button.getY()+4,0);
    }

    private static Text label(String key){return Text.translatable("screen.witchersbestiary.note."+key);}
    private static String name(int id){return ArcaneMerchant.Outfit.values()[id].name().toLowerCase(Locale.ROOT);}

    private void capture(MinecraftClient client,String name){
        if(!captures.add(name))return;
        try(var image=ScreenshotRecorder.takeScreenshot(client.getFramebuffer())){
            image.writeTo(Path.of("..",name+".png"));
        }catch(IOException error){throw new IllegalStateException(error);}
    }
}
