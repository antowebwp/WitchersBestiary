package com.witchersbestiary.test;

import com.witchersbestiary.client.signs.SignMasteryScreen;
import com.witchersbestiary.client.signs.SignsClient;
import com.witchersbestiary.client.vfx.VfxManager;
import com.witchersbestiary.signs.*;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.*;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

public final class SignReforgedReview implements net.fabricmc.api.ClientModInitializer {
    private static final Path OUTPUT = Path.of("..", "screenshots");
    private static final Vec3d FEET = new Vec3d(.5, -60, .5);
    private boolean requested, prepared, finished;
    private int ticks, elapsed;

    @Override public void onInitializeClient() { start(); }

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        if (finished) return;
        try {
            if (++ticks > 1800) throw new IllegalStateException("Review timeout at tick " + elapsed);
            if (!requested && client.getOverlay() == null) {
                requested = true;
                client.options.pauseOnLostFocus = false;
                client.options.getGuiScale().setValue(2);
                client.options.getViewDistance().setValue(4);
                client.options.getMaxFps().setValue(45);
                client.createIntegratedServerLoader().createAndStart("SignReforgedReview",
                    new LevelInfo("Sign Reforged Review", GameMode.CREATIVE, false, Difficulty.NORMAL, true,
                        new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(47, false, false),
                    lookup -> lookup.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT)
                        .createDimensionsRegistryHolder(), null);
                return;
            }
            if (client.player == null || client.getServer() == null || SignsClient.mastery == null) return;
            if (!prepared) {
                if (client.currentScreen != null || !SignsClient.mastery.integrated()) return;
                client.getServer().submit(() -> prepare(client)).join();
                prepared = true;
            }
            switch (++elapsed) {
                case 15 -> SignsClient.send(SignPackets.OPEN_TREE, 0);
                case 33 -> {
                    if (client.currentScreen == null || !client.currentScreen.getClass().getName().startsWith("net.puffish.skillsmod"))
                        throw new IllegalStateException("Mastery category failed to open");
                    save(client, "mastery-of-signs");
                    SignsClient.send(5, SignType.IGNI.ordinal() * 16 + 9);
                    client.setScreen(new SignMasteryScreen(null, SignType.IGNI));
                }
                case 43 -> {
                    if (SignsClient.mastery.form(SignType.IGNI.ordinal(), 1) != 4) throw new IllegalStateException("Firestorm assignment failed");
                    save(client, "sign-loadout");
                    client.setScreen(null);
                    client.options.hudHidden = true;
                }
                case 48 -> setup(client, SignType.IGNI, FEET.add(0, 1.15, 2.8));
                case 52 -> input(SignPackets.PRESS, SignType.IGNI);
                case 58 -> input(SignPackets.KEEP_HOLD, SignType.IGNI);
                case 63 -> input(SignPackets.RELEASE, SignType.IGNI);
                case 77 -> saveEffect(client, "igni-firestorm");
                case 165 -> setup(client, SignType.QUEN, FEET.add(0, 1.15, 0));
                case 169 -> input(SignPackets.PRESS, SignType.QUEN);
                case 175, 181, 187 -> input(SignPackets.KEEP_HOLD, SignType.QUEN);
                case 188 -> saveEffect(client, "quen-sustained-shield");
                case 190 -> input(SignPackets.RELEASE, SignType.QUEN);
                case 209 -> setup(client, SignType.YRDEN, FEET.add(0, .33, 0));
                case 213 -> input(SignPackets.PRESS, SignType.YRDEN);
                case 219 -> input(SignPackets.KEEP_HOLD, SignType.YRDEN);
                case 224 -> input(SignPackets.RELEASE, SignType.YRDEN);
                case 244 -> saveEffect(client, "yrden-binding-circle");
                case 248 -> {
                    Files.writeString(OUTPUT.resolve("complete.txt"), "Production skill tree, loadout and three server-cast effects captured.\n");
                    finished = true;
                    client.scheduleStop();
                }
                default -> {}
            }
        } catch (Exception failure) {
            failure.printStackTrace();
            finished = true;
            client.scheduleStop();
        }
    }

    private static void prepare(MinecraftClient client) {
        var server = client.getServer();
        var player = server.getPlayerManager().getPlayerList().getFirst();
        var world = player.getServerWorld();
        world.setTimeOfDay(13150);
        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
        for (int x = -10; x <= 10; x++) for (int z = -8; z <= 11; z++) {
            world.setBlockState(new BlockPos(x, -61, z),
                ((x + z) % 7 == 0 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS).getDefaultState());
        }
        player.teleport(world, FEET.x, FEET.y, FEET.z, 0, 0);
        var state = SignManager.state(player);
        for (var sign : SignType.values()) state.learn(sign);
        var tree = net.puffish.skillsmod.api.SkillsAPI.getCategory(
            net.minecraft.util.Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
        tree.addExtraPoints(player, 10);
        for (var node : new String[]{"intensity", "igni_power", "igni_technique", "quen_power",
            "quen_technique", "yrden_duration", "yrden_technique", "yrden_effect"})
            tree.getSkill(node).orElseThrow().unlock(player);
        SignManager.sync(player);
        SignManager.syncMastery(player);
    }

    private static void input(int action, SignType sign) {
        SignsClient.send(action, sign.ordinal());
    }

    private static void setup(MinecraftClient client, SignType sign, Vec3d focus) {
        client.getServer().submit(() -> {
            var player = client.getServer().getPlayerManager().getPlayerList().getFirst();
            var state = SignManager.state(player);
            for (int i = 0; i < 400; i++) state.tick();
            player.setYaw(0);
            player.setPitch(0);
        }).join();
        input(0, sign);
        SignsClient.send(5, sign.ordinal() * 16 + 9);
        var eye = focus.add(6, 3.5, -5);
        var direction = focus.subtract(eye);
        float yaw = (float)Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(direction.y, direction.horizontalLength()));
        var camera = new ArmorStandEntity(client.world, eye.x, eye.y, eye.z);
        var offset = eye.add(direction.normalize().multiply(4));
        client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        camera.refreshPositionAndAngles(offset.x, offset.y - camera.getStandingEyeHeight(), offset.z, yaw, pitch);
        camera.setHeadYaw(yaw);
        camera.prevHeadYaw = yaw;
        camera.prevPitch = pitch;
        client.setCameraEntity(camera);
    }

    private static void saveEffect(MinecraftClient client, String name) throws java.io.IOException {
        if (VfxManager.counts().signs() == 0) throw new IllegalStateException("No rendered effect for " + name);
        save(client, name);
    }

    private static void save(MinecraftClient client, String name) throws java.io.IOException {
        Files.createDirectories(OUTPUT);
        try (var frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            frame.writeTo(OUTPUT.resolve(name + ".png"));
        }
    }
}
