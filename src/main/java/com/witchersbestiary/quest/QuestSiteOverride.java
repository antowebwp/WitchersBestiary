package com.witchersbestiary.quest;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.Heightmap;

import static com.witchersbestiary.quest.QuestSitePlacement.*;
import static com.witchersbestiary.quest.QuestSiteSpec.check;

/** Builds an explicit edit list for operator-confirmed placement at a selected X/Z. */
final class QuestSiteOverride {
    static final TagKey<net.minecraft.block.Block> ADDITIONAL_SUPPORTS = tag("quest_site_supports");
    private static final TagKey<net.minecraft.block.Block> PROTECTED = tag("quest_site_protected");
    private static final int MAX_DEPTH = 10;
    private static final int MAX_TERRAIN_EDITS = 4096;
    private static final int APPROACH_LENGTH = 4;

    record Layout(Set<BlockPos> foundation, Set<BlockPos> clearance) {}

    static Layout layout(BlockPos size, Map<BlockPos, QuestSiteSpec.Cell> cells, BlockPos actor) {
        var shell = new LinkedHashSet<BlockPos>();
        var foundation = new LinkedHashSet<BlockPos>();
        cells.keySet().forEach(pos -> {
            shell.add(pos);
            if (pos.getY() == 0) foundation.add(pos);
        });
        // Air connected to a face of the template belongs to the exterior.
        var outside = new java.util.HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        for (var pos : BlockPos.iterate(BlockPos.ORIGIN, size.add(-1, -1, -1))) {
            if (inside(size, pos) && (pos.getX() == 0 || pos.getY() == 0 || pos.getZ() == 0
                    || pos.getX() == size.getX() - 1 || pos.getY() == size.getY() - 1 || pos.getZ() == size.getZ() - 1)
                    && !shell.contains(pos) && outside.add(pos.toImmutable())) queue.add(pos.toImmutable());
        }
        while (!queue.isEmpty()) {
            var current = queue.removeFirst();
            for (var direction : Direction.values()) {
                var next = current.offset(direction);
                if (inside(size, next) && !shell.contains(next) && outside.add(next)) queue.add(next);
            }
        }
        var clearance = new LinkedHashSet<BlockPos>();
        for (var pos : BlockPos.iterate(BlockPos.ORIGIN, size.add(-1, -1, -1))) {
            if (!shell.contains(pos) && !outside.contains(pos)) clearance.add(pos.toImmutable());
        }
        clearance.add(actor);
        clearance.add(actor.up());
        return new Layout(Collections.unmodifiableSet(foundation), Collections.unmodifiableSet(clearance));
    }

    private static boolean inside(BlockPos size, BlockPos pos) {
        return pos.getX() >= 0 && pos.getX() < size.getX() && pos.getY() >= 0 && pos.getY() < size.getY()
                && pos.getZ() >= 0 && pos.getZ() < size.getZ();
    }

