package com.witchersbestiary.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.Heightmap;

final class QuestLocationReviewFixture {
    static void prepare(ServerWorld world, Path folder) throws IOException {
        prepareWorld(world);
        var spawn = world.getSpawnPos();
        int x = spawn.getX() + 4;
        int z = spawn.getZ() + 4;
        int y = spawn.getY();
        for (int dx = -2; dx <= 5; dx++)
            for (int dz = -4; dz <= 11; dz++) y = Math.max(y, world.getTopY(Heightmap.Type.MOTION_BLOCKING, x + dx, z + dz));
        var origin = new BlockPos(x, y + 1, z);
        for (int dx = -2; dx <= 5; dx++)
            for (int dz = -4; dz <= 11; dz++) place(world, origin.add(dx, -1, dz), Blocks.SPRUCE_PLANKS);
        for (int dz = -2; dz <= 5; dz++)
            for (int dy = 0; dy < 2; dy++) place(world, origin.add(-2, dy, dz), Blocks.STONE_BRICKS);
        place(world, origin.south(2), Blocks.CHISELED_STONE_BRICKS);
        place(world, origin.south(4), Blocks.MOSSY_COBBLESTONE);
        place(world, origin.add(-1, 0, 1), Blocks.STONE_BRICK_STAIRS);
        place(world, origin.add(-1, 0, 3), Blocks.DIAMOND_BLOCK);
        Files.writeString(folder.resolve("location-origin"), origin.getX() + " " + origin.getY() + " " + origin.getZ());
    }

    static void prepareBell(ServerWorld world, Path folder) throws IOException {
        prepareWorld(world);
        var spawn = world.getSpawnPos();
        var base = spawn.add(4, 0, 4);
        int top = spawn.getY();
        for (int x = -6; x <= 6; x++)
            for (int z = -4; z <= 29; z++)
                top = Math.max(top, world.getTopY(Heightmap.Type.WORLD_SURFACE, base.getX() + x, base.getZ() + z));
        var origin = new BlockPos(base.getX(), top + 1, base.getZ());
        for (int x = -6; x <= 6; x++) {
            for (int z = -4; z <= 29; z++) {
                Block ground = z >= 14 ? (Math.floorMod(x + z, 4) == 0 ? Blocks.MOSSY_STONE_BRICKS : Blocks.STONE_BRICKS)
                        : (Math.abs(x) <= 1 ? Blocks.COARSE_DIRT : Blocks.GRASS_BLOCK);
                if (x == 0 && z == 10) {
                    place(world, origin.add(x, -2, z), Blocks.STONE);
                    ground = Blocks.MOSSY_COBBLESTONE;
                }
                place(world, origin.add(x, -1, z), ground);
            }
        }
        for (int z = 14; z <= 27; z++) {
            int height = z % 4 == 0 ? 2 : 3;
            for (int dy = 0; dy < height; dy++) {
                place(world, origin.add(-5, dy, z), Blocks.MOSSY_STONE_BRICKS);
                if (z < 19 || z > 22) place(world, origin.add(5, dy, z), Blocks.STONE_BRICKS);
            }
        }
        for (int x = -4; x <= 4; x++) {
            for (int dy = 0; dy < 3; dy++) {
                place(world, origin.add(x, dy, 27), Blocks.STONE_BRICKS);
                if (Math.abs(x) >= 2 && x != 2)
                    place(world, origin.add(x, dy, 14), Blocks.MOSSY_STONE_BRICKS);
            }
        }
        place(world, origin.add(2, 0, 14), Blocks.SPRUCE_PLANKS);
        place(world, origin.add(-2, 0, 16), Blocks.CHISELED_STONE_BRICKS);
        place(world, origin.add(0, 0, 25), Blocks.CHISELED_STONE_BRICKS);
        place(world, origin.add(0, 3, 25), Blocks.SPRUCE_PLANKS);
        place(world, origin.add(0, 2, 25), Blocks.CHAIN);
        place(world, origin.add(-4, 0, 7), Blocks.COBBLESTONE_WALL);
        place(world, origin.add(-4, 0, 10), Blocks.MOSSY_COBBLESTONE_WALL);
        place(world, origin.add(-4, 0, 12), Blocks.COBBLESTONE_WALL);
        Files.writeString(folder.resolve("location-origin"), origin.getX() + " " + origin.getY() + " " + origin.getZ());
    }

