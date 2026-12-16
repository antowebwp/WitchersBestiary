package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.WerewolfEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class WerewolfAiReview {
    private static final int PORT = 25596;
    private static final Path OUTPUT = Path.of("..");
    private record Frame(long time, int id, Vec3d wolf, Vec3d player, float hp, double peerHp, boolean human,
                         boolean transforming, boolean gallop, boolean sprint, String action, boolean primary) {}

    private final List<String> samples = new ArrayList<>();
    private final String saveName = "WerewolfAi-" + System.currentTimeMillis();
    private boolean loading, prepared, done, connected, reloading, restartRequested;
    private int tick, elapsed, videoFrame, peerWait, extendedChase;
    private Frame frame;
    private String photo;
    private Vec3d origin;
    private WerewolfEntity wolf;
    private UUID savedId;
    private float savedHealth;

    void start() {
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (!done && !reloading && tick >= 193 && tick < 267 && client.player != null) {
                client.setCameraEntity(client.player);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            if (photo == null) return;
            try (var screenshot = ScreenshotRecorder.takeScreenshot(MinecraftClient.getInstance().getFramebuffer())) {
                screenshot.writeTo(OUTPUT.resolve(photo + ".png"));
            } catch (java.io.IOException error) {
                throw new UncheckedIOException(error);
            }
            photo = null;
        });
    }

    static void startPeer() {
        ClientTickEvents.END_CLIENT_TICK.register(new WerewolfAiReview()::peer);
    }

    private void peer(MinecraftClient client) {
        if (client.getOverlay() != null) return;
        if (client.world != null) {
            connected = true;
            for (var entity : client.world.getEntities()) {
                if (entity instanceof WerewolfEntity beast && beast.age % 4 == 0) {
                    samples.add(beast.age + "," + beast.isHumanForm() + "," + beast.isGalloping() + "," + beast.getAttack());
                }
            }
            return;
        }
        if (connected) {
            write("peer-tracking.csv");
            connected = false;
            client.scheduleStop();
            return;
        }
        if (client.currentScreen instanceof ConnectScreen || ++elapsed < 30) return;
        elapsed = 0;
        var address = "127.0.0.1:" + PORT;
        var back = client.currentScreen instanceof DisconnectedScreen ? new TitleScreen() : client.currentScreen;
        ConnectScreen.connect(back, client, ServerAddress.parse(address),
                new ServerInfo("Werewolf AI review", address, ServerInfo.ServerType.OTHER), false, null);
    }

    private void tick(MinecraftClient client) {
        if (done || client.getOverlay() != null) return;
        if (++elapsed > 2800) throw new IllegalStateException("Werewolf AI review timed out at " + tick);
        if (reloading) {
            checkRestart(client);
            return;
        }
        if (!loading) {
            loading = true;
            client.options.hudHidden = true;
            client.options.pauseOnLostFocus = false;
            client.options.getEnableVsync().setValue(false);
            client.options.getViewDistance().setValue(6);
            client.options.getGamma().setValue(1.0);
            client.createIntegratedServerLoader().createAndStart(saveName,
                    new LevelInfo("Werewolf AI review", GameMode.SURVIVAL, false, Difficulty.NORMAL, true,
                            new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(239, false, false),
                    lookup -> lookup.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.DEFAULT).createDimensionsRegistryHolder(), null);
            return;
        }
        var server = client.getServer();
        if (server == null || client.world == null || client.player == null) return;
        var player = server.getPlayerManager().getPlayer(client.player.getUuid());
        if (player == null) return;
        if (!prepared) {
            server.submit(() -> prepare(player)).join();
            if (Boolean.getBoolean("witchersbestiary.werewolfAiLan") && !server.openToLan(GameMode.SURVIVAL, true, PORT)) {
                throw new IllegalStateException("Couldn't publish isolated test world");
            }
            prepared = true;
            samples.add("client_tick,scene,world_tick,wolf_x,wolf_z,player_x,player_z,range,player_hp,peer_hp,human,transform,gallop,sprint,action,primary");
            return;
        }
        if (Boolean.getBoolean("witchersbestiary.werewolfAiLan") && tick == 0 && peerWait++ < 1500
                && server.submit(() -> server.getPlayerManager().getPlayer("WerewolfPeer") == null).join()) return;
        frame = server.submit(() -> {
            if (tick != 194 || extendedChase >= 36) script(player);
            var world = player.getServerWorld();
            var peer = world.getServer().getPlayerManager().getPlayer("WerewolfPeer");
            return new Frame(world.getTime(), wolf.getId(), wolf.getPos(), player.getPos(), player.getHealth(),
                    peer == null ? -1 : peer.getHealth(),
                    wolf.isHumanForm(), wolf.isTransforming(), wolf.isGalloping(), player.isSprinting(),
                    wolf.getAttack().name(), wolf.getTarget() == player);
        }).join();
        if (tick == 194 && extendedChase++ < 36) {
            record();
            return;
        }
        tick++;
        record();
        client.options.forwardKey.setPressed(tick >= 194 && tick < 264);
        client.options.sprintKey.setPressed(tick >= 194 && tick < 264);
        frameCamera(client);
        if (tick >= 770) {
            savedId = wolf.getUuid();
            savedHealth = server.submit(() -> {
                server.saveAll(false, true, true);
                return wolf.getHealth();
            }).join();
            write("gameplay.csv");
            client.setCameraEntity(client.player);
            reloading = true;
            client.getNetworkHandler().getConnection().disconnect(net.minecraft.text.Text.literal("Reload test save"));
        }
    }

    private void checkRestart(MinecraftClient client) {
        var server = client.getServer();
        if (!restartRequested) {
            if (server != null || client.world != null) return;
            restartRequested = true;
            client.send(() -> client.createIntegratedServerLoader().start(saveName, () -> {
                throw new IllegalStateException("Couldn't reopen isolated Werewolf review save");
            }));
            return;
        }
        if (server == null || client.player == null || client.world == null) return;
        var persisted = server.submit(() -> {
            var matches = server.getOverworld().getEntitiesByClass(WerewolfEntity.class,
                    new net.minecraft.util.math.Box(origin.add(-7, -4, 45), origin.add(7, 7, 84)), wolf -> true);
            return matches.size() == 1 && matches.getFirst().getUuid().equals(savedId)
                    && matches.getFirst().isHumanForm() && matches.getFirst().getHealth() == savedHealth;
        }).join();
        samples.add("# Integrated server restart, one human with the same UUID and health: " + persisted);
        write("gameplay.csv");
        done = true;
        client.scheduleStop();
    }

    private void write(String name) {
        try {
            Files.write(OUTPUT.resolve(name), samples);
        } catch (java.io.IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void prepare(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, world.getServer());
        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, world.getServer());
        world.setTimeOfDay(4800);
        var center = world.getSpawnPos().up(16);
        origin = center.toBottomCenterPos();
        player.teleport(world, origin.x, origin.y, origin.z + 9, 0, 0);
        for (var base : BlockPos.iterate(center.add(-6, -1, -6), center.add(6, -1, 84))) {
            var block = base.getZ() < center.getZ() + 49 ? Blocks.GRASS_BLOCK : Blocks.PODZOL;
            world.setBlockState(base, block.getDefaultState());
        }
        for (int z : new int[]{54, 59, 66}) {
            for (int x : new int[]{-3, 0, 3}) {
                int offset = z == 59 ? x + 1 : x;
                for (int height = 0; height < 5; height++) {
                    world.setBlockState(center.add(offset, height, z), Blocks.SPRUCE_LOG.getDefaultState());
                }
            }
        }
        for (var at : BlockPos.iterate(center.add(-5, 0, 69), center.add(5, 0, 76))) {
            world.setBlockState(at, Blocks.GRASS_BLOCK.getDefaultState());
        }
        wolf = spawn(player, origin);
        wolf.setAiDisabled(true);
        wolf.setHealth(98);
    }

    private WerewolfEntity spawn(ServerPlayerEntity player, Vec3d at) {
        var entity = ModEntities.WEREWOLF.create(player.getServerWorld());
        if (entity == null) throw new IllegalStateException("Couldn't create werewolf");
        entity.setPersistent();
        entity.refreshPositionAndAngles(at, 0, 0);
        player.getServerWorld().spawnEntity(entity);
        return entity;
    }

    private void script(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        var peer = world.getServer().getPlayerManager().getPlayer("WerewolfPeer");
        if (peer != null && tick < 444 && !peer.isCreative()) {
            peer.changeGameMode(GameMode.CREATIVE);
            peer.teleport(world, origin.x + 2, origin.y, origin.z + 77, 180, 0);
        }
        if (tick == 30) world.setTimeOfDay(17800);
        if (tick == 90) beginChase(player, 0, 10);
        if (tick == 155) beginChase(player, 0, 20);
        if (tick == 194) beginChase(player, 0, 8);
        if (tick == 294) {
            // Let the same mob reacquire after the runner creates a new gap.
            var p = player.getPos();
            player.teleport(world, p.x, p.y, Math.min(origin.z + 73, p.z + 13), 0, 0);
        }
        if (tick == 350) beginChase(player, 45, 7);
        if (tick == 367) player.teleport(world, origin.x, origin.y + 1, origin.z + 74, 180, 0);
        if (tick == 441) {
            var point = origin.add(0, 1, 72);
            wolf.refreshPositionAndAngles(point, 0, 0);
            player.teleport(world, point.x, point.y, point.z + 2.2, 180, 0);
        }
        if (tick == 444 && peer != null) {
            var point = origin.add(1.45, 1, 74);
            peer.teleport(world, point.x, point.y, point.z, 180, 0);
            peer.changeGameMode(GameMode.SURVIVAL);
            peer.setHealth(20);
        }
        if (tick == 450) world.setTimeOfDay(500);
        if (tick == 508) {
            player.setHealth(20);
            wolf.setHealth(wolf.getMaxHealth() * .28f);
        }
        if (tick == 552) {
            var fire = world.getRegistryManager().get(RegistryKeys.DAMAGE_TYPE)
                    .entryOf(com.witchersbestiary.signs.SignManager.FIRE);
            wolf.damage(new net.minecraft.entity.damage.DamageSource(fire), 1);
            samples.add("# Igni damage type suppresses regeneration: " + wolf.regenerationSuppressed());
        }
        if (tick == 580) {
            player.changeGameMode(GameMode.CREATIVE);
            if (peer != null) peer.changeGameMode(GameMode.CREATIVE);
            // Take the creature out of combat before verifying dawn and serialization.
            wolf.setTarget(null);
            wolf.setAiDisabled(true);
        }
        if (tick == 754) {
            var nbt = new NbtCompound();
            wolf.saveNbt(nbt);
            var copy = net.minecraft.entity.EntityType.loadEntityWithPassengers(nbt, world, entity -> entity);
            samples.add("# Save/load: " + (copy instanceof WerewolfEntity saved && saved.getUuid().equals(wolf.getUuid())
                    && saved.isHumanForm() == wolf.isHumanForm() && saved.getHealth() == wolf.getHealth()));
        }
        if (player.getHealth() < 7 && player.isAlive()) player.setHealth(20);
    }

    private void beginChase(ServerPlayerEntity player, int start, int gap) {
        var world = player.getServerWorld();
        world.setTimeOfDay(17800);
        wolf.discard();
        wolf = spawn(player, origin.add(0, 0, start));
        player.teleport(world, origin.x, origin.y + (start + gap >= 69 ? 1 : 0), origin.z + start + gap, 0, 0);
        player.setHealth(20);
        player.getHungerManager().setFoodLevel(20);
    }

    private void frameCamera(MinecraftClient client) {
        if (client.world.getEntityById(frame.id()) == null) return;
        Vec3d focus = frame.wolf().add(0, 1.45, 0);
        boolean chase = tick >= 193 && tick < 350;
        if (chase) focus = focus.lerp(frame.player().add(0, 1, 0), .46);
        GriffinReview.camera(client, focus, chase ? new Vec3d(11.2, 3.6, 3.4) : new Vec3d(5.7, 2.5, 2.8));
        var camera = client.getCameraEntity();
        camera.prevX = camera.getX();
        camera.prevY = camera.getY();
        camera.prevZ = camera.getZ();
        camera.prevYaw = camera.getYaw();
        if (tick >= 24 && tick <= 28) photo = "day-human";
        if (tick >= 43 && tick <= 48) photo = "night-transformation";
        if (tick >= 75 && tick <= 80) photo = "night-beast";
        if (tick >= 456 && tick <= 462) photo = "dawn-active";
        if (tick >= 744 && tick <= 749) photo = "dawn-human";
        if (photo == null && tick >= 198 && tick < 350 && tick % 2 == 0) photo = String.format(Locale.ROOT, "chase-%03d", videoFrame++);
    }

    private void record() {
        String scene = tick < 31 ? "day" : tick < 91 ? "dusk" : tick < 156 ? "ten" : tick < 195 ? "twenty"
                : tick < 295 ? "sprint" : tick < 351 ? "separation" : tick < 451 ? "obstacles" : "dawn";
        samples.add(String.format(Locale.ROOT, "%d,%s,%d,%.5f,%.5f,%.5f,%.5f,%.5f,%.1f,%.1f,%b,%b,%b,%b,%s,%b", tick, scene,
                frame.time(), frame.wolf().x, frame.wolf().z, frame.player().x, frame.player().z,
                frame.wolf().distanceTo(frame.player()), frame.hp(), frame.peerHp(), frame.human(), frame.transforming(),
                frame.gallop(), frame.sprint(), frame.action(), frame.primary()));
    }
}
