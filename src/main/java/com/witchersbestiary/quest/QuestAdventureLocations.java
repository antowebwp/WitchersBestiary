package com.witchersbestiary.quest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.*;
import net.minecraft.registry.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.*;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.util.WorldSavePath;

final class QuestAdventureLocations {
    static final int ATTEMPTS = 24;
    private static final int MAX_TICKS = 900;
    private static final int BLOCKS_PER_TICK = 256;
    private static final UUID WORLD_OWNER = new UUID(0, 0);
    private static final ChunkTicketType<UUID> SURVEY = ChunkTicketType.create(
            "witchersbestiary:quest_location", Comparator.<UUID>naturalOrder(), MAX_TICKS + 20);


    record Location(String dimension, BlockPos origin, BlockRotation rotation, BlockPos min, BlockPos max,
                    Map<String, BlockPos> points, Map<BlockPos, BlockState> blocks, String resourceVersion,
                    List<Part> parts, String variant, Map<BlockPos, BlockState> plants) {
        Location withPlants(Map<BlockPos, BlockState> scheduled) {
            return new Location(dimension, origin, rotation, min, max, points, blocks, resourceVersion, parts, variant, scheduled);
        }

        Box box() { return Box.enclosing(min, max); }
    }
    record Part(String version, BlockPos min, BlockPos max) {
        boolean contains(BlockPos pos) {
            return pos.getX() >= min.getX() && pos.getX() <= max.getX()
                    && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                    && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
        }
    }

    record Scene(String fingerprint, boolean installed, Map<String, Location> locations) {
        Scene complete() { return new Scene(fingerprint, true, locations); }
    }
    private record Ticket(ServerWorld world, ChunkPos chunk) {}
    private record Approval(String fingerprint, String dimension, BlockPos origin, BlockRotation rotation) {}

    private final MinecraftServer server;
    private final QuestJournal journal;
    private final Map<String, Scene> scenes = new TreeMap<>();
    private final Map<String, Map<String, QuestStructure>> templates = new HashMap<>();
    private final Map<String, Map<String, Approval>> approvals = new HashMap<>();
    private final Map<String, String> diagnostics = new HashMap<>();
    private boolean writable = true;
    private final QuestPlacementCache cache = new QuestPlacementCache();
    private final LinkedList<Search> queue = new LinkedList<>();
    private final Map<String, String> profiles = new LinkedHashMap<>();
    private Search search;

    QuestAdventureLocations(MinecraftServer server, Collection<QuestDefinition> definitions) {
        this(server, definitions, new QuestJournal(server.getSavePath(WorldSavePath.ROOT)
                .resolve("witchersbestiary-quest-scenes"), 16L * 1024 * 1024));
    }

    QuestAdventureLocations(MinecraftServer server, Collection<QuestDefinition> definitions, QuestJournal journal) {
        this.server = server;
        this.journal = journal;
        try {
            for (var record : journal.read()) {
                require(record.key().player().equals(WORLD_OWNER) && !record.key().party(), "Invalid scene owner");
                var id = record.key().quest();
                require(!record.state().contains("InstallationId") || record.state().containsUuid("InstallationId")
                        && record.state().getUuid("InstallationId").equals(installationId(id)), "Invalid installation ID");
                scenes.put(id, read(record.state()));
            }
        } catch (IOException | RuntimeException ex) {
            writable = false;
            QuestServer.LOG.error("Quest location journal is unavailable", ex);
        }
        int cachedBlocks = 0;
        for (var quest : definitions) {
            if (quest.locations().isEmpty()) continue;
            try {
                var installed = scenes.get(quest.id());
                if (installed != null && installed.installed() && installed.fingerprint().equals(quest.fingerprint())) {
                    templates.put(quest.id(), Map.of());
                    continue;
                }
                var validated = new HashMap<String, QuestStructure>();
                for (var spec : quest.locations().values().stream().flatMap(site -> site.options().stream()).toList()) {
                    if (spec.existing() != null) {
                        if (spec.existing().dimension() != null) world(spec.existing().dimension());
                        continue;
                    }
                    for (var biome : spec.biomes())
                        require(server.getRegistryManager().get(RegistryKeys.BIOME).containsId(biome), "Unknown biome " + biome);
                    long templateStart = System.nanoTime();
                    var template = QuestStructure.load(server, spec);
                    if (Boolean.getBoolean("wb.placement.profile")) QuestServer.LOG.info("Placement template {}/{} {}us",
                            quest.id(), spec.id(), (System.nanoTime() - templateStart) / 1000);
                    template.validate(spec, QuestLocations.sites(quest.nodes().values()));
                    validated.put(spec.templateKey(), template);
                }
                int blocks = validated.values().stream().mapToInt(template -> template.blocks().size()).sum();
                require(blocks <= QuestStructure.MAX_BLOCKS && cachedBlocks + blocks <= 262144, "Template cache limit exceeded");
                cachedBlocks += blocks;
                templates.put(quest.id(), Map.copyOf(validated));
            } catch (IOException | RuntimeException ex) {
                fail(quest.id(), ex.getMessage());
            }
        }
    }

    Location installedLocation(QuestScene.Site site) {
        var scene = scenes.get(site.quest());
        if (!writable || scene == null || !scene.installed() || !templates.containsKey(site.quest())) return null;
        return scene.locations().get(site.location());
    }

    QuestScene.Site resolve(QuestScene.Site site) {
        var location = installedLocation(site);
        if (location == null || !location.points().containsKey(site.point())) return null;
        return new QuestScene.Site(location.dimension(), location.points().get(site.point()), site.block(), null);
    }

    boolean available(QuestDefinition quest) {
        if (quest.locations().isEmpty()) return true;
        var scene = scenes.get(quest.id());
        return writable && templates.containsKey(quest.id()) && (scene == null
                || scene.installed() && quest.fingerprint().equals(scene.fingerprint()));
    }

