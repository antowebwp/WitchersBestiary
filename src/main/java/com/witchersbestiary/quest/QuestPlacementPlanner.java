package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.*;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;

final class QuestPlacementPlanner {
    record Candidate(ChunkPos chunk, BlockRotation rotation, BlockPos origin) {}

    static List<Candidate> candidates(ServerWorld world, BlockPos center, QuestLocationSpec spec,
                                      QuestStructure template, QuestPlacementRules rules, int budget) {
        var tested = new HashSet<ChunkPos>();
        var all = new ArrayList<Candidate>();
        var random = new Random(world.getSeed() ^ ChunkPos.toLong(center.getX(), center.getZ()) ^ spec.templateKey().hashCode());
        int start = spec.minDistance();
        int[] limits = {Math.min(spec.maxDistance(), rules.nearMax()), Math.min(spec.maxDistance(), rules.primaryMax()), spec.maxDistance()};
        var bands = new ArrayList<int[]>();
        for (int limit : limits) {
            if (limit < start) continue;
            bands.add(new int[]{start, limit});
            start = limit + 1;
        }
        for (int i = 0; i < bands.size(); i++) {
            var band = bands.get(i);
            int limit = i == bands.size() - 1 ? budget : Math.min(budget - (bands.size() - i - 1),
                    all.size() + Math.min(12, Math.max(1, budget / bands.size())));
            var phase = new ArrayList<Candidate>();
            for (int tries = 0; tries < budget * 8 && all.size() + phase.size() < limit; tries++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double distance = band[0] + random.nextDouble() * (band[1] - band[0]);
                int x = center.getX() + (int) Math.round(Math.cos(angle) * distance);
                int z = center.getZ() + (int) Math.round(Math.sin(angle) * distance);
                var chunk = new ChunkPos(x >> 4, z >> 4);
                var rotation = BlockRotation.values()[random.nextInt(4)];
                var far = far(template, rotation);
                var origin = new BlockPos(Math.clamp(x, chunk.getStartX() - Math.min(far.getX(), 0),
                        chunk.getEndX() - Math.max(far.getX(), 0)), 0,
                        Math.clamp(z, chunk.getStartZ() - Math.min(far.getZ(), 0), chunk.getEndZ() - Math.max(far.getZ(), 0)));
                if (inBand(center, origin, band[0], band[1]) && world.getWorldBorder().contains(origin) && tested.add(chunk))
                    phase.add(new Candidate(chunk, rotation, origin));
            }
            phase.sort(Comparator.comparing(candidate ->
                    world.getChunkManager().getWorldChunk(candidate.chunk().x, candidate.chunk().z) == null));
            all.addAll(phase);
        }
        return all;
    }

    static boolean inBand(BlockPos center, BlockPos origin, int min, int max) {
        double dx = (double) origin.getX() - center.getX(), dz = (double) origin.getZ() - center.getZ();
        double radius = dx * dx + dz * dz;
        return radius >= min * min && radius <= max * max;
    }

    private static BlockPos far(QuestStructure template, BlockRotation rotation) {
        return new BlockPos(template.size().getX() - 1, 0, template.size().getZ() - 1).rotate(rotation);
    }

    /** A heightmap snapshot and cursor for one loaded chunk. World reads happen on its server thread. */
    static final class Survey {
        private final Candidate candidate;
        private final QuestStructure template;
        private final int[][] heights = new int[16][16];
        private int rotation, index;

        Survey(Candidate candidate, QuestStructure template, WorldChunk chunk) {
            this.candidate = candidate;
            this.template = template;
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    heights[x][z] = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, x, z) + 1;
                }
            }
        }

        boolean done() { return rotation >= 4; }

        Candidate next(PlacementMetrics metrics) {
            if (done()) return null;
            var turn = BlockRotation.values()[(candidate.rotation().ordinal() + rotation) % 4];
            var far = far(template, turn);
            var chunk = candidate.chunk();
            int width = 16 - Math.abs(far.getX()), depth = 16 - Math.abs(far.getZ());
            int offset = Math.floorMod(index * 103 + Long.hashCode(chunk.toLong()), width * depth);
            if (index == 0) {
                // First evaluation is the radial sample, followed by a permutation of the feasible offsets.
                int x = candidate.origin().getX() - chunk.getStartX() + Math.min(far.getX(), 0);
                int z = candidate.origin().getZ() - chunk.getStartZ() + Math.min(far.getZ(), 0);
                offset = Math.clamp(x, 0, width - 1) + width * Math.clamp(z, 0, depth - 1);
            }
            if (++index > width * depth) {
                rotation++;
                index = 0;
            }
            int x = offset % width - Math.min(far.getX(), 0);
            int z = offset / width - Math.min(far.getZ(), 0);
            int y = heights[x][z];
            metrics.offsets++;
            for (int dx = Math.min(far.getX(), 0); dx <= Math.max(far.getX(), 0); dx++) {
                for (int dz = Math.min(far.getZ(), 0); dz <= Math.max(far.getZ(), 0); dz++) {
                    if (heights[x + dx][z + dz] != y) return null;
                }
            }
            return new Candidate(chunk, turn, new BlockPos(chunk.getStartX() + x, y, chunk.getStartZ() + z));
        }
    }

    private QuestPlacementPlanner() {}
}
