package com.witchersbestiary.test;

import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.client.GhoulRenderer;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.GhoulEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.EntityAttributes;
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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class GhoulReforgedReview {
    private static final Vec3d STAGE = new Vec3d(.5, -60, .5);
    private static final Vec3d POUNCE = STAGE.add(9, 0, 0);
    private static final Vec3d PACK = STAGE.add(0, 0, 12);
    private static final Vec3d QUARTER = new Vec3d(2.3, .77, 2.8);
    private static final String[] LIMBS = {"fore_left", "fore_right", "hind_left", "hind_right"};
    private final Set<String> screenshots = new HashSet<>();
    private final Map<String, MotionRange> gaits = new HashMap<>();
    private int tick, timeout;
    private boolean requested, complete, blink;
    private float breathMin = 2, breathMax;
    private GhoulEntity actor, pouncer;
    private CowEntity chasePrey, pouncePrey;
    private String shot;

    private static final class MotionRange {
        private final float[] min = {10, 10, 10, 10};
        private final float[] max = {-10, -10, -10, -10};

        void sample(GhoulRenderer renderer) {
            for (int i = 0; i < LIMBS.length; i++) {
                float angle = renderer.getGeoModel().getAnimationProcessor().getBone(LIMBS[i]).getRotX();
                min[i] = Math.min(min[i], angle);
                max[i] = Math.max(max[i], angle);
            }
        }

        boolean articulated() {
            for (int i = 0; i < LIMBS.length; i++) if (max[i] - min[i] < .17f) return false;
            return true;
        }
    }

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            var client = MinecraftClient.getInstance();
            if (shot != null) {
                capture(client, shot);
                shot = null;
            }
            if (actor == null || client.world == null) return;
            if (tick >= 26 && tick < 244 && client.world.getEntityById(actor.getId()) instanceof GhoulEntity ghoul) {
                var renderer = (GhoulRenderer) client.getEntityRenderDispatcher().getRenderer(ghoul);
                var bones = renderer.getGeoModel().getAnimationProcessor();
                if (bones.getBone("ribs") == null) return;
                String animation = animation(ghoul);
                if (tick < 151 && animation.equals("idle")) {
                    float breath = bones.getBone("ribs").getScaleX();
                    breathMin = Math.min(breathMin, breath);
                    breathMax = Math.max(breathMax, breath);
                    blink |= !bones.getBone("lid_left").isHidden();
                }
                if (tick >= 153 && (animation.equals("walk") || animation.equals("run"))) {
                    var range = gaits.computeIfAbsent(animation, key -> new MotionRange());
                    range.sample(renderer);
                    if (range.articulated() && !screenshots.contains(animation)) capture(client, animation);
                }
            }
            if (tick >= 256 && tick <= 330 && client.world.getEntityById(pouncer.getId()) instanceof GhoulEntity ghoul) {
                var renderer = (GhoulRenderer) client.getEntityRenderDispatcher().getRenderer(ghoul);
                var jaw = renderer.getGeoModel().getAnimationProcessor().getBone("jaw");
                String animation = animation(ghoul);
                if (animation.equals("leap") && ghoul.getY() > POUNCE.y + .32) capture(client, "pounce");
                if (animation.startsWith("attack") && jaw != null && Math.abs(jaw.getRotX()) > .44f) {
                    capture(client, "head-snarl");
                }
            }
        });
    }

    private void tick(MinecraftClient client) {
        if (complete) return;
        if (++timeout > 1800) throw new IllegalStateException("Ghoul client review timed out");
        if (!requested && client.getOverlay() == null) {
            requested = true;
            client.options.hudHidden = true;
            client.options.pauseOnLostFocus = false;
            client.options.getViewDistance().setValue(5);
            client.createIntegratedServerLoader().createAndStart("GhoulReforged",
                    new LevelInfo("Ghoul Reforged", GameMode.CREATIVE, false, Difficulty.NORMAL,
                            true, new GameRules(), DataConfiguration.SAFE_MODE),
                    new GeneratorOptions(236, false, false),
                    registry -> registry.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(),
                    null);
            return;
        }
        if (client.world == null || client.player == null || client.getServer() == null) return;
        var server = client.getServer();
        if (actor == null) {
            server.submit(() -> {
                var observer = server.getPlayerManager().getPlayerList().getFirst();
                var world = observer.getServerWorld();
                world.setTimeOfDay(3600);
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                observer.teleport(world, 5.5, -55, 19, 180, 0);
                actor = ghoul(world, STAGE, 0);
                chasePrey = cow(world, STAGE.add(0, 0, -13));
                landscape(world);
            }).join();
            return;
        }
        if (!(client.world.getEntityById(actor.getId()) instanceof GhoulEntity rendered)) return;
        switch (++tick) {
            case 28 -> photograph(client, "idle-side", rendered.getPos().add(0, .72, 0), new Vec3d(3.05, .32, .03));
            case 62 -> photograph(client, "idle-quarter", rendered.getPos().add(0, .75, .17), QUARTER);
            case 152 -> server.submit(() -> {
                actor.setAiDisabled(false);
                actor.getNavigation().startMovingTo(STAGE.x, STAGE.y, STAGE.z-7, .85);
            }).join();
            case 193 -> server.submit(() -> {
                actor.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(.40);
                actor.setTarget(chasePrey);
            }).join();
            case 255 -> {
                GriffinReview.camera(client, POUNCE.add(1.5, .83, .15), new Vec3d(1.4, .48, 3.45));
                server.submit(() -> {
                    actor.setInvisible(true);
                    actor.setAiDisabled(true);
                    var world = server.getOverworld();
                    pouncer = ghoul(world, POUNCE, -90);
                    pouncePrey = cow(world, POUNCE.add(3.6, 0, 0));
                    pouncer.setAiDisabled(false);
                    pouncer.setTarget(pouncePrey);
                }).join();
            }
            case 333 -> server.submit(() -> {
                var world = server.getOverworld();
                pouncer.discard();
                pouncePrey.discard();
                chasePrey.discard();
                world.setTimeOfDay(12450);
                for (int i = 0; i < 4; i++) ghoul(world, PACK.add((i-1.5)*1.43, 0, (i%2)*.9), i*12-20);
            }).join();
            case 345 -> photograph(client, "pack-woodland", PACK.add(0, .65, .7), new Vec3d(1.4, 1.4, 7.2));
            case 360 -> {
                complete = true;
                WitchersBestiary.LOGGER.info("Ghoul review captures={}, blink={}, breathing={}, four-limb gait={}",
                        screenshots, blink, breathMax-breathMin, gaits.entrySet().stream()
                                .filter(entry -> entry.getValue().articulated()).map(Map.Entry::getKey).toList());
                client.scheduleStop();
            }
            default -> {
                if (tick > 152 && tick < 244) {
                    GriffinReview.camera(client, rendered.getPos().add(0, .65, -.08), new Vec3d(3.2, .47, -1.5));
                }
                if (tick >= 274 && tick < 326 && client.world.getEntityById(pouncer.getId()) instanceof GhoulEntity monster) {
                    GriffinReview.camera(client, monster.getPos().add(.45, .87, 0), new Vec3d(.79, .19, -1.63));
                }
            }
        }
    }

    private static String animation(GhoulEntity ghoul) {
        var controller = ghoul.getAnimatableInstanceCache().getManagerForId(ghoul.getId())
                .getAnimationControllers().get("action");
        var active = controller == null ? null : controller.getCurrentAnimation();
        return active == null ? "" : active.animation().name().substring("animation.ghoul.".length());
    }

    private void photograph(MinecraftClient client, String name, Vec3d focus, Vec3d offset) {
        GriffinReview.camera(client, focus, offset);
        shot = name;
    }

    private void capture(MinecraftClient client, String name) {
        if (!screenshots.add(name)) return;
        try (var frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            frame.writeTo(Path.of("..", name + ".png"));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static GhoulEntity ghoul(ServerWorld world, Vec3d pos, float yaw) {
        var mob = ModEntities.GHOUL.create(world);
        mob.refreshPositionAndAngles(pos, yaw, 0);
        mob.setBodyYaw(yaw);
        mob.setHeadYaw(yaw);
        mob.setAiDisabled(true);
        mob.setPersistent();
        world.spawnEntity(mob);
        return mob;
    }

    private static CowEntity cow(ServerWorld world, Vec3d pos) {
        var cow = EntityType.COW.create(world);
        cow.refreshPositionAndAngles(pos, 0, 0);
        cow.setAiDisabled(true);
        cow.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        cow.setHealth(100);
        world.spawnEntity(cow);
        return cow;
    }

    private static void landscape(ServerWorld world) {
        for (int x = -11; x <= 13; x++) for (int z = -4; z <= 19; z++) {
            int pattern = Math.floorMod(x*41 + z*87 + x*z*7, 17);
            var pos = new BlockPos(x, -60, z);
            if (pattern == 0) world.setBlockState(pos, Blocks.SHORT_GRASS.getDefaultState());
            if (pattern == 3 && z > 8) world.setBlockState(pos.down(), Blocks.PODZOL.getDefaultState());
        }
        for (var base : new BlockPos[]{new BlockPos(-6,-60,7), new BlockPos(-3,-60,5),
                new BlockPos(4,-60,7), new BlockPos(8,-60,11), new BlockPos(-8,-60,13)}) {
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 3; y <= 5; y++) {
                if (Math.abs(x)+Math.abs(z)+(y==5?1:0) <= 3) world.setBlockState(base.add(x,y,z), Blocks.DARK_OAK_LEAVES.getDefaultState());
            }
            for (int y = 0; y < 5; y++) world.setBlockState(base.up(y), Blocks.DARK_OAK_LOG.getDefaultState());
        }
    }
}
