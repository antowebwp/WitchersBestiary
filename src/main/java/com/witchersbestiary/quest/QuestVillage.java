package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import net.minecraft.world.PersistentState;
import net.minecraft.world.poi.PointOfInterestStorage;
import net.minecraft.world.poi.PointOfInterestTypes;

/** Settlement assignments and surveyed points are saved independently of individual playthroughs. */
final class QuestVillage extends PersistentState {
    private static final Type<QuestVillage> TYPE = new Type<>(QuestVillage::new, QuestVillage::read, null);
    private static final TagKey<net.minecraft.world.gen.structure.Structure> SETTLEMENTS = TagKey.of(
            RegistryKeys.STRUCTURE, Identifier.of("witchersbestiary", "notice_board_villages"));
    private static final int MAX_CONTEXTS = 512;

    record Point(int x, int z, boolean combat, QuestText name) {}
    record Spec(List<String> roles, Map<String, Point> points) {
        static Spec parse(JsonObject quest) {
            if (!quest.has("village")) return null;
            var row = QuestJson.object(quest.get("village"));
            QuestJson.fields(row, "roles", "points");
            var roles = QuestJson.list(row, "roles", 1, 4, role -> {
                QuestJson.fields(role, "npc");
                return QuestJson.id(role, "npc");
            });
            if (new HashSet<>(roles).size() != roles.size()) throw QuestJson.invalid("Duplicate village role");
            var points = new LinkedHashMap<String, Point>();
            var declared = row.has("points")
                    ? QuestJson.list(row, "points", 0, 24, java.util.function.Function.identity())
                    : List.<JsonObject>of();
            for (var value : declared) {
                QuestJson.fields(value, "id", "x", "z", "combat", "name");
                boolean combat = value.has("combat") && QuestJson.bool(value, "combat");
                var point = new Point(QuestJson.number(value, "x", -96, 96), QuestJson.number(value, "z", -96, 96),
                        combat, QuestJson.text(value, "name", 100));
                if (combat && Math.hypot(point.x(), point.z()) < 24)
                    throw QuestJson.invalid("Village point is too close to the settlement center");
                if (points.putIfAbsent(QuestJson.key(value, "id"), point) != null)
                    throw QuestJson.invalid("Duplicate village point");
            }
            return new Spec(roles, Collections.unmodifiableMap(points));
        }
    }

    private record SurveyKey(String dimension, String quest, BlockPos center) {}
    private record ActorKey(String quest, UUID actor) {}
    private record Context(UUID id, String quest, String dimension, BlockPos center, String fingerprint,
                           Map<String, UUID> roles, Map<String, BlockPos> points, Set<UUID> retired) {}
    private final Map<UUID, Context> contexts = new LinkedHashMap<>();
    private final Map<ActorKey, Context> actors = new HashMap<>();
    private final Map<UUID, String> consequences = new HashMap<>();
    private final Map<SurveyKey, Long> failedSurveys = new LinkedHashMap<>();

    void consequence(QuestLedger.Run run, String ending) {
        if (run.origin != null && run.origin.source() == QuestDirectorRules.Source.VILLAGE
                && contexts.containsKey(run.origin.provider())) {
            consequences.put(run.origin.provider(), ending);
            markDirty();
        }
    }

