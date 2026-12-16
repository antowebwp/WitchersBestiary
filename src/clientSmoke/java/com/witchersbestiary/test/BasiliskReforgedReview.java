package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.InfernalBasiliskEntity;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModItems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class BasiliskReforgedReview {
    private static final Vec3d ORIGIN = new Vec3d(.5,-60,.5);
    private static final double LAVA_START_Z = 23.5;
    private static final int LAVA_BLOCK_Y = -61;
    private static final double LAVA_COLLISION_Y = LAVA_BLOCK_Y
            + FluidBlock.COLLISION_SHAPE.getMax(Direction.Axis.Y);
    private InfernalBasiliskEntity actor;
    private int id, time, timeout;
    private boolean requested, stopped;
    private String pendingShot;
    private int tailFrame;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (!"lava-side".equals(pendingShot) || context.consumers() == null) return;
            var client = MinecraftClient.getInstance();
            var rider = client.player;
            if (rider == null) return;
            var offset = rider.getPos().subtract(context.camera().getPos());
            var renderer = client.getEntityRenderDispatcher();
            float delta = context.tickCounter().getTickDelta(false);
            renderer.render(rider, offset.x, offset.y, offset.z, rider.getYaw(), delta,
                    context.matrixStack(), context.consumers(), renderer.getLight(rider, delta));
        });
        WorldRenderEvents.END.register(context -> {
            if (pendingShot == null) return;
            var client = MinecraftClient.getInstance();
            try (var frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
                frame.writeTo(Path.of("..", pendingShot + ".png"));
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
            pendingShot = null;
        });
    }
    private void tick(MinecraftClient client) {
        if (stopped) return;
        try {
            if (++timeout > 1400) throw new IllegalStateException("Basilisk visual review timeout");
            if (!requested && client.getOverlay() == null) {
                requested = true;
                Files.createDirectories(Path.of("../tail-frames"));
                client.options.hudHidden = true;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(5);
                client.createIntegratedServerLoader().createAndStart("BasiliskReforged",
                        new LevelInfo("Basilisk Reforged", GameMode.CREATIVE, false, Difficulty.NORMAL,
                                true, new GameRules(), DataConfiguration.SAFE_MODE),
                        new GeneratorOptions(23,false,false),
                        r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),null);
                return;
            }
            if (client.player == null || client.world == null) return;
            var server = client.getServer();
            if (actor == null) {
                id = server.submit(() -> {
                    var rider = server.getPlayerManager().getPlayerList().getFirst();
                    var world = rider.getServerWorld();
                    world.setTimeOfDay(4500);
                    world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false,server);
                    world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false,server);
                    for (int x=-6;x<=6;x++) for (int z=10;z<=34;z++)
                        world.setBlockState(new BlockPos(x,LAVA_BLOCK_Y,z), Blocks.LAVA.getDefaultState());
                    actor=ModEntities.INFERNAL_BASILISK.create(world);
                    actor.setAiDisabled(true);
                    actor.refreshPositionAndAngles(ORIGIN.x,ORIGIN.y,ORIGIN.z,0,0);
                    world.spawnEntity(actor);
                    rider.teleport(world,.5,-60,7,180,0);
                    return actor.getId();
                }).join();
                return;
            }
            if (pendingShot != null || !(client.world.getEntityById(id) instanceof InfernalBasiliskEntity model)) return;
            ++time;
            if (time >= 145 && time < 285) {
                reviewTail(client, model);
                return;
            }
            switch (time) {
                case 13 -> camera(client,model,new Vec3d(0,.55,5.9));
                case 18 -> pendingShot = "front";
                case 24 -> camera(client,model,new Vec3d(5.7,.92,0));
                case 29 -> pendingShot = "side";
                case 34 -> camera(client,model,new Vec3d(4.25,1.05,4.25));
                case 39 -> pendingShot = "three-quarter";
                case 44 -> GriffinReview.camera(client,model.getPos().add(0,1.5,1.95),new Vec3d(2.4,.5,2.8));
                case 48 -> pendingShot = "head";
                case 52 -> server.submit(() -> actor.triggerAnim("action","threat")).join();
                case 64 -> pendingShot = "open-maw";
                case 76 -> camera(client,model,new Vec3d(4.25,1.05,4.25));
                case 83 -> server.submit(() -> actor.triggerAnim("action","bite")).join();
                case 93 -> pendingShot = "bite";
                case 115 -> server.submit(() -> actor.triggerAnim("action","tail")).join();
                case 130 -> {
                    verifyClip(model,"tail");
                    pendingShot = "tail";
                }
                case 285 -> server.submit(() -> {
                    actor.setVelocity(Vec3d.ZERO);
                    actor.triggerAnim("action","bite");
                }).join();
                case 292 -> verifyClip(model,"bite");
                case 300 -> {
                    client.setCameraEntity(client.player);
                    client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                    server.submit(() -> {
                        var rider=server.getPlayerManager().getPlayerList().getFirst();
                        rider.changeGameMode(GameMode.SURVIVAL);
                        actor.setTarget(null);
                        actor.setAiDisabled(false);
                        actor.setTamed(true,true);
                        actor.setOwner(rider);
                        rider.setStackInHand(Hand.MAIN_HAND,new ItemStack(Items.SADDLE));
                        actor.interactMob(rider,Hand.MAIN_HAND);
                        rider.setStackInHand(Hand.MAIN_HAND,ItemStack.EMPTY);
                        actor.refreshPositionAndAngles(.5,-60.02,LAVA_START_Z,0,0);
                        rider.teleport(rider.getServerWorld(),.5,-58.4,LAVA_START_Z,0,7);
                        rider.startRiding(actor,true);
                    }).join();
                }
                case 309 -> client.options.forwardKey.setPressed(true);
                case 326 -> {
                    var result = server.submit(this::rideResult).join();
                    Files.writeString(Path.of("../review.txt"), "On lava: " + result + "\n");
                    if (Math.abs(result.z()-LAVA_START_Z)<1 || result.y()<LAVA_COLLISION_Y-.02 || result.riderY()<LAVA_BLOCK_Y+1
                            || !result.onLava() || !result.ownerRiding() || !result.saddled()) {
                        throw new IllegalStateException("Lava surface acceptance failed: " + result);
                    }
                    pendingShot = "lava-riding";
                }
                case 328 -> {
                    client.options.setPerspective(Perspective.FIRST_PERSON);
                    camera(client,model,new Vec3d(4.4,1.6,3.4));
                    pendingShot = "lava-side";
                }
                case 329 -> {
                    client.setCameraEntity(client.player);
                    client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                }
                case 344 -> {
                    client.options.forwardKey.setPressed(false);
                    var result = server.submit(this::rideResult).join();
                    Files.writeString(Path.of("../review.txt"), "Exit: " + result + "\n",
                            java.nio.file.StandardOpenOption.APPEND);
                    if (result.z()<35 || result.onLava() || !result.ownerRiding() || !result.saddled() || result.riderHealth()<20) {
                        throw new IllegalStateException("Lava traversal acceptance failed: " + result);
                    }
                }
                case 349 -> {
                    client.options.setPerspective(Perspective.FIRST_PERSON);
                    server.submit(() -> {
                        var player = server.getPlayerManager().getPlayerList().getFirst();
                        var world = player.getServerWorld();
                        player.stopRiding();
                        for (int x=-7;x<=-5;x++) for (int y=-60;y<=-57;y++)
                            world.setBlockState(new BlockPos(x,y,-1), Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState());
                        var head = ModBlocks.INFERNAL_BASILISK_HEAD.getDefaultState()
                                .with(WallMountedBlock.FACING, Direction.SOUTH);
                        world.setBlockState(new BlockPos(-3,-60,0), head.with(WallMountedBlock.FACE,BlockFace.FLOOR));
                        world.setBlockState(new BlockPos(-6,-59,0), head.with(WallMountedBlock.FACE,BlockFace.WALL));
                        player.getInventory().setStack(0,new ItemStack(ModItems.INFERNAL_BASILISK_HEAD));
                        player.teleport(world,-2.5,-60,3.7,180,9);
                    }).join();
                }
                case 356 -> GriffinReview.camera(client,new Vec3d(-2.53,-59.51,.49),new Vec3d(1.05,.38,1.7));
                case 361 -> pendingShot = "trophy-floor";
                case 366 -> GriffinReview.camera(client,new Vec3d(-5.52,-58.48,.46),new Vec3d(1.10,.35,1.78));
                case 371 -> pendingShot = "trophy-wall";
                case 376 -> {
                    client.setCameraEntity(client.player);
                    client.options.hudHidden = false;
                }
                case 384 -> screenshot(client,"trophy-hand");
                case 388 -> client.setScreen(new InventoryScreen(client.player));
                case 399 -> screenshot(client,"trophy-inventory");
                case 405 -> stop(client);
                default -> { }
            }
        } catch (Exception error) {
            stop(client);
            throw new IllegalStateException("Basilisk visual review failed", error);
        }
    }
    private void reviewTail(MinecraftClient client, InfernalBasiliskEntity model) {
        var server = client.getServer();
        if (time == 145) {
            server.submit(() -> actor.refreshPositionAndAngles(.5,-60,-4,0,0)).join();
        }
        if (time == 215) {
            // Select the real chase clip while retaining deterministic motion for the capture.
            server.submit(() -> actor.setTarget(EntityType.ZOMBIE.create(actor.getWorld()))).join();
        }
        if (time >= 181) {
            float yaw = time < 250 ? 0 : Math.min(90,(time-250)*3.5f);
            double speed = time < 215 ? .105 : .158;
            server.submit(() -> {
                actor.setYaw(yaw);
                actor.setHeadYaw(yaw);
                actor.setVelocity(Vec3d.fromPolar(0, yaw).multiply(speed));
            }).join();
        }
        switch (time) {
            case 158 -> verifyClip(model,"idle");
            case 196 -> verifyClip(model,"walk");
            case 234 -> verifyClip(model,"run");
            default -> { }
        }
        if (time == 203 || time % 3 == 0) {
            float yaw = model.getBodyYaw() * MathHelper.RADIANS_PER_DEGREE;
            var focus = model.getPos().add(new Vec3d(0,1.1,-1).rotateY(-yaw));
            GriffinReview.camera(client,focus,new Vec3d(6.5,2.4,-3.0).rotateY(-yaw));
            pendingShot = time == 203 ? "walk-tail" :
                    String.format(Locale.ROOT,"tail-frames/%03d",tailFrame++);
        }
    }

    private static void verifyClip(InfernalBasiliskEntity model, String clip) {
        var controller = model.getAnimatableInstanceCache().getManagerForId(model.getId())
                .getAnimationControllers().get("action");
        var playing = controller == null ? null : controller.getCurrentAnimation();
        if (playing == null || !playing.animation().name().equals("animation.infernal_basilisk." + clip)) {
            throw new IllegalStateException("Expected " + clip + ", got " + playing);
        }
    }

    private RideResult rideResult() {
        var rider = actor.getControllingPassenger();
        return new RideResult(actor.getZ(), actor.getY(), actor.onLava(), rider!=null, actor.isSaddled(),
                rider==null?Double.NaN:rider.getY(), rider==null?0:rider.getHealth());
    }

    private record RideResult(double z, double y, boolean onLava, boolean ownerRiding, boolean saddled,
                              double riderY, float riderHealth) {}

    private static void screenshot(MinecraftClient client, String name) throws java.io.IOException {
        try (var image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            image.writeTo(Path.of("..",name+".png"));
        }
    }

    private void stop(MinecraftClient client) {
        stopped=true;
        client.options.forwardKey.setPressed(false);
        client.scheduleStop();
    }
    private static void camera(MinecraftClient client, InfernalBasiliskEntity actor, Vec3d offset) {
        GriffinReview.camera(client,actor.getPos().add(0,1.15,-.65),offset);
    }
}
