package com.witchersbestiary.quest;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.state.property.Properties;
import java.util.Arrays;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;

import static com.witchersbestiary.quest.QuestSiteSpec.check;

final class QuestSitePlacement {
    enum Mode { SAFE, TERRAIN_FIT, OPERATOR_FORCE }
    enum Area { STRUCTURE, INTERIOR, EXCAVATION, FOUNDATION, APPROACH }
    record Change(BlockState original, QuestSiteSpec.Cell target, Area area) {
        Change(BlockState original, QuestSiteSpec.Cell target) { this(original, target, Area.STRUCTURE); }
    }
    record Plan(QuestSiteSpec spec, BlockPos origin, BlockPos max, BlockPos minCheck, BlockPos maxCheck,
                Mode mode, boolean discovery, BlockPos entrance, int grade, int cuts, int supports, int plants,
                long score, Map<BlockPos, Change> changes, Map<BlockPos, BlockState> evidence) {
        int replaced() { return (int) changes.values().stream().filter(change -> !change.original().isAir()).count(); }
    }
    static final QuestSiteSpec.Cell AIR = new QuestSiteSpec.Cell(Blocks.AIR.getDefaultState(), null);
    static final QuestSiteSpec.Cell FILL = new QuestSiteSpec.Cell(Blocks.DIRT.getDefaultState(), null);
    static final int MAX_SLOPE = 5;

    static void loaded(ServerWorld world, BlockPos min, BlockPos max) {
        check(world.getRegistryKey().equals(net.minecraft.world.World.OVERWORLD), "Choose a site in the Overworld.");
        check(!world.isOutOfHeightLimit(min) && !world.isOutOfHeightLimit(max), "Outside build height: "
                + min.getY() + ".." + max.getY());
        check(world.getWorldBorder().contains(min) && world.getWorldBorder().contains(max), "Site crosses the world border.");
        var chunks = ChunkPos.stream(new ChunkPos(min), new ChunkPos(max)).toList();
        check(chunks.size() <= QuestStructure.MAX_CHUNKS, "Site exceeds the chunk budget.");
        for (var chunk : chunks) check(world.getChunkManager().getWorldChunk(chunk.x, chunk.z) != null,
                "CHUNKS_UNAVAILABLE: " + chunk.x + ", " + chunk.z);
    }

    static Plan inspect(ServerWorld world, QuestSiteSpec spec, BlockPos selected, Mode mode, boolean discovery) {
        return inspect(world, spec, selected, mode, discovery, new QuestSiteProfile());
    }