    static QuestVillage get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "witchersbestiary_quest_villages");
    }

    boolean matches(QuestDefinition quest, QuestNpc profile, Entity entity) {
        var context = actors.get(new ActorKey(quest.id(), entity.getUuid()));
        return entity instanceof VillagerEntity && context != null && context.fingerprint().equals(quest.fingerprint())
                && entity.getUuid().equals(context.roles().get(profile.id()));
    }

    UUID context(QuestDefinition quest, Entity entity) {
        var context = actors.get(new ActorKey(quest.id(), entity.getUuid()));
        return context == null ? null : context.id();
    }

    QuestScene.Site point(QuestScene.Site site, QuestLedger.Run run) {
        var context = context(site, run);
        if (context == null) return null;
        var pos = context.points().get(site.point());
        return pos == null ? null : new QuestScene.Site(context.dimension(), pos, null, null);
    }

    private Context context(QuestScene.Site site, QuestLedger.Run run) {
        if (run == null || run.origin == null || run.origin.source() != QuestDirectorRules.Source.VILLAGE) return null;
        var context = contexts.get(run.origin.provider());
        return context != null && context.quest().equals(site.quest()) && context.fingerprint().equals(run.fingerprint)
                ? context : null;
    }

    BlockPos recoverCombatPoint(QuestScene.Site site, QuestLedger.Run run, ServerWorld world, MobEntity mob) {
        var context = context(site, run);
        if (context == null || !context.dimension().equals(QuestAdventureLocations.dimension(world))) return null;
        var original = context.points().get(site.point());
        if (original == null) return null;
        var structure = world.getStructureAccessor().getStructureContaining(context.center(), SETTLEMENTS);
        var used = new HashMap<>(context.points());
        used.remove(site.point());
        var bounds = structure.hasChildren() ? structure.getBoundingBox() : null;
        var dimensions = mob.getDimensions(mob.getPose());
        var villagers = residents(world, context.center(), 42);
        var beds = homes(world, context.center(), 72);
        java.util.function.Predicate<BlockPos> fits = pos -> terrainClear(world, mob, dimensions.getBoxAt(pos.toBottomCenterPos()));
        var replacement = findSurface(world, original, true, used.values(), bounds, villagers, beds, fits);
        if (replacement == null)
            replacement = reserveSurface(world, context.center(), true, used.values(), bounds, villagers, beds, fits);
        if (replacement == null) return null;
        context.points().put(site.point(), replacement);
        markDirty();
        // Keep the new origin on disk before the encounter journal can reserve its UUID.
        world.getServer().getOverworld().getPersistentStateManager().save();
        QuestServer.LOG.info("Recovered quest combat point {}/{} at {} (previously {})",
                context.quest(), site.point(), replacement.toShortString(), original.toShortString());
        return replacement;
    }

    static boolean terrainClear(ServerWorld world, Entity entity, Box box) {
        var min = BlockPos.ofFloored(box.minX, box.minY, box.minZ);
        var max = BlockPos.ofFloored(box.maxX, box.maxY, box.maxZ);
        return world.isChunkLoaded(min) && world.isChunkLoaded(max)
                && world.getWorldBorder().contains(box)
                && !world.getBlockCollisions(entity, box).iterator().hasNext() && !world.containsFluid(box);
    }

    void discover(ServerWorld world, BlockPos pos, QuestDefinition quest) {
        if (!world.getDimension().hasSkyLight()) return;
        String dimension = QuestAdventureLocations.dimension(world);
        var existing = contexts.values().stream().filter(c -> c.quest().equals(quest.id()) && c.dimension().equals(dimension)
                && c.center().isWithinDistance(pos, 64)).findFirst().orElse(null);
        if (existing != null) {
            replaceRetired(world, quest, existing);
            return;
        }
        if (contexts.size() >= MAX_CONTEXTS) return;
        var nearby = residents(world, pos, 32);
        var spec = quest.village();
        if (nearby.size() < spec.roles().size()) return;
        var seed = nearby.getFirst().getBlockPos();
        var homes = homes(world, seed, 36);
        if (homes.isEmpty()) return;
        var surveyed = new ArrayList<BlockPos>();
        for (var center : homes) {
            if (surveyed.size() >= 3) break;
            if (surveyed.stream().anyMatch(previous -> previous.isWithinDistance(center, 12))) continue;
            if (contexts.values().stream().anyMatch(c -> c.quest().equals(quest.id()) && c.dimension().equals(dimension)
                    && c.center().isWithinDistance(center, 68))) return;
            var structure = world.getStructureAccessor().getStructureContaining(center, SETTLEMENTS);
            if (homes.size() < (structure.hasChildren() ? 1 : 2)) continue;
            var villagers = residents(world, center, 42).stream()
                    .filter(actor -> !actors.containsKey(new ActorKey(quest.id(), actor.getUuid()))).toList();
            if (villagers.size() < spec.roles().size()) continue;
            var key = new SurveyKey(dimension, quest.id(), center);
            long now = world.getTime();
            if (failedSurveys.getOrDefault(key, Long.MIN_VALUE) > now) continue;
            surveyed.add(center);
            var points = survey(world, center, quest, structure.hasChildren() ? structure.getBoundingBox() : null, villagers);
            if (points == null) {
                if (failedSurveys.size() >= 256) failedSurveys.remove(failedSurveys.keySet().iterator().next());
                failedSurveys.put(key, now + 240);
                continue;
            }
            failedSurveys.remove(key);
            var roles = new LinkedHashMap<String, UUID>();
            var candidates = new ArrayList<>(villagers);
            candidates.sort(Comparator.comparingInt(actor -> assignments(actor.getUuid())));
            for (int i = 0; i < spec.roles().size(); i++) roles.put(spec.roles().get(i), candidates.get(i).getUuid());
            store(new Context(UUID.randomUUID(), quest.id(), dimension, center, quest.fingerprint(), roles, points, new HashSet<>()));
            return;
        }
    }

    private int assignments(UUID actor) {
        return (int) actors.keySet().stream().filter(key -> key.actor().equals(actor)).count();
    }

    private static List<VillagerEntity> residents(ServerWorld world, BlockPos pos, int radius) {
        return world.getEntitiesByClass(VillagerEntity.class, new Box(pos).expand(radius, 12, radius),
                        actor -> actor.isAlive() && !actor.isBaby())
                .stream().sorted(Comparator.comparingDouble((VillagerEntity actor) -> actor.squaredDistanceTo(pos.toCenterPos()))
                        .thenComparing(Entity::getUuid)).toList();
    }

    private static List<BlockPos> homes(ServerWorld world, BlockPos pos, int radius) {
        return world.getPointOfInterestStorage().getPositions(entry -> entry.matchesKey(PointOfInterestTypes.HOME),
                world::isChunkLoaded, pos, radius, PointOfInterestStorage.OccupationStatus.ANY)
                .sorted(Comparator.<BlockPos>comparingDouble(pos::getSquaredDistance).thenComparingLong(BlockPos::asLong))
                .limit(64).toList();
    }

    private static Map<String, BlockPos> survey(ServerWorld world, BlockPos center, QuestDefinition quest,
                                                net.minecraft.util.math.BlockBox bounds, List<VillagerEntity> residents) {
        var spec = quest.village();
        var required = new HashSet<String>();
        for (var node : quest.nodes().values()) {
            for (var objective : node.objectives()) {
                var interaction = objective.interaction();
                if (!objective.optional() && interaction != null && interaction.site().village())
                    required.add(interaction.site().point());
            }
            for (var spawn : node.encounters()) if (spawn.site().village()) required.add(spawn.site().point());
        }
        if (spec.points().isEmpty()) return new LinkedHashMap<>();
        var bedPositions = homes(world, center, 72);
        var footprints = new HashMap<String, Set<EntityDimensions>>();
        for (var node : quest.nodes().values()) for (var spawn : node.encounters()) {
            if (spawn.site().village())
                footprints.computeIfAbsent(spawn.site().point(), ignored -> new HashSet<>())
                        .add(Registries.ENTITY_TYPE.get(Identifier.of(spawn.entity())).getDimensions());
        }
        // Combat reservations first, then interaction sites, then best-effort waypoints.
        var ordered = spec.points().entrySet().stream().sorted(Comparator.comparingInt(entry ->
                !required.contains(entry.getKey()) ? 2 : entry.getValue().combat() ? 0 : 1)).toList();
        for (int rotation = 0; rotation < 4; rotation++) {
            var selected = new LinkedHashMap<String, BlockPos>();
            for (var entry : ordered) {
                var point = entry.getValue();
                int x = point.x(), z = point.z();
                for (int turn = 0; turn < rotation; turn++) {
                    int oldX = x;
                    x = -z;
                    z = oldX;
                }
                var target = center.add(x, 0, z);
                var sizes = footprints.getOrDefault(entry.getKey(), Set.of());
                java.util.function.Predicate<BlockPos> fits = pos -> sizes.stream()
                        .allMatch(size -> terrainClear(world, null, size.getBoxAt(pos.toBottomCenterPos())));
                var site = findSurface(world, target, point.combat(), selected.values(), bounds, residents, bedPositions, fits);
                if (site == null && required.contains(entry.getKey())) {
                    site = reserveSurface(world, center, point.combat(), selected.values(), bounds, residents, bedPositions, fits);
                    if (site == null) break;
                }
                if (site != null) selected.put(entry.getKey(), site);
            }
            if (selected.keySet().containsAll(required)) return selected;
        }
        return null;
    }

    private static BlockPos reserveSurface(ServerWorld world, BlockPos center, boolean combat, Collection<BlockPos> used,
                                            net.minecraft.util.math.BlockBox bounds, List<VillagerEntity> residents,
                                            List<BlockPos> beds, java.util.function.Predicate<BlockPos> fits) {
        for (int radius : combat ? new int[]{32, 48, 64} : new int[]{12, 24, 40}) {
            for (int octant = 0; octant < 8; octant++) {
                double angle = octant * Math.PI / 4;
                var cell = center.add((int) Math.round(radius * Math.cos(angle)), 0,
                        (int) Math.round(radius * Math.sin(angle)));
                var found = findSurface(world, cell, combat, used, bounds, residents, beds, fits, 3);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static BlockPos findSurface(ServerWorld world, BlockPos target, boolean combat, Collection<BlockPos> used,
                                        net.minecraft.util.math.BlockBox bounds, List<VillagerEntity> residents, List<BlockPos> bedPositions,
                                        java.util.function.Predicate<BlockPos> fits) {
        return findSurface(world, target, combat, used, bounds, residents, bedPositions, fits, 9);
    }

    private static BlockPos findSurface(ServerWorld world, BlockPos target, boolean combat, Collection<BlockPos> used,
                                        net.minecraft.util.math.BlockBox bounds, List<VillagerEntity> residents, List<BlockPos> bedPositions,
                                        java.util.function.Predicate<BlockPos> fits, int range) {
        int[] offsets = range == 3 ? new int[]{0, 3, -3} : new int[]{0, 3, -3, 6, -6, 9, -9};
        for (int dx : offsets) for (int dz : offsets) {
            var flat = target.add(dx, 0, dz);
            if (!world.isChunkLoaded(flat) || !world.getWorldBorder().contains(flat)) continue;
            var ground = new BlockPos(flat.getX(), world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                    flat.getX(), flat.getZ()) - 1, flat.getZ());
            if (used.stream().anyMatch(pos -> pos.isWithinDistance(ground, 3))
                    || world.isOutOfHeightLimit(ground.up(5)) || !world.isSkyVisible(ground.up())) continue;
            if (combat && (bounds != null && bounds.contains(ground)
                    || residents.stream().anyMatch(actor -> actor.squaredDistanceTo(ground.toCenterPos()) < 24 * 24)
                    || bedPositions.stream().anyMatch(bed -> bed.isWithinDistance(ground, 16)))) continue;
            var base = world.getBlockState(ground);
            boolean path = base.isOf(Blocks.DIRT_PATH) && !combat;
            if (!path && (!(base.isIn(BlockTags.DIRT) || base.isIn(BlockTags.SAND)
                    || base.isOf(Blocks.STONE) || base.isOf(Blocks.GRAVEL) || base.isOf(Blocks.SNOW_BLOCK))
                    || !base.isSideSolidFullSquare(world, ground, Direction.UP))) continue;
            var space = world.getBlockState(ground.up());
            if (!space.getFluidState().isEmpty() || !space.getCollisionShape(world, ground.up()).isEmpty()) continue;
            var position = combat ? ground.up() : ground;
            if (fits.test(position)) return position;
        }
        return null;
    }

    void retired(VillagerEntity actor) {
        for (var context : List.copyOf(actors.values().stream().distinct().toList())) {
            if (!context.roles().containsValue(actor.getUuid())) continue;
            context.retired().add(actor.getUuid());
            markDirty();
        }
    }

    private void replaceRetired(ServerWorld world, QuestDefinition quest, Context context) {
        if (context.retired().isEmpty()) return;
        var replacements = residents(world, context.center(), 36).stream()
                .filter(actor -> !actors.containsKey(new ActorKey(quest.id(), actor.getUuid())))
                .sorted(Comparator.comparingInt(actor -> assignments(actor.getUuid()))).iterator();
        for (var role : context.roles().entrySet()) {
            if (!context.retired().contains(role.getValue()) || !replacements.hasNext()) continue;
            actors.remove(new ActorKey(quest.id(), role.getValue()));
            context.retired().remove(role.getValue());
            var replacement = replacements.next().getUuid();
            role.setValue(replacement);
            actors.put(new ActorKey(quest.id(), replacement), context);
            markDirty();
        }
    }

    private void store(Context context) {
        contexts.put(context.id(), context);
        context.roles().values().forEach(actor -> actors.put(new ActorKey(context.quest(), actor), context));
        markDirty();
    }

    @Override public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        var rows = new NbtList();
        for (var context : contexts.values()) {
            var row = new NbtCompound();
            row.putUuid("Id", context.id());
            row.putString("Quest", context.quest());
            if (consequences.containsKey(context.id())) row.putString("Outcome", consequences.get(context.id()));
            row.putString("Dimension", context.dimension());
            row.putString("Fingerprint", context.fingerprint());
            row.putLong("Center", context.center().asLong());
            var roles = new NbtCompound();
            context.roles().forEach(roles::putUuid);
            row.put("Roles", roles);
            var points = new NbtCompound();
            context.points().forEach((id, pos) -> points.putLong(id, pos.asLong()));
            row.put("Points", points);
            var retired = new NbtCompound();
            context.retired().forEach(id -> retired.putBoolean(id.toString(), true));
            row.put("Retired", retired);
            rows.add(row);
        }
        nbt.put("Contexts", rows);
        return nbt;
    }

    private static QuestVillage read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        var state = new QuestVillage();
        var rows = nbt.getList("Contexts", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(rows.size(), MAX_CONTEXTS); i++) {
            var row = rows.getCompound(i);
            var roles = new LinkedHashMap<String, UUID>();
            var savedRoles = row.getCompound("Roles");
            savedRoles.getKeys().stream().filter(savedRoles::containsUuid).forEach(id -> roles.put(id, savedRoles.getUuid(id)));
            var points = new LinkedHashMap<String, BlockPos>();
            var savedPoints = row.getCompound("Points");
            savedPoints.getKeys().forEach(id -> points.put(id, BlockPos.fromLong(savedPoints.getLong(id))));
            var retired = new HashSet<UUID>();
            for (var id : roles.values()) if (row.getCompound("Retired").getBoolean(id.toString())) retired.add(id);
            if (row.containsUuid("Id")) {
                var id = row.getUuid("Id");
                state.store(new Context(id, row.getString("Quest"), row.getString("Dimension"),
                        BlockPos.fromLong(row.getLong("Center")), row.getString("Fingerprint"), roles, points, retired));
                if (!row.getString("Outcome").isEmpty()) state.consequences.put(id, row.getString("Outcome"));
            }
        }
        state.setDirty(false);
        return state;
    }
}
