package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

record QuestSiteSpec(Identifier id, QuestDefinition quest, QuestNpc npc, BlockPos size,
                     BlockPos actor, BlockPos entrance, float facing, TagKey<Biome> biomes,
                     Map<BlockPos, Cell> cells, Identifier legacyStorage, int revision, int maxGrade,
                     QuestSiteOverride.Layout overrideLayout, Automatic automatic) {
    QuestSiteSpec(Identifier id, QuestDefinition quest, QuestNpc npc, BlockPos size, BlockPos actor,
                  BlockPos entrance, float facing, TagKey<Biome> biomes, Map<BlockPos, Cell> cells,
                  Identifier legacyStorage, int revision, int maxGrade) {
        this(id, quest, npc, size, actor, entrance, facing, biomes, cells, legacyStorage, revision, maxGrade,
                QuestSiteOverride.layout(size, cells, actor), null);
    }
    record Actor(QuestNpc profile, BlockPos point, float facing) {}
    record Automatic(boolean buried, int stride, int separation, java.util.List<BlockPos> access, java.util.List<Actor> companions) {}

    java.util.List<Actor> actors() {
        var primary = new Actor(npc, actor, facing);
        if (automatic == null) return java.util.List.of(primary);
        var actors = new java.util.ArrayList<Actor>();
        actors.add(primary);
        actors.addAll(automatic.companions());
        return actors;
    }

    BlockPos markerOffset(BlockPos point) {
        return automatic == null ? actor.add(point) : point;
    }

    record Cell(BlockState state, NbtCompound data) {}

    static QuestSiteSpec read(MinecraftServer server, Identifier id, JsonObject json,
                              Map<String, QuestDefinition> quests, Map<String, QuestNpc> npcs) throws IOException {
        QuestJson.fields(json, "quest", "npc", "template", "actor", "entrance", "facing", "biomes", "legacyStorage", "revision", "maxGrade", "automatic");
        var quest = quests.get(QuestJson.id(json, "quest"));
        var npc = npcs.get(QuestJson.id(json, "npc"));
        check(quest != null && npc != null && quest.id().equals(npc.quest()) && npc.appearance() != null
                && quest.locations().size() == 1, "A site requires a fixed Story NPC and one EXISTING quest location");
        var auto = json.has("automatic") ? QuestJson.object(json.get("automatic")) : null;
        if (auto != null) QuestJson.fields(auto, "buried", "strideChunks", "separationBlocks", "access", "companions");
        var location = quest.locations().values().iterator().next();
        check(location.existing() != null && (auto != null || location.existing().origin() == null) && location.existing().rotation() == 0,
                "The site requires an EXISTING location with zero rotation");
        if (auto != null) check(location.existing().dimension() == null
                || location.existing().dimension().equals("minecraft:overworld"), "Automatic sites require an Overworld location");
        var template = Identifier.of(QuestJson.id(json, "template"));
        var resource = server.getResourceManager().getResource(template.withPath(p -> "structure/" + p + ".nbt"))
                .orElseThrow(() -> new IOException("Missing template " + template));
        NbtCompound nbt;
        try (var stream = resource.getInputStream()) {
            nbt = NbtIo.readCompressed(stream, NbtSizeTracker.of(16L * 1024 * 1024));
        }
        check(nbt.getInt("DataVersion") == 3955 && !nbt.contains("palettes")
                && nbt.getList("entities", NbtElement.COMPOUND_TYPE).isEmpty(), "Expected a Minecraft 1.21.1 template with one palette and no entities");
        var size = vector(nbt, "size");
        check(size.getX() >= 1 && size.getX() <= 64 && size.getY() >= 1 && size.getY() <= 32
                && size.getZ() >= 1 && size.getZ() <= 64, "Template exceeds the 64 Г— 32 Г— 64 limit");
        var lookup = server.getRegistryManager().getWrapperOrThrow(RegistryKeys.BLOCK);
        var palette = nbt.getList("palette", NbtElement.COMPOUND_TYPE).stream().map(element -> {
            var row = (NbtCompound) element;
            var block = Identifier.tryParse(row.getString("Name"));
            check(block != null && block.getNamespace().equals("minecraft") && Registries.BLOCK.containsId(block),
                    "Unknown/unsupported template block " + block);
            var state = NbtHelper.toBlockState(lookup, row);
            check(state.getFluidState().isEmpty() && !state.isOf(Blocks.COMMAND_BLOCK)
                    && !state.isOf(Blocks.CHAIN_COMMAND_BLOCK) && !state.isOf(Blocks.REPEATING_COMMAND_BLOCK)
                    && !state.isOf(Blocks.JIGSAW) && !state.isOf(Blocks.STRUCTURE_BLOCK),
                    "Unsupported template state " + block);
            return state;
        }).toList();
        var cells = new LinkedHashMap<BlockPos, Cell>();
        var positions = new java.util.HashSet<BlockPos>();
        for (var element : nbt.getList("blocks", NbtElement.COMPOUND_TYPE)) {
            var row = (NbtCompound) element;
            var pos = vector(row, "pos");
            int index = row.getInt("state");
            check(inside(size, pos) && positions.add(pos) && index >= 0 && index < palette.size(),
                    "Invalid template cell " + pos.toShortString());
            var state = palette.get(index);
            if (state.isOf(Blocks.STRUCTURE_VOID) || state.isAir() && auto == null) continue;
            var data = row.contains("nbt") ? row.getCompound("nbt").copy() : null;
            if (auto != null && state.hasBlockEntity()
                    && (state.isOf(Blocks.SKELETON_SKULL) || state.isOf(Blocks.SKELETON_WALL_SKULL))) {
                check(data == null || data.getKeys().equals(java.util.Set.of("id"))
                        && data.getString("id").equals("minecraft:skull"), "Skeleton skull payload must be empty");
                data = null;
            } else if (data != null) {
                check((state.isOf(Blocks.CHEST) || state.isOf(Blocks.BARREL))
                        && data.getKeys().equals(java.util.Set.of("id", "LootTable"))
                        && Identifier.tryParse(data.getString("LootTable")) != null, "Only empty loot-table containers may carry NBT");
                var loot = net.minecraft.registry.RegistryKey.of(RegistryKeys.LOOT_TABLE, Identifier.of(data.getString("LootTable")));
                check(server.getReloadableRegistries().getIds(RegistryKeys.LOOT_TABLE).contains(loot.getValue()),
                        "Unknown loot table " + loot.getValue());
            }
            if (auto != null) check(!state.hasBlockEntity() || data != null
                    || state.isOf(Blocks.SKELETON_SKULL) || state.isOf(Blocks.SKELETON_WALL_SKULL),
                    "Unsupported automatic block entity " + state);
            cells.put(pos, new Cell(state, data));
        }
        check(!cells.isEmpty() && cells.size() <= QuestStructure.MAX_BLOCKS, "Template exceeds the block budget");
        var actor = point(json, "actor", size);
        var entrance = point(json, "entrance", size);
        checkActor(cells, actor, size);
        Automatic automatic = null;
        if (auto != null) {
            var profiles = new java.util.HashSet<String>();
            var points = new java.util.HashSet<BlockPos>();
            profiles.add(npc.id());
            points.add(actor);
            var companions = QuestJson.list(auto, "companions", 0, 7, row -> {
                QuestJson.fields(row, "profile", "point", "facing");
                var companion = npcs.get(QuestJson.id(row, "profile"));
                var spawn = point(row, "point", size);
                check(companion != null && companion.appearance() != null && quest.id().equals(companion.quest())
                        && profiles.add(companion.id()) && points.add(spawn), "Invalid or duplicate site companion");
                checkActor(cells, spawn, size);
                return new Actor(companion, spawn, QuestJson.number(row, "facing", -180, 180));
            });
            var access = QuestJson.list(auto, "access", 0, 32, row -> vector(row, size));
            var previous = entrance;
            for (var step : access) {
                check(Math.abs(step.getX() - previous.getX()) + Math.abs(step.getZ() - previous.getZ()) == 1
                        && Math.abs(step.getY() - previous.getY()) <= 1, "Access points must form a continuous walk from the entrance");
                previous = step;
            }
            check(points.stream().noneMatch(spawn -> spawn.equals(entrance) || access.contains(spawn)),
                    "NPC would block the entrance");
            automatic = new Automatic(QuestJson.bool(auto, "buried"),
                    QuestJson.number(auto, "strideChunks", 2, 32),
                    QuestJson.number(auto, "separationBlocks", 64, 2048), access, companions);
        }
        for (var site : QuestLocations.sites(quest.nodes().values())) {
            if (site.block() == null) continue;
            var cell = cells.get(auto == null ? actor.add(location.points().get(site.point())) : location.points().get(site.point()));
            check(cell != null && Registries.BLOCK.getId(cell.state().getBlock()).toString().equals(site.block()),
                    "Template is missing " + site.point() + " (" + site.block() + ")");
        }
        return new QuestSiteSpec(id, quest, npc, size, actor, entrance, QuestJson.number(json, "facing", -180, 180),
                TagKey.of(RegistryKeys.BIOME, Identifier.of(QuestJson.id(json, "biomes"))),
                java.util.Collections.unmodifiableMap(cells), json.has("legacyStorage") ? Identifier.of(QuestJson.id(json, "legacyStorage")) : null,
                json.has("revision") ? QuestJson.number(json, "revision", 1, 255) : 0,
                json.has("maxGrade") ? QuestJson.number(json, "maxGrade", 1, QuestSitePlacement.MAX_SLOPE) : QuestSitePlacement.MAX_SLOPE,
                auto == null ? QuestSiteOverride.layout(size, cells, actor) : null, automatic);
    }

    private static void checkActor(Map<BlockPos, Cell> cells, BlockPos point, BlockPos size) {
        var floor = cells.get(point.down());
        check(inside(size, point.up()) && floor != null && !floor.state().isAir()
                && cells.getOrDefault(point, QuestSitePlacement.AIR).state().isAir()
                && cells.getOrDefault(point.up(), QuestSitePlacement.AIR).state().isAir(), "Actor point is obstructed");
    }

    private static BlockPos point(JsonObject root, String key, BlockPos size) {
        return vector(QuestJson.object(root.get(key)), size);
    }

    private static BlockPos vector(JsonObject row, BlockPos size) {
        QuestJson.fields(row, "x", "y", "z");
        return new BlockPos(QuestJson.number(row, "x", 0, size.getX() - 1),
                QuestJson.number(row, "y", 0, size.getY() - 1), QuestJson.number(row, "z", 0, size.getZ() - 1));
    }

    private static BlockPos vector(NbtCompound row, String key) {
        var list = row.getList(key, NbtElement.INT_TYPE);
        check(list.size() == 3, "Invalid template vector " + key);
        return new BlockPos(list.getInt(0), list.getInt(1), list.getInt(2));
    }

    private static boolean inside(BlockPos size, BlockPos pos) {
        return pos.getX() >= 0 && pos.getY() >= 0 && pos.getZ() >= 0
                && pos.getX() < size.getX() && pos.getY() < size.getY() && pos.getZ() < size.getZ();
    }

    static void check(boolean expected, String message) {
        if (!expected) throw QuestJson.invalid(message);
    }
}
