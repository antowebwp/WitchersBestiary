package com.witchersbestiary.test;

import com.witchersbestiary.client.DrownerRenderer;
import com.witchersbestiary.combat.CombatState;
import com.witchersbestiary.contracts.Contracts;
import com.witchersbestiary.contracts.hunt.SwampLord;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.entity.monster.DrownerEntity;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Direction;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.CowEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class DrownerReforgedReview {
    private static final Vec3d LAND = new Vec3d(.5, -60, .5);
    private static final Vec3d WATER = new Vec3d(.5, -57.5, 24.5);
    private DrownerEntity actor;
    private CowEntity prey;
    private boolean requested;
    private int id, tick, timeout;
    private String pendingShot;
    private final boolean headHotfix = Boolean.getBoolean("witchersbestiary.drownerHeadHotfix");
    private boolean hotfixAttack, hotfixSnarl;
    private final boolean rc3 = Boolean.getBoolean("witchersbestiary.drownerReviewRc3");
    private Vec3d swimStart;
    private int swimFrames, legacyFallbacks, blinkWait;
    private float minArm = 10, maxArm = -10, minLeg = 10, maxLeg = -10;
    private boolean chaseShot;
    private final boolean rc3SwimOnly = Boolean.getBoolean("witchersbestiary.drownerReviewRc3SwimOnly");
    private final boolean finishOnly = Boolean.getBoolean("witchersbestiary.drownerReviewFinishOnly");
    private boolean done, blink, swipe, chop, lunge, lungeCrouch;
    private int comboWait;
    private float minRibDepth = 2, maxRibDepth = 0;
    private static final BlockPos HUNT = new BlockPos(19, -60, 0);
    private static final BlockPos DISPLAY = new BlockPos(20, -60, 10);

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (!"underwater-pursuit".equals(pendingShot) || context.consumers() == null) return;
            var client = MinecraftClient.getInstance();
            var observer = client.player;
            if (observer == null) return;
            var offset = observer.getPos().subtract(context.camera().getPos());
            var renderer = client.getEntityRenderDispatcher();
            float delta = context.tickCounter().getTickDelta(false);
            renderer.render(observer, offset.x, offset.y, offset.z, observer.getYaw(), delta,
                    context.matrixStack(), context.consumers(), renderer.getLight(observer, delta));
        });
        WorldRenderEvents.END.register(context -> {
            var client = MinecraftClient.getInstance();
            if (tick >= 12 && tick <= (rc3 ? 90 : 88) && client.world != null && client.world.getEntityById(id) instanceof DrownerEntity model) {
                var renderer = (DrownerRenderer) client.getEntityRenderDispatcher().getRenderer(model);
                var processor = renderer.getGeoModel().getAnimationProcessor();
                var rib = processor.getBone("ribcage");
                if (rib == null) return;
                float breath = rib.getScaleZ();
                minRibDepth = Math.min(minRibDepth, breath);
                maxRibDepth = Math.max(maxRibDepth, breath);
                var lid = processor.getBone("lid_left");
                if (!blink && !lid.isHidden() && lid.getPosY() < .16f) {
                    blink = true;
                    capture(client, "blink");
                }
            }
            if (pendingShot != null) {
                capture(client, pendingShot);
                pendingShot = null;
            }
        });
    }

    private static void capture(MinecraftClient client, String name) {
        try (var frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            frame.writeTo(Path.of("..", name + ".png"));
        } catch (java.io.IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void tick(MinecraftClient client) {
        if (done) return;
        if (++timeout > 1800) throw new IllegalStateException("Drowner client review timed out");
        if (!requested && client.getOverlay() == null) {
            requested = true;
            client.options.hudHidden = true;
            client.options.pauseOnLostFocus = false;
            client.options.getViewDistance().setValue(5);
            client.createIntegratedServerLoader().createAndStart("DrownerReforged",
                    new LevelInfo("Drowner Reforged", GameMode.CREATIVE, false, Difficulty.NORMAL,
                            true, new GameRules(), DataConfiguration.SAFE_MODE),
                    new GeneratorOptions(234, false, false),
                    registry -> registry.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),
                    null);
            return;
        }
        if (client.player == null || client.world == null) return;
        var server = client.getServer();
        if (actor == null) {
            id = server.submit(() -> {
                var observer = server.getPlayerManager().getPlayerList().getFirst();
                var world = observer.getServerWorld();
                world.setTimeOfDay(4000);
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                for (int x = -8; !headHotfix && x <= 8; x++) for (int z = 16; z <= 47; z++) {
                    world.setBlockState(new BlockPos(x, -61, z), Blocks.GRAVEL.getDefaultState());
                    for (int y = -60; y <= -54; y++) world.setBlockState(new BlockPos(x, y, z), Blocks.WATER.getDefaultState());
                }
                for (int x = -8; !headHotfix && x <= 8; x++) for (int z = 13; z <= 15; z++) {
                    int y = -54 - (z - 13);
                    world.setBlockState(new BlockPos(x, y, z), Blocks.MUD.getDefaultState());
                }
                actor = drowner(world, LAND, 0);
                observer.teleport(world, .5, -59, 8, 180, 0);
                return actor.getId();
            }).join();
            return;
        }
        if (pendingShot != null) return;
        if (headHotfix) {
            tickHeadHotfix(client);
            return;
        }
        if (rc3) {
            tickRc3(client);
            return;
        }
        if (tick >= 230) {
            reviewTrophy(client, ++tick);
            return;
        }
        if (!(client.world.getEntityById(id) instanceof DrownerEntity model)) return;

        if (finishOnly && tick == 0) {
            tick = 103;
            GriffinReview.camera(client, LAND.add(0, .95, 0), new Vec3d(3.1, .6, -.4));
        }
        if (tick != 154 || chop || comboWait++ >= 125) ++tick;
        if (tick >= 106 && tick < 155 && (!swipe || !chop)) {
            String clip = action(model);
            if (clip.equals("attack") || clip.equals("attack_followup")) {
                var state = server.submit(actor::getCombatState).join();
                var renderer = (DrownerRenderer) client.getEntityRenderDispatcher().getRenderer(model);
                var left = renderer.getGeoModel().getAnimationProcessor().getBone("arm_left");
                if (!swipe && clip.equals("attack") && state == CombatState.ATTACK_ACTIVE) {
                    swipe = true;
                    shot(client, clip, model.getPos().add(0, .95, 0), new Vec3d(3.05, .36, -.87));
                } else if (!chop && clip.equals("attack_followup") && left != null && Math.abs(left.getRotX()) > .85f
                        && (state == CombatState.ATTACK_WINDUP || state == CombatState.ATTACK_ACTIVE)) {
                    chop = true;
                    shot(client, clip, model.getPos().add(0, 1.02, 0), new Vec3d(-2.8, .56, -.5));
                }
            }
        }
        if (tick == 155 && finishOnly) tick = 185;
        if (tick >= 186 && tick < 230 && action(model).equals("hunt_dash")) {
            if (!lungeCrouch && server.submit(() -> actor.huntWindup > 0 && actor.huntWindup <= 6).join()) {
                lungeCrouch = true;
                shot(client, "lunge-windup", model.getPos().add(0, .87, 0), new Vec3d(2.8, .25, 2.6));
            } else if (!lunge && model.getY() > HUNT.getY() + .32) {
                lunge = true;
                shot(client, "lunge", model.getPos().add(0, 1.1, 0), new Vec3d(3.3, .27, 2.4));
            }
        }
        switch (tick) {
            case 10, 18 -> shot(client, "closed-face", model.getPos().add(0, 1.72, .38), new Vec3d(.37, .04, 1.42));
            case 89 -> {
                if (!blink || maxRibDepth - minRibDepth < .08f)
                    throw new IllegalStateException("Visible idle life signs missing: blink=" + blink
                            + ", rib depth range=" + (maxRibDepth - minRibDepth));
                shot(client, "three-quarter", model.getPos().add(0, 1, 0), new Vec3d(1.77, .26, 2.78));
            }
            case 92 -> server.submit(() -> actor.triggerAnim("action", "snarl")).join();
            case 99, 101 -> shot(client, "snarl-" + tick, model.getPos().add(0, 1.68, .38), new Vec3d(.4, .09, 1.55));
            case 104 -> server.submit(() -> {
                var world = (ServerWorld) actor.getWorld();
                prey = dummy(world, LAND.add(0, 0, 1.65));
                prey.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
                prey.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(1);
                prey.setHealth(100);
                actor.setAiDisabled(false);
                actor.setTarget(prey);
            }).join();
            case 156 -> server.submit(() -> {
                var world = (ServerWorld) actor.getWorld();
                prey.discard();
                actor.refreshPositionAndAngles(WATER.x, WATER.y, WATER.z, 0, 0);
                actor.setVelocity(Vec3d.ZERO);
                actor.getNavigation().stop();
                prey = dummy(world, WATER.add(0, .1, 15));
                actor.setTarget(prey);
                var observer = server.getPlayerManager().getPlayerList().getFirst();
                observer.teleport(world, 5.5, -54, 28, 90, 5);
            }).join();
            case 178 -> {
                if (!model.isSwimming()) throw new IllegalStateException("Client never received swimming state");
                shot(client, "swimming", model.getPos().add(0, .93, .32), new Vec3d(3.1, .12, 2.45));
            }
            case 185 -> {
                id = server.submit(() -> {
                    var world = (ServerWorld) actor.getWorld();
                    prey.discard();
                    actor.discard();
                    var observer = server.getPlayerManager().getPlayerList().getFirst();
                    observer.teleport(world, HUNT.getX()+3, -59, 5, 180, 0);
                    world.setBlockState(HUNT.east(2).down(), Blocks.WATER.getDefaultState());
                    var contract = Contracts.assign(observer, SwampLord.ID);
                    if (!SwampLord.spawn(observer, contract, HUNT)) throw new IllegalStateException("Review hunt placement failed");
                    actor = (DrownerEntity) world.getEntity(contract.hunt.target);
                    actor.setCustomNameVisible(false);
                    actor.setAiDisabled(false);
                    prey = dummy(world, Vec3d.ofBottomCenter(HUNT).add(0, 0, 4));
                    actor.setTarget(prey);
                    actor.huntDash = 0;
                    return actor.getId();
                }).join();
                GriffinReview.camera(client, Vec3d.ofBottomCenter(HUNT).add(0, 1.1, 1.6), new Vec3d(4.4, .8, .4));
            }
            default -> { }
        }
        if (tick == 230) {
            server.submit(() -> {
                var world = (ServerWorld) actor.getWorld();
                actor.discard();
                prey.discard();
                var observer = server.getPlayerManager().getPlayerList().getFirst();
                observer.teleport(world, DISPLAY.getX()+.5, -60, DISPLAY.getZ()+3.7, 180, -3);
                observer.getInventory().setStack(0, new ItemStack(ModItems.DROWNER_HEAD));
                for (int x = -3; x <= 3; x++) for (int y = 0; y <= 3; y++)
                    world.setBlockState(DISPLAY.add(x, y, -1), Blocks.DARK_OAK_PLANKS.getDefaultState());
                var trophy = ModBlocks.DROWNER_HEAD.getDefaultState().with(WallMountedBlock.FACING, Direction.SOUTH);
                world.setBlockState(DISPLAY.west(), trophy.with(WallMountedBlock.FACE, BlockFace.FLOOR));
                world.setBlockState(DISPLAY.east().up(), trophy.with(WallMountedBlock.FACE, BlockFace.WALL));
            }).join();
        }
    }

    private void tickHeadHotfix(MinecraftClient client) {
        if (!(client.world.getEntityById(id) instanceof DrownerEntity model)) return;
        var server = client.getServer();
        var renderer = (DrownerRenderer) client.getEntityRenderDispatcher().getRenderer(model);
        var processor = renderer.getGeoModel().getAnimationProcessor();
        var base = processor.getBone("jaw_rest");
        var jaw = processor.getBone("jaw");
        var focus = model.getPos().add(0, 1.71, .37);
        ++tick;
        if (tick >= 20 && base != null && jaw != null) {
            float gape = -(base.getRotX() + jaw.getRotX());
            if (gape < .47f) throw new IllegalStateException("Jaw closed below the bind gape: " + gape);
            if (!hotfixSnarl && action(model).equals("snarl") && gape > .68f) {
                hotfixSnarl = true;
                shot(client, "snarl", focus, new Vec3d(.32, .06, 1.42));
            }
            if (!hotfixAttack && action(model).equals("attack") && gape > .62f
                    && server.submit(actor::getCombatState).join() == CombatState.ATTACK_ACTIVE) {
                hotfixAttack = true;
                shot(client, "claw-contact", focus, new Vec3d(-1.13, .25, 1.75));
            }
        }
        switch (tick) {
            case 18 -> shot(client, "idle-front", focus, new Vec3d(0, .065, 1.4));
            case 27 -> GriffinReview.camera(client, focus, new Vec3d(.94, .09, 1.32));
            case 29, 32 -> shot(client, "idle-three-quarter-" + tick, focus, new Vec3d(.94, .09, 1.32));
            case 35 -> shot(client, "idle-profile", focus, new Vec3d(1.61, .05, .07));
            case 42 -> {
                GriffinReview.camera(client, focus, new Vec3d(.32, .04, 1.45));
                server.submit(() -> actor.triggerAnim("action", "snarl")).join();
            }
            case 64 -> {
                GriffinReview.camera(client, focus, new Vec3d(-1.22, .25, 1.50));
                server.submit(() -> {
                    var world = (ServerWorld) actor.getWorld();
                    prey = dummy(world, LAND.add(0, 0, 1.82));
                    prey.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
                    prey.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(1);
                    prey.setHealth(100);
                    actor.setAiDisabled(false);
                    actor.setTarget(prey);
                }).join();
            }
            case 130 -> {
                if (!hotfixAttack || !hotfixSnarl)
                    throw new IllegalStateException("Incomplete jaw review: attack=" + hotfixAttack + ", snarl=" + hotfixSnarl);
                done = true;
                client.scheduleStop();
            }
            default -> { }
        }
    }

    private void tickRc3(MinecraftClient client) {
        if (tick >= 230) {
            reviewTrophy(client, ++tick);
            return;
        }
        if (!(client.world.getEntityById(id) instanceof DrownerEntity model)) return;
        var server = client.getServer();
        if (rc3SwimOnly && tick == 0) tick = 94;
        if (tick == 90 && !blink && blinkWait++ < 155) return;
        ++tick;
        switch (tick) {
            case 18 -> shot(client, "head-front", model.getPos().add(0, 1.72, .38), new Vec3d(0, .03, 1.43));
            case 74 -> shot(client, "head-45", model.getPos().add(0, 1.72, .36), new Vec3d(1.18, .12, 1.22));
            case 83 -> shot(client, "head-profile", model.getPos().add(0, 1.72, .27), new Vec3d(1.68, .05, .05));
            case 90 -> GriffinReview.camera(client, model.getPos().add(0, 1.72, .38), new Vec3d(.1, .05, 1.42));
            case 91 -> server.submit(() -> actor.triggerAnim("action", "snarl")).join();
            case 98, 100 -> shot(client, "snarl-" + tick, model.getPos().add(0, 1.69, .38), new Vec3d(.42, .04, 1.5));
            case 112 -> {
                server.submit(() -> {
                    var observer = server.getPlayerManager().getPlayerList().getFirst();
                    var world = observer.getServerWorld();
                    actor.refreshPositionAndAngles(WATER.x, WATER.y, WATER.z, 0, 0);
                    actor.setVelocity(Vec3d.ZERO);
                    observer.changeGameMode(GameMode.SURVIVAL);
                    observer.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
                    observer.setHealth(100);
                    observer.setNoGravity(true);
                    observer.teleport(world, WATER.x, WATER.y, WATER.z + 17, 180, 0);
                }).join();
                swimStart = WATER;
                GriffinReview.camera(client, WATER.add(0, .85, .3), new Vec3d(3.5, .30, 1.75));
            }
            case 120 -> server.submit(() -> {
                actor.setAiDisabled(false);
                actor.setTarget(server.getPlayerManager().getPlayerList().getFirst());
            }).join();
            case 184 -> {
                try {
                    Files.writeString(Path.of("../swim-review.txt"), "Horizontal stroke samples=" + swimFrames
                            + ", arm pitch range (rad)=" + (maxArm - minArm) + ", thigh pitch range (rad)="
                            + (maxLeg - minLeg) + ", legacy upright/steep fallback samples=" + legacyFallbacks
                            + ", eyelid closure=" + (rc3SwimOnly ? "checked in prior RC3 capture" : blink) + "\n");
                } catch (java.io.IOException error) {
                    throw new UncheckedIOException(error);
                }
                server.submit(() -> {
                    var observer = server.getPlayerManager().getPlayerList().getFirst();
                    var world = observer.getServerWorld();
                    actor.discard();
                    observer.changeGameMode(GameMode.CREATIVE);
                    observer.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(20);
                    observer.setHealth(20);
                    observer.setNoGravity(false);
                    observer.teleport(world, DISPLAY.getX()+.5, -60, DISPLAY.getZ()+3.7, 180, -3);
                    observer.getInventory().setStack(0, new ItemStack(ModItems.DROWNER_HEAD));
                    for (int x = -3; x <= 3; x++) for (int y = 0; y <= 3; y++)
                        world.setBlockState(DISPLAY.add(x, y, -1), Blocks.DARK_OAK_PLANKS.getDefaultState());
                    var trophy = ModBlocks.DROWNER_HEAD.getDefaultState().with(WallMountedBlock.FACING, Direction.SOUTH);
                    world.setBlockState(DISPLAY.west(), trophy.with(WallMountedBlock.FACE, BlockFace.FLOOR));
                    world.setBlockState(DISPLAY.east().up(), trophy.with(WallMountedBlock.FACE, BlockFace.WALL));
                }).join();
                tick = 230;
            }
            default -> { }
        }
        if (tick >= 119 && tick <= 180) sampleSwim(client, model);
        if (tick >= 123 && tick <= 176 && tick % 4 == 0 && swimFrames < 22) {
            server.submit(() -> {
                var observer = server.getPlayerManager().getPlayerList().getFirst();
                if (observer.squaredDistanceTo(actor) < 18) {
                    double farEnd = observer.getZ() > 34 ? 20.5 : 43.5;
                    observer.teleport(observer.getServerWorld(), WATER.x, WATER.y, farEnd, 180, 0);
                    observer.setVelocity(Vec3d.ZERO);
                }
            }).join();
        }
    }

    private void sampleSwim(MinecraftClient client, DrownerEntity model) {
        var renderer = (DrownerRenderer) client.getEntityRenderDispatcher().getRenderer(model);
        var processor = renderer.getGeoModel().getAnimationProcessor();
        var root = processor.getBone("root");
        var movement = model.getAnimatableInstanceCache().getManagerForId(model.getId())
                .getAnimationControllers().get("movement");
        var clip = movement == null ? null : movement.getCurrentAnimation();
        boolean stroking = model.waterPose() == DrownerEntity.WaterPose.STROKE && root != null
                && Math.abs(root.getRotX()) > 1.20f && clip != null
                && clip.animation().name().equals("animation.drowner.swim");
        var focus = model.getPos().add(0, .91, .23);
        var offset = new Vec3d(3.45, .31, 1.66);
        GriffinReview.camera(client, focus, offset);
        if (!stroking) return;
        if (model.isOnGround() && !model.isSubmergedInWater() || model.limbAnimator.getSpeed() < .02f) legacyFallbacks++;
        float arm = processor.getBone("arm_left").getRotX();
        float leg = processor.getBone("thigh_left").getRotX();
        minArm = Math.min(minArm, arm);
        maxArm = Math.max(maxArm, arm);
        minLeg = Math.min(minLeg, leg);
        maxLeg = Math.max(maxLeg, leg);
        swimFrames++;
        if (swimFrames % 2 == 1 && swimFrames <= 31) {
            shot(client, String.format(java.util.Locale.ROOT, "swim-%02d", swimFrames / 2), focus, offset);
        } else if (!chaseShot && model.getPos().squaredDistanceTo(swimStart) > 9
                && client.player.squaredDistanceTo(model) < 43 && client.player.squaredDistanceTo(model) > 6) {
            chaseShot = true;
            var middle = focus.lerp(client.player.getPos().add(0, .7, 0), .4);
            shot(client, "underwater-pursuit", middle, new Vec3d(5.1, .26, .4));
        }
    }

    private void reviewTrophy(MinecraftClient client, int time) {
        var focus = Vec3d.ofBottomCenter(DISPLAY);
        switch (time) {
            case 238 -> shot(client, "floor-trophy", focus.add(-1, .47, 0), new Vec3d(.72, .25, 1.9));
            case 246 -> shot(client, "wall-trophy", focus.add(1, 1.5, -.28), new Vec3d(.86, .12, 1.95));
            case 251 -> {
                client.setCameraEntity(client.player);
                client.options.hudHidden = false;
            }
            case 259 -> capture(client, "hand-trophy");
            case 262 -> client.setScreen(new InventoryScreen(client.player));
            case 272 -> capture(client, "inventory-trophy");
            case 278 -> {
                try {
                    Files.writeString(Path.of("../client-review.txt"),
                            "Blink=" + blink + ", rib depth range=" + (maxRibDepth - minRibDepth)
                                    + ", swipe=" + swipe + ", chop=" + chop + ", crouch=" + lungeCrouch
                                    + ", airborne=" + lunge + "\n");
                } catch (java.io.IOException error) {
                    throw new UncheckedIOException(error);
                }
                done = true;
                client.scheduleStop();
            }
            default -> { }
        }
    }

    private static String action(DrownerEntity model) {
        var controller = model.getAnimatableInstanceCache().getManagerForId(model.getId())
                .getAnimationControllers().get("action");
        var clip = controller == null ? null : controller.getCurrentAnimation();
        return clip == null ? "" : clip.animation().name().substring("animation.drowner.".length());
    }

    private void shot(MinecraftClient client, String name, Vec3d focus, Vec3d offset) {
        GriffinReview.camera(client, focus, offset);
        if (!rc3 || !Files.isRegularFile(Path.of("..", name + ".png"))) pendingShot = name;
    }

    private static DrownerEntity drowner(ServerWorld world, Vec3d pos, float yaw) {
        var drowner = ModEntities.DROWNER.create(world);
        drowner.setAiDisabled(true);
        drowner.refreshPositionAndAngles(pos.x, pos.y, pos.z, yaw, 0);
        drowner.setBodyYaw(yaw);
        drowner.setHeadYaw(yaw);
        world.spawnEntity(drowner);
        return drowner;
    }

    private static CowEntity dummy(ServerWorld world, Vec3d pos) {
        var dummy = EntityType.COW.create(world);
        dummy.setAiDisabled(true);
        dummy.setNoGravity(true);
        dummy.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0, 0);
        world.spawnEntity(dummy);
        return dummy;
    }
}
