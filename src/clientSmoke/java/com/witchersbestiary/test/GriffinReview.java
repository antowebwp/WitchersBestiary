package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.GriffinEntity;
import com.witchersbestiary.entity.monster.GriffinEntity.Action;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class GriffinReview {
    private final java.util.concurrent.ExecutorService writer = Executors.newSingleThreadExecutor();
    private final ArrayList<CompletableFuture<Void>> writes = new ArrayList<>();
    private final HashSet<String> captured = new HashSet<>();
    private static final boolean PORTRAIT = Boolean.getBoolean("witchersbestiary.griffinScalePortrait");
    private static final boolean POSES = Boolean.getBoolean("witchersbestiary.griffinPoseReview");
    private static final String[] POSE_CLIPS = {"bite", "intimidate", "sweep_left", "sweep_right", "wing_spin",
            "wing_spin_right", "takeoff_prepare", "takeoff", "dive_grab", "landing", "touchdown",
            "claw_attack", "stagger"};
    private static final boolean DEATH_ONLY = Boolean.getBoolean("witchersbestiary.griffinDeathReview");
    private static final int POSE_START = 481;
    private static final int GROUP_REVIEW = POSE_START + POSE_CLIPS.length * 30;
    private static final int REVIEW_END = GROUP_REVIEW + 28;
    private GriffinEntity serverGriffin;
    private int entityId = -1, ticks, combatTicks, hits, stateAge;
    private double maximumHeight;
    private boolean requested, done;
    private String shot;
    private Action previous = Action.NONE;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (!PORTRAIT || !"scale-player".equals(shot) || context.consumers() == null) return;
            var client = MinecraftClient.getInstance();
            var avatar = client.player;
            if (avatar == null) return;
            var offset = avatar.getPos().subtract(context.camera().getPos());
            var renderer = client.getEntityRenderDispatcher();
            renderer.render(avatar, offset.x, offset.y, offset.z, avatar.getYaw(),
                    context.tickCounter().getTickDelta(false), context.matrixStack(), context.consumers(),
                    renderer.getLight(avatar, context.tickCounter().getTickDelta(false)));
        });
        WorldRenderEvents.END.register(context -> capture());
    }

    private void tick(MinecraftClient client) {
        if (done) return;
        try {
            if (++ticks > 1550) throw new IllegalStateException("Griffin review timeout");
            if (!requested && client.getOverlay() == null) {
                requested = true;
                client.options.hudHidden = true;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(5);
                client.createIntegratedServerLoader().createAndStart("GriffinReviewLarge",
                        new LevelInfo("Griffin Reforged", GameMode.CREATIVE, false, Difficulty.NORMAL,
                                true, new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(22, false, false),
                        r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(), null);
                return;
            }
            if (client.player == null || client.world == null || client.currentScreen != null) return;
            var server = client.getServer();
            if (entityId == -1) {
                entityId = server.submit(() -> {
                    var p = server.getPlayerManager().getPlayerList().getFirst();
                    var world = p.getServerWorld();
                    world.setTimeOfDay(4500);
                    world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                    world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                    var g = ModEntities.GRIFFIN.create(world);
                    g.refreshPositionAndAngles(.5, -60, .5, 0, 0);
                    g.setAiDisabled(true);
                    g.setBodyYaw(0);
                    g.setHeadYaw(0);
                    world.spawnEntity(g);
                    serverGriffin = g;
                    p.teleport(world,.5,-60,6.5,180,0);
                    return g.getId();
                }).join();
                return;
            }
            if (PORTRAIT && combatTicks >= 15) {
                if (++combatTicks == 29) shot = "scale-player";
                if (combatTicks == 38) {
                    writes.forEach(CompletableFuture::join);
                    stop(client);
                }
                return;
            }
            if (DEATH_ONLY) {
                deathReview(client);
                return;
            }
            if (!(client.world.getEntityById(entityId) instanceof GriffinEntity griffin)) return;
            combatTicks++;
            if (PORTRAIT) {
                if (combatTicks == 15) server.submit(() -> {
                    var player = server.getPlayerManager().getPlayerList().getFirst();
                    player.teleport(player.getServerWorld(), .5, -60, .5, 35, 0);
                    serverGriffin.discard();
                }).join();
                if (combatTicks == 15) {
                    camera(client, new Vec3d(.5, -58.6, .5), new Vec3d(Math.sqrt(32),2.4,Math.sqrt(32)));
                }
                return;
            }
            if (combatTicks < 54) {
                int view = Math.clamp((combatTicks - 10) / 10, 0, 3);
                double angle = new double[]{0, Math.PI / 2, Math.PI, Math.PI / 4}[view];
                camera(client, griffin.getPos().add(0,1.4,0), new Vec3d(Math.sin(angle)*15.5, 4.1, Math.cos(angle)*15.5));
                if (combatTicks >= 15 && combatTicks <= 45 && combatTicks % 10 == 5)
                    shot = "view-" + view;
                if (POSES && (combatTicks == 47 || combatTicks == 49)) {
                    var tail = griffin.getPos().add(0, 2.8, -3.8);
                    camera(client, tail, combatTicks == 47 ? new Vec3d(6.3, 1.6, -5.6) : new Vec3d(0, 3.0, -8.0));
                    shot = combatTicks == 47 ? "tail-quarter" : "tail-rear";
                }
                if (combatTicks == 52) {
                    camera(client, griffin.getPos().add(0,1.4,0), new Vec3d(Math.sqrt(32),2.4,Math.sqrt(32)));
                    shot = "scale-compare";
                }
                return;
            }
            if (combatTicks == 54) server.submit(() -> {
                var p = server.getPlayerManager().getPlayerList().getFirst();
                p.changeGameMode(GameMode.SURVIVAL);
                serverGriffin.setAiDisabled(false);
                serverGriffin.setTarget(p);
            }).join();
            client.options.backKey.setPressed(combatTicks > 60 && combatTicks < 118);
            if (combatTicks == 216) server.submit(() -> {
                var p = server.getPlayerManager().getPlayerList().getFirst();
                p.teleport(p.getServerWorld(), serverGriffin.getX(), -60, serverGriffin.getZ()+21, 180, 0);
                serverGriffin.setTarget(p);
            }).join();
            var result = server.submit(() -> {
                var p = server.getPlayerManager().getPlayerList().getFirst();
                if (p.getHealth() < p.getMaxHealth()) {
                    hits++;
                    p.setHealth(p.getMaxHealth());
                }
                maximumHeight = Math.max(maximumHeight, serverGriffin.getY() + 60);
                if (combatTicks == 55 && (Math.abs(serverGriffin.getWidth() - 4.8) > .01
                        || Math.abs(serverGriffin.getHeight() - 5.6) > .01))
                    throw new IllegalStateException("Scale did not reach the expected body hitbox");
                return serverGriffin.getAction();
            }).join();
            if (result != previous) {
                previous = result;
                stateAge = 0;
            }
            stateAge++;
            var focus = griffin.getPos().add(0, 1.3, 0);
            camera(client, focus, new Vec3d(11.2,4.3,11.2));
            if (stateAge == (result == Action.NONE ? 2 : result == Action.AIR_CHASE ? 18 : 7))
                shot = result.name().toLowerCase(Locale.ROOT);
            if (POSES && result == Action.AIR_CHASE && (stateAge == 13 || stateAge == 23)) {
                var flightAngle = Vec3d.fromPolar(0, griffin.getBodyYaw());
                var side = flightAngle.rotateY((float)Math.PI / 2);
                var offset = side.multiply(15.5).add(0, 3, 0);
                if (stateAge == 23) offset = offset.multiply(.66).add(flightAngle.multiply(14));
                camera(client, focus.add(0, 1.5, 0), offset);
                shot = stateAge == 13 ? "flight-profile" : "flight-quarter";
            }
            if (POSES && combatTicks >= 470) {
                poseReview(client, griffin);
                if (combatTicks < REVIEW_END) return;
            }
            if (combatTicks == (POSES ? REVIEW_END : 470)) {
                client.options.backKey.setPressed(false);
                for (var write : writes) write.join();
                Files.writeString(Path.of("../combat-result.txt"), "Damage samples: " + hits + "\nMaximum height: "
                        + maximumHeight + "\nCaptured: " + captured);
                stop(client);
            }
        } catch (Exception error) {
            error.printStackTrace();
            stop(client);
        }
    }

    private void deathReview(MinecraftClient client) {
        if (!captured.contains("standing") && !(client.world.getEntityById(entityId) instanceof GriffinEntity)) return;
        int time = ++combatTicks;
        camera(client, new Vec3d(.5, -58.7, .5), new Vec3d(7, 3.3, 8));
        if (time == 5) shot = "standing";
        if (time == 14) client.getServer().submit(() ->
                serverGriffin.damage(serverGriffin.getDamageSources().genericKill(), Float.MAX_VALUE)).join();
        if (time == 23) shot = "death-fall";
        if (time == 31) shot = "death-settle";
        if (time == 32) {
            if (!captured.containsAll(java.util.List.of("standing", "death-fall", "death-settle")))
                throw new IllegalStateException("Missing death review frames: " + captured);
            writes.forEach(CompletableFuture::join);
            stop(client);
        }
    }

    private void poseReview(MinecraftClient client, GriffinEntity griffin) {
        var server = client.getServer();
        client.options.backKey.setPressed(false);
        if (combatTicks == 470) server.submit(() -> {
            var player = server.getPlayerManager().getPlayerList().getFirst();
            player.changeGameMode(GameMode.CREATIVE);
            serverGriffin.setTarget(null);
            serverGriffin.cancelCombatForStun();
            serverGriffin.setAiDisabled(true);
            serverGriffin.refreshPositionAndAngles(.5, -60, .5, 0, 0);
            serverGriffin.setBodyYaw(0);
            serverGriffin.setHeadYaw(0);
            player.teleport(player.getServerWorld(), .5, -60, 10, 180, 0);
        }).join();
        int elapsed = combatTicks - POSE_START;
        if (elapsed >= 0 && elapsed < POSE_CLIPS.length * 30) {
            int index = elapsed / 30;
            int step = elapsed % 30;
            String clip = POSE_CLIPS[index];
            if (step == 0) server.submit(() -> serverGriffin.triggerAnim("griffin", clip)).join();
            var center = griffin.getPos().add(0, index < 2 ? 4.2 : 2.6, index < 2 ? 2.8 : 0);
            var offset = index < 2 ? new Vec3d(5.2, 1, 5.7) : new Vec3d(10, 5.5, 12);
            if (index == 0 && step >= 9) offset = new Vec3d(0, 5.4, 6);
            camera(client, center, offset);
            if (step == (index < 2 ? 8 : 11) || index == 0 && step == 10)
                shot = "pose-" + clip + "-" + step;
            if (clip.equals("intimidate") && (step == 10 || step == 13 || step == 16)) {
                var mouth = griffin.getPos().add(0, 4.47, 3.95);
                var mouthOffset = switch (step) {
                    case 10 -> new Vec3d(0, .32, 4.55);
                    case 13 -> new Vec3d(3.3, .50, 3.7);
                    default -> new Vec3d(5.4, .40, .70);
                };
                camera(client, mouth, mouthOffset);
                shot = switch (step) {
                    case 10 -> "maw-front";
                    case 13 -> "maw-quarter";
                    default -> "maw-profile";
                };
            }
        }
        if (combatTicks == GROUP_REVIEW) server.submit(() -> {
            var world = serverGriffin.getWorld();
            var second = ModEntities.GRIFFIN.create(world);
            second.refreshPositionAndAngles(-6, -60, 0, -45, 0);
            second.setAiDisabled(true);
            second.setBodyYaw(-45);
            second.setHeadYaw(-45);
            world.spawnEntity(second);
        }).join();
        if (combatTicks >= GROUP_REVIEW) {
            camera(client, new Vec3d(-3, -57.5, 0), new Vec3d(0, 5, 18));
            if (combatTicks == GROUP_REVIEW + 7) shot = "two-griffins";
            if (combatTicks == GROUP_REVIEW + 12) server.submit(() ->
                    serverGriffin.damage(serverGriffin.getDamageSources().genericKill(), Float.MAX_VALUE)).join();
            if (combatTicks == GROUP_REVIEW + 25) shot = "death-pose";
        }
    }

    static void camera(MinecraftClient client, Vec3d focus, Vec3d offset) {
        var eye = focus.add(offset);
        var dir = offset.negate();
        float yaw = (float)Math.toDegrees(Math.atan2(-dir.x, dir.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(dir.y, dir.horizontalLength()));
        var camera = new ArmorStandEntity(client.world, eye.x, eye.y, eye.z);
        camera.refreshPositionAndAngles(eye.x, eye.y-camera.getStandingEyeHeight(), eye.z, yaw, pitch);
        camera.setHeadYaw(yaw);
        camera.prevHeadYaw = yaw;
        camera.prevPitch = pitch;
        client.setCameraEntity(camera);
    }

    private void capture() {
        if (shot == null || done) return;
        String name = shot;
        shot = null;
        if (!captured.add(name)) return;
        var image = ScreenshotRecorder.takeScreenshot(MinecraftClient.getInstance().getFramebuffer());
        writes.add(CompletableFuture.runAsync(() -> {
            try (image) { image.writeTo(Path.of("../",name+".png")); }
            catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        }, writer));
    }

    private void stop(MinecraftClient client) {
        done = true;
        writer.shutdown();
        client.scheduleStop();
    }
}
