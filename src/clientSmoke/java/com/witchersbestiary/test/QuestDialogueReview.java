package com.witchersbestiary.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.witchersbestiary.client.signs.SignsClient;
import com.witchersbestiary.signs.SignPackets;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignType;
import com.witchersbestiary.client.quest.DialogueScreen;
import com.witchersbestiary.economy.Currency;
import com.witchersbestiary.quest.DialoguePackets;
import com.witchersbestiary.quest.StoryNpcEntity;
import net.minecraft.util.math.Box;
import java.util.TreeSet;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.Hand;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;
import org.lwjgl.glfw.GLFW;

/** Coordinates two ordinary clients. Test fixtures alone run directly on the integrated server. */
public final class QuestDialogueReview implements net.fabricmc.api.ClientModInitializer {
    private final String role = System.getProperty("witchersbestiary.qe02Review");
    private final Path folder = Path.of(System.getProperty("witchersbestiary.qe02ReviewDir"));
    private final int port = Integer.getInteger("witchersbestiary.qe02ReviewPort");
    private final boolean gameplay = Boolean.getBoolean("witchersbestiary.qe04Review");
    private final boolean expansion = Boolean.getBoolean("witchersbestiary.qe07Review");
    private final boolean story = expansion || Boolean.getBoolean("witchersbestiary.qe03Review");
    private final boolean mill = Boolean.getBoolean("witchersbestiary.qe04bReview");
    private final boolean location = Boolean.getBoolean("witchersbestiary.qe04cReview");
    private final boolean summonReview = Boolean.getBoolean("witchersbestiary.qe05dSummonReview");
    private final TreeSet<String> summonAnimations = new TreeSet<>();
    private final boolean adaptive = Boolean.getBoolean("witchersbestiary.qe06cReview");
    private final boolean lastCandle = Boolean.getBoolean("witchersbestiary.qp01Review");
    private final boolean flatCandle = Boolean.getBoolean("witchersbestiary.qp01Flat");
    private final boolean naturalCandle = Boolean.getBoolean("witchersbestiary.qp01Natural");
    private final boolean legacyCandle = Boolean.getBoolean("witchersbestiary.qp01Legacy");
    private final boolean director = Boolean.getBoolean("witchersbestiary.qe06dReview");
    private final boolean external = Boolean.getBoolean("witchersbestiary.qe06bReview");
    private final boolean adventure = Boolean.getBoolean("witchersbestiary.qe06aReview");
    private final boolean bell = Boolean.getBoolean("witchersbestiary.qe05cBellReview");
    private volatile LocationReply locationReply;
    private net.minecraft.util.math.BlockPos sampledBlock;
    private record LocationReply(long nonce, int outcome) {}
    private net.minecraft.server.MinecraftServer preparingMill;
    private net.minecraft.server.MinecraftServer preparingLastCandle;
    private net.minecraft.server.MinecraftServer awaitingLastCandle;
    private final TreeSet<String> observedMotion = new TreeSet<>();
    private boolean started, ready, hidden, blinkObserved, turnObserved, reopened;
    private float breathMin = Float.MAX_VALUE, breathMax = 0;
    private int flyingTicks;
    private net.minecraft.util.math.Vec3d walkTarget;
    private int walkTicks;
    private long nonce = -1, replied = -1;
    private int ticks, lastConnect = -1000;

