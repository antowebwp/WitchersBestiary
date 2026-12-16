package com.witchersbestiary.test;

import com.mojang.authlib.GameProfile;
import com.witchersbestiary.client.signs.SignsClient;
import com.witchersbestiary.client.vfx.VfxManager;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.NoonwraithEntity;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignPackets;
import com.witchersbestiary.signs.SignType;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class SignsVfxReview {
    private static final boolean ATMOSPHERE = Boolean.getBoolean("witchersbestiary.arcaneAtmosphereReview");
    private record Scene(SignType sign, int form) {
        String name() { return sign.name().toLowerCase(Locale.ROOT) + "-" + form; }
    }
    private static final List<Scene> ALTERNATES = List.of(
            new Scene(SignType.YRDEN,1), new Scene(SignType.YRDEN,2), new Scene(SignType.YRDEN,3), new Scene(SignType.YRDEN,4),
            new Scene(SignType.QUEN,2), new Scene(SignType.QUEN,3),
            new Scene(SignType.AXII,1), new Scene(SignType.AXII,2), new Scene(SignType.AXII,3), new Scene(SignType.AXII,4));
    private final List<ZombieEntity> extraTargets = new ArrayList<>();
    private static final int ALTERNATE_START = 540;
    private static final int SCENE_TICKS = 37;
    private static final Vec3d FEET = new Vec3d(.5, -60, .5);
    private static final Path OUTPUT = Path.of("..", "screenshots");
    private final ArrayDeque<String> shots = new ArrayDeque<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final List<CompletableFuture<Void>> writes = new ArrayList<>();
    private boolean requested, prepared, finished, materialized;
    private int waited, age, materializedAt;
    private OtherClientPlayerEntity subject;
    private ZombieEntity zombie;
    private NoonwraithEntity specter;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            if (shots.isEmpty() || finished) return;
            var targets = new ArrayList<>(shots);
            shots.clear();
            var client = MinecraftClient.getInstance();
            try {
                var frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer());
                writes.add(CompletableFuture.runAsync(() -> {
                    try (frame) {
                        byte[] bytes = frame.getBytes();
                        for (var target : targets) {
                            var path = OUTPUT.resolve(target + ".png");
                            Files.createDirectories(path.getParent());
                            Files.write(path, bytes);
                        }
                    } catch (java.io.IOException failure) {
                        throw new CompletionException(failure);
                    }
                }, writer));
            } catch (Exception failure) {
                fail(client, failure);
            }
        });
    }

    private void tick(MinecraftClient client) {
        if (finished) return;
        try {
            if (++waited > 3200) throw new IllegalStateException("Signs VFX review timed out at " + age);
            if (!requested && client.getOverlay() == null) {
                requested = true;
                client.options.pauseOnLostFocus = false;
                client.options.hudHidden = true;
                client.options.getViewDistance().setValue(4);
                client.options.getMaxFps().setValue(45);
                client.createIntegratedServerLoader().createAndStart("SignsVfxReview",
                        new LevelInfo("Signs VFX Review", GameMode.CREATIVE, false, Difficulty.NORMAL, true,
                                new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(47, false, false),
                        lookup -> lookup.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT)
                                .createDimensionsRegistryHolder(), null);
            }
            if (client.player == null || client.getServer() == null || client.currentScreen != null || SignsClient.mastery == null) return;
            if (!prepared) {
                if (!SignsClient.mastery.integrated()) throw new IllegalStateException("Pufferfish's Skills is missing");
                server(client, this::prepare);
                subject = new OtherClientPlayerEntity(client.world,
                        new GameProfile(UUID.fromString("64f1bc11-86a3-4f66-87e0-3c11d33a2a19"), "SignsReview"));
                subject.setId(-17281);
                copyPlayerPose(client);
                client.world.addEntity(subject);
                prepared = true;
            }
            copyPlayerPose(client);
            ++age;
            if (age >= 16 && age < 45 && !materialized && client.world.getEntitiesByClass(NoonwraithEntity.class,
                    client.player.getBoundingBox().expand(5), NoonwraithEntity::isNoonwraithMaterialized).size() > 0) {
                materialized = true;
                materializedAt = age;
            }
            if (materialized && age == materializedAt + 5) shot("02-yrden-materialization");
            if (ATMOSPHERE) captureAtmosphere(client);
            else captureLegacySignReview(client);
            switch (age) {
                case 8 -> camera(client, FEET.add(0, .35, 0), new Vec3d(4.8, 4.65, -4.4));
                case 14 -> cast(client, SignType.YRDEN);
                case 18 -> shot("01-yrden-forming");
                case 42 -> shot("03-yrden-on-stepped-stone");
                case 53 -> server(client, player -> {
                    specter.discard();
                    spawnZombie(player);
                });
                case 233 -> camera(client, FEET.add(0, 1, .32), new Vec3d(3.2, 1.65, -3.1));
                case 236 -> cast(client, SignType.QUEN);
                case 245 -> shot("04-quen-normal");
                case 247 -> strike(client, 3);
                case 250 -> shot("05-quen-impact-shatter");
                case 264 -> server(client, player -> {
                    var tree = net.puffish.skillsmod.api.SkillsAPI.getCategory(
                            Identifier.of("witchersbestiary", "mastery_of_signs")).orElseThrow();
                    tree.getSkill("quen_technique_1").orElseThrow().unlock(player);
                });
                case 267 -> cast(client, SignType.QUEN);
                case 276 -> strike(client, 9);
                case 285 -> shot("06-quen-cracks");
                case 288 -> strike(client, 14);
                case 296 -> shot("07-quen-passive-blast");
                case 312 -> {
                    held(client, SignType.QUEN, 4);
                    camera(client, FEET.add(0, 1, .4), new Vec3d(3.2, 1.8, -3.3));
                }
                case 314 -> input(SignPackets.PRESS, SignType.QUEN);
                case 320, 326, 333 -> input(SignPackets.KEEP_HOLD, SignType.QUEN);
                case 334 -> shot("08-quen-held");
                case 336 -> strike(client, 4);
                case 339 -> shot("09-quen-held-impact");
                case 341 -> input(SignPackets.RELEASE, SignType.QUEN);
                case 352 -> {
                    if (VfxManager.counts().signs() != 0) throw new IllegalStateException("Quen release left a visual");
                }
                case 418 -> {
                    camera(client, FEET.add(0, 1.55, 1.63), new Vec3d(3.9, 1.27, .7));
                    server(client, player -> {
                        spawnZombie(player);
                        readyAxiiTarget(zombie);
                        cast(player, SignType.AXII, true);
                    });
                }
                case 425 -> shot("13-axii");
                case 496 -> server(client, player -> {
                    zombie.discard();
                    cast(player, SignType.AXII, false);
                });
                case 501 -> shot("14-axii-no-target");
                case 528 -> {
                    if (!ATMOSPHERE) complete(client);
                }
                default -> {}
            }
        } catch (Exception failure) {
            fail(client, failure);
        }
    }

    private void captureLegacySignReview(MinecraftClient client) {
        switch (age) {
            case 353 -> {
                camera(client, FEET.add(0, 1.28, 2.4), new Vec3d(6.7, 3.2, -.1));
                cast(client, SignType.IGNI);
            }
            case 358 -> shot("10-igni-cone");
            case 365 -> held(client, SignType.IGNI, 2);
            case 367 -> input(SignPackets.PRESS, SignType.IGNI);
            case 374, 382 -> input(SignPackets.KEEP_HOLD, SignType.IGNI);
            case 384 -> shot("11-igni-held");
            case 386 -> input(SignPackets.RELEASE, SignType.IGNI);
            case 396 -> cast(client, SignType.AARD);
            case 402 -> shot("12-aard");
            default -> {}
        }
    }

    private void captureAtmosphere(MinecraftClient client) throws Exception {
        clip("yrden-day", 16, 51);
        if (materialized) clip("yrden-specter", materializedAt, materializedAt+14);
        if (age == 60) {
            server(client, player -> player.getServerWorld().setTimeOfDay(17000));
            camera(client, FEET.add(0, .35, 0), new Vec3d(4.7, 3.2, -5.3));
        }
        clip("yrden-night", 88, 125);
        clip("yrden-fade", 207, 231);
        if (age == 231) server(client, player -> player.getServerWorld().setTimeOfDay(13050));
        clip("quen-shatter", 236, 262);
        clip("quen-burst", 267, 305);
        clip("quen-held", 323, 350);
        clip("axii", 420, 444);
        if (age < ALTERNATE_START) return;
        int offset = age-ALTERNATE_START;
        int index = offset/SCENE_TICKS;
        if (index >= ALTERNATES.size()) {
            if (offset > ALTERNATES.size()*SCENE_TICKS+8 && VfxManager.counts().signs()==0 && shots.isEmpty()) complete(client);
            return;
        }
        var scene = ALTERNATES.get(index);
        int frame=offset%SCENE_TICKS;
        if (frame==0) setupAlternate(client,scene);
        if (frame==7) {
            var mastery=SignsClient.mastery;
            if (mastery.form(scene.sign.ordinal(),0)!=scene.form)
                throw new IllegalStateException("Fixture did not equip "+scene.name());
            cast(client,scene.sign);
        }
        if (frame==10 && scene.sign==SignType.QUEN && scene.form==2) strike(client,4);
        if (frame==(scene.sign==SignType.YRDEN?19:13))
            shot("alternates/"+scene.name());
        if (frame==21 && scene.sign==SignType.QUEN) {
            server(client, player -> {
                player.changeGameMode(GameMode.SURVIVAL);
                SignManager.protect(player,player.getWorld().getDamageSources().mobAttack(zombie),40);
                player.changeGameMode(GameMode.CREATIVE);
            });
        }
    }

    private void clip(String name, int first, int last) {
        if (age>=first && age<=last && (age-first)%2==0)
            shots.addLast("clips/"+name+"/"+String.format(Locale.ROOT, "%04d", age-first));
    }

    private void setupAlternate(MinecraftClient client, Scene scene) {
        server(client, player -> {
            ready(player,scene.sign);
            extraTargets.forEach(ZombieEntity::discard);
            extraTargets.clear();
            spawnZombie(player);
            if (scene.sign==SignType.AXII) {
                readyAxiiTarget(zombie);
                for (int i=0; i<2; i++) {
                    var mob = EntityType.ZOMBIE.create(player.getServerWorld());
                    mob.setBaby(false);
                    mob.refreshPositionAndAngles(FEET.x+(i==0?1.18:-1.18),FEET.y,3.8,180,0);
                    readyAxiiTarget(mob);
                    player.getServerWorld().spawnEntity(mob);
                    extraTargets.add(mob);
                }
            }
            SignManager.sync(player);
        });
        SignsClient.send(5,scene.sign.ordinal()*16+scene.form);
        if (scene.sign==SignType.YRDEN)
            camera(client,FEET.add(0,.35,0),new Vec3d(5.9,7.3,-4.8));
        else if (scene.sign==SignType.QUEN)
            camera(client,FEET.add(0,.91,.35),new Vec3d(3.9,2.1,-3.3));
        else
            camera(client,FEET.add(0,1.55,1.85),new Vec3d(4.5,1.78,.79));
    }

    private static void readyAxiiTarget(ZombieEntity mob) {
        mob.setAiDisabled(false);
        mob.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(0);
    }

    private void complete(MinecraftClient client) throws Exception {
        if (!materialized || !shots.isEmpty() || VfxManager.counts().signs()!=0)
            throw new IllegalStateException("Materialization, captures or effect cleanup incomplete");
        writes.forEach(CompletableFuture::join);
        writer.shutdown();
        String signs = ATMOSPHERE ? "Yrden, Quen and Axii" : "All five signs";
        Files.writeString(OUTPUT.resolve("complete.txt"), signs + " captured with no live VFX after the review."
                + (ATMOSPHERE ? " Captured " + ALTERNATES.size() + " additional forms." : ""));
        finished=true;
        client.scheduleStop();
    }

    private void prepare(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        world.setTimeOfDay(ATMOSPHERE ? 4200 : 12650);
        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, player.getServer());
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, player.getServer());
        for (int x = -12; x <= 12; x++) for (int z = -10; z <= 12; z++)
            world.setBlockState(new BlockPos(x, -61, z), ((x + z) % 7 == 0
                    ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS).getDefaultState());
        for (int z = -2; z < 3; z++) world.setBlockState(new BlockPos(-2, -60, z), Blocks.STONE_BRICK_SLAB.getDefaultState());
        world.setBlockState(new BlockPos(2, -60, -2), Blocks.STONE_BRICKS.getDefaultState());
        player.teleport(world, FEET.x, FEET.y, FEET.z, 0, 0);
        player.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(1);
        specter = ModEntities.NOONWRAITH.create(world);
        specter.setAiDisabled(true);
        specter.refreshPositionAndAngles(.52, -60, 2.22, 180, 0);
        world.spawnEntity(specter);
        var state = SignManager.state(player);
        for (var sign : SignType.values()) state.learn(sign);
        var tree = net.puffish.skillsmod.api.SkillsAPI.getCategory(
                Identifier.of("witchersbestiary", "mastery_of_signs")).orElseThrow();
        tree.addExtraPoints(player, 16);
        for (var node : new String[]{"quen_technique", "igni_technique_2", "yrden_range"})
            tree.getSkill(node).orElseThrow().unlock(player);
        if (ATMOSPHERE) {
            for (var scene : ALTERNATES) {
                String skill = scene.sign.name().toLowerCase(Locale.ROOT) + "_technique";
                if (scene.form < 4) skill += "_" + scene.form;
                tree.getSkill(skill).orElseThrow().unlock(player);
            }
        }
        SignManager.sync(player);
        SignManager.syncMastery(player);
    }

    // A detached camera hides the local player model in vanilla world rendering.
    private void copyPlayerPose(MinecraftClient client) {
        var player = client.player;
        subject.refreshPositionAndAngles(player.getX(), player.getY(), player.getZ(), player.getYaw(), player.getPitch());
        subject.prevYaw = player.prevYaw;
        subject.setBodyYaw(player.getBodyYaw());
        subject.prevBodyYaw = player.prevBodyYaw;
        subject.setHeadYaw(player.getHeadYaw());
        subject.prevHeadYaw = player.prevHeadYaw;
    }

    private void spawnZombie(ServerPlayerEntity player) {
        if (zombie != null) zombie.discard();
        var world = player.getServerWorld();
        zombie = EntityType.ZOMBIE.create(world);
        zombie.setAiDisabled(true);
        zombie.setBaby(false);
        zombie.refreshPositionAndAngles(.5, -60, 3.0, 180, 0);
        world.spawnEntity(zombie);
    }

    private static void cast(MinecraftClient client, SignType sign) {
        server(client, player -> cast(player, sign, true));
    }

    private static void cast(ServerPlayerEntity player, SignType sign, boolean accepted) {
        ready(player, sign);
        if (SignManager.cast(player, player.getServer().getTicks()) != accepted)
            throw new IllegalStateException("Unexpected cast result for " + sign);
    }

    private static void held(MinecraftClient client, SignType sign, int form) {
        server(client, player -> {
            ready(player, sign);
            SignManager.sync(player);
            SignManager.syncMastery(player);
        });
        SignsClient.send(5, sign.ordinal() * 16 + 5 + form);
    }

    private static void ready(ServerPlayerEntity player, SignType sign) {
        var state = SignManager.state(player);
        for (int i = 0; i < 400; i++) state.tick();
        state.select(sign);
        player.setYaw(0);
        player.setPitch(0);
    }

    private void strike(MinecraftClient client, float damage) {
        server(client, player -> {
            player.changeGameMode(GameMode.SURVIVAL);
            player.damage(player.getWorld().getDamageSources().mobAttack(zombie), damage);
            player.changeGameMode(GameMode.CREATIVE);
            player.setHealth(player.getMaxHealth());
        });
    }

    private static void input(int action, SignType sign) {
        SignsClient.send(action, sign.ordinal());
    }

    private static void server(MinecraftClient client, Consumer<ServerPlayerEntity> task) {
        var server = client.getServer();
        server.submit(() -> task.accept(server.getPlayerManager().getPlayerList().getFirst())).join();
    }

    private static void camera(MinecraftClient client, Vec3d focus, Vec3d offset) {
        var eye = focus.add(offset);
        var direction = focus.subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, direction.horizontalLength()));
        var camera = new ArmorStandEntity(client.world, eye.x, eye.y, eye.z);
        var position = eye.add(direction.normalize().multiply(4));
        client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        camera.refreshPositionAndAngles(position.x, position.y - camera.getStandingEyeHeight(), position.z, yaw, pitch);
        camera.setHeadYaw(yaw);
        camera.prevHeadYaw = yaw;
        camera.prevPitch = pitch;
        client.setCameraEntity(camera);
    }

    private void shot(String name) {
        if (VfxManager.counts().signs() == 0) throw new IllegalStateException("Missing VFX for " + name);
        shots.addLast(name);
    }

    private void fail(MinecraftClient client, Exception failure) {
        failure.printStackTrace();
        writer.shutdown();
        try {
            Files.createDirectories(OUTPUT);
            Files.writeString(OUTPUT.resolve("failed.txt"), failure.toString());
        } catch (java.io.IOException writeFailure) {
            failure.addSuppressed(writeFailure);
        }
        finished = true;
        client.scheduleStop();
    }
}
