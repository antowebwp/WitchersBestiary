package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.GriffinEntity;
import com.witchersbestiary.entity.monster.GriffinEntity.Action;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class GriffinRc3Review {
    private static final boolean GAIT_ONLY = Boolean.getBoolean("witchersbestiary.griffinRc3GaitOnly");
    private static final boolean MOVEMENT_HOTFIX = Boolean.getBoolean("witchersbestiary.griffinMovementHotfix");
    private static final boolean FLIGHT_ONLY = MOVEMENT_HOTFIX || Boolean.getBoolean("witchersbestiary.griffinPolishFlightOnly");
    private int landingShots, runningShots;
    private boolean movedTarget;
    private float minHind = 10, maxHind = -10;
    private static final Path OUTPUT = Path.of("..", "capture");
    private static final Vec3d START = new Vec3d(.5, -60, .5);
    private static final String[] ATTACKS = {"claw_attack", "bite"};
    private static final int IDLE_START = 44, THREAT_START = 165, COMBAT_START = 220, FLIGHT_START = 305;
    private static final Vec3d MAIN_FOCUS = new Vec3d(0, 2.25, -.6);
    private final java.util.concurrent.ExecutorService writer = Executors.newSingleThreadExecutor();
    private final ArrayDeque<CompletableFuture<Void>> writes = new ArrayDeque<>();
    private final EnumSet<Action> flight = EnumSet.noneOf(Action.class);
    private int clock, frame, entityId = -1, firstFlightFrame = -1, flightEnd = -1, captures;
    private boolean starting, done, threatSeen;
    private int landingFrame = -1;
    private int flightStart = FLIGHT_START;
    private boolean secondDiveReview;
    private final StringBuilder diveFrames = new StringBuilder();
    private GriffinEntity actor;
    private Path pending;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> capture());
    }

    private void tick(MinecraftClient client) {
        if (done) return;
        try {
            if (++clock > 1550) throw new IllegalStateException("RC3 review timed out");
            if (!starting && client.getOverlay() == null) {
                starting = true;
                client.options.hudHidden = true;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(5);
                client.createIntegratedServerLoader().createAndStart("GriffinRC3",
                        new LevelInfo("Griffin RC3", GameMode.CREATIVE, false, Difficulty.NORMAL,
                                true, new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(22, false, false),
                        r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(), null);
                return;
            }
            if (client.player == null || client.world == null || client.currentScreen != null) return;
            var server = client.getServer();
            if (entityId < 0) {
                Files.createDirectories(OUTPUT);
                if (FLIGHT_ONLY) {
                    Files.createDirectories(OUTPUT.resolve("flight"));
                    Files.createDirectories(OUTPUT.resolve("flight-beak"));
                }
                else if (!GAIT_ONLY) for (String clip : new String[]{"idle", "intimidation", "combat", "flight"})
                    Files.createDirectories(OUTPUT.resolve(clip));
                entityId = server.submit(() -> {
                    var player = server.getPlayerManager().getPlayerList().getFirst();
                    var world = player.getServerWorld();
                    world.setTimeOfDay(4500);
                    world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                    world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                    actor = ModEntities.GRIFFIN.create(world);
                    actor.setAiDisabled(true);
                    resetActor();
                    world.spawnEntity(actor);
                    player.teleport(world, .5, -60, 8.5, 180, 0);
                    return actor.getId();
                }).join();
                return;
            }
            if (client.world.getEntityById(entityId) instanceof GriffinEntity entity) advance(client, entity);
            else if (flightEnd >= 0 && frame >= flightEnd + 69) finish(client);
        } catch (Exception ex) {
            fail(client, ex);
        }
    }

    private void advance(MinecraftClient client, GriffinEntity entity) throws IOException {
        frame++;
        var server = client.getServer();
        var focus = entity.getPos().add(MAIN_FOCUS);
        if (FLIGHT_ONLY) {
            if (!secondDiveReview && frame == 48) flightStart = 48;
            if (frame < flightStart) return;
            flightReview(client, entity);
            if (flightEnd >= 0) {
                if (MOVEMENT_HOTFIX) {
                    finish(client);
                } else if (secondDiveReview) {
                    if (!flight.contains(Action.DIVE_BEAK)) throw new IllegalStateException("No beak dive");
                    finish(client);
                } else {
                    if (!flight.contains(Action.DIVE_GRAB)) throw new IllegalStateException("No grab dive");
                    secondDiveReview = true;
                    flightStart = frame + 47;
                    flightEnd = landingFrame = firstFlightFrame = -1;
                    flight.clear();
                    server.submit(() -> {
                        var player = server.getPlayerManager().getPlayerList().getFirst();
                        player.changeGameMode(GameMode.CREATIVE);
                        actor.setTarget(null);
                        actor.setAiDisabled(true);
                        setRehearsalCooldowns(40, 360);
                    }).join();
                }
            }
        } else if (GAIT_ONLY) {
            reviewRun(client, entity);
        } else if (frame < IDLE_START) {
            staticViews(client, entity);
        } else if (frame < THREAT_START) {
            camera(client, entity.getPos().add(0, 2.7, .2), new Vec3d(7.1, 2.1, 7.9));
            sequence("idle");
        } else if (frame < COMBAT_START) {
            if (frame == THREAT_START + 5) server.submit(() -> {
                var player = server.getPlayerManager().getPlayerList().getFirst();
                player.changeGameMode(GameMode.SURVIVAL);
                actor.setAiDisabled(false);
                actor.setTarget(player);
            }).join();
            var action = server.submit(actor::getAction).join();
            if (action == Action.INTIMIDATE) threatSeen = true;
            camera(client, focus, new Vec3d(6.9, 1.4, 12.0));
            if (frame < THREAT_START + 39) sequence("intimidation");
        } else if (frame < FLIGHT_START) {
            int time = frame - COMBAT_START;
            if (time == 0) server.submit(() -> {
                var player = server.getPlayerManager().getPlayerList().getFirst();
                player.changeGameMode(GameMode.CREATIVE);
                actor.setTarget(null);
                actor.setAiDisabled(true);
                resetActor();
            }).join();
            if (time == 3) server.submit(() -> setRehearsalCooldowns(40, 0)).join();
            if (time == 5 || time == 31) {
                int attack = time == 5 ? 0 : 1;
                server.submit(() -> actor.triggerAnim("griffin", ATTACKS[attack])).join();
            }
            if (time == 62) server.submit(() -> {
                var player = server.getPlayerManager().getPlayerList().getFirst();
                player.teleport(player.getServerWorld(), START.x - 3.9, START.y, START.z - 2.1, 0, 0);
                player.changeGameMode(GameMode.SURVIVAL);
                resetActor();
                actor.setAiDisabled(false);
                actor.setTarget(player);
                if (!actor.beginGroundAttack(Action.WING_SPIN))
                    throw new IllegalStateException("Cannot start the committed wing strike");
            }).join();
            if (time == 79) server.submit(() -> {
                var player = server.getPlayerManager().getPlayerList().getFirst();
                player.changeGameMode(GameMode.CREATIVE);
                actor.setTarget(null);
            }).join();
            camera(client, focus, new Vec3d(-9.5, 3, 13.4));
            sequence("combat");
        } else if (flightEnd < 0) {
            flightReview(client, entity);
        } else {
            finishMotion(client, entity);
        }
    }

    private void staticViews(MinecraftClient client, GriffinEntity entity) {
        var body = entity.getPos().add(0, 2.35, -1.2);
        var head = entity.getPos().add(0, 4.58, 3.46);
        switch (frame) {
            case 5 -> still(client, body, new Vec3d(0, 0, 15), "body-front");
            case 9 -> still(client, body, new Vec3d(15, 0, 0), "body-side");
            case 13 -> still(client, body, new Vec3d(10.61, 2.1, 10.61), "body-three-quarter");
            case 17 -> still(client, body, new Vec3d(0, 15, .12), "body-top");
            case 21 -> still(client, entity.getPos().add(0, 1.4, 0), new Vec3d(15.5, 4.1, 0), "body-comparison");
            case 27 -> still(client, head, new Vec3d(0, .25, 3.65), "eyes-front");
            case 32 -> still(client, head, new Vec3d(3.95, .24, 0), "eyes-side");
            case 37 -> still(client, head, new Vec3d(2.8, .30, 2.8), "eyes-three-quarter");
            default -> { }
        }
    }

    private void flightReview(MinecraftClient client, GriffinEntity entity) {
        var server = client.getServer();
        int time = frame - flightStart;
        if (time == 0) server.submit(() -> {
            var player = server.getPlayerManager().getPlayerList().getFirst();
            resetActor();
            if (FLIGHT_ONLY) actor.setOnGround(true);
            player.teleport(player.getServerWorld(), .5, -60, 24.5, 180, 0);
            player.changeGameMode(GameMode.SURVIVAL);
            if (FLIGHT_ONLY) player.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
            player.setHealth(player.getMaxHealth());
            actor.setAiDisabled(false);
            actor.setTarget(player);
            if (!actor.beginTakeoff())
                throw new IllegalStateException("Flight stage cannot take off. Ground: "
                        + actor.isOnGround() + ", clearance: " + actor.hasFlightClearance());
        }).join();
        var action = server.submit(actor::getAction).join();
        if (flight.add(action) && action.isDive()) diveFrames.append(action).append(" at frame ").append(frame).append('\n');
        if (action == Action.AIR_CHASE && firstFlightFrame < 0) firstFlightFrame = frame;
        var focus = entity.getPos().add(0, 2.15, -.65);
        if (action.isDive() || action.isDiveWarning()) {
            var forward = Vec3d.fromPolar(0, entity.getBodyYaw());
            camera(client, focus, forward.multiply(8.8)
                    .add(forward.rotateY((float) Math.PI / 2).multiply(10.2)).add(0, 3, 0));
        } else camera(client, focus, new Vec3d(12.7, 4.7, 14.2));
        if (MOVEMENT_HOTFIX) {
            reviewLandingMotion(client, entity, action);
            if(time>290) throw new IllegalStateException("Incomplete landing and locomotion review: "+flight
                    +", frames="+runningShots+", range="+(maxHind-minHind));
            return;
        }
        // Keep more than two complete flap cycles before cutting the long circling interval.
        if (action != Action.AIR_CHASE || frame - firstFlightFrame <= 41)
            sequence(secondDiveReview ? "flight-beak" : "flight");
        if (flight.contains(Action.LANDING) && action == Action.NONE && !entity.isFlying()) {
            if (landingFrame < 0) landingFrame = frame;
            if (frame - landingFrame >= 7) flightEnd = frame;
        }
        if (time > 235) throw new IllegalStateException("Incomplete flight: " + flight);
    }

    private void reviewLandingMotion(MinecraftClient client, GriffinEntity entity, Action action) {
        if (!flight.contains(Action.LANDING)) return;
        if ((action==Action.LANDING||action==Action.TOUCHDOWN)&&landingShots<4&&frame%6==0){
            pending=OUTPUT.resolve("landing-"+landingShots+++".png");
        }
        if (action==Action.TOUCHDOWN&&!movedTarget) {
            movedTarget=true;
            var server=client.getServer();
            server.submit(()->{
                var player=server.getPlayerManager().getPlayerList().getFirst();
                var target=actor.getPos().add(22,0,0);
                player.teleport(player.getServerWorld(),target.x,-60,target.z,90,0);
            }).join();
        }
        if (!movedTarget||action!=Action.NONE||entity.isFlying()) return;
        var controller=entity.getAnimatableInstanceCache().getManagerForId(entity.getId())
                .getAnimationControllers().get("griffin");
        var clip=controller==null?null:controller.getCurrentAnimation();
        if (clip==null||!clip.animation().name().equals("animation.griffin.run")) return;
        var renderer=(com.witchersbestiary.client.GriffinRenderer)client.getEntityRenderDispatcher().getRenderer(entity);
        var hind=renderer.getGeoModel().getAnimationProcessor().getBone("hind_left");
        if (hind==null)return;
        float angle=hind.getRotX();
        minHind=Math.min(minHind,angle);
        maxHind=Math.max(maxHind,angle);
        if (runningShots<8&&frame%2==0)pending=OUTPUT.resolve("post-landing-run-"+runningShots+++".png");
        if (runningShots>=8&&pending==null&&maxHind-minHind>.25f)flightEnd=frame;
    }

    private int confirmedRunFrames;

    private void reviewRun(MinecraftClient client, GriffinEntity entity) throws IOException {
        var server = client.getServer();
        if (frame == 14) server.submit(this::startRun).join();
        camera(client, entity.getPos().add(MAIN_FOCUS), new Vec3d(11, 1.65, 5.8));
        if (frame >= 23 && frame <= 57) {
            if (entity.isAttacking() && entity.getVelocity().horizontalLength() > .04
                    && server.submit(actor::getAction).join() == Action.NONE) {
                confirmedRunFrames++;
                if (frame % 3 == 2) pending = OUTPUT.resolve("run-" + frame + ".png");
            }
        }
        if (frame == 62) {
            if (confirmedRunFrames < 16)
                throw new IllegalStateException("Only " + confirmedRunFrames + " confirmed running frames");
            writes.forEach(CompletableFuture::join);
            Files.writeString(OUTPUT.resolve("review-run.txt"), "Running for " + confirmedRunFrames
                    + " captured ticks with an active chase and no attack clip\n");
            done = true;
            writer.shutdown();
            client.scheduleStop();
        }
    }

    private void startRun() {
        var player = actor.getWorld().getServer().getPlayerManager().getPlayerList().getFirst();
        player.changeGameMode(GameMode.SURVIVAL);
        player.teleport(player.getServerWorld(), .5, -60, 28.5, 180, 0);
        player.setHealth(player.getMaxHealth());
        resetActor();
        setRehearsalCooldowns(600, 360);
        actor.setAiDisabled(false);
        actor.setTarget(player);
    }

    private void setRehearsalCooldowns(int flightTicks, int threatTicks) {
        var data = new net.minecraft.nbt.NbtCompound();
        actor.writeCustomDataToNbt(data);
        data.putInt("GriffinFlightCooldown", flightTicks);
        data.putInt("GriffinThreatCooldown", threatTicks);
        actor.readCustomDataFromNbt(data);
    }

    private void finishMotion(MinecraftClient client, GriffinEntity entity) throws IOException {
        var server = client.getServer();
        int time = frame - flightEnd;
        if (time == 1) server.submit(() -> {
            var player = server.getPlayerManager().getPlayerList().getFirst();
            player.changeGameMode(GameMode.CREATIVE);
            player.teleport(player.getServerWorld(), .5, -60, 7.5, 180, 0);
            actor.setTarget(null);
            resetActor();
            actor.getNavigation().startMovingTo(.5, -60, 10.5, .7);
        }).join();
        if (time == 30) server.submit(this::startRun).join();
        var focus = entity.getPos().add(MAIN_FOCUS);
        camera(client, focus, new Vec3d(10.7, 1.9, 7.3));
        if (time == 9 || time == 14 || time == 19) pending = OUTPUT.resolve("walk-" + time + ".png");
        if (time == 36 || time == 41 || time == 46) pending = OUTPUT.resolve("run-" + time + ".png");
        if (time == 53) server.submit(() -> {
            actor.damage(actor.getDamageSources().genericKill(), Float.MAX_VALUE);
        }).join();
        if (time == 62 || time == 69) pending = OUTPUT.resolve("death-" + time + ".png");
        if (time >= 70) finish(client);
    }

    private void resetActor() {
        actor.getNavigation().stop();
        actor.refreshPositionAndAngles(START.x, START.y, START.z, 0, 0);
        actor.setVelocity(Vec3d.ZERO);
        actor.setBodyYaw(0);
        actor.setHeadYaw(0);
    }

    private void still(MinecraftClient client, Vec3d focus, Vec3d offset, String name) {
        camera(client, focus, offset);
        pending = OUTPUT.resolve(name + ".png");
    }

    private void sequence(String clip) {
        pending = OUTPUT.resolve(clip).resolve(String.format(Locale.ROOT, "%04d.png", frame));
    }

    private static void camera(MinecraftClient client, Vec3d focus, Vec3d offset) {
        GriffinReview.camera(client, focus, offset);
    }

    private void capture() {
        if (pending == null || done) return;
        var output = pending;
        pending = null;
        var image = ScreenshotRecorder.takeScreenshot(MinecraftClient.getInstance().getFramebuffer());
        if (writes.size() >= 6) writes.removeFirst().join();
        writes.addLast(CompletableFuture.runAsync(() -> {
            try (image) {
                image.writeTo(output);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }, writer));
        captures++;
    }

    private void finish(MinecraftClient client) throws IOException {
        writes.forEach(CompletableFuture::join);
        if ((!FLIGHT_ONLY && !threatSeen) || !flight.containsAll(EnumSet.of(Action.TAKEOFF_PREPARE, Action.TAKEOFF, Action.AIR_CHASE, Action.LANDING))
                || flight.stream().noneMatch(Action::isDive) || flight.stream().noneMatch(Action::isDiveWarning))
            throw new IllegalStateException("Missing threat or flight actions: " + threatSeen + ", " + flight);
        Files.writeString(OUTPUT.resolve("review.txt"), "Captured " + captures + " Minecraft frames\n"
                + "Intimidation: " + threatSeen + "\nFlight: " + flight + "\n" + diveFrames
                + (MOVEMENT_HOTFIX ? "Post-landing running frames=" + runningShots + ", hind leg pitch range="
                        + (maxHind-minHind) + " radians\n" : ""));
        done = true;
        writer.shutdown();
        client.scheduleStop();
    }

    private void fail(MinecraftClient client, Exception ex) {
        ex.printStackTrace();
        done = true;
        writer.shutdown();
        client.scheduleStop();
    }
}