    static Plan inspect(ServerWorld world, QuestSiteSpec spec, BlockPos selected, QuestSiteProfile profile) {
        long phase = System.nanoTime();
        var far = spec.size().add(-1, -1, -1);
        var direction = entranceDirection(spec.entrance(), far);
        var end = spec.entrance().offset(direction, APPROACH_LENGTH + 1);
        var lo = new BlockPos(Math.min(0, end.getX()), 0, Math.min(0, end.getZ()));
        var hi = new BlockPos(Math.max(far.getX(), end.getX()), 0, Math.max(far.getZ(), end.getZ()));
        var probe = selected.withY(world.getSeaLevel());
        loaded(world, probe.add(lo), probe.add(hi));
        var layout = spec.overrideLayout();
        check(!layout.foundation().isEmpty(), "UNSTABLE_FOUNDATION: template needs base-layer cells");
        var stage = new Preparation(world);
        var terrain = new LinkedHashMap<BlockPos, Integer>();
        for (var local : layout.foundation()) {
            var pos = selected.add(local);
            terrain.put(local, stage.top(pos));
        }
        int[] heights = terrain.values().stream().mapToInt(Integer::intValue).toArray();
        Arrays.sort(heights);
        int height = heights[heights.length / 2];
        int cutDepth = heights[heights.length - 1] - height;
        int fillDepth = height - heights[0];
        check(cutDepth <= MAX_DEPTH && fillDepth <= MAX_DEPTH, "EARTHWORK_LIMIT: foundation needs a cut of "
                + cutDepth + " and fill of " + fillDepth + " blocks (limit " + MAX_DEPTH + " each)");
        var origin = selected.withY(height);
        var max = origin.add(far);
        var entry = origin.add(spec.entrance());
        var minCheck = origin.add(lo).withY(Math.max(world.getBottomY(), height - MAX_DEPTH - 1));
        var maxCheck = origin.add(hi).withY(Math.max(Math.max(max.getY(), origin.getY() + spec.actor().getY() + 1),
                entry.getY() + MAX_DEPTH + 2));
        loaded(world, minCheck, maxCheck);
        phase = profile.mark(QuestSiteProfile.Phase.HEIGHTS, phase);
        for (var row : terrain.entrySet()) {
            var floor = origin.add(row.getKey());
            stage.support(floor.down(), Area.FOUNDATION);
            for (int y = height + 1; y < row.getValue(); y++) {
                stage.edit(floor.withY(y), AIR, Area.EXCAVATION);
            }
        }
        for (var local : layout.clearance()) stage.edit(origin.add(local), AIR, Area.INTERIOR);
        spec.cells().forEach((local, cell) -> stage.edit(origin.add(local), cell, Area.STRUCTURE));
        stage.approach(spec, origin, entry, direction);
        stage.completePlants(spec, origin);
        stage.checkExposedNeighbors();
        phase = profile.mark(QuestSiteProfile.Phase.BLOCK_CHECKS, phase);
        for (var pos : stage.changes.keySet()) {
            if (pos.getX() >= minCheck.getX() && pos.getX() <= maxCheck.getX()
                    && pos.getY() >= minCheck.getY() && pos.getY() <= maxCheck.getY()
                    && pos.getZ() >= minCheck.getZ() && pos.getZ() <= maxCheck.getZ()) continue;
            minCheck = new BlockPos(Math.min(pos.getX(), minCheck.getX()), Math.min(pos.getY(), minCheck.getY()),
                    Math.min(pos.getZ(), minCheck.getZ()));
            maxCheck = new BlockPos(Math.max(pos.getX(), maxCheck.getX()), Math.max(pos.getY(), maxCheck.getY()),
                    Math.max(pos.getZ(), maxCheck.getZ()));
        }
        loaded(world, minCheck, maxCheck);
        protect(world, origin, minCheck, maxCheck, true);
        phase = profile.mark(QuestSiteProfile.Phase.PROTECTION, phase);
        checkPlants(stage.changes);
        int edits = (int) stage.changes.values().stream().filter(change -> change.area() != Area.STRUCTURE).count();
        check(edits <= MAX_TERRAIN_EDITS && stage.changes.size() <= QuestStructure.MAX_BLOCKS,
                "EARTHWORK_LIMIT: " + edits + " terrain edits (limit " + MAX_TERRAIN_EDITS + "), "
                        + stage.changes.size() + " total writes (limit " + QuestStructure.MAX_BLOCKS + ")");
        var plan = new Plan(spec, origin, max, minCheck, maxCheck, Mode.OPERATOR_FORCE, false, entry,
                heights[heights.length - 1] - heights[0],
                (int) stage.changes.values().stream().filter(change -> !change.original().isAir()
                        && !flora(change.original())).count(), stage.supports,
                (int) stage.changes.values().stream().filter(change -> flora(change.original())).count(), 0,
                Collections.unmodifiableMap(stage.changes), Map.copyOf(stage.evidence));
        profile.mark(QuestSiteProfile.Phase.PLAN, phase);
        return plan;
    }

    private static final class Preparation {
        private final ServerWorld world;
        private final Map<BlockPos, Change> changes = new LinkedHashMap<>();
        private final Map<BlockPos, BlockState> evidence = new LinkedHashMap<>();
        private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<WorldChunk> chunks =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        private int supports;

        Preparation(ServerWorld world) { this.world = world; }

        private BlockState state(BlockPos pos) {
            return evidence.computeIfAbsent(pos, at -> {
                long key = ChunkPos.toLong(at);
                var chunk = chunks.get(key);
                if (chunk == null) {
                    chunk = world.getChunkManager().getWorldChunk(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key));
                    if (chunk == null) throw QuestJson.invalid("CHUNKS_UNAVAILABLE: works at " + at.toShortString());
                    chunks.put(key, chunk);
                }
                return chunk.getBlockState(at);
            });
        }

