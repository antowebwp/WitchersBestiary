package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModItems;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class GriffinTrophyReview {
    private int timeout, tick;
    private boolean requested, staged, done;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::advance);
    }

    private void advance(MinecraftClient client) {
        if (done) return;
        try {
            if (++timeout > 1300) throw new IllegalStateException("Griffin trophy review timed out");
            if (!requested && client.getOverlay() == null) {
                requested = true;
                client.options.hudHidden = true;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(5);
                client.createIntegratedServerLoader().createAndStart("GriffinTrophyReview",
                        new LevelInfo("Griffin Trophy", GameMode.CREATIVE, false, Difficulty.NORMAL,
                                true, new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(22, false,false),
                        r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(), null);
                return;
            }
            if (client.player == null || client.world == null) return;
            if (!staged) {
                var server = client.getServer();
                server.submit(() -> {
                    var player = server.getPlayerManager().getPlayerList().getFirst();
                    var world = player.getServerWorld();
                    world.setTimeOfDay(4500);
                    world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                    world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                    for (int x = 3; x <= 5; x++) for (int y = -60; y <= -57; y++)
                        world.setBlockState(new BlockPos(x, y, -1), Blocks.STONE_BRICKS.getDefaultState());
                    world.setBlockState(new BlockPos(0, -60, 0), ModBlocks.GRIFFIN_HEAD.getDefaultState()
                            .with(WallMountedBlock.FACE, BlockFace.FLOOR).with(WallMountedBlock.FACING, Direction.SOUTH));
                    world.setBlockState(new BlockPos(4, -59, 0), ModBlocks.GRIFFIN_HEAD.getDefaultState()
                            .with(WallMountedBlock.FACE, BlockFace.WALL).with(WallMountedBlock.FACING, Direction.SOUTH));
                    var griffin = ModEntities.GRIFFIN.create(world);
                    griffin.setAiDisabled(true);
                    griffin.refreshPositionAndAngles(-3.25, -60, -1.8, 0, 0);
                    griffin.setBodyYaw(0);
                    griffin.setHeadYaw(0);
                    world.spawnEntity(griffin);
                    player.getInventory().setStack(0, new ItemStack(ModItems.GRIFFIN_HEAD));
                    player.teleport(world, 1.1, -60, 4.6, 180, 10);
                }).join();
                staged = true;
                return;
            }
            switch (++tick) {
                case 45 -> GriffinReview.camera(client, new Vec3d(.5,-59.43,.48), new Vec3d(1.37,.45,2.12));
                case 50 -> shot(client, "trophy-floor");
                case 55 -> GriffinReview.camera(client, new Vec3d(4.5,-58.45,.48), new Vec3d(1.38,.42,2.38));
                case 60 -> shot(client, "trophy-wall");
                case 65 -> GriffinReview.camera(client, new Vec3d(-1.75,-57.7,-.9), new Vec3d(6,2.0,8.4));
                case 70 -> shot(client, "trophy-comparison");
                case 75 -> {
                    client.getServer().submit(() -> client.getServer().getPlayerManager().getPlayerList().getFirst().changeGameMode(GameMode.SURVIVAL)).join();
                    client.setCameraEntity(client.player);
                    client.options.hudHidden = false;
                }
                case 80 -> shot(client,"trophy-hand");
                case 85 -> client.setScreen(new InventoryScreen(client.player));
                case 90 -> shot(client, "trophy-inventory");
                case 93 -> {
                    done = true;
                    client.scheduleStop();
                }
                default -> { }
            }
        } catch (Exception error) {
            error.printStackTrace();
            done = true;
            client.scheduleStop();
        }
    }

    private static void shot(MinecraftClient client, String name) throws java.io.IOException {
        try (var image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            image.writeTo(Path.of("..", name + ".png"));
        }
    }
}