    static Plan inspect(ServerWorld world, QuestSiteSpec spec, BlockPos selected, Mode mode, boolean discovery,
                        QuestSiteProfile profile) {
        if (mode == Mode.OPERATOR_FORCE) return QuestSiteOverride.inspect(world, spec, selected, profile);
        boolean explicit = spec.automatic() != null;
        boolean buried = explicit && spec.automatic().buried();
        long phase = System.nanoTime();
        var far = spec.size().add(-1, -1, -1);
        var entryOffset = spec.entrance();
        var outward = entranceDirection(entryOffset, far);
        var approach = entryOffset.offset(outward, 3);
        var near = new BlockPos(Math.min(0, approach.getX()), 0, Math.min(0, approach.getZ()));
        var end = new BlockPos(Math.max(far.getX(), approach.getX()), Math.max(far.getY(), entryOffset.getY() + 4),
                Math.max(far.getZ(), approach.getZ()));
        var probe = mode == Mode.TERRAIN_FIT ? selected.withY(world.getSeaLevel()) : selected;
        loaded(world, probe.add(near), probe.add(end));
        int width = spec.size().getX(), length = spec.size().getZ();
        int[] heights = new int[width * length];
        int grade = 0;
        var evidence = new LinkedHashMap<BlockPos, BlockState>();
        if (mode == Mode.TERRAIN_FIT) {
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < length; z++) {
                    var ground = surface(world, selected.add(x, 0, z), evidence);
                    if (discovery) check(world.getBiome(ground.up()).isIn(spec.biomes()), "BIOME_EXCLUDED at " + ground.toShortString());
                    heights[x * length + z] = ground.getY() + 1;
                }
            }
            var sorted = heights.clone();
            Arrays.sort(sorted);
            int low = sorted[0], high = sorted[sorted.length - 1];
            grade = high - low;
            check(grade <= spec.maxGrade(), "TERRAIN_TOO_STEEP: grade " + grade);
            var firstStep = surface(world, selected.add(entryOffset).offset(outward), evidence).up();
            if (buried) {
                selected = selected.withY(firstStep.getY() - entryOffset.getY());
                check(low >= firstStep.getY() - 1 && high <= firstStep.getY() + spec.maxGrade(),
                        "ENTRANCE_BLOCKED: grade does not meet the buried entrance");
            } else {
                int minimum = Math.max(high - 2, firstStep.getY() - entryOffset.getY() - 1);
                for (int x = 0; x < width; x++) {
                    for (int z = 0; z < length; z++) {
                        var column = selected.add(x, 0, z);
                        for (int y = heights[x * length + z] - 1; y >= minimum; y--) {
                            if (excavatable(read(world, evidence, column.withY(y)))) continue;
                            minimum = y + 1;
                            break;
                        }
                    }
                }
                int maximum = Math.min(low + spec.maxGrade(), firstStep.getY() - entryOffset.getY() + 1);
                check(minimum <= maximum, "ENTRANCE_BLOCKED: no foundation height meets the first step");
                selected = selected.withY(Math.clamp(sorted[sorted.length / 2], minimum, maximum));
            }
        }
        var origin = selected;
        var max = origin.add(far);
        var minCheck = origin.add(near).withY(Math.max(world.getBottomY(), origin.getY() - spec.maxGrade() - 2));
        var maxCheck = origin.add(end);
        loaded(world, minCheck, maxCheck);
        phase = profile.mark(QuestSiteProfile.Phase.HEIGHTS, phase);
        protect(world, origin, minCheck, maxCheck, false);
        phase = profile.mark(QuestSiteProfile.Phase.PROTECTION, phase);

        var changes = new LinkedHashMap<BlockPos, Change>();
        int cuts = 0, supports = 0, plants = 0;
        for (var cursor : BlockPos.iterate(origin, max)) {
            var actual = world.getBlockState(cursor);
            var target = spec.cells().get(cursor.subtract(origin));
            if (actual.hasBlockEntity()) throw QuestJson.invalid("PROTECTED_BLOCK_ENTITY: structure at " + cursor.toShortString());
            if (!actual.getFluidState().isEmpty()) throw QuestJson.invalid("WATER_CONFLICT: structure at " + cursor.toShortString());
            if (!actual.isAir()) {
                int surface = heights[(cursor.getX() - origin.getX()) * length + cursor.getZ() - origin.getZ()];
                boolean replaces = !explicit || target != null && !target.state().equals(actual);
                if (flora(actual)) {
                    if (replaces) plants++;
                } else if (mode == Mode.TERRAIN_FIT && cursor.getY() < surface
                        && (excavatable(actual) || buried && buriedStone(actual))) {
                    if (replaces) cuts++;
                } else throw QuestJson.invalid("UNKNOWN_BLOCK: structure " + Registries.BLOCK.getId(actual.getBlock())
                        + " at " + cursor.toShortString() + (explicit ? "" : "; review with preview force"));
                if (target == null && !explicit) target = AIR;
            }
            if (explicit && target == null) evidence.put(cursor.toImmutable(), actual);
            if (target != null && (!explicit || !target.state().equals(actual) || target.data() != null))
                changes.put(cursor.toImmutable(), new Change(actual, target));
        }
        for (int x = origin.getX(); x <= max.getX(); x++) {
            for (int z = origin.getZ(); z <= max.getZ(); z++) {
                var under = new BlockPos(x, origin.getY() - 1, z);
                int depth = 0;
                while (!(mode == Mode.TERRAIN_FIT ? naturalSupport(world, under, read(world, evidence, under))
                        : solid(world, under, read(world, evidence, under)))) {
                    var actual = evidence.get(under);
                    check(mode == Mode.TERRAIN_FIT && depth++ < spec.maxGrade() && (actual.isAir() || flora(actual)),
                            "UNSTABLE_FOUNDATION at " + under.toShortString());
                    changes.put(under, new Change(actual, FILL));
                    supports++;
                    under = under.down();
                }
                if (mode == Mode.TERRAIN_FIT) {
                    var below = under.down();
                    check(solid(world, below, read(world, evidence, below)), "UNSTABLE_FOUNDATION at " + below.toShortString());
                }
            }
        }
        var entry = origin.add(entryOffset);
        if (explicit) {
            for (var actor : spec.actors()) {
                var spawn = origin.add(actor.point());
                checkStanding(world, spawn, changes, evidence);
            }
            checkStanding(world, entry, changes, evidence);
            for (var offset : spec.automatic().access()) checkStanding(world, origin.add(offset), changes, evidence);
        }
        {
            int previous = entry.getY();
            for (int step = 1; step <= 3; step++) {
                var path = surface(world, entry.offset(outward, step), evidence).up();
                check(Math.abs(path.getY() - previous) <= 1, "ENTRANCE_BLOCKED: step at " + path.toShortString());
                for (int dy = 0; dy < 2; dy++) {
                    var foot = path.up(dy);
                    var state = read(world, evidence, foot);
                    check(state.getFluidState().isEmpty() && state.getCollisionShape(world, foot).isEmpty(),
                            "ENTRANCE_BLOCKED at " + foot.toShortString());
                }
                previous = path.getY();
            }
        }
        phase = profile.mark(QuestSiteProfile.Phase.BLOCK_CHECKS, phase);
        checkPlants(changes);
        check(changes.size() <= QuestStructure.MAX_BLOCKS, "Structure and terrain edits exceed the block budget.");
        long score = grade * 8L + cuts * 4L + supports * 2L + plants;
        var plan = new Plan(spec, origin, max, minCheck, maxCheck, mode, discovery, entry, grade, cuts, supports, plants,
                score, java.util.Collections.unmodifiableMap(changes), Map.copyOf(evidence));
        profile.mark(QuestSiteProfile.Phase.PLAN, phase);
        return plan;
    }

    private static boolean buriedStone(BlockState state) {
        return state.isOf(Blocks.STONE) || state.isOf(Blocks.ANDESITE) || state.isOf(Blocks.DIORITE)
                || state.isOf(Blocks.GRANITE) || state.isOf(Blocks.TUFF) || state.isOf(Blocks.DEEPSLATE);
    }

    private static void checkStanding(ServerWorld world, BlockPos feet, Map<BlockPos, Change> changes,
                                      Map<BlockPos, BlockState> evidence) {
        var floor = plannedState(world, feet.down(), changes, evidence);
        check(solid(world, feet.down(), floor), "ENTRANCE_BLOCKED: missing support at " + feet.toShortString());
        for (int dy = 0; dy < 2; dy++) {
            var pos = feet.up(dy);
            var state = plannedState(world, pos, changes, evidence);
            check(state.getFluidState().isEmpty() && state.getCollisionShape(world, pos).isEmpty(),
                    "ENTRANCE_BLOCKED: no standing room at " + feet.toShortString());
        }
    }

    private static BlockState plannedState(ServerWorld world, BlockPos pos, Map<BlockPos, Change> changes,
                                           Map<BlockPos, BlockState> evidence) {
        var change = changes.get(pos);
        return change == null ? read(world, evidence, pos) : change.target().state();
    }

    static void checkPlants(Map<BlockPos, Change> changes) {
        changes.forEach((pos, change) -> {
            var state = change.original();
            if (state.getBlock() instanceof TallPlantBlock || state.getBlock() instanceof net.minecraft.block.DoorBlock) {
                var half = state.get(Properties.DOUBLE_BLOCK_HALF);
                var other = changes.get(half == net.minecraft.block.enums.DoubleBlockHalf.LOWER ? pos.up() : pos.down());
                check(other != null && state.isOf(other.original().getBlock())
                                && other.original().get(Properties.DOUBLE_BLOCK_HALF) != half,
                        "MULTIBLOCK_SPLIT: " + change.area() + " at " + pos.toShortString());
            }
        });
    }

    static void protect(ServerWorld world, BlockPos origin, BlockPos minCheck, BlockPos maxCheck, boolean override) {
        var bounds = new QuestAdventureLocations.Location(QuestAdventureLocations.dimension(world), origin,
                BlockRotation.NONE, minCheck, maxCheck, Map.of(), Map.of(), "", java.util.List.of(), "", Map.of());
        var adventure = QuestServer.adventure(world.getServer());
        check((adventure == null || !adventure.overlaps(bounds.dimension(), bounds.box()))
                && !QuestLocations.get(world.getServer()).overlaps(bounds.dimension(), bounds.box()),
                "SITE_ALREADY_EXISTS: overlaps an existing quest site");
        QuestWorldProtection.checkSurface(world, bounds, QuestPlacementRules.DEFAULT, override);

    }

    static Direction entranceDirection(BlockPos entry, BlockPos max) {
        int dx = entry.getX() == max.getX() ? 1 : entry.getX() == 0 ? -1 : 0;
        int dz = entry.getZ() == max.getZ() ? 1 : entry.getZ() == 0 ? -1 : 0;
        check(Math.abs(dx) + Math.abs(dz) == 1, "ENTRANCE_BLOCKED: entrance must face an outer edge");
        return dx == 0 ? (dz < 0 ? Direction.NORTH : Direction.SOUTH) : (dx < 0 ? Direction.WEST : Direction.EAST);
    }

    private static BlockPos surface(ServerWorld world, BlockPos column, Map<BlockPos, BlockState> evidence) {
        var ground = column.withY(world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()) - 1);
        for (int depth = 0; depth < 3 && flora(read(world, evidence, ground)); depth++) ground = ground.down();
        var state = read(world, evidence, ground);
        check(state.getFluidState().isEmpty(), "WATER_CONFLICT at " + ground.toShortString());
        check(naturalSupport(world, ground, state), "UNKNOWN_BLOCK: " + Registries.BLOCK.getId(state.getBlock())
                + " at " + ground.toShortString());
        return ground;
    }

    private static BlockState read(ServerWorld world, Map<BlockPos, BlockState> evidence, BlockPos pos) {
        return evidence.computeIfAbsent(pos, world::getBlockState);
    }

    static boolean solid(ServerWorld world, BlockPos pos, BlockState state) {
        return !world.isOutOfHeightLimit(pos) && state.getFluidState().isEmpty()
                && !state.hasBlockEntity() && state.isSideSolidFullSquare(world, pos, Direction.UP);
    }

    private static boolean naturalSupport(ServerWorld world, BlockPos pos, BlockState state) {
        return QuestTerrainAnalyzer.safeSupport(world, pos)
                || solid(world, pos, state) && (state.isIn(BlockTags.DIRT) || state.isIn(BlockTags.BASE_STONE_OVERWORLD)
                        || state.isIn(QuestSiteOverride.ADDITIONAL_SUPPORTS));
    }

    private static boolean excavatable(BlockState state) {
        return state.isIn(BlockTags.DIRT) && Registries.BLOCK.getId(state.getBlock()).getNamespace().equals("minecraft");
    }

    static boolean flora(BlockState state) {
        return state.getFluidState().isEmpty() && !state.hasBlockEntity()
                && (state.isOf(Blocks.SHORT_GRASS) || state.isOf(Blocks.TALL_GRASS)
                || state.isOf(Blocks.FERN) || state.isOf(Blocks.LARGE_FERN)
                || state.isOf(Blocks.SNOW) && state.get(Properties.LAYERS) == 1
                || state.isIn(BlockTags.SMALL_FLOWERS) || state.isIn(BlockTags.TALL_FLOWERS)
                || state.isReplaceable() && state.isIn(BlockTags.REPLACEABLE)
                        && (state.getBlock() instanceof net.minecraft.block.PlantBlock
                            || state.getBlock() instanceof TallPlantBlock));
    }

    private QuestSitePlacement() {}
}