        private int top(BlockPos column) {
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()) - 1;
            var ground = column.withY(y);
            int skipped = 0;
            while (skipped++ < 3 && flora(state(ground))) ground = ground.down();
            check(state(ground).getFluidState().isEmpty(), "WATER_CONFLICT: surface at " + ground.toShortString());
            return ground.getY() + 1;
        }

        private void support(BlockPos pos, Area area) {
            for (int depth = 0; depth <= MAX_DEPTH; depth++, pos = pos.down()) {
                var existing = state(pos);
                check(!world.isOutOfHeightLimit(pos), "UNSTABLE_FOUNDATION: outside build height at " + pos.toShortString());
                if (solid(world, pos, existing) && !existing.isIn(BlockTags.LOGS)
                        && !existing.isIn(BlockTags.LEAVES) && !existing.isIn(PROTECTED)) return;
                writable(pos, existing, area);
                check(existing.isAir() || flora(existing), "UNSTABLE_FOUNDATION: " + area + " "
                        + Registries.BLOCK.getId(existing.getBlock()) + " at " + pos.toShortString());
                check(depth < MAX_DEPTH, "EARTHWORK_LIMIT: " + area + " fill exceeds " + MAX_DEPTH
                        + " blocks at " + pos.toShortString());
                edit(pos, FILL, area);
                supports++;
            }
        }

        private void approach(QuestSiteSpec spec, BlockPos origin, BlockPos entry, Direction direction) {
            var landing = spec.cells().get(spec.entrance());
            int deck = entry.getY();
            if (landing != null && solid(world, entry, landing.state())) deck++;
            int previous = deck;
            int end = top(entry.offset(direction, APPROACH_LENGTH + 1));
            check(Math.abs(end - deck) <= APPROACH_LENGTH + 1, "ENTRANCE_BLOCKED: approach needs "
                    + Math.abs(end - deck) + " vertical steps at " + entry.toShortString());
            for (int step = 1; step <= APPROACH_LENGTH; step++) {
                var column = entry.offset(direction, step);
                int top = top(column);
                int remaining = APPROACH_LENGTH + 1 - step;
                int floor = Math.clamp(top, Math.max(previous - 1, end - remaining),
                        Math.min(previous + 1, end + remaining));
                check(top - floor <= MAX_DEPTH, "EARTHWORK_LIMIT: approach cut " + (top - floor)
                        + " at " + column.toShortString());
                support(column.withY(floor - 1), Area.APPROACH);
                for (int y = floor; y < Math.max(top, floor + 2); y++) {
                    edit(column.withY(y), AIR, Area.APPROACH);
                }
                previous = floor;
            }
            var beyond = entry.offset(direction, APPROACH_LENGTH + 1).withY(end);
            for (var pos : java.util.List.of(beyond, beyond.up())) {
                var headroom = state(pos);
                check(headroom.getFluidState().isEmpty() && headroom.getCollisionShape(world, pos).isEmpty(),
                        "ENTRANCE_BLOCKED: approach beyond works at " + pos.toShortString());
            }
            for (int step = 0; step <= 3; step++) {
                var local = spec.entrance().offset(direction.getOpposite(), step);
                if (!inside(spec.size(), local)) break;
                for (int dy = 0; dy < 2; dy++) {
                    var pos = origin.add(local).withY(deck + dy);
                    if (!spec.cells().containsKey(pos.subtract(origin))) edit(pos, AIR, Area.INTERIOR);
                }
            }
        }

        private void edit(BlockPos pos, QuestSiteSpec.Cell target, Area area) {
            var previous = changes.get(pos);
            var before = state(pos);
            // Even an unchanged cell may be an occupied or protected part of the approved plan.
            if (target != AIR || !before.isAir()) writable(pos, before, area);
            if (target.state().equals(before) && target.data() == null) {
                changes.remove(pos);
                return;
            }
            changes.put(pos, new Change(before, target, previous != null && area == Area.STRUCTURE ? previous.area() : area));
        }

        private void completePlants(QuestSiteSpec spec, BlockPos origin) {
            for (var row : java.util.List.copyOf(changes.entrySet())) {
                var original = row.getValue().original();
                if (!(original.getBlock() instanceof net.minecraft.block.TallPlantBlock)) continue;
                var half = net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF;
                var other = original.get(half) == net.minecraft.block.enums.DoubleBlockHalf.LOWER
                        ? row.getKey().up() : row.getKey().down();
                if (changes.containsKey(other) || spec.cells().containsKey(other.subtract(origin))) continue;
                var partner = state(other);
                if (original.isOf(partner.getBlock()) && original.get(half) != partner.get(half)) {
                    edit(other, AIR, row.getValue().area());
                }
            }
        }

        private void checkExposedNeighbors() {
            changes.forEach((pos, change) -> {
                if (change.original().isAir() || !change.target().state().isAir()) return;
                for (var direction : Direction.values()) {
                    var neighbor = pos.offset(direction);
                    var planned = changes.get(neighbor);
                    var finalState = planned == null ? state(neighbor) : planned.target().state();
                    if (!finalState.getFluidState().isEmpty()) throw QuestJson.invalid(
                            "WATER_CONFLICT: " + change.area() + " would expose liquid at " + neighbor.toShortString());
                    if (direction == Direction.UP && planned == null && finalState.getBlock() instanceof net.minecraft.block.FallingBlock) {
                        throw QuestJson.invalid("UNSTABLE_NEIGHBOR: " + change.area()
                                + " would remove support at " + neighbor.toShortString());
                    }
                }
            });
        }

        private void writable(BlockPos pos, BlockState state, Area area) {
            String reason = state.hasBlockEntity() ? "PROTECTED_BLOCK_ENTITY"
                    : state.isIn(PROTECTED) || state.getHardness(world, pos) < 0 ? "PROTECTED_BLOCK"
                    : !state.getFluidState().isEmpty() ? "WATER_CONFLICT" : null;
            if (reason != null) throw QuestJson.invalid(reason + ": " + area + " "
                    + Registries.BLOCK.getId(state.getBlock()) + " at " + pos.toShortString());
        }
    }

    private static TagKey<net.minecraft.block.Block> tag(String path) {
        return TagKey.of(RegistryKeys.BLOCK, Identifier.of("witchersbestiary", path));
    }

    private QuestSiteOverride() {}
}