    static void prepareAdventure(ServerWorld world, Path folder, String profile) throws IOException {
        prepareWorld(world);
        var spawn = world.getSpawnPos();
        var origin = spawn.withY(world.getTopY(Heightmap.Type.MOTION_BLOCKING, spawn.getX(), spawn.getZ()));
        var source = world.getServer().getCommandSource().withPosition(Vec3d.ofBottomCenter(origin));
        try {
            if (world.getServer().getCommandManager().getDispatcher().execute("wbnpc spawn " + profile, source) != 1)
                throw new IllegalStateException("Could not place the village guide");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            throw new IllegalStateException("Could not place the village guide", ex);
        }
        world.getEntitiesByClass(com.witchersbestiary.quest.StoryNpcEntity.class, new net.minecraft.util.math.Box(origin).expand(2),
                npc -> npc.profileId().equals(profile)).forEach(npc -> npc.setAiDisabled(true));
        Files.writeString(folder.resolve("location-origin"), origin.getX() + " " + origin.getY() + " " + origin.getZ());
    }

    static void preparePack(ServerWorld world, Path folder) throws IOException {
        var server = world.getServer();
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
        world.setTimeOfDay(3500);
        var origin = new BlockPos(0, -60, 0);
        var source = server.getCommandSource().withPosition(Vec3d.ofBottomCenter(origin));
        try {
            if (server.getCommandManager().getDispatcher().execute("wbnpc spawn forest_mystery:caretaker", source) != 1)
                throw new IllegalStateException("External pack's NPC is missing");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            throw new IllegalStateException("Could not place external NPC", ex);
        }
        world.getEntitiesByClass(com.witchersbestiary.quest.StoryNpcEntity.class, new net.minecraft.util.math.Box(origin).expand(2),
                npc -> npc.profileId().equals("forest_mystery:caretaker")).forEach(npc -> npc.setAiDisabled(true));
        Files.writeString(folder.resolve("location-origin"), "0 -60 0");
    }

    static void readAdventure(net.minecraft.server.MinecraftServer server, Path folder, String questId) throws IOException {
        var journal = server.getSavePath(net.minecraft.util.WorldSavePath.ROOT).resolve("witchersbestiary-quest-scenes");
        var result = new com.google.gson.JsonObject();
        try (var files = Files.newDirectoryStream(journal, "*.dat")) {
            for (var path : files) {
                var record = net.minecraft.nbt.NbtIo.readCompressed(path, net.minecraft.nbt.NbtSizeTracker.of(2 * 1024 * 1024));
                if (!record.getString("Quest").equals(questId)) continue;
                var state = record.getCompound("State");
                result.addProperty("installed", state.getBoolean("Installed"));
                var locations = state.getCompound("Locations");
                for (String id : locations.getKeys()) {
                    var location = locations.getCompound(id);
                    var info = new com.google.gson.JsonObject();
                    info.addProperty("rotation", location.getString("Rotation"));
                    if (location.contains("Variant")) info.addProperty("variant", location.getString("Variant"));
                    addPosition(info, "origin", location.getLong("Origin"));
                    var points = location.getCompound("Points");
                    for (String point : points.getKeys()) addPosition(info, point, points.getLong(point));
                    result.add(id, info);
                }
            }
        }
        Files.writeString(folder.resolve("scene-points.json"), result.toString());
    }

    private static void addPosition(com.google.gson.JsonObject info, String name, long value) {
        var pos = BlockPos.fromLong(value);
        var array = new com.google.gson.JsonArray();
        array.add(pos.getX());
        array.add(pos.getY());
        array.add(pos.getZ());
        info.add(name, array);
    }

    private static void prepareWorld(ServerWorld world) {
        if (!(world.getChunkManager().getChunkGenerator() instanceof net.minecraft.world.gen.chunk.NoiseChunkGenerator))
            throw new IllegalStateException("Expected a naturally generated test world");
        var server = world.getServer();
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
        world.setTimeOfDay(3500);
    }

    private static void place(ServerWorld world, BlockPos pos, Block block) {
        if (!world.isAir(pos) || !world.setBlockState(pos, block.getDefaultState()))
            throw new IllegalStateException("Could not prepare existing building at " + pos.toShortString());
    }

    static ServerCommandSource atAnchor(ServerCommandSource source, Path folder) throws IOException {
        String[] xyz = Files.readString(folder.resolve("location-origin")).split(" ");
        return source.withPosition(new Vec3d(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2])));
    }

    private QuestLocationReviewFixture() {}
}