    boolean overlaps(String dimension, Box box) {
        return scenes.values().stream().flatMap(scene -> scene.locations().values().stream())
                .anyMatch(at -> dimension.equals(at.dimension()) && box.intersects(at.box()));
    }

    enum Status { AVAILABLE, PREPARING, READY, TEMPORARILY_UNAVAILABLE, BLOCKED_REQUIRES_OPERATOR }

    static boolean existingOnly(QuestDefinition quest) {
        return !quest.locations().isEmpty() && quest.locations().values().stream()
                .allMatch(spec -> spec.existing() != null && spec.variants().isEmpty());
    }

    String directorLayout(QuestDefinition quest, ServerWorld world, BlockPos giver) {
        return directorSites(quest, world, giver).entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> describe(entry.getKey(), entry.getValue())).collect(java.util.stream.Collectors.joining(" | "));
    }

    QuestPlacementRules.Size directorScale(QuestDefinition quest, ServerWorld world, BlockPos giver) {
        return directorSites(quest, world, giver).values().stream().filter(site -> !site.blocks().isEmpty())
                .map(site -> QuestPlacementRules.Size.classify(site.max().subtract(site.min()).add(1, 1, 1), site.blocks().size()))
                .max(Comparator.naturalOrder()).orElse(null);
    }

    private Map<String, Location> directorSites(QuestDefinition quest, ServerWorld world, BlockPos giver) {
        if (quest.locations().isEmpty()) return Map.of();
        var scene = scenes.get(quest.id());
        var candidate = cache.get(key(quest, world, giver), server.getTicks());
        return scene != null && scene.installed() ? scene.locations() : candidate != null ? candidate.plan() : Map.of();
    }

    private QuestPlacementCache.Key key(QuestDefinition quest, ServerWorld world, BlockPos giver) {
        return new QuestPlacementCache.Key(quest.id(), quest.fingerprint(), dimension(world), giver.toImmutable());
    }

    private BlockPos boundAnchor(QuestDefinition quest, QuestLocationSpec spec, ServerWorld world, BlockPos giver) {
        var nativeOrigin = QuestServer.nativeSiteOrigin(server, quest.id(), spec.id(), world, giver);
        return nativeOrigin == null ? giver : nativeOrigin;
    }

    Status status(QuestDefinition quest, ServerWorld world, BlockPos giver) {
        if (quest.locations().isEmpty()) return Status.AVAILABLE;
        if (!available(quest)) return Status.BLOCKED_REQUIRES_OPERATOR;
        var installed = scenes.get(quest.id());
        if (installed != null) {
            var first = quest.locations().values().iterator().next();
            var at = installed.locations().get(first.id());
            return first.existing() != null && first.existing().origin() != null || at.dimension().equals(dimension(world))
                    && at.origin().isWithinDistance(boundAnchor(quest, first, world, giver), 8) ? Status.READY : Status.BLOCKED_REQUIRES_OPERATOR;
        }
        if (existingOnly(quest)) return Status.READY;
        if (quest.locations().values().stream().anyMatch(spec -> spec.policy() == QuestLocationSpec.Policy.OPERATOR_APPROVED
                && !approvals.getOrDefault(quest.id(), Map.of()).containsKey(spec.id())))
            return Status.BLOCKED_REQUIRES_OPERATOR;
        var entry = cache.get(key(quest, world, giver), server.getTicks());
        if (entry != null) return entry.ready() ? Status.READY : Status.TEMPORARILY_UNAVAILABLE;
        return quest.placement().strategy() == QuestPlacementRules.Strategy.ON_ACCEPT ? Status.AVAILABLE : Status.PREPARING;
    }

    void prewarm(QuestDefinition quest, ServerWorld world, BlockPos giver, BooleanSupplier eligible) {
        prewarm(quest, world, giver, eligible, false);
    }

    boolean prewarm(QuestDefinition quest, ServerWorld world, BlockPos giver, BooleanSupplier eligible, boolean directed) {
        var state = status(quest, world, giver);
        if (quest.locations().isEmpty() || state != Status.PREPARING && !(directed && state == Status.AVAILABLE)
                || queue.size() >= 4) return false;
        if (search != null && search.quest.id().equals(quest.id())
                || queue.stream().anyMatch(job -> job.quest.id().equals(quest.id()))) return false;
        queue.addLast(new Search(quest, world, giver, eligible, null));
        return true;
    }

    void accept(QuestDefinition quest, ServerWorld world, BlockPos giver, BooleanSupplier stillEligible,
                java.util.function.Consumer<Boolean> complete) {
        var status = status(quest, world, giver);
        if (status != Status.AVAILABLE && status != Status.READY || !stillEligible.getAsBoolean()) {
            complete.accept(false);
            return;
        }
        var scene = scenes.get(quest.id());
        if (scene != null) {
            var first = quest.locations().values().iterator().next();
            var at = scene.locations().get(first.id());
            complete.accept(first.existing() != null && first.existing().origin() != null || at.dimension().equals(dimension(world))
                    && at.origin().isWithinDistance(boundAnchor(quest, first, world, giver), 8));
            return;
        }
        if (existingOnly(quest)) {
            complete.accept(bindExisting(quest, world, giver));
            return;
        }
        if (search != null && search.quest.id().equals(quest.id())
                || queue.stream().anyMatch(job -> job.quest.id().equals(quest.id()))) {
            complete.accept(false);
            return;
        }
        if (queue.size() >= 4) {
            var warm = queue.stream().filter(job -> job.complete == null).findFirst().orElse(null);
            if (warm == null) {
                complete.accept(false);
                return;
            }
            queue.remove(warm);
        }
        diagnostics.remove(quest.id());
        var waiting = new Search(quest, world, giver, stillEligible, complete);
        int index = 0;
        while (index < queue.size() && queue.get(index).complete != null) index++;
        queue.add(index, waiting);
    }

    boolean bindExisting(QuestDefinition quest, ServerWorld world, BlockPos giver) {
        if (!existingOnly(quest) || status(quest, world, giver) != Status.READY) return false;
        if (scenes.containsKey(quest.id())) return true;
        try {
            var plan = new LinkedHashMap<String, Location>();
            for (var spec : quest.locations().values()) {
                var existing = spec.existing();
                var target = existing.dimension() == null ? world : world(existing.dimension());
                var nativeOrigin = QuestServer.nativeSiteOrigin(server, quest.id(), spec.id(), target, giver);
                var origin = nativeOrigin != null ? nativeOrigin : existing.origin() == null ? giver : existing.origin();
                var at = layout(dimension(target), spec, origin, BlockRotation.values()[existing.rotation()], null);
                plan.put(spec.id(), check(quest, at, spec, plan));
            }
            // An existing site writes no world blocks. Only its verified anchors need a durable record.
            store(quest.id(), new Scene(quest.fingerprint(), true, Map.copyOf(plan)));
            diagnostics.remove(quest.id());
            return true;
        } catch (IOException | IllegalArgumentException error) {
            fail(quest.id(), error.getMessage());
            return false;
        }
    }

    void approve(QuestDefinition quest, String location, ServerWorld world, BlockPos origin, BlockRotation rotation) {
        require(quest != null && available(quest) && !scenes.containsKey(quest.id()), "Quest cannot be approved");
        var spec = quest.locations().get(location);
        require(spec != null && spec.policy() == QuestLocationSpec.Policy.OPERATOR_APPROVED, "Location does not require approval");
        var at = layout(dimension(world), spec, origin, rotation, templates.get(quest.id()).get(location));
        loaded(world, at);
        terrain(world, at, spec, quest.placement());
        protectSites(at, quest.placement().siteBuffer());
        approvals.computeIfAbsent(quest.id(), id -> new HashMap<>()).put(location,
                new Approval(quest.fingerprint(), at.dimension(), origin.toImmutable(), rotation));
    }

    void bindGiver(QuestDefinition quest, StoryNpcEntity guide) {
        var first = quest.locations().values().iterator().next();
        if (first.existing() != null && first.existing().origin() == null && guide.getWorld() instanceof ServerWorld world
                && QuestServer.nativeSiteOrigin(server, quest.id(), first.id(), world, guide.getBlockPos()) == null)
            guide.anchorAt(scenes.get(quest.id()).locations().get(first.id()).origin());
    }

    boolean hasScene(String quest) { return scenes.containsKey(quest); }

    void generated(ServerWorld world, ChunkPos pos) {
        if (search != null && search.held.contains(new Ticket(world, pos))) search.metrics.generated++;
    }

    void tick() {
        if (search != null && search.complete == null && !queue.isEmpty() && queue.getFirst().complete != null) {
            diagnostics.put(search.quest.id(), "Preparation interrupted");
            finish(search, false);
        }
        if (search == null && !queue.isEmpty()) search = queue.removeFirst();
        var job = search;
        if (job == null) return;
        long started = System.nanoTime();
        long cpu = job.metrics.cpuNow();
        boolean done;
        boolean success = true;
        try {
            require(job.eligible.getAsBoolean(), "Preparation interrupted");
            require(server.getTicks() - job.enqueued < MAX_TICKS && ++job.ticks <= MAX_TICKS, "Placement timed out");
            if (job.ticks == 1) job.loadCache();
            done = job.step();
        } catch (IOException | RuntimeException ex) {
            if (job.cached && !scenes.containsKey(job.quest.id())) {
                job.resetCache();
                job.metrics.sample(started, cpu);
                return;
            }
            fail(job.quest.id(), ex.getMessage());
            done = true;
            success = false;
        }
        job.metrics.sample(started, cpu);
        if (done) finish(job, success);
    }

    private void finish(Search job, boolean success) {
        var report = job.metrics.report(server);
        profiles.put(job.quest.id(), report);
        if (profiles.size() > 64) profiles.remove(profiles.keySet().iterator().next());
        if (Boolean.getBoolean("wb.placement.profile")) QuestServer.LOG.info("Placement {} warmOnly={} ok={}: {}",
                job.quest.id(), job.complete == null, success, report);
        job.release();
        search = null;
        if (job.complete == null && success) cache.put(job.key, job.chosen, null, server.getTicks());
        else if (!success && !scenes.containsKey(job.quest.id())
                && !"Preparation interrupted".equals(diagnostics.get(job.quest.id())))
            cache.put(job.key, Map.of(), diagnostics.get(job.quest.id()), server.getTicks());
        else cache.remove(job.key);
        if (job.complete != null) job.complete.accept(success);
    }

    private final class Search {
        final UUID id = UUID.randomUUID();
        final PlacementMetrics metrics = new PlacementMetrics();
        final QuestDefinition quest;
        final ServerWorld world;
        final BlockPos giver;
        final BooleanSupplier eligible;
        final java.util.function.Consumer<Boolean> complete;
        final List<QuestLocationSpec> specs;
        final QuestPlacementCache.Key key;
        final int enqueued = server.getTicks();
        final Map<String, Location> chosen = new LinkedHashMap<>();
        final Set<Ticket> held = new HashSet<>();
        List<QuestPlacementPlanner.Candidate> candidates = List.of();
        QuestPlacementPlanner.Survey survey;
        CompletableFuture<OptionalChunk<Chunk>> pending;
        Iterator<Ticket> reload;
        boolean cached;
        int index, option, attempts, ticks, detailed;
        String lastFailure = "";
        Placement placement;

        Search(QuestDefinition quest, ServerWorld world, BlockPos giver, BooleanSupplier eligible,
               java.util.function.Consumer<Boolean> complete) {
            this.quest = quest;
            this.world = world;
            this.giver = giver.toImmutable();
            this.eligible = eligible;
            this.complete = complete;
            specs = List.copyOf(quest.locations().values());
            key = key(quest, world, giver);
        }

        void loadCache() {
            if (complete == null) return;
            var entry = cache.get(key, server.getTicks());
            if (entry == null || !entry.ready()) return;
            cached = true;
            metrics.cacheHits++;
            chosen.putAll(entry.plan());
            // prepare() validates existing locations as well as generated structures.
            reload = chosen.values().stream()
                    .flatMap(at -> chunks(at).stream().map(pos -> new Ticket(world(at.dimension()), pos)))
                    .distinct().toList().iterator();
            index = specs.size();
        }

        void resetCache() {
            release();
            pending = null;
            reload = null;
            cached = false;
            cache.remove(key);
            chosen.clear();
            index = 0;
        }

        void release() {
            held.forEach(ticket -> ticket.world().getChunkManager().removeTicket(SURVEY, ticket.chunk(), 0, id));
            held.clear();
        }

        boolean step() throws IOException {
            if (index == specs.size()) {
                if (complete == null) return true;
                if (reload != null && !restoreTickets()) return false;
                if (placement == null) {
                    placement = prepare(quest, chosen);
                    return false;
                }
                boolean busy = server.getAverageTickTime() >= 45;
                // Allow at least one write even under load; the hard operation cap remains unchanged.
                return placement.step(busy ? 64 : BLOCKS_PER_TICK, busy ? 1_000_000 : 3_000_000);
            }
            var options = specs.get(index).options();
            require(option < options.size(), "No suitable site for " + specs.get(index).id() + ". " + lastFailure);
            var spec = options.get(option);
            var template = templates.get(quest.id()).get(spec.templateKey());
            if (spec.existing() != null || spec.policy() == QuestLocationSpec.Policy.OPERATOR_APPROVED) {
                try {
                    var at = fixed(spec, template);
                    if (!at.blocks().isEmpty()) {
                        var target = world(at.dimension());
                        for (var chunk : chunks(at)) hold(new Ticket(target, chunk));
                    }
                    advance(spec, at);
                } catch (IllegalArgumentException error) {
                    lastFailure = error.getMessage();
                    metrics.reject(lastFailure);
                    option++;
                }
                return false;
            }
            var from = chosen.get(spec.from());
            var target = world(from.dimension());
            if (candidates.isEmpty() && attempts == 0) {
                int configured = quest.placement().maxCandidates();
                int budget = Math.max(1, configured / (int) options.stream().filter(site -> site.existing() == null).count());
                candidates = QuestPlacementPlanner.candidates(target, from.origin(), spec, template, quest.placement(), budget);
            }
            if (attempts >= candidates.size()) {
                nextOption();
                return false;
            }
            survey(target, from, spec, template);
            return false;
        }

        private boolean restoreTickets() {
            if (pending != null) {
                if (!pending.isDone()) return false;
                require(pending.join().isPresent(), "Cached candidate chunk unavailable");
                pending = null;
            }
            if (reload.hasNext()) {
                request(reload.next());
                return false;
            }
            reload = null;
            return true;
        }

        private void hold(Ticket ticket) {
            if (!held.contains(ticket)) {
                require(held.size() < QuestStructure.MAX_CHUNKS, "Installation chunk limit exceeded");
                held.add(ticket);
                ticket.world().getChunkManager().addTicket(SURVEY, ticket.chunk(), 0, id);
            }
        }

        private void request(Ticket ticket) {
            hold(ticket);
            var manager = ticket.world().getChunkManager();
            if (manager.getWorldChunk(ticket.chunk().x, ticket.chunk().z) != null) return;
            metrics.requests++;
            metrics.coldRequests++;
            pending = ((com.witchersbestiary.combat.mixin.QuestChunkFuture) manager)
                    .wbquest$request(ticket.chunk().x, ticket.chunk().z, ChunkStatus.FULL, true);
        }

        private Location fixed(QuestLocationSpec spec, QuestStructure template) {
            Location at;
            if (spec.existing() != null) {
                var existing = spec.existing();
                var target = existing.dimension() == null ? world : world(existing.dimension());
                var nativeOrigin = QuestServer.nativeSiteOrigin(server, quest.id(), spec.id(), target, giver);
                var origin = nativeOrigin != null ? nativeOrigin : existing.origin() == null ? giver : existing.origin();
                at = layout(dimension(target), spec, origin, BlockRotation.values()[existing.rotation()], null);
            } else {
                var approval = approvals.getOrDefault(quest.id(), Map.of()).get(spec.id());
                require(approval != null && quest.fingerprint().equals(approval.fingerprint()),
                        "Ask an operator to approve " + spec.id());
                at = layout(approval.dimension(), spec, approval.origin(), approval.rotation(), template);
            }
            return check(quest, at, spec, chosen);
        }

        private void survey(ServerWorld target, Location from, QuestLocationSpec spec, QuestStructure template) {
            var candidate = candidates.get(attempts);
            var ticket = new Ticket(target, candidate.chunk());
            try {
                if (survey == null) {
                    if (pending == null) {
                        request(ticket);
                        if (pending != null) return;
                    } else {
                        if (!pending.isDone()) return;
                        require(pending.join().isPresent(), "Candidate chunk unavailable");
                        pending = null;
                    }
                    var chunk = target.getChunkManager().getWorldChunk(ticket.chunk().x, ticket.chunk().z);
                    require(chunk != null, "Candidate chunk is not ready");
                    metrics.candidates++;
                    if (!chunk.getStructureReferences().isEmpty() || chunk.getStructureStarts().values().stream()
                            .anyMatch(net.minecraft.structure.StructureStart::hasChildren))
                        throw QuestJson.invalid("Candidate chunk has world structure references");
                    survey = new QuestPlacementPlanner.Survey(candidate, template, chunk);
                }
                long end = System.nanoTime() + (server.getAverageTickTime() >= 45 ? 350_000 : 850_000);
                for (int offsets = 0; offsets < 64 && !survey.done(); offsets++) {
                    var point = survey.next(metrics);
                    if (point != null && QuestPlacementPlanner.inBand(from.origin(), point.origin(), spec.minDistance(), spec.maxDistance())
                            && (spec.biomes().isEmpty() || target.getBiome(point.origin()).getKey().stream()
                            .anyMatch(key -> spec.biomes().contains(key.getValue())))) {
                        var at = layout(from.dimension(), spec, point.origin(), point.rotation(), template);
                        try {
                            advance(spec, check(quest, at, spec, chosen));
                            return;
                        } catch (IllegalArgumentException error) {
                            lastFailure = error.getMessage();
                            metrics.reject(lastFailure);
                            if (++detailed >= 16) break;
                        }
                    }
                    if (System.nanoTime() >= end) return;
                }
                if (!survey.done() && detailed < 16) return;
            } catch (IllegalArgumentException error) {
                lastFailure = error.getMessage();
                metrics.reject(lastFailure);
            }
            if (chosen.values().stream().noneMatch(at -> at.dimension().equals(dimension(target))
                    && chunks(at).contains(ticket.chunk()))) {
                target.getChunkManager().removeTicket(SURVEY, ticket.chunk(), 0, id);
                held.remove(ticket);
            }
            pending = null;
            survey = null;
            detailed = 0;
            attempts++;
        }

        void nextOption() {
            option++;
            attempts = 0;
            candidates = List.of();
        }

        void advance(QuestLocationSpec spec, Location at) {
            chosen.put(spec.id(), at);
            index++;
            option = 0;
            attempts = 0;
            detailed = 0;
            survey = null;
            candidates = List.of();
        }
    }

    static Location layout(String dimension, QuestLocationSpec spec, BlockPos origin, BlockRotation rotation, QuestStructure template) {
        var points = new TreeMap<String, BlockPos>();
        spec.points().forEach((id, offset) -> points.put(id, origin.add(offset.rotate(rotation))));
        var blocks = new LinkedHashMap<BlockPos, BlockState>();
        BlockPos min = origin;
        BlockPos max = origin;
        if (template != null) {
            var far = origin.add(new BlockPos(template.size().getX() - 1, template.size().getY() - 1,
                    template.size().getZ() - 1).rotate(rotation));
            min = min(origin, far);
            max = max(origin, far);
            template.blocks().forEach((offset, state) -> blocks.put(origin.add(offset.rotate(rotation)), state.rotate(rotation)));
        } else {
            for (var pos : points.values()) {
                min = min(min, pos.down());
                max = max(max, pos.up());
            }
        }
        var parts = template == null ? List.<Part>of() : template.parts().stream().map(part -> {
            var a = origin.add(part.offset().rotate(rotation));
            var size = part.size();
            var b = origin.add(part.offset().add(size.getX() - 1, size.getY() - 1, size.getZ() - 1).rotate(rotation));
            return new Part(part.version(), min(a, b), max(a, b));
        }).toList();
        return new Location(dimension, origin, rotation, min, max, Map.copyOf(points), Collections.unmodifiableMap(blocks),
                template == null ? "" : template.resourceVersion(), parts, spec.variant(), Map.of());
    }

    private static BlockPos min(BlockPos a, BlockPos b) {
        return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
    }

    private static BlockPos max(BlockPos a, BlockPos b) {
        return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    void install(QuestDefinition quest, Map<String, Location> plan) throws IOException {
        require(plan.values().stream().mapToInt(at -> at.blocks().size()).sum() <= BLOCKS_PER_TICK,
                "Use the ticked installation for larger plans");
        prepare(quest, plan).step();
    }

    Placement prepare(QuestDefinition quest, Map<String, Location> plan) throws IOException {
        require(plan.values().stream().mapToInt(at -> at.blocks().size()).sum() <= QuestStructure.MAX_BLOCKS,
                "Scene exceeds block budget");
        require(!scenes.containsKey(quest.id()), "Scene already reserved");
        require(plan.keySet().equals(quest.locations().keySet()), "Incomplete location plan");
        var checked = new LinkedHashMap<String, Location>();
        for (var spec : quest.locations().values()) {
            var at = plan.get(spec.id());
            checked.put(spec.id(), check(quest, at, spec.option(at.variant()), checked));
        }
        var scene = new Scene(quest.fingerprint(), false, Map.copyOf(checked));
        store(quest.id(), scene);
        return new Placement(quest.id(), scene);
    }

    final class Placement {
        private record Write(ServerWorld world, BlockPos pos, BlockState state, BlockState original) {}
        private final String quest;
        private final Scene scene;
        private final Iterator<Write> pending;
        private int placed;
        private Iterator<Ticket> saving;
        private final List<CompletableFuture<Void>> writes = new ArrayList<>();
        private final Set<net.minecraft.world.storage.StorageIoWorker> workers = new LinkedHashSet<>();
        private CompletableFuture<Void> flush;
        private long flushStart;

        Placement(String quest, Scene scene) {
            this.quest = quest;
            this.scene = scene;
            pending = scene.locations().values().stream().flatMap(at -> {
                var world = world(at.dimension());
                var structural = at.blocks().entrySet().stream().sorted(Map.Entry.comparingByKey())
                        .map(block -> new Write(world, block.getKey(), block.getValue(), at.plants().get(block.getKey())));
                var clearing = at.plants().entrySet().stream().filter(plant -> !at.blocks().containsKey(plant.getKey()))
                        .map(plant -> new Write(world, plant.getKey(), Blocks.AIR.getDefaultState(), plant.getValue()));
                return java.util.stream.Stream.concat(structural, clearing);
            }).iterator();
        }

        boolean step() throws IOException {
            if (!writeBatch(BLOCKS_PER_TICK, Long.MAX_VALUE)) return false;
            confirm(quest, scene);
            approvals.remove(quest);
            return true;
        }

        boolean step(int budget, long nanos) throws IOException {
            if (saving == null) {
                if (!writeBatch(budget, nanos)) return false;
                verifyScene(scene);
                flushStart = System.nanoTime();
                saving = scene.locations().values().stream().filter(at -> !at.blocks().isEmpty())
                        .flatMap(at -> chunks(at).stream().map(pos -> new Ticket(world(at.dimension()), pos)))
                        .distinct().toList().iterator();
                return false;
            }
            if (saving.hasNext()) {
                var ticket = saving.next();
                var manager = ticket.world().getChunkManager();
                var chunk = manager.getWorldChunk(ticket.chunk().x, ticket.chunk().z);
                require(chunk != null, "Installation chunk unloaded before saving");
                var storage = manager.chunkLoadingManager;
                // Take a snapshot on the server thread. The existing Vanilla region worker owns disk I/O.
                var payload = net.minecraft.world.ChunkSerializer.serialize(ticket.world(), chunk).copy();
                writes.add(storage.setNbt(ticket.chunk(), payload));
                workers.add((net.minecraft.world.storage.StorageIoWorker) storage.getWorker());
                return false;
            }
            if (flush == null) {
                if (writes.stream().anyMatch(write -> !write.isDone())) return false;
                writes.forEach(CompletableFuture::join);
                flush = CompletableFuture.allOf(workers.stream().map(worker -> worker.completeAll(true))
                        .toArray(CompletableFuture[]::new));
                return false;
            }
            if (!flush.isDone()) return false;
            flush.join();
            if (search != null) search.metrics.flush += System.nanoTime() - flushStart;
            verifyScene(scene);
            completeScene(quest, scene);
            approvals.remove(quest);
            return true;
        }

        private boolean writeBatch(int budget, long nanos) {
            long started = System.nanoTime();
            for (int i = 0; i < budget && pending.hasNext() && (i == 0 || System.nanoTime() - started < nanos); i++) {
                var block = pending.next();
                var pos = block.pos();
                if (block.world().getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) == null
                        || !block.world().getWorldBorder().contains(pos))
                    throw QuestJson.invalid("Footprint unavailable during placement at " + pos.toShortString());
                var actual = block.world().getBlockState(pos);
                if (block.original() == null ? !actual.isAir() : !actual.equals(block.original()))
                    throw QuestJson.invalid("Footprint changed during placement at " + pos.toShortString());
                require(block.world().setBlockState(pos, block.state(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE),
                        "Placement interrupted at " + pos.toShortString());
                placed++;
            }
            if (search != null) search.metrics.writes += System.nanoTime() - started;
            return !pending.hasNext();
        }
    }

    private Set<ServerWorld> verifyScene(Scene scene) {
        var changed = new HashSet<ServerWorld>();
        for (var at : scene.locations().values()) {
            var world = world(at.dimension());
            loaded(world, at);
            if (at.blocks().isEmpty()) continue;
            require(matches(world, at) == at.blocks().size(), "Scene is incomplete or modified; review saved bounds and block counts");
            require(at.plants().keySet().stream().allMatch(pos -> at.blocks().containsKey(pos) || world.getBlockState(pos).isAir()),
                    "Scheduled plant clearing is incomplete or modified");
            changed.add(world);
        }
        return changed;
    }

    private void confirm(String id, Scene scene) throws IOException {
        for (var world : verifyScene(scene)) world.getChunkManager().save(true);
        completeScene(id, scene);
    }

    private void completeScene(String id, Scene scene) throws IOException {
        store(id, scene.complete());
        diagnostics.remove(id);
    }

    Location check(QuestDefinition quest, Location at, QuestLocationSpec spec, Map<String, Location> chosen) {
        var world = world(at.dimension());
        loaded(world, at);
        require(!overlaps(at.dimension(), at.box())
                && !QuestLocations.get(server).overlaps(at.dimension(), at.box()), "Overlaps a reserved quest location");
        for (var other : chosen.values())
            require(!at.dimension().equals(other.dimension()) || !at.box().intersects(other.box()), "Locations overlap");

        if (spec.existing() == null) {
            var parent = chosen.get(spec.from());
            require(parent != null && at.dimension().equals(parent.dimension()), "Generated location requires its parent dimension");
            double distance = Math.hypot(at.origin().getX() - parent.origin().getX(),
                    at.origin().getZ() - parent.origin().getZ());
            require(distance >= spec.minDistance() && distance <= spec.maxDistance(), "Location outside distance range");
            protectSites(at, quest.placement().siteBuffer());
            long started = System.nanoTime();
            try { at = terrain(world, at, spec, quest.placement()); }
            finally { if (search != null) search.metrics.validation += System.nanoTime() - started; }
        }
        for (var site : QuestLocations.sites(quest.nodes().values())) {
            if (!spec.id().equals(site.location())) continue;
            var pos = at.points().get(site.point());
            if (site.block() != null) {
                var actual = Registries.BLOCK.getId(plannedState(world, at, pos).getBlock());
                require(actual.toString().equals(site.block()), "Wrong block at " + spec.id() + "/" + site.point()
                        + " (" + pos.toShortString() + "): expected " + site.block() + ", found " + actual);
            } else {
                require(pos.getY() < at.max().getY() && plannedState(world, at, pos).isAir()
                        && plannedState(world, at, pos.up()).isAir()
                        && plannedState(world, at, pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP),
                        "No standing room at " + spec.id() + "/" + site.point());
            }
        }
        return at;
    }

    private Location terrain(ServerWorld world, Location at, QuestLocationSpec spec, QuestPlacementRules rules) {
        require(chunks(at).size() <= QuestStructure.MAX_CHUNKS, "Installation chunk limit exceeded");
        var metrics = search == null ? null : search.metrics;
        QuestWorldProtection.check(world, at, rules, metrics);
        return at.withPlants(QuestTerrainAnalyzer.check(world, at, spec, rules, metrics));
    }

    private void protectSites(Location at, int buffer) {
        require(scenes.values().stream().flatMap(scene -> scene.locations().values().stream())
                .noneMatch(site -> site.dimension().equals(at.dimension())
                        && QuestWorldProtection.horizontalOverlap(site.box(), at.box(), buffer))
                && !QuestLocations.get(server).overlapsHorizontal(at.dimension(), at.box(), buffer),
                "Quest site protection buffer");
    }

    private static List<ChunkPos> chunks(Location at) {
        return ChunkPos.stream(new ChunkPos(at.min()), new ChunkPos(at.max())).toList();
    }

    private static BlockState plannedState(ServerWorld world, Location at, BlockPos pos) {
        var planned = at.blocks().get(pos);
        return planned != null ? planned : at.plants().containsKey(pos) ? Blocks.AIR.getDefaultState() : world.getBlockState(pos);
    }

    private static void loaded(ServerWorld world, Location at) {
        require(world.getWorldBorder().contains(at.min()) && world.getWorldBorder().contains(at.max())
                && !world.isOutOfHeightLimit(at.min()) && !world.isOutOfHeightLimit(at.max()), "Location is outside world bounds");
        for (int x = at.min().getX() >> 4; x <= at.max().getX() >> 4; x++) {
            for (int z = at.min().getZ() >> 4; z <= at.max().getZ() >> 4; z++)
                require(world.getChunkManager().getWorldChunk(x, z) != null, "Location chunks are not ready");
        }
    }

    private ServerWorld world(String dimension) {
        var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, Identifier.of(dimension)));
        require(world != null, "Unavailable dimension " + dimension);
        return world;
    }

    static String dimension(World world) { return world.getRegistryKey().getValue().toString(); }

    private static void require(boolean ok, String diagnostic) {
        if (!ok) throw QuestJson.invalid(diagnostic);
    }

    private void fail(String quest, String diagnostic) {
        diagnostics.put(quest, diagnostic);
        QuestServer.LOG.warn("Quest locations [{}]: {}", quest, diagnostic);
    }

    Set<String> registered() { return Collections.unmodifiableSet(scenes.keySet()); }

    List<String> inspect(String id) {
        var lines = new ArrayList<String>();
        if (!writable) lines.add("Journal unavailable");
        var scene = scenes.get(id);
        if (scene != null) {
            lines.add(id + " " + (scene.installed() ? "INSTALLED" : "PREPARED (needs verification)") + " " + installationId(id) + " " + scene.fingerprint());
            scene.locations().forEach((key, at) -> lines.add(describe(key, at)));
        }
        approvals.getOrDefault(id, Map.of()).forEach((key, approval) ->
                lines.add(key + " APPROVED " + approval.dimension() + " " + approval.origin().toShortString()));
        if (search != null && search.quest.id().equals(id)) {
            if (search.placement != null) lines.add(id + " INSTALLING " + search.placement.placed + " blocks");
            else lines.add(id + " SURVEYING " + search.specs.get(Math.min(search.index, search.specs.size() - 1)).id()
                    + " variant index=" + search.option + " candidate=" + (search.attempts + 1)
                    + " budget=" + search.quest.placement().maxCandidates()
                    + (search.attempts < search.candidates.size() ? " chunk=" + search.candidates.get(search.attempts).chunk() : ""));
            search.chosen.forEach((key, at) -> lines.add(describe(key, at)));
        }
        lines.addAll(cache.inspect(id, server.getTicks()));
        if (queue.stream().anyMatch(job -> job.quest.id().equals(id))) lines.add("QUEUED (" + queue.size() + "/4)");
        if (profiles.containsKey(id)) lines.add(profiles.get(id));
        if (diagnostics.containsKey(id)) lines.add(diagnostics.get(id));
        return lines;
    }

    private static String describe(String id, Location at) {
        return id + (at.blocks().isEmpty() ? "" : " " + QuestPlacementRules.Size.classify(
                at.max().subtract(at.min()).add(1, 1, 1), at.blocks().size()))
                + " " + at.dimension() + " " + at.origin().toShortString() + " " + at.rotation()
                + " [" + at.min().toShortString() + " to " + at.max().toShortString() + "] points " + at.points()
                + (at.variant().isEmpty() ? "" : " variant " + at.variant())
                + (at.resourceVersion().isEmpty() ? "" : " resource " + at.resourceVersion());
    }

    List<String> verify(String id, boolean reconcile, QuestDefinition quest) throws IOException {
        var scene = scenes.get(id);
        require(writable && scene != null, "No readable scene reservation for " + id);
        var lines = new ArrayList<String>();
        for (var entry : scene.locations().entrySet()) {
            var at = entry.getValue();
            var world = world(at.dimension());
            loaded(world, at);
            lines.add(entry.getKey() + " " + matches(world, at) + "/" + at.blocks().size() + " expected blocks");
            for (var part : at.parts()) {
                var expected = at.blocks().entrySet().stream().filter(block -> part.contains(block.getKey())).toList();
                long present = expected.stream().filter(block -> world.getBlockState(block.getKey()).equals(block.getValue())).count();
                lines.add("  " + part.version() + " at " + part.min().toShortString() + ": " + present + "/" + expected.size());
            }
        }
        if (reconcile) {
            require(!scene.installed() && quest != null && quest.fingerprint().equals(scene.fingerprint())
                    && templates.containsKey(id), "Scene is already installed or its definition is unavailable");
            confirm(id, scene);
        }
        return lines;
    }

    static long matches(ServerWorld world, Location at) {
        return at.blocks().entrySet().stream().filter(entry -> world.getBlockState(entry.getKey()).equals(entry.getValue())).count();
    }

    private static UUID installationId(String id) {
        return UUID.nameUUIDFromBytes(("wb.quest.scene/" + id).getBytes(StandardCharsets.UTF_8));
    }

    private void store(String id, Scene scene) throws IOException {
        long started = System.nanoTime();
        var encoded = encode(scene);
        encoded.putUuid("InstallationId", installationId(id));
        journal.write(new QuestLedger.Key(WORLD_OWNER, id), encoded);
        scenes.put(id, scene);
        if (search != null) search.metrics.journal += System.nanoTime() - started;
    }

    static NbtCompound encode(Scene scene) {
        var result = new NbtCompound();
        result.putString("Fingerprint", scene.fingerprint());
        result.putBoolean("Installed", scene.installed());
        var locations = new NbtCompound();
        scene.locations().forEach((id, at) -> {
            var row = new NbtCompound();
            row.putString("Dimension", at.dimension());
            row.putLong("Origin", at.origin().asLong());
            row.putString("Rotation", at.rotation().name());
            row.putLong("Min", at.min().asLong());
            row.putLong("Max", at.max().asLong());
            if (!at.resourceVersion().isEmpty()) row.putString("ResourceVersion", at.resourceVersion());
            if (!at.variant().isEmpty()) row.putString("Variant", at.variant());
            var plants = new NbtList();
            at.plants().forEach((pos, state) -> {
                var plant = new NbtCompound();
                plant.putLong("Pos", pos.asLong());
                plant.put("State", NbtHelper.fromBlockState(state));
                plants.add(plant);
            });
            if (!plants.isEmpty()) row.put("Plants", plants);
            var points = new NbtCompound();
            at.points().forEach((point, pos) -> points.putLong(point, pos.asLong()));
            row.put("Points", points);
            var blocks = new NbtList();
            at.blocks().forEach((pos, state) -> {
                var block = new NbtCompound();
                block.putLong("Pos", pos.asLong());
                block.put("State", NbtHelper.fromBlockState(state));
                blocks.add(block);
            });
            row.put("Blocks", blocks);
            var parts = new NbtList();
            for (var part : at.parts()) {
                var data = new NbtCompound();
                data.putString("Version", part.version());
                data.putLong("Min", part.min().asLong());
                data.putLong("Max", part.max().asLong());
                parts.add(data);
            }
            if (!parts.isEmpty()) row.put("Parts", parts);
            locations.put(id, row);
        });
        result.put("Locations", locations);
        return result;
    }

    private Scene read(NbtCompound row) {
        return decode(row, server.getRegistryManager());
    }

    static Scene decode(NbtCompound row, RegistryWrapper.WrapperLookup registries) {
        var locations = new TreeMap<String, Location>();
        var saved = row.getCompound("Locations");
        require(row.getString("Fingerprint").matches("[a-f0-9]{64}") && !saved.isEmpty(), "Invalid saved scene");
        for (String id : saved.getKeys()) {
            var at = saved.getCompound(id);
            var points = new TreeMap<String, BlockPos>();
            var named = at.getCompound("Points");
            for (var point : named.getKeys()) points.put(point, BlockPos.fromLong(named.getLong(point)));
            var blocks = new LinkedHashMap<BlockPos, BlockState>();
            for (var element : at.getList("Blocks", NbtElement.COMPOUND_TYPE)) {
                var block = (NbtCompound) element;
                blocks.put(BlockPos.fromLong(block.getLong("Pos")),
                        NbtHelper.toBlockState(registries.getWrapperOrThrow(RegistryKeys.BLOCK), block.getCompound("State")));
            }
            require(!points.isEmpty() && Identifier.tryParse(at.getString("Dimension")) != null, "Invalid saved location");
            var parts = new ArrayList<Part>();
            for (var element : at.getList("Parts", NbtElement.COMPOUND_TYPE)) {
                var part = (NbtCompound) element;
                parts.add(new Part(part.getString("Version"), BlockPos.fromLong(part.getLong("Min")),
                        BlockPos.fromLong(part.getLong("Max"))));
            }
            var plants = new LinkedHashMap<BlockPos, BlockState>();
            for (var element : at.getList("Plants", NbtElement.COMPOUND_TYPE)) {
                var plant = (NbtCompound) element;
                plants.put(BlockPos.fromLong(plant.getLong("Pos")),
                        NbtHelper.toBlockState(registries.getWrapperOrThrow(RegistryKeys.BLOCK), plant.getCompound("State")));
            }
            locations.put(id, new Location(at.getString("Dimension"), BlockPos.fromLong(at.getLong("Origin")),
                    BlockRotation.valueOf(at.getString("Rotation")), BlockPos.fromLong(at.getLong("Min")),
                    BlockPos.fromLong(at.getLong("Max")), Map.copyOf(points), Collections.unmodifiableMap(blocks), at.getString("ResourceVersion"), List.copyOf(parts), at.getString("Variant"), Map.copyOf(plants)));
        }
        return new Scene(row.getString("Fingerprint"), row.getBoolean("Installed"), Map.copyOf(locations));
    }
}
