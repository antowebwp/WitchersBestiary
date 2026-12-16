package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.util.math.*;

final class QuestTerrainAnalyzer {
    private static final Set<Block> NATURAL = Set.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT,
            Blocks.PODZOL, Blocks.MYCELIUM, Blocks.STONE, Blocks.ANDESITE, Blocks.GRANITE, Blocks.DIORITE,
            Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.TERRACOTTA, Blocks.SANDSTONE, Blocks.RED_SANDSTONE,
            Blocks.NETHERRACK, Blocks.BASALT, Blocks.BLACKSTONE, Blocks.END_STONE);
    private static final int MAX_PLANTS = 128;

    static Map<BlockPos, BlockState> check(ServerWorld world, QuestAdventureLocations.Location at, QuestLocationSpec spec,
                                           QuestPlacementRules rules, PlacementMetrics metrics) {
        var min = at.min();
        var max = at.max();
        var cursor = new BlockPos.Mutable();
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int z = min.getZ(); z <= max.getZ(); z++) {
                var below = cursor.set(x, min.getY() - 1, z);
                if (metrics != null) metrics.reads++;
                if (world.isOutOfHeightLimit(below) || !safeSupport(world, below))
                    throw QuestJson.invalid("Terrain requires level, solid natural support");
                if (!spec.biomes().isEmpty() && world.getBiome(below.up()).getKey().stream()
                        .noneMatch(key -> spec.biomes().contains(key.getValue())))
                    throw QuestJson.invalid("Biome excluded");
                boolean sample = (x == min.getX() || x == max.getX() || (x - min.getX()) % 4 == 2)
                        && (z == min.getZ() || z == max.getZ() || (z - min.getZ()) % 4 == 2);
                if (!sample) continue;
                for (int depth = 2; depth <= rules.foundationDepth(); depth++) {
                    var probe = cursor.set(x, min.getY() - depth, z);
                    if (metrics != null) metrics.reads++;
                    if (world.isOutOfHeightLimit(probe)) break;
                    var foundation = world.getBlockState(probe);
                    if (!foundation.getFluidState().isEmpty() || !foundation.isSideSolidFullSquare(world, probe, Direction.UP))
                        throw QuestJson.invalid("Unstable subsurface at " + probe.toShortString());
                }
            }
        }
        if (!world.getOtherEntities(null, at.box()).isEmpty())
            throw QuestJson.invalid("Occupants in generated footprint");
        var plants = new LinkedHashMap<BlockPos, BlockState>();
        for (var pos : BlockPos.iterate(min, max)) {
            if (metrics != null) metrics.reads++;
            var state = world.getBlockState(pos);
            if (state.isAir()) continue;
            if (!rules.clearPlants() || !plant(state) || plants.size() >= MAX_PLANTS)
                throw QuestJson.invalid("Footprint needs clear, dry air at " + pos.toShortString());
            plants.put(pos.toImmutable(), state);
        }
        plants.forEach((pos, state) -> {
            if (state.getBlock() instanceof TallPlantBlock) {
                var half = state.get(Properties.DOUBLE_BLOCK_HALF);
                var other = plants.get(half == DoubleBlockHalf.LOWER ? pos.up() : pos.down());
                if (other == null || !other.isOf(state.getBlock()) || other.get(Properties.DOUBLE_BLOCK_HALF) == half)
                    throw QuestJson.invalid("Both plant halves must be inside the plan");
            }
        });
        return Collections.unmodifiableMap(plants);
    }

    private static boolean plant(BlockState state) {
        return state.getFluidState().isEmpty() && (state.isOf(Blocks.SHORT_GRASS) || state.isOf(Blocks.TALL_GRASS)
                || state.isOf(Blocks.FERN) || state.isOf(Blocks.LARGE_FERN)
                || state.isIn(BlockTags.SMALL_FLOWERS) && Registries.BLOCK.getId(state.getBlock()).getNamespace().equals("minecraft"));
    }

    static boolean safeSupport(ServerWorld world, BlockPos pos) {
        var state = world.getBlockState(pos);
        return NATURAL.contains(state.getBlock()) && state.getFluidState().isEmpty()
                && state.isSideSolidFullSquare(world, pos, Direction.UP);
    }

    private QuestTerrainAnalyzer() {}
}
