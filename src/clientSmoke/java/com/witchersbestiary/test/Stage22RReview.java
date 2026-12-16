package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.HigherVampireEntity;
import com.witchersbestiary.equipment.armory.SchoolArmor;
import com.witchersbestiary.unicorn.UnicornEntity;
import com.witchersbestiary.unicorn.Unicorns;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.EulerAngle;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

/** Real framebuffer evidence from a single isolated flat world. */
final class Stage22RReview {
    private static final boolean REVISION=Boolean.getBoolean("witchersbestiary.armorRevision");
    private static final int VARIANTS = SchoolArmor.School.values().length * 3;
    private static final int ARMOR_SHOTS = REVISION ? 33 : VARIANTS + 2;
    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final String[] PIECES = {"helmet","chestplate","leggings","boots"};
    private static final String[] TIERS = {"","enhanced_","mastercrafted_"};
    private static final String[] SCENES = {"horn-idle", "horn-healing", "horn-after-healing", "whistle",
            "vampire-transform", "cocoon", "cocoon-cracked", "cocoon-broken"};
    private static final int LIMIT = Boolean.getBoolean("witchersbestiary.stage22rArmorOnly") ? ARMOR_SHOTS : ARMOR_SHOTS + SCENES.length;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ArrayList<CompletableFuture<Void>> frames = new ArrayList<>();

