package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.block.BedBlock;
import net.minecraft.block.CraftingTableBlock;
import net.minecraft.block.RedstoneWireBlock;
import net.minecraft.registry.*;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.*;
import net.minecraft.world.Heightmap;

final class QuestWorldProtection {
    static void check(ServerWorld world, QuestAdventureLocations.Location at, QuestPlacementRules rules, PlacementMetrics metrics) {
        check(world, at, rules, metrics, false, false);
    }

    static void checkSurface(ServerWorld world, QuestAdventureLocations.Location at, QuestPlacementRules rules, boolean override) {
        check(world, at, rules, null, true, override);
    }

    private static void check(ServerWorld world, QuestAdventureLocations.Location at, QuestPlacementRules rules,
                              PlacementMetrics metrics, boolean surface, boolean override) {
        var manager = world.getChunkManager();
        var structures = new HashSet<StructureStart>();
        var bounds = at.box();
        Flag unresolved = new Flag();
        int margin = Math.max(rules.villageBuffer(), Math.max(rules.largeStructureBuffer(), rules.structureBuffer()));
        int minX = (at.min().getX() - margin) >> 4, maxX = (at.max().getX() + margin) >> 4;
        int minZ = (at.min().getZ() - margin) >> 4, maxZ = (at.max().getZ() + margin) >> 4;
        var registry = world.getRegistryManager().get(RegistryKeys.STRUCTURE);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                var chunk = manager.getWorldChunk(x, z);
                if (chunk == null) continue;
                chunk.getStructureStarts().values().forEach(start -> inspect(start, structures, registry, bounds, rules, surface));
                if (x < (at.min().getX() >> 4) || x > (at.max().getX() >> 4)
                        || z < (at.min().getZ() >> 4) || z > (at.max().getZ() >> 4)) continue;
                chunk.getStructureReferences().forEach((structure, references) -> {
                    for (long key : references) {
                        var owner = manager.getWorldChunk(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key));
                        if (owner == null) unresolved.value = true;
                        else inspect(owner.getStructureStart(structure), structures, registry, bounds, rules, surface);
                    }
                });
            }
        }
        if (unresolved.value) throw QuestJson.invalid("CHUNKS_UNAVAILABLE: unresolved world structure reference in footprint");
        if (!override) habitation(world, at, rules.habitationBuffer(), metrics, surface);
    }

    private static final class Flag { boolean value; }

    private static void inspect(StructureStart start, Set<StructureStart> visited,
                                Registry<net.minecraft.world.gen.structure.Structure> registry, Box footprint,
                                QuestPlacementRules rules, boolean surface) {
        if (start == null || !start.hasChildren() || !visited.add(start)) return;
        var id = registry.getId(start.getStructure());
        var area = start.getBoundingBox();
        boolean village = id != null && id.getPath().startsWith("village");
        if (surface && !village && (area.getMaxY() + 8 < footprint.minY || area.getMinY() - 8 > footprint.maxY)) return;
        int buffer = village ? rules.villageBuffer()
                : Math.max(area.getBlockCountX(), area.getBlockCountZ()) >= 64 ? rules.largeStructureBuffer() : rules.structureBuffer();
        var box = Box.enclosing(new BlockPos(area.getMinX(), area.getMinY(), area.getMinZ()),
                new BlockPos(area.getMaxX(), area.getMaxY(), area.getMaxZ()));
        if (horizontalOverlap(footprint, box, buffer)) throw QuestJson.invalid("PROTECTED_STRUCTURE: " + id);
    }

    static boolean horizontalOverlap(Box first, Box second, int buffer) {
        return first.minX - buffer < second.maxX && first.maxX + buffer > second.minX
                && first.minZ - buffer < second.maxZ && first.maxZ + buffer > second.minZ;
    }

    private static void habitation(ServerWorld world, QuestAdventureLocations.Location at, int buffer,
                                   PlacementMetrics metrics, boolean surface) {
        if (buffer == 0) return;
        var area = at.box().expand(buffer, 12, buffer);
        var manager = world.getChunkManager();
        int xStart = at.min().getX() - buffer, xEnd = at.max().getX() + buffer;
        int zStart = at.min().getZ() - buffer, zEnd = at.max().getZ() + buffer;
        for (int x = xStart >> 4; x <= xEnd >> 4; x++) {
            for (int z = zStart >> 4; z <= zEnd >> 4; z++) {
                var chunk = manager.getWorldChunk(x, z);
                if (chunk == null) continue;
                for (var pos : chunk.getBlockEntityPositions())
                    if (area.contains(pos.toCenterPos())) throw QuestJson.invalid("PROTECTED_BLOCK_ENTITY: nearby at " + pos.toShortString());
                for (int bx = Math.max(x << 4, xStart); bx <= Math.min((x << 4) + 15, xEnd); bx += 4) {
                    for (int bz = Math.max(z << 4, zStart); bz <= Math.min((z << 4) + 15, zEnd); bz += 4) {
                        int top = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, bx & 15, bz & 15);
                        if (top < area.minY || top > area.maxY) continue;
                        if (metrics != null) metrics.reads++;
                        var state = chunk.getBlockState(new BlockPos(bx, top, bz));
                        boolean modSurface = surface && (state.isIn(BlockTags.DIRT) || state.isIn(BlockTags.BASE_STONE_OVERWORLD)
                                || state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.LEAVES));
                        if (state.isIn(BlockTags.PLANKS) || state.getBlock() instanceof BedBlock
                                || state.getBlock() instanceof CraftingTableBlock || state.getBlock() instanceof RedstoneWireBlock
                                || !modSurface && !Registries.BLOCK.getId(state.getBlock()).getNamespace().equals("minecraft"))
                            throw QuestJson.invalid("PROTECTED_HABITATION: signs of habitation near footprint");
                    }
                }
            }
        }
    }

    private QuestWorldProtection() {}
}