    @Override
    public void onInitializeClient() { start(); }

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        if (story) net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.END.register(ctx -> observeStory(MinecraftClient.getInstance()));
        if (summonReview) net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.END.register(ctx -> {
            var client = MinecraftClient.getInstance();
            for (var ghost : nearbyWraiths(client)) {
                var controllers = ghost.getAnimatableInstanceCache().getManagerForId(ghost.getId()).getAnimationControllers();
                var action = controllers.get("action");
                if (action != null && action.getCurrentAnimation() != null)
                    summonAnimations.add(ghost.getUuidAsString() + "/" + action.getCurrentAnimation().animation().name());
            }
        });
        if (lastCandle && role.equals("host"))
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(this::installLastCandle);
        if (mill && role.equals("host"))
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(this::installMill);
    }

    private void tick(MinecraftClient client) {
        try {
            ticks++;
            if (ticks > (mill || location ? 12000 : 4000)) throw new IllegalStateException("Quest client review timeout");
            if (!hidden) {
                hidden = true;
                GLFW.glfwHideWindow(client.getWindow().getHandle());
                client.options.pauseOnLostFocus = false;
                if (story && !mill && !location) client.options.hudHidden = true;
                client.options.tutorialStep = net.minecraft.client.tutorial.TutorialStep.NONE;
                client.options.getMaxFps().setValue(24);
                client.options.getViewDistance().setValue(3);
                client.options.getSimulationDistance().setValue(5);
            }
            if (client.getOverlay() != null) return;
            if (role.equals("host") && !started) {
                started = true;
                if (legacyCandle) {
                    reopened = true;
                    client.createIntegratedServerLoader().start("QuestDialogueReview",
                            () -> { throw new IllegalStateException("Could not open isolated legacy cottage"); });
                    return;
                }
                var data = external || director || lastCandle || expansion ? new DataConfiguration(new net.minecraft.resource.DataPackSettings(
                        lastCandle ? java.util.List.of("vanilla", "file/last-candle.zip", "file/last-candle-site.zip")
                                : expansion ? java.util.List.of("vanilla", "file/last-candle.zip", "file/last-candle-site.zip")
                                : java.util.List.of("vanilla", director ? "file/director-stories.zip" : "file/forest-mystery.zip"),
                        java.util.List.of()),
                        DataConfiguration.SAFE_MODE.enabledFeatures()) : DataConfiguration.SAFE_MODE;
                client.createIntegratedServerLoader().createAndStart("QuestDialogueReview",
                        new LevelInfo("Quest Dialogue Review", GameMode.CREATIVE, false, Difficulty.NORMAL,
                                true, new GameRules(), data), new GeneratorOptions(239, director || lastCandle, false),
                                lookup -> lookup.get(RegistryKeys.WORLD_PRESET).get(location && !external && !flatCandle ? WorldPresets.DEFAULT : WorldPresets.FLAT)
                                        .createDimensionsRegistryHolder(), null);
                return;
            }
            if (role.equals("host") && !ready && client.player != null) setup(client);
            if (role.equals("guest") && client.player == null && Files.exists(folder.resolve("host.ready"))
                    && ticks - lastConnect > 120 && !(client.currentScreen instanceof ConnectScreen)) {
                lastConnect = ticks;
                String address = "127.0.0.1:" + port;
                ConnectScreen.connect(new TitleScreen(), client, ServerAddress.parse(address),
                        new ServerInfo("Quest review", address, ServerInfo.ServerType.OTHER), false, null);
            }
            if (walkTarget != null && client.player != null) {
                var player = client.player;
                double x = walkTarget.x - player.getX(), z = walkTarget.z - player.getZ();
                boolean moving = Math.hypot(x, z) > .19 && ++walkTicks < 110;
                client.options.forwardKey.setPressed(moving);
                if (moving) player.setYaw((float) Math.toDegrees(Math.atan2(-x, z)));
                else walkTarget = null;
            }
            if (flyingTicks > 0 && --flyingTicks == 0) client.options.forwardKey.setPressed(false);
            var path = folder.resolve(role + ".command");
            if (!Files.exists(path) || client.player == null || client.world == null) return;
            String[] line = Files.readString(path).strip().split(" ", 3);
            long command = Long.parseLong(line[0]);
            if (command != nonce) {
                nonce = command;
                perform(client, line);
            } else if (replied != nonce) {
                reply(client);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Quest dialogue review failed for " + role, e);
        }
    }

    private void setup(MinecraftClient client) {
        ready = true;
        var server = client.getServer();
        server.execute(() -> {
            try {
                server.setOnlineMode(false);
                server.getNetworkIo().bind(InetAddress.getLoopbackAddress(), port);
                var world = server.getOverworld();
                if (location) {
                    if (!reopened) {
                        if (lastCandle && naturalCandle) {
                            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                            world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                            world.setTimeOfDay(3500);
                        } else if (lastCandle) {
                            for (int x = 3; x <= 4; x++)
                                for (int z = 3; z <= 4; z++) world.setChunkForced(x, z, true);
                            preparingLastCandle = server;
                            return;
                        } else if (director) QuestLocationReviewFixture.prepareAdventure(world, folder, "director_stories:keeper");
                        else if (external) QuestLocationReviewFixture.preparePack(world, folder);
                        else if (adventure) QuestLocationReviewFixture.prepareAdventure(world, folder,
                                adaptive ? "adaptive_demo:guide" : "witchersbestiary:roadside_guide");
                        else if (bell) QuestLocationReviewFixture.prepareBell(world, folder);
                        else QuestLocationReviewFixture.prepare(world, folder);
                    }
                    Files.writeString(folder.resolve("host.ready"), reopened ? "reopened" : "ready");
                    return;
                }
                if (mill) {
                    if (!reopened) {
                        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                        world.setTimeOfDay(3500);
                        for (int x = 6; x <= 9; x++)
                            for (int z = 5; z <= 6; z++) world.setChunkForced(x, z, true);
                        preparingMill = server;
                    } else {
                        Files.writeString(folder.resolve("host.ready"), "reopened");
                    }
                    return;
                }
                if (expansion && reopened) {
                    Files.writeString(folder.resolve("host.ready"), "reopened");
                    return;
                }
                if (story) {
                    world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                    world.setTimeOfDay(3500);
                    var blocks = new net.minecraft.util.math.BlockPos.Mutable();
                    for (int x = -12; x <= 12; x++) {
                        for (int z = -5; z <= 16; z++) {
                            var floor = Math.floorMod(x * 7 + z * 11, 5) == 0
                                    ? net.minecraft.block.Blocks.MOSSY_COBBLESTONE : net.minecraft.block.Blocks.ANDESITE;
                            world.setBlockState(blocks.set(x, -61, z), floor.getDefaultState());
                        }
                        for (int y = -60; y <= -55; y++) {
                            var wall = x % 5 == 0 ? net.minecraft.block.Blocks.STRIPPED_DARK_OAK_LOG
                                    : y < -58 ? net.minecraft.block.Blocks.COBBLESTONE : net.minecraft.block.Blocks.SPRUCE_PLANKS;
                            world.setBlockState(blocks.set(x, y, -4), wall.getDefaultState());
                        }
                    }
                    world.getEntitiesByClass(net.minecraft.entity.mob.SlimeEntity.class, new Box(-25, -63, -25, 25, -49, 25),
                            e -> true).forEach(net.minecraft.entity.Entity::discard);
                    world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                    placeStory(server, "witchersbestiary:edmund", -1.25);
                    placeStory(server, "witchersbestiary:mirta", 1.25);
                    placeStory(server, "example:halvar", -3.65);
                    placeStory(server, "example:vesna", 3.65);
                    if (expansion) {
                        placeStory(server, "qe07:default", 0);
                        placeStory(server, "qe07:hunter", -8.45);
                        placeStory(server, "qe07:herbalist", -6.05);
                        placeStory(server, "qe07:merchant", 6.05);
                        placeStory(server, "qe07:cleric", 8.45);
                        placeStory(server, "last_candle:velimir", 10.85);
                    }
                    if (gameplay) {
                        for (int x = 24; x <= 36; x += 4)
                            world.setBlockState(blocks.set(x, -60, 0), net.minecraft.block.Blocks.STONE.getDefaultState());
                    }
                }
                for (var tag : story ? new String[0] : new String[] {"wb_missing_hunter", "wb_night_watch"}) {
                    var villager = new VillagerEntity(EntityType.VILLAGER, world);
                    villager.setVillagerData(villager.getVillagerData().withProfession(net.minecraft.village.VillagerProfession.FARMER));
                    villager.setAiDisabled(true);
                    villager.setInvulnerable(true);
                    villager.refreshPositionAndAngles(tag.equals("wb_missing_hunter") ? 0.5 : 4.5, -60, 0.5, 0, 0);
                    villager.addCommandTag(tag);
                    world.spawnEntity(villager);
                }
                Files.writeString(folder.resolve("host.ready"), "ready");
            } catch (Exception e) {
                if (mill || location) {
                    writeFailure(e);
                }
                throw new IllegalStateException("Cannot set up loopback test world", e);
            }
        });
    }

    private void installLastCandle(net.minecraft.server.MinecraftServer server) {
        if (server == awaitingLastCandle) {
            var world = server.getOverworld();
            int y = flatCandle ? -60 : 138;
            if (world.getEntitiesByClass(StoryNpcEntity.class, new Box(48, y, 48, 74, y + 25, 72),
                    npc -> npc.profileId().equals("last_candle:velimir") && npc.isAiDisabled()).size() != 1) return;
            awaitingLastCandle = null;
            try {
                if (!(world.getBlockState(new net.minecraft.util.math.BlockPos(62, y + 3, 57)).getBlock() instanceof net.minecraft.block.DoorBlock))
                    throw new IllegalStateException("Expected bedroom door");
                Files.writeString(folder.resolve("host.ready"), "ready");
            } catch (Exception e) {
                writeFailure(e);
            }
            return;
        }
        if (server != preparingLastCandle) return;
        var world = server.getOverworld();
        for (int x = 3; x <= 4; x++) {
            for (int z = 3; z <= 4; z++) {
                if (!world.isChunkLoaded(net.minecraft.util.math.ChunkPos.toLong(x, z))
                        || world.getChunk(x, z).getLevelType() != net.minecraft.server.world.ChunkLevelType.ENTITY_TICKING) return;
            }
        }
        preparingLastCandle = null;
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
            world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
            world.setTimeOfDay(3500);
            int y = flatCandle ? -60 : 138;
            var origin = new net.minecraft.util.math.BlockPos(48, y, 48);
            var bedroom = origin.add(14, 3, 9);
            var source = server.getCommandSource();
            var commands = server.getCommandManager();
            if (!flatCandle) commands.executeWithPrefix(source, "fill 48 137 48 73 137 71 minecraft:stone");
            commands.executeWithPrefix(source, "setblock 48 " + y + " 48 minecraft:diamond_block");
            String positioned = "execute positioned 48 " + y + " 48 run function last_candle_site:";
            commands.executeWithPrefix(source, positioned + "install");
            if (!world.getBlockState(origin).isOf(net.minecraft.block.Blocks.DIAMOND_BLOCK)
                    || !world.getBlockState(bedroom).isAir())
                throw new IllegalStateException("Obstructed site changed");
            commands.executeWithPrefix(source, "setblock 48 " + y + " 48 minecraft:air");
            commands.executeWithPrefix(source, positioned + "check");
            commands.executeWithPrefix(source, positioned + "install");
            commands.executeWithPrefix(source, positioned + "install");
            awaitingLastCandle = server;
        } catch (Exception e) {
            writeFailure(e);
            throw new IllegalStateException("Last Candle site setup failed", e);
        }
    }

    private void installMill(net.minecraft.server.MinecraftServer server) {
        if (server != preparingMill) return;
        var world = server.getOverworld();
        for (int x = 6; x <= 9; x++) {
            for (int z = 5; z <= 6; z++) {
                if (!world.isChunkLoaded(net.minecraft.util.math.ChunkPos.toLong(x, z))
                        || world.getChunk(x, z).getLevelType() != net.minecraft.server.world.ChunkLevelType.ENTITY_TICKING) return;
            }
        }
        preparingMill = null;
        try {
            var source = server.getCommandSource().withPosition(new net.minecraft.util.math.Vec3d(122, -60, 106));
            server.getCommandManager().executeWithPrefix(source, "function witchersbestiary:qe04b/install");
            for (String name : new String[] {"borislav", "edmund", "ratibor"}) {
                if (world.getEntitiesByClass(StoryNpcEntity.class, new Box(96, -61, 96, 149, -55, 108),
                        npc -> npc.profileId().equals("witchersbestiary:mill_" + name) && npc.isAiDisabled()).size() != 1)
                    throw new IllegalStateException("Scene function did not place " + name
                            + "; floor " + world.getBlockState(new net.minecraft.util.math.BlockPos(102, -61, 98))
                            + "; note " + world.getBlockState(new net.minecraft.util.math.BlockPos(110, -60, 100)));
            }
            Files.writeString(folder.resolve("host.ready"), "ready");
        } catch (Exception error) {
            writeFailure(error);
        } finally {
            for (int x = 6; x <= 9; x++)
                for (int z = 5; z <= 6; z++) world.setChunkForced(x, z, false);
        }
    }

    private void writeFailure(Exception error) {
        try {
            Files.writeString(folder.resolve("host.failure"), error.toString());
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Could not record native review failure", error);
        }
    }

    private void perform(MinecraftClient client, String[] line) throws Exception {
        switch (line[1]) {
            case "teleport", "kill", "remove", "camera", "story_walk", "story_gesture", "story_look", "kill_bound", "aim_enemy", "qp01_explore" -> client.getServer().execute(() -> mutate(client, line[1], line[2]));
            case "qp01_take_loot" -> {
                var handler = client.player.currentScreenHandler;
                int size = handler.slots.size() - 36;
                for (int i = 0; i < size; i++)
                    if (handler.getSlot(i).hasStack()) client.interactionManager.clickSlot(handler.syncId, i, 0,
                            net.minecraft.screen.slot.SlotActionType.QUICK_MOVE, client.player);
            }
            case "qp01_walk" -> {
                var args = line[2].split(" ");
                walkTarget = new net.minecraft.util.math.Vec3d(Double.parseDouble(args[0]), 0, Double.parseDouble(args[1]));
                walkTicks = 0;
            }
            case "qp01_look" -> {
                var args = line[2].split(" ");
                var eye = client.player.getEyePos();
                var target = new net.minecraft.util.math.Vec3d(Double.parseDouble(args[0]), Double.parseDouble(args[1]),
                        Double.parseDouble(args[2])).subtract(eye);
                client.player.setYaw((float) Math.toDegrees(Math.atan2(-target.x, target.z)));
                client.player.setPitch((float) Math.toDegrees(Math.atan2(-target.y, target.horizontalLength())));
                client.player.networkHandler.sendPacket(new net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.LookAndOnGround(
                        client.player.getYaw(), client.player.getPitch(), client.player.isOnGround()));
            }
            case "talk", "trade" -> {
                var player = client.player;
                var nearby = player.getBoundingBox().expand(5);
                var choices = story ? client.world.getEntitiesByClass(StoryNpcEntity.class, nearby, e -> line.length < 3 || line[2].equals(e.profileId()))
                        : client.world.getEntitiesByClass(VillagerEntity.class, nearby, e -> true);
                var npc = choices.stream().min(java.util.Comparator.comparingDouble(player::squaredDistanceTo)).orElseThrow();
                boolean quest = line[1].equals("talk");
                client.getNetworkHandler().sendPacket(net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket
                        .interact(npc, quest, Hand.MAIN_HAND));
                if (lastCandle && quest) client.getNetworkHandler().sendPacket(new net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket(
                        player, net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket.Mode.RELEASE_SHIFT_KEY));
            }
            case "select" -> {
                var screen = (DialogueScreen) client.currentScreen;
                for (int i = 0; i <= Integer.parseInt(line[2]); i++) screen.keyPressed(GLFW.GLFW_KEY_DOWN, 0, 0);
                screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
            }
            case "close" -> client.currentScreen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
            case "scroll" -> client.currentScreen.mouseScrolled(client.currentScreen.width / 2.0,
                    client.currentScreen.height / 2.0, 0, -6);
            case "scale" -> {
                client.options.getGuiScale().setValue(Integer.parseInt(line[2]));
                client.onResolutionChanged();
            }
            case "quest_command" -> client.getNetworkHandler().sendChatCommand(line[2]);
            case "test_yrden" -> {
                var server = client.getServer();
                server.execute(() -> {
                    var player = server.getPlayerManager().getPlayer(client.player.getUuid());
                    var signs = com.witchersbestiary.signs.SignManager.state(player);
                    signs.learn(com.witchersbestiary.signs.SignType.YRDEN);
                    signs.select(com.witchersbestiary.signs.SignType.YRDEN);
                    if (!com.witchersbestiary.signs.SignManager.cast(player, 1))
                        writeFailure(new IllegalStateException("Yrden fixture cast failed"));
                });
            }
            case "grave_blade" -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
                    new com.witchersbestiary.equipment.armory.LegendaryAbilities.Activate());
            case "senses" -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
                    new com.witchersbestiary.contracts.tracking.TrackingPackets.Toggle(Boolean.parseBoolean(line[2])));
            case "qp014_skills" -> SignsClient.send(SignPackets.OPEN_TREE, 0);
            case "qp014_fixture_signs" -> client.getServer().submit(() -> {
                var player = client.getServer().getPlayerManager().getPlayer(client.player.getUuid());
                for (var sign : SignType.values()) SignManager.state(player).learn(sign);
                var category = net.puffish.skillsmod.api.SkillsAPI.getCategory(
                        net.minecraft.util.Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
                if (category.streamSkills().count() != 45) throw new IllegalStateException("Expected 45 skills");
                category.addExtraPoints(player, 3);
                category.getSkill("intensity").orElseThrow().unlock(player);
                if (category.getPointsLeft(player) != 2) throw new IllegalStateException("Skill purchase must spend one point");
                SignManager.sync(player);
                SignManager.syncMastery(player);
            }).join();
            case "qp014_cast_prepare" -> client.getServer().submit(() -> {
                var player = client.getServer().getPlayerManager().getPlayer(client.player.getUuid());
                for (int i = 0; i < 400; i++) SignManager.state(player).tick();
                SignManager.sync(player);
            }).join();
            case "wb02_read_lesson" -> client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
            case "wb02_equip_axii" -> SignsClient.send(5, SignType.AXII.ordinal() * 16 + 4);
            case "qp014_cast" -> {
                int sign = Integer.parseInt(line[2]);
                SignsClient.send(0, sign);
                SignsClient.send(SignPackets.PRESS, sign);
                SignsClient.send(SignPackets.RELEASE, sign);
            }
            case "qp014_menu" -> {
                if (client.currentScreen != null) client.currentScreen.close();
            }
            case "qp013_duck" -> client.options.sneakKey.setPressed(Boolean.parseBoolean(line[2]));
            case "qp013_mine" -> {
                if (client.player.raycast(4.5, 1, false) instanceof net.minecraft.util.hit.BlockHitResult hit
                        && hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK)
                    client.interactionManager.attackBlock(hit.getBlockPos(), hit.getSide());
            }
            case "qp013_hud" -> client.options.hudHidden = Boolean.parseBoolean(line[2]);
            case "qp013_journal" -> net.minecraft.client.option.KeyBinding.onKeyPressed(
                    net.minecraft.client.util.InputUtil.Type.KEYSYM.createFromCode(GLFW.GLFW_KEY_F7));
            case "inspect" -> com.witchersbestiary.client.tracking.WitcherSensesClient.inspect();
            case "block" -> {
                if (client.player.raycast(4.5, 1, false) instanceof net.minecraft.util.hit.BlockHitResult hit)
                    client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
            }
            case "duel_slot" -> {
                int slot = Integer.parseInt(line[2]);
                client.player.getInventory().selectedSlot = slot;
                client.getNetworkHandler().sendPacket(new net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket(slot));
            }
            case "duel_use" -> {
                var coords = line[2].split(" ");
                var pos = new net.minecraft.util.math.BlockPos(Integer.parseInt(coords[0]), Integer.parseInt(coords[1]),
                        Integer.parseInt(coords[2]));
                if (!client.world.getBlockState(pos).isOf(com.witchersbestiary.fist.DuelStone.BLOCK))
                    throw new IllegalStateException("Duel Stone is missing on the client");
                client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, new net.minecraft.util.hit.BlockHitResult(
                        pos.toCenterPos(), net.minecraft.util.math.Direction.UP, pos, false));
            }
            case "duel_button" -> {
                if (line[2].equals("open")) {
                    net.minecraft.client.option.KeyBinding.onKeyPressed(net.minecraft.client.util.InputUtil.fromKeyCode(GLFW.GLFW_KEY_O, 0));
                    break;
                }
                if (!(client.currentScreen instanceof com.witchersbestiary.client.fist.DuelScreen screen))
                    throw new IllegalStateException("Expected a visible DuelScreen");
                var label = net.minecraft.text.Text.translatable("duel.witchersbestiary." + line[2]).getString();
                for (var entry : screen.children()) {
                    if (entry instanceof net.minecraft.client.gui.widget.ButtonWidget button && button.active
                            && button.getMessage().getString().equals(label)) {
                        screen.mouseClicked(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0, 0);
                        break;
                    }
                }
            }
            case "duel_other_session" -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
                    new com.witchersbestiary.fist.DuelPackets.Control(java.util.UUID.fromString(line[2]), 0));
            case "quest_other_session" -> {
                var screen = (DialogueScreen) client.currentScreen;
                var field = DialogueScreen.class.getDeclaredField("view");
                field.setAccessible(true);
                var view = (DialoguePackets.View) field.get(screen);
                net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
                        new DialoguePackets.Reply(java.util.UUID.fromString(line[2]), view.page(), 0));
            }
            case "attack_enemy" -> {
                var enemy = client.world.getEntitiesByClass(net.minecraft.entity.mob.HostileEntity.class,
                        client.player.getBoundingBox().expand(2.5), this::reviewEnemy).stream()
                        .min(java.util.Comparator.comparingDouble(client.player::squaredDistanceTo));
                enemy.ifPresent(victim -> client.interactionManager.attackEntity(client.player, victim));
            }
            case "sample_block" -> {
                var xyz = line[2].split(" ");
                sampledBlock = new net.minecraft.util.math.BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
            }
            case "location_command" -> {
                long commandNonce = nonce;
                var server = client.getServer();
                server.execute(() -> {
                    try {
                        var source = QuestLocationReviewFixture.atAnchor(server.getCommandSource(), folder);
                        locationReply = new LocationReply(commandNonce, server.getCommandManager().getDispatcher()
                                .execute("wbquest location " + line[2], source));
                    } catch (Exception error) {
                        writeFailure(error);
                    }
                });
            }
            case "stop_flight" -> {
                flyingTicks = 0;
                client.options.forwardKey.setPressed(false);
            }
            case "fly_forward" -> {
                flyingTicks = Integer.parseInt(line[2]);
                client.player.getAbilities().flying = true;
                client.player.sendAbilitiesUpdate();
                client.options.forwardKey.setPressed(true);
            }
            case "scene_points" -> {
                var server = client.getServer();
                server.execute(() -> {
                    try {
                        QuestLocationReviewFixture.readAdventure(server, folder,
                                director ? "director_stories:ash_tracks" : external ? "forest_mystery:forest_mystery"
                                        : adaptive ? "adaptive_demo:trail" : "witchersbestiary:roadside_trail");
                    } catch (java.io.IOException ex) {
                        writeFailure(ex);
                    }
                });
            }
            case "restart" -> {
                Files.deleteIfExists(folder.resolve("host.ready"));
                client.world.disconnect();
                client.disconnect();
                reopened = true;
                ready = false;
                client.createIntegratedServerLoader().start("QuestDialogueReview",
                        () -> { throw new IllegalStateException("Could not reopen saved mill review world"); });
            }
            case "shot" -> {
                try (var image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
                    image.writeTo(folder.resolve(role + "-" + line[2] + ".png"));
                }
            }
            case "disconnect" -> {
                client.world.disconnect();
                client.disconnect();
                client.setScreen(new TitleScreen());
                lastConnect = ticks;
            }
            case "stop" -> client.scheduleStop();
            case "state" -> { }
            default -> throw new IllegalArgumentException(line[1]);
        }
    }

    private void mutate(MinecraftClient client, String action, String argument) {
        var server = client.getServer();
        var world = server.getOverworld();
        if (story && action.startsWith("story_")) {
            var parts = argument.split(" ");
            var npc = world.getEntitiesByClass(StoryNpcEntity.class, new Box(-16, -64, -16, 16, -48, 24),
                    e -> e.getCommandTags().contains(parts[0])).stream().findFirst().orElseThrow();
            if (action.equals("story_look")) {
                npc.setAiDisabled(false);
            } else if (action.equals("story_walk")) {
                npc.setAiDisabled(false);
                npc.getNavigation().startMovingTo(npc.getX(), -60, 10, .9);
            } else {
                var source = server.getCommandSource();
                server.getCommandManager().executeWithPrefix(source, "wbnpc gesture " + npc.getUuid() + " " + parts[1]);
            }
            return;
        }
        if (action.equals("kill_bound")) {
            var player = server.getPlayerManager().getPlayer(argument);
            if (player != null) world.getEntitiesByClass(net.minecraft.entity.mob.HuskEntity.class,
                    new Box(19, -65, -24, 65, -40, 24), e -> e.isAlive())
                    .forEach(victim -> victim.damage(victim.getDamageSources().playerAttack(player), 1000));
            return;
        }
        if (action.equals("remove")) {
            world.getEntitiesByClass(VillagerEntity.class, new net.minecraft.util.math.Box(-4, -64, -4, 8, -55, 8),
                    npc -> npc.getCommandTags().contains(argument)).forEach(VillagerEntity::discard);
            return;
        }
        String[] args = argument.split(" ");
        var player = server.getPlayerManager().getPlayer(args[0]);
        if (player == null) return;
        if (action.equals("aim_enemy")) {
            var area = location ? player.getBoundingBox().expand(24) : new Box(116, -64, 94, 140, -52, 115);
            world.getEntitiesByClass(net.minecraft.entity.mob.HostileEntity.class, area, this::reviewEnemy).stream()
                    .min(java.util.Comparator.comparingDouble(player::squaredDistanceTo)).ifPresent(enemy -> {
                        double side = player.getName().getString().equals("QuestGuest") ? 1 : -1;
                        double x = enemy.getX() + side * 2;
                        float yaw = side > 0 ? 90 : -90;
                        player.teleport(world, x, location ? enemy.getY() : -60, enemy.getZ(), yaw, 10);
                    });
        } else if (action.equals("camera")) {
            if (lastCandle) player.changeGameMode(GameMode.SURVIVAL);
            player.teleport(world, Double.parseDouble(args[1]), Double.parseDouble(args[2]), Double.parseDouble(args[3]),
                    Float.parseFloat(args[4]), Float.parseFloat(args[5]));
        } else if (action.equals("qp01_explore")) {
            int x = Integer.parseInt(args[1]), z = Integer.parseInt(args[2]);
            var chunk = world.getChunk(x >> 4, z >> 4);
            int y = chunk.sampleHeightmap(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            player.changeGameMode(GameMode.SURVIVAL);
            player.teleport(world, x + .5, y, z + .5, -90, 0);
        } else if (action.equals("teleport")) {
            boolean watch = args.length > 1;
            player.teleport(world, watch ? 4.5 : 0.5, -60, 2.0, 180, 0);
            if (watch) player.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.TORCH));
        } else {
            var victim = args.length > 1 && args[1].equals("skeleton")
                    ? EntityType.SKELETON.create(world) : EntityType.ZOMBIE.create(world);
            victim.refreshPositionAndAngles(player.getX(), player.getY(), player.getZ() + 1, 0, 0);
            world.spawnEntity(victim);
            victim.damage(victim.getDamageSources().playerAttack(player), 1000);
        }
    }

    private boolean reviewEnemy(net.minecraft.entity.mob.HostileEntity enemy) {
        return enemy.isAlive() && (bell || adventure ? enemy.getType() == EntityType.ZOMBIE || enemy.getType() == EntityType.SKELETON
                : enemy.getType() == EntityType.HUSK);
    }

    private static void placeStory(net.minecraft.server.MinecraftServer server, String profile, double x) {
        var source = server.getCommandSource().withPosition(new net.minecraft.util.math.Vec3d(x, -60, .5))
                .withRotation(new net.minecraft.util.math.Vec2f(0, 0));
        try {
            if (server.getCommandManager().getDispatcher().execute("wbnpc spawn " + profile, source) != 1)
                throw new IllegalStateException("Failed to place " + profile);
            server.getOverworld().getEntitiesByClass(StoryNpcEntity.class,
                    new Box(x-1, -60.5, 0, x+1, -58, 1),
                    npc -> npc.profileId().equals(profile)).forEach(npc -> npc.setAiDisabled(true));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException error) {
            throw new IllegalStateException("Failed to place " + profile, error);
        }
    }

    private static java.util.List<StoryNpcEntity> nearbyStory(MinecraftClient client) {
        return client.player == null || client.world == null ? java.util.List.of()
                : client.world.getEntitiesByClass(StoryNpcEntity.class, client.player.getBoundingBox().expand(22), e -> true);
    }

    private void observeStory(MinecraftClient client) {
        var nearby = nearbyStory(client);
        for (var npc : nearby) {
            if (Math.abs(net.minecraft.util.math.MathHelper.wrapDegrees(npc.getHeadYaw() - npc.getBodyYaw())) > 9) turnObserved = true;
            for (var controller : npc.getAnimatableInstanceCache().getManagerForId(npc.getId()).getAnimationControllers().values()) {
                var animation = controller.getCurrentAnimation();
                if (animation != null) observedMotion.add(animation.animation().name());
            }
        }
        if (nearby.isEmpty()) return;
        var renderer = (software.bernie.geckolib.renderer.GeoEntityRenderer<?>) client.getEntityRenderDispatcher().getRenderer(nearby.getFirst());
        var rig = renderer.getGeoModel().getAnimationProcessor();
        var chest = rig.getBone("chest_breathe");
        if (chest != null) {
            breathMin = Math.min(breathMin, chest.getScaleZ());
            breathMax = Math.max(breathMax, chest.getScaleZ());
        }
        var neck = rig.getBone("neck");
        if (neck != null && Math.abs(neck.getRotY()) > .15) turnObserved = true;
        for (var bone : rig.getRegisteredBones()) {
            if (bone.getName().startsWith("blink__") && !bone.isHidden()) blinkObserved = true;
        }
    }

    private static java.util.List<com.witchersbestiary.entity.monster.WraithEntity> nearbyWraiths(MinecraftClient client) {
        return client.player == null || client.world == null ? java.util.List.of()
                : client.world.getEntitiesByClass(com.witchersbestiary.entity.monster.WraithEntity.class,
                        client.player.getBoundingBox().expand(24), entity -> entity.isAlive());
    }

    private void reply(MinecraftClient client) throws Exception {
        var state = new JsonObject();
        state.addProperty("nonce", nonce);
        if (mill && client.player.raycast(4.5, 1, false) instanceof net.minecraft.util.hit.BlockHitResult hit
                && hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK)
            state.addProperty("traceAim", hit.getBlockPos().asLong());
        state.addProperty("guiScale", client.getWindow().getScaleFactor());
        state.addProperty("x", client.player.getX());
        state.addProperty("z", client.player.getZ());
        if (lastCandle) {
            state.addProperty("y", client.player.getY());
            state.addProperty("walking", walkTarget != null);
            if (client.currentScreen instanceof net.minecraft.client.gui.screen.ingame.HandledScreen<?>) {
                var handler = client.player.currentScreenHandler;
                var loot = new JsonObject();
                for (int i = 0; i < handler.slots.size() - 36; i++) {
                    var stack = handler.getSlot(i).getStack();
                    if (stack.isEmpty()) continue;
                    var id = net.minecraft.registry.Registries.ITEM.getId(stack.getItem()).toString();
                    loot.addProperty(id, stack.getCount() + (loot.has(id) ? loot.get(id).getAsInt() : 0));
                }
                state.add("loot", loot);
            }
            if (client.player.raycast(4.5, 1, false) instanceof net.minecraft.util.hit.BlockHitResult block
                    && block.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK)
                state.addProperty("aimed", block.getBlockPos().toShortString());
        }
        state.addProperty("crowns", client.player.getInventory().count(Currency.CROWN));
        if (Boolean.getBoolean("witchersbestiary.cqDuelReview")) {
            state.addProperty("emptyHand", client.player.getMainHandStack().isEmpty());
            var duel = com.witchersbestiary.client.fist.DuelClient.view();
            state.add("duel", new com.google.gson.Gson().toJsonTree(duel));
            state.addProperty("health", client.player.getHealth());
        }
        if (summonReview) {
            var ghosts = new JsonObject();
            var fixtures = new JsonObject();
            var forms = new JsonObject();
            nearbyWraiths(client).forEach(ghost -> {
                ghosts.addProperty(ghost.getUuidAsString(), ghost.getHealth());
                forms.addProperty(ghost.getUuidAsString(), ghost.isMaterialized());
            });
            state.add("spectralForms", forms);
            var targets = client.world.getEntitiesByClass(net.minecraft.entity.LivingEntity.class,
                    client.player.getBoundingBox().expand(24),
                    entity -> entity.getType() == EntityType.ZOMBIE || entity.getType() == EntityType.SKELETON);
            for (var target : targets)
                fixtures.addProperty(net.minecraft.registry.Registries.ENTITY_TYPE.getId(target.getType()).getPath(), target.getHealth());
            state.add("summonHealth", ghosts);
            state.add("summonTargets", fixtures);
            state.add("summonAnimations", new com.google.gson.Gson().toJsonTree(summonAnimations));
        }
        if (story) {
            var entities = new JsonObject();
            var gson = new com.google.gson.Gson();
            for (var npc : nearbyStory(client)) {
                var row = new JsonObject();
                row.add("appearance", gson.toJsonTree(npc.appearance()));
                row.addProperty("uuid", npc.getUuidAsString());
                row.addProperty("talking", npc.talking());
                if (location) {
                    row.addProperty("x", npc.getX());
                    row.addProperty("y", npc.getY());
                    row.addProperty("z", npc.getZ());
                }
                entities.add(npc.profileId(), row);
            }
            state.add("storyNpcs", entities);
            state.add("motions", gson.toJsonTree(observedMotion));
            state.addProperty("blink", blinkObserved);
            state.addProperty("headTurn", turnObserved);
            state.addProperty("breathRange", breathMax < breathMin ? 0 : breathMax - breathMin);
        }
        if (gameplay) {
            state.add("sense", com.witchersbestiary.client.tracking.WitcherSensesClient.snapshot());
            if (SignsClient.mastery != null) {
                state.addProperty("skillsIntegrated", SignsClient.mastery.integrated());
                state.addProperty("skillShared", SignsClient.mastery.shared());
            }
            if (SignsClient.view != null) {
                var cooldowns = new com.google.gson.JsonArray();
                for (var sign : SignType.values()) cooldowns.add(SignsClient.view.remaining(sign.ordinal()));
                state.add("signCooldowns", cooldowns);
                state.addProperty("learnedSigns", SignsClient.view.learned());
            }
            var enemies = client.world.getEntitiesByClass(net.minecraft.entity.mob.HostileEntity.class,
                    client.player.getBoundingBox().expand(32), this::reviewEnemy);
            state.addProperty("enemyCount", enemies.size());
            if (mill || location) {
                var health = new JsonObject();
                enemies.forEach(enemy -> health.addProperty(enemy.getUuidAsString(), enemy.getHealth()));
                state.add("enemyHealth", health);
                state.addProperty("health", client.player.getHealth());
            }
        }
        if ((mill || location) && client.player.currentScreenHandler instanceof com.witchersbestiary.notes.NoteHandler note) {
            state.addProperty("noteTitle", note.opening().content().title());
            state.addProperty("noteText", String.join("\n", note.opening().content().pages()));
        }
        if (sampledBlock != null) {
            var block = client.world.getBlockState(sampledBlock);
            state.addProperty("sampleBlock", net.minecraft.registry.Registries.BLOCK.getId(block.getBlock()).toString());
            if (block.contains(net.minecraft.state.property.Properties.OPEN))
                state.addProperty("sampleOpen", block.get(net.minecraft.state.property.Properties.OPEN));
        }
        if (lastCandle) state.addProperty("sneaking", client.player.isSneaking());
        var commandResult = locationReply;
        if (commandResult != null) {
            state.addProperty("locationNonce", commandResult.nonce());
            state.addProperty("locationOutcome", commandResult.outcome());
        }
        state.addProperty("screen", client.currentScreen == null ? "none" : client.currentScreen.getClass().getSimpleName());
        if (client.currentScreen instanceof DialogueScreen screen) {
            var field = DialogueScreen.class.getDeclaredField("view");
            field.setAccessible(true);
            var view = (DialoguePackets.View) field.get(screen);
            state.addProperty("session", view.session().toString());
            state.addProperty("page", view.page());
            state.addProperty("speaker", view.speaker().getString());
            state.addProperty("body", view.body().getString());
            state.addProperty("options", view.options().size());
            if (gameplay) {
                var labels = new com.google.gson.JsonArray();
                view.options().forEach(option -> labels.add(option.text().getString()));
                state.add("labels", labels);
                var read = new com.google.gson.JsonArray();
                view.options().forEach(option -> read.add(option.read()));
                state.add("readOptions", read);
                state.addProperty("title", view.title().getString());
            }
            state.addProperty("enabled", view.options().stream().filter(DialoguePackets.Option::enabled).count());
            var scroll = DialogueScreen.class.getDeclaredField("scroll");
            scroll.setAccessible(true);
            state.addProperty("scroll", scroll.getInt(screen));
        }
        var target = folder.resolve(role + ".reply");
        var temp = folder.resolve(role + ".reply.tmp");
        Files.writeString(temp, state.toString());
        try {
            Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            replied = nonce;
        } catch (java.nio.file.FileSystemException retryNextTick) {
            // Windows can hold the reply open momentarily while the driver reads it.
            if (!Files.isRegularFile(temp) || !Files.isRegularFile(target)) throw retryNextTick;
        }
    }
}