    private net.minecraft.client.network.OtherClientPlayerEntity subjectModel;
    private int ticks, requestAt = -1, capturedAge = -1;
    private int index = Boolean.getBoolean("witchersbestiary.stage22rVampireOnly") ? ARMOR_SHOTS + 4 : 0;
    private volatile int ready = -1;
    private volatile String failure;
    private volatile Vec3d origin, whistleFocus;
    private boolean worldRequested, finished;
    private UnicornEntity unicorn;
    private HigherVampireEntity vampire;
    private ArmorStandEntity stand;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> capture());
    }

    private void tick(MinecraftClient client) {
        if (finished) return;
        try {
            if (++ticks > 1700) throw new IllegalStateException("Stage 22R capture timeout at " + index);
            if (failure != null) throw new IllegalStateException(failure);
            if (!worldRequested && client.getOverlay() == null) {
                worldRequested = true;
                client.options.pauseOnLostFocus = false;
                client.options.hudHidden = true;
                client.options.getViewDistance().setValue(4);
                client.options.getMaxFps().setValue(120);
                client.createIntegratedServerLoader().createAndStart("Stage22R",
                        new LevelInfo("Stage 22R Render Review", GameMode.CREATIVE, false, Difficulty.NORMAL,
                                true, new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(22,false,false),
                        r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(), null);
                return;
            }
            if (client.player == null || client.currentScreen != null) return;
            if (index == LIMIT) {
                if (!frames.stream().allMatch(CompletableFuture::isDone)) return;
                frames.forEach(CompletableFuture::join);
                Files.writeString(Path.of(LIMIT == ARMOR_SHOTS ? "../armor-reshoot.txt" : "../result.txt"), "Captured requested review frames.");
                stop(client);
                return;
            }
            if (requestAt < 0) {
                requestAt = ticks;
                capturedAge = -1;
                int scene = index;
                client.getServer().execute(() -> {
                    try {
                        prepare(client.getServer().getPlayerManager().getPlayerList().getFirst(), scene);
                        ready = scene;
                    } catch (Exception error) {
                        failure = error.toString();
                    }
                });
                return;
            }
            if (ready != index) return;
            int age = ticks - requestAt;
            if (age == 3 || age == 4 || (REVISION && age>=5 && age<=8)) camera(client);
            int cutoff = switch (index - ARMOR_SHOTS) {
                case 4 -> 115;
                case 5, 6 -> 18;
                default -> 18;
            };
            if (age >= cutoff) {
                index++;
                requestAt = -1;
            }
        } catch (Exception error) {
            error.printStackTrace();
            stop(client);
        }
    }

    private static int variant(int scene){
        if(scene<18)return scene;
        if(scene<24)return (scene-18)*3+2;
        return new int[]{14,11,17,8,2,5,14,14,11}[scene-24];
    }

    private static String label(int scene){
        if(scene>=24)return new String[]{"walk","run","crouch","jump","swing","mixed","first","attack","pair"}[scene-24];
        int id=variant(scene);
        return SchoolArmor.School.values()[id/3].name().toLowerCase(Locale.ROOT)+"-"+(scene>=18?"helm":id%3);
    }

    private void prepare(ServerPlayerEntity player, int scene) {
        var world = player.getServerWorld();
        if (origin == null) {
            origin = player.getPos();
            world.getServer().getTickManager().setTickRate(10);
            world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, world.getServer());
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, world.getServer());
            world.setTimeOfDay(4500);
            var foot = player.getBlockPos();
            for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++)
                world.setBlockState(foot.add(x,-1,z), Blocks.STONE_BRICKS.getDefaultState());
            if (scene < ARMOR_SHOTS) {
                stand = new ArmorStandEntity(world, origin.x + 1.2, origin.y, origin.z + 1.65);
                stand.setYaw(180);
                world.spawnEntity(stand);
            }
            player.teleport(world,origin.x - 1.2, origin.y, origin.z + 1.65,180,0);
            player.setHeadYaw(180);
        }
        if (scene < ARMOR_SHOTS) {
            int id = REVISION ? variant(scene) : Math.min(scene, VARIANTS-1);
            String school = SchoolArmor.School.values()[id / 3].name().toLowerCase(Locale.ROOT);
            for (int i = 0; i < SLOTS.length; i++) {
                int part=REVISION && scene==29 ? new int[]{5,13,9,8}[i] : id;
                String family=SchoolArmor.School.values()[part/3].name().toLowerCase(Locale.ROOT);
                var item = Registries.ITEM.get(Identifier.of("witchersbestiary",family + "_" + TIERS[part%3] + PIECES[i]));
                if (!(item instanceof SchoolArmor)) throw new IllegalStateException("No matching school armor");
                var result=new ItemStack(item);
                if(REVISION && (scene==13 || scene==14) && i==0){
                    var table=new net.minecraft.screen.SmithingScreenHandler(1,player.getInventory(),
                        net.minecraft.screen.ScreenHandlerContext.create(world,player.getBlockPos()));
                    table.getSlot(0).setStack(Registries.ITEM.get(Identifier.of("witchersbestiary","viper_"+TIERS[id%3]+"template")).getDefaultStack());
                    table.getSlot(1).setStack(player.getEquippedStack(SLOTS[i]).copy());
                    table.getSlot(2).setStack(Registries.ITEM.get(Identifier.of("witchersbestiary",scene==13?"venom_gland":"gravebound_steel_fragment")).getDefaultStack());
                    table.updateResult();
                    result=table.getSlot(3).getStack().copy();
                    if(!result.isOf(item))throw new IllegalStateException("Smithing result "+result);
                    System.out.println("R3 smithing "+result);
                }
                player.equipStack(SLOTS[i],result);
                stand.equipStack(SLOTS[i], new ItemStack(item));
            }
            if(REVISION){
                if(scene==0)stand.discard();
                if(scene>=30)player.equipStack(EquipmentSlot.MAINHAND,
                    Registries.ITEM.get(Identifier.of("witchersbestiary","viper_steel_sword")).getDefaultStack());
                return;
            }
            player.equipStack(EquipmentSlot.MAINHAND,new ItemStack(Registries.ITEM.get(
                Identifier.of("witchersbestiary",school+(id%3==1?"_silver_sword":"_steel_sword")))));
            if (scene == VARIANTS+1) {
                stand.setHeadRotation(new EulerAngle(17,25,-7));
                stand.setBodyRotation(new EulerAngle(0,-11,0));
                stand.setLeftArmRotation(new EulerAngle(-34,0,-25));
                stand.setRightArmRotation(new EulerAngle(32,0,16));
                stand.setLeftLegRotation(new EulerAngle(-11,0,-5));
                stand.setRightLegRotation(new EulerAngle(17,0,5));
            }
            return;
        }
        int subject = scene - ARMOR_SHOTS;
        if (subject == 0) {
            stand.discard();
            for (var slot : SLOTS) player.equipStack(slot, ItemStack.EMPTY);
            unicorn = Unicorns.TYPE.create(world);
            if (unicorn == null) throw new IllegalStateException("Unicorn creation failed");
            unicorn.refreshPositionAndAngles(origin.x,origin.y,origin.z + 2,160,0);
            unicorn.setAiDisabled(true);
            unicorn.bondWithPlayer(player);
            world.spawnEntity(unicorn);
            unicorn.saddle(new ItemStack(Items.SADDLE), null);
            unicorn.equipBodyArmor(new ItemStack(Items.DIAMOND_HORSE_ARMOR));
        } else if (subject == 1) {
            player.setHealth(8);
            if (!unicorn.healOwner(world)) throw new IllegalStateException("Unicorn healing fixture rejected");
        } else if (subject == 2) {
            player.setHealth(player.getMaxHealth());
        } else if (subject == 3) {
            var whistle = new ItemStack(Unicorns.WHISTLE);
            player.setStackInHand(Hand.MAIN_HAND, whistle);
            player.setSneaking(true);
            unicorn.interactMob(player,Hand.MAIN_HAND);
            player.setSneaking(false);
            var uuid = unicorn.getUuid();
            unicorn.setPosition(unicorn.getPos().add(15,0,0));
            if (!whistle.getItem().use(world, player, Hand.MAIN_HAND).getResult().isAccepted()
                    || world.getEntity(uuid) != unicorn || unicorn.squaredDistanceTo(player) > 45)
                throw new IllegalStateException("Original unicorn not summoned");
            whistleFocus = unicorn.getPos();
        } else if (subject == 4) {
            if (unicorn != null) unicorn.discard();
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            vampire = ModEntities.HIGHER_VAMPIRE.create(world);
            if (vampire == null) throw new IllegalStateException("Vampire creation failed");
            vampire.refreshPositionAndAngles(origin.x,origin.y,origin.z + 2,180,0);
            vampire.setBodyYaw(180);
            vampire.setHeadYaw(180);
            world.spawnEntity(vampire);
            vampire.damage(world.getDamageSources().genericKill(), 10000);
            if (Math.abs(vampire.getHealth()/vampire.getMaxHealth() - .65) > .001)
                throw new IllegalStateException("First transition health limit missing");
        } else if (subject == 5) {
            if (!vampire.isHybrid() || vampire.isTransforming()) throw new IllegalStateException("Hybrid did not finish");
            var save = vampire.writeNbt(new net.minecraft.nbt.NbtCompound());
            save.putBoolean("FinalPhase",true);
            vampire.readNbt(save);
            vampire.timeUntilRegen = 0;
            vampire.damage(world.getDamageSources().playerAttack(player), 2000);
            if (!vampire.isCocooned()) throw new IllegalStateException("Cocoon did not activate");
        } else if (subject == 6) {
            float hp = vampire.getHealth();
            vampire.damage(world.getDamageSources().playerAttack(player), 49);
            if (!vampire.isCocooned() || vampire.getHealth() != hp) throw new IllegalStateException("Cocoon did not absorb melee");
        } else {
            vampire.damage(world.getDamageSources().playerAttack(player), 200);
            if (vampire.isCocooned()) throw new IllegalStateException("Cocoon did not break");
        }
    }

    private void camera(MinecraftClient client) {
        if (!REVISION && index < VARIANTS) {
            client.setCameraEntity(client.player);
            client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT);
            client.player.setYaw(180);
            client.player.setHeadYaw(180);
            client.player.setPitch(0);
            return;
        }
        client.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
        var focus = index == ARMOR_SHOTS+3 && whistleFocus != null ? whistleFocus.add(0,1.1,0) : origin.add(0, index >= ARMOR_SHOTS+4 ? 1.6 : 1.1, 1.7);
        var eye = focus.add(index == VARIANTS ? 5.4 : .0, .25, index == VARIANTS ? -1.2 : -5.3);
        if(REVISION){
            client.options.hudHidden = index != 30;
            if(index==30 || index==31){
                client.setCameraEntity(client.player);
                client.options.setPerspective(index==30?net.minecraft.client.option.Perspective.FIRST_PERSON:
                    net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT);
                client.player.setYaw(180);
                client.player.setPitch(0);
                if(ticks-requestAt==4){
                    var key=net.minecraft.client.util.InputUtil.Type.MOUSE.createFromCode(0);
                    net.minecraft.client.option.KeyBinding.onKeyPressed(key);
                }
                return;
            }
            int view=index<18?0:index<24?4:3;
            double angle=switch(view){case 1->Math.PI/2;case 2->Math.PI;case 3,4->Math.PI/4;default->0;};
            double distance=view==4?1.25:2.46;
            var feet=origin.add(-3.2,0,1.65);
            if(subjectModel==null){
                subjectModel=new net.minecraft.client.network.OtherClientPlayerEntity(client.world,
                    new com.mojang.authlib.GameProfile(java.util.UUID.fromString("64f1bc11-86a3-4f66-87e0-3c11d33a2a19"),"ArmorReview"));
                subjectModel.setId(-17281);
                subjectModel.refreshPositionAndAngles(feet.x,feet.y,feet.z,180,0);
                subjectModel.setHeadYaw(180);
                subjectModel.setBodyYaw(180);
                subjectModel.prevYaw=subjectModel.prevHeadYaw=subjectModel.prevBodyYaw=180;
                client.world.addEntity(subjectModel);
            }
            if(index==32){
                focus=feet.add(1,1.08,0);
                eye=focus.add(0,.12,-2.71);
            }else{
            for(var slot:SLOTS)subjectModel.equipStack(slot,client.player.getEquippedStack(slot).copy());
            for(int i=0;i<4;i++){
                int expected=index==29?new int[]{5,13,9,8}[i]:variant(index);
                if(!(subjectModel.getEquippedStack(SLOTS[i]).getItem() instanceof SchoolArmor armor)
                    || armor.school().ordinal()*3+armor.tier()!=expected){
                    if(ticks-requestAt>=7)throw new IllegalStateException("Armor sync "+index+" "+i);
                    return;
                }
            }
            subjectModel.setPose(index==26?net.minecraft.entity.EntityPose.CROUCHING:net.minecraft.entity.EntityPose.STANDING);
            subjectModel.setSneaking(index==26);
            subjectModel.setSprinting(index==25);
            if(index==24 || index==25 || index==27)
                subjectModel.limbAnimator.updateLimbs(index==24?.55f:1f,1f);
            if(index==27)subjectModel.setPosition(feet.add(0,.42,0));
            if(index==28){
                subjectModel.setPosition(feet);
                subjectModel.equipStack(EquipmentSlot.MAINHAND,Registries.ITEM.get(Identifier.of("witchersbestiary","griffin_steel_sword")).getDefaultStack());
                if(ticks-requestAt==4)subjectModel.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            }
            focus=feet.add(0,view==4?1.66:index==27?1.38:1.04,0);
            eye=focus.add(Math.sin(angle)*distance,view==4?.06:.12,-Math.cos(angle)*distance);
            }
        }
        var aim = focus.subtract(eye);
        var marker = new ArmorStandEntity(client.world,eye.x,eye.y,eye.z);
        float yaw = (float)Math.toDegrees(Math.atan2(-aim.x,aim.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(aim.y,aim.horizontalLength()));
        marker.refreshPositionAndAngles(eye.x,eye.y-marker.getStandingEyeHeight(),eye.z,yaw,pitch);
        marker.setHeadYaw(yaw);
        marker.prevYaw = marker.prevHeadYaw = yaw;
        marker.prevPitch = pitch;
        client.setCameraEntity(marker);
    }

    private void capture() {
        if (finished || index >= LIMIT || requestAt < 0 || ready != index) return;
        int age = ticks-requestAt;
        boolean animated = index >= ARMOR_SHOTS+4;
        if (age < (index == ARMOR_SHOTS+2 ? 12 : 7) || (animated ? age <= capturedAge || age > 25 : capturedAge >= 0)) return;
        capturedAge = age;
        String name = REVISION ? label(index) : index < ARMOR_SHOTS ? "armor-" + index
                : SCENES[index-ARMOR_SHOTS] + (animated ? "-" + age : "");
        var image = ScreenshotRecorder.takeScreenshot(MinecraftClient.getInstance().getFramebuffer());
        frames.add(CompletableFuture.runAsync(() -> {
            try (image) {
                image.writeTo(Path.of("../" + name + ".png"));
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        },io));
    }

    private void stop(MinecraftClient client) {
        finished = true;
        io.shutdown();
        client.scheduleStop();
    }
}
