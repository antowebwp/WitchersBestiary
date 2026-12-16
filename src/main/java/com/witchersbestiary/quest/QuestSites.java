package com.witchersbestiary.quest;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;

import static com.witchersbestiary.quest.QuestSiteSpec.check;
import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

final class QuestSites {
    private static final String FOLDER = "witcher_quest_site";
    private static final int PER_TICK = 256;
    private static final int QUEUE_LIMIT = 128;
    private static final String CONFIG_NAME = "witchersbestiary-quest-sites.properties";
    private static final java.util.List<BlockPos> OFFSETS = java.util.List.of(new BlockPos(1, 0, 1),
            new BlockPos(5, 0, 1), new BlockPos(1, 0, 7), new BlockPos(5, 0, 7));
    private static final java.util.List<BlockPos> AUTOMATIC_FALLBACK = java.util.List.of(new BlockPos(1, 0, 1));
    private static final java.util.List<BlockPos> AUTOMATIC_OFFSETS = java.util.List.of(
            new BlockPos(1, 0, 1), new BlockPos(5, 0, 1), new BlockPos(9, 0, 1),
            new BlockPos(1, 0, 7), new BlockPos(5, 0, 7), new BlockPos(9, 0, 7),
            new BlockPos(1, 0, 12), new BlockPos(5, 0, 12), new BlockPos(9, 0, 12));
    private static final int GENERATION_RETRY_DELAY = 100;
    private static final int GENERATION_RETRIES = 2;
    private static final ChunkTicketType<UUID> TICKET = ChunkTicketType.create("witcher_quest_site",
            java.util.Comparator.<UUID>naturalOrder(), 1200);
    private static final PersistentState.Type<Journal> TYPE = new PersistentState.Type<>(Journal::new, Journal::read, null);

    private static final class Journal extends PersistentState {
        NbtCompound installed = new NbtCompound();
        NbtCompound pending = new NbtCompound();
        static Journal read(NbtCompound data, RegistryWrapper.WrapperLookup registries) {
            var journal = new Journal();
            journal.installed = data.getCompound("Installed");
            journal.pending = data.getCompound("Pending");
            return journal;
        }
        @Override public NbtCompound writeNbt(NbtCompound data, RegistryWrapper.WrapperLookup registries) {
            data.put("Installed", installed.copy());
            // Published pending entries are immutable. Transitions replace the whole compound.
            data.put("Pending", pending);
            return data;
        }
    }

    private record Preview(QuestSitePlacement.Plan plan, UUID token, int deadline) {}
    private record Snapshot(BlockPos pos, BlockState before, BlockState after) {}
    private final MinecraftServer server;
    private final ServerWorld world;
    private final Journal journal;
    private final Map<Identifier, QuestSiteSpec> specs = new LinkedHashMap<>();
    private final Map<String, Preview> previews = new HashMap<>();
    private final LinkedHashSet<Long> fresh = new LinkedHashSet<>();
    private record Survey(int nextProbe, int generationRetries) {}

    private final LinkedHashMap<Long, Survey> surveyed = new LinkedHashMap<>();
    private final LinkedHashMap<Long, Integer> deferred = new LinkedHashMap<>();
    private final LinkedHashSet<Long> queue = new LinkedHashSet<>();
    private final Properties settings = new Properties();
    private final java.nio.file.Path config;
    private final java.nio.file.Path journalFile;
    private final int searchRadius;
    private final int searchCandidates;
    private final int spacing;
    private final java.util.Set<String> checkedActors = new java.util.HashSet<>();
    private Search search;
    private Search natural;
    private int playerCursor;
    private int scanCursor;
    private long checked, analysisNanos, maxTickNanos, installNanos, recoveryChunkRequests;
    private final Map<String, Long> rejections = new LinkedHashMap<>();
    private String lastRejection = "none";
    private String lastState = "Idle";
    private final boolean discovery;
    private boolean existingChunks;
    private boolean discoveryComplete;
    private final QuestSiteProfile profile = new QuestSiteProfile();
    private Job job;
    private int recoveryAfter;

    QuestSites(MinecraftServer server, Map<String, QuestDefinition> quests, Map<String, QuestNpc> npcs) {
        this.server = server;
        world = server.getOverworld();
        journal = world.getPersistentStateManager().getOrCreate(TYPE, "witchersbestiary_native_quest_sites");
        config = server.getSavePath(WorldSavePath.ROOT).resolve(CONFIG_NAME);
        journalFile = server.getSavePath(WorldSavePath.ROOT).resolve("data/witchersbestiary_native_quest_sites.dat");
        if (Files.exists(config)) {
            try (var input = Files.newInputStream(config)) { settings.load(input); }
            catch (IOException | IllegalArgumentException error) { QuestServer.LOG.warn("Quest site settings: {}", error.getMessage()); }
        }
        discovery = Boolean.parseBoolean(settings.getProperty("enabled", "true"));
        existingChunks = Boolean.parseBoolean(settings.getProperty("allowExistingChunks", "false"));
        spacing = setting("spacingChunks", 18, 4, 128);
        searchRadius = setting("searchRadius", 48, 16, 64);
        searchCandidates = setting("searchCandidates", 32, 4, 64);
        server.getResourceManager().findResources(FOLDER, id -> id.getPath().endsWith(".json")).entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).limit(32).forEach(entry -> {
                    var resource = entry.getKey();
                    var id = resource.withPath(path -> path.substring(FOLDER.length() + 1, path.length() - 5));
                    try (var input = entry.getValue().getInputStream()) {
                        var spec = QuestSiteSpec.read(server, id, QuestJson.document(QuestCatalog.readSource(input)), quests, npcs);
                        check(specs.values().stream().noneMatch(other -> other.quest().id().equals(spec.quest().id())
                                || other.actors().stream().anyMatch(a -> spec.actors().stream()
                                        .anyMatch(b -> a.profile().id().equals(b.profile().id())))), "Duplicate story or actor");
                        specs.put(id, spec);
                    } catch (IOException | RuntimeException error) {
                        QuestServer.LOG.warn("Quest site {} was rejected: {}", id, error.getMessage());
                    }
                });
    }

    private int setting(String key, int fallback, int min, int max) {
        try { return Math.clamp(Integer.parseInt(settings.getProperty(key)), min, max); }
        catch (NumberFormatException invalid) { return fallback; }
    }

    private int retrogen(ServerCommandSource source, boolean enabled) throws IOException {
        settings.setProperty("allowExistingChunks", Boolean.toString(enabled));
        var staged = Files.createTempFile(config.getParent(), "quest-sites-", ".tmp");
        try {
            try (var output = Files.newOutputStream(staged)) { settings.store(output, "Witcher's Bestiary quest sites"); }
            Files.move(staged, config, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(staged);
        }
        existingChunks = enabled;
        queue.clear();
        surveyed.clear();
        deferred.clear();
        natural = null;
        return status(source);
    }

    private int status(ServerCommandSource source) {
        var installed = specs.values().stream().filter(this::occupied).map(spec -> spec.id().toString()).toList();
        source.sendFeedback(() -> Text.literal("Discovery " + discovery + ", retrogen " + existingChunks
                + ", queued " + queue.size() + ", search " + (search != null ? "admin" : natural != null ? "automatic" : "idle")
                + ", placement " + lastState + ", registered " + installed + ", checked " + checked
                + ", last rejection " + lastRejection + ", reasons " + rejections
                + ", analysis total " + analysisNanos / 1000 + " us, install " + installNanos / 1000
                + " us, max tick " + maxTickNanos / 1000 + " us, recovery chunk requests " + recoveryChunkRequests
                + ", " + profile.describe()), false);
        return 1;
    }

    private NbtCompound journalSnapshot() {
        var data = new NbtCompound();
        data.put("data", journal.writeNbt(new NbtCompound(), world.getRegistryManager()));
        data.putInt("DataVersion", net.minecraft.SharedConstants.getGameVersion().getSaveVersion().getId());
        return data;
    }

    private void save() { writeJournal(journalSnapshot()); }

    private void writeJournal(NbtCompound data) {
        long started = System.nanoTime();
        try {
            Files.createDirectories(journalFile.getParent());
            var staged = Files.createTempFile(journalFile.getParent(), "quest-site-journal-", ".tmp");
            try {
                net.minecraft.nbt.NbtIo.writeCompressed(data, staged);
                try (var channel = java.nio.channels.FileChannel.open(staged, java.nio.file.StandardOpenOption.WRITE)) {
                    channel.force(true);
                }
                QuestJournal.replaceAtomically(staged, journalFile);
            } finally {
                Files.deleteIfExists(staged);
            }
        } catch (IOException error) {
            throw new java.io.UncheckedIOException("Could not persist the placement journal", error);
        } finally {
            profile.mark(QuestSiteProfile.Phase.JOURNAL_IO, started);
        }
    }

    private boolean occupied(QuestSiteSpec spec) {
        return journal.installed.contains(spec.id().toString()) || spec.actors().stream().anyMatch(actor -> StoryNpcSpawns.placed(server, actor.profile().id())
                        || world.getEntity(StoryNpcSpawns.identity(actor.profile().id())) != null)
                || spec.automatic() != null && QuestServer.adventure(server).hasScene(spec.quest().id())
                || spec.legacyStorage() != null && server.getDataCommandStorage().get(spec.legacyStorage()).getBoolean("placed");
    }

    private QuestSiteSpec spec(Identifier id) {
        var spec = specs.get(id);
        check(spec != null, "Unknown site or incompatible/missing template: " + id + ". Check the server log.");
        return spec;
    }

    private QuestSitePlacement.Plan inspect(ServerCommandSource source, Identifier id, QuestSitePlacement.Mode mode) {
        var spec = spec(id);
        check(!occupied(spec), "This story is already installed. Use repair to check an older installation.");
        check(journal.pending.isEmpty(), "Another placement or recovery is still running.");
        var selected = BlockPos.ofFloored(source.getPosition());
        check(source.getWorld() == world, "Choose a site in the Overworld.");
        return inspect(spec, selected, mode, false, source);
    }

    private QuestSitePlacement.Plan inspect(QuestSiteSpec spec, BlockPos selected, QuestSitePlacement.Mode mode,
                                            boolean automatic, ServerCommandSource source) {
        check(spec.automatic() == null || mode == QuestSitePlacement.Mode.TERRAIN_FIT,
                "Automatic sites require terrain validation and operator confirmation on existing terrain.");
        var plan = QuestSitePlacement.inspect(world, spec, selected, mode, automatic, profile);
        verifyProtection(plan, source);
        if (mode != QuestSitePlacement.Mode.OPERATOR_FORCE) verifyPlayers(plan);
        return plan;
    }

    private void verifyProtection(QuestSitePlacement.Plan plan, ServerCommandSource source) {
        long started = System.nanoTime();
        var bounds = planBox(plan);
        if (plan.spec().automatic() != null) {
            var margin = plan.spec().automatic().separation();
            check(journal.installed.getKeys().stream().noneMatch(key -> QuestWorldProtection.horizontalOverlap(
                    bounds, box(journal.installed.getCompound(key)), margin)), "SITE_SPACING: another native site is nearby");
        }
        check(!overlapsRegistered(journal.installed, bounds),
                "SITE_ALREADY_EXISTS: native quest site overlap");
        check(QuestSiteProtection.ALLOW.invoker().allows(world, bounds, source), "PROTECTED_REGION: a claim vetoed the site");
        profile.mark(QuestSiteProfile.Phase.PROTECTION, started);
    }

    static boolean overlapsRegistered(NbtCompound installed, Box bounds) {
        return installed.getKeys().stream().anyMatch(key -> box(installed.getCompound(key)).intersects(bounds));
    }

    private void verifyPlayers(QuestSitePlacement.Plan plan) {
        var bounds = planBox(plan);
        check(world.getPlayers().stream().noneMatch(player -> bounds.intersects(player.getBoundingBox())),
                "OCCUPIED: move outside " + plan.minCheck().toShortString() + " .. " + plan.maxCheck().toShortString()
                        + " before confirming");
    }

    private static Box planBox(QuestSitePlacement.Plan plan) {
        return Box.enclosing(plan.minCheck(), plan.maxCheck());
    }

    private static String bounds(QuestSitePlacement.Plan plan) {
        return plan.origin().toShortString() + " .. " + plan.max().toShortString();
    }

    private static String describe(QuestSitePlacement.Plan plan) {
        return bounds(plan) + ", entrance " + plan.entrance().toShortString() + ", rotation NONE"
                + ", grade " + plan.grade() + ", cuts " + plan.cuts() + ", supports " + plan.supports()
                + ", plants " + plan.plants() + ", score " + plan.score();
    }

    private static String owner(ServerCommandSource source) {
        return source.getPlayer() == null ? "console" : source.getPlayer().getUuidAsString();
    }

    private int writeAudit(QuestSitePlacement.Plan plan, java.nio.file.Path path, UUID token) {
        try {
            Files.createDirectories(path);
            long auditStart = System.nanoTime();
            var stateNames = new java.util.IdentityHashMap<BlockState, String>();
            var lines = new ArrayList<String>(plan.changes().size() + 10);
            lines.add(plan.spec().id() + " / " + plan.mode() + " / " + describe(plan));
            var regions = new java.util.EnumMap<QuestSitePlacement.Area, Box>(QuestSitePlacement.Area.class);
            plan.changes().forEach((pos, change) -> regions.merge(change.area(), Box.enclosing(pos, pos), Box::union));
            regions.forEach((area, region) -> lines.add(area + " edit envelope " + region));
            lines.add("Protection and occupancy bounds " + plan.minCheck().toShortString() + " .. " + plan.maxCheck().toShortString());
            lines.add("Critical conflicts: none at preview time. Inspect the listed replacements before confirming.");
            plan.changes().forEach((pos, change) -> lines.add(change.area() + " " + pos.toShortString() + " " + stateNames.computeIfAbsent(change.original(), Object::toString)
                    + " -> " + stateNames.computeIfAbsent(change.target().state(), Object::toString)));
            profile.mark(QuestSiteProfile.Phase.AUDIT_FORMAT, auditStart);
            long ioStart = System.nanoTime();
            Files.write(path.resolve(token + ".txt"), lines);
            profile.mark(QuestSiteProfile.Phase.AUDIT_IO, ioStart);
            return (int) plan.changes().values().stream().filter(change -> !change.target().state().isAir()).count();
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    private int manual(ServerCommandSource source, Identifier id, String operation, QuestSitePlacement.Mode mode) throws IOException {
        var saved = previews.get(owner(source));
        check(saved == null || saved.token() != null, "Preview audit in progress.");
        boolean selected = mode != QuestSitePlacement.Mode.OPERATOR_FORCE && saved != null && saved.plan().spec().id().equals(id) && saved.plan().mode() == mode
                && server.getTicks() <= saved.deadline() && source.getWorld() == world;
        var plan = selected ? validate(saved.plan(), source) : inspect(source, id, mode);
        if (operation.equals("preview")) {
            var token = UUID.randomUUID();
            var path = server.getSavePath(WorldSavePath.ROOT).resolve("witchersbestiary-quest-site-audit");
            String owner = owner(source);
            var pending = new Preview(plan, null, server.getTicks() + 1200);
            previews.put(owner, pending);
            CompletableFuture.supplyAsync(() -> writeAudit(plan, path, token), net.minecraft.util.Util.getIoWorkerExecutor())
                    .whenCompleteAsync((placed, failure) -> {
                        if (previews.get(owner) != pending) return;
                        if (failure != null) {
                            previews.remove(owner);
                            source.sendError(Text.literal("Could not write preview audit: " + failure.getMessage()));
                            return;
                        }
                        previews.put(owner, new Preview(plan, token, server.getTicks() + 1200));
                        int removed = plan.replaced();
                        source.sendFeedback(() -> Text.literal("Preview READY " + describe(plan) + ", " + removed + " removed/replaced, "
                                + placed + " placed, work area " + plan.minCheck().toShortString() + " .. " + plan.maxCheck().toShortString()
                                + ", critical conflicts 0. Audit: " + token + ".txt. Move outside the site and run /wbsite confirm " + token
                                + " or cancel with /wbsite cancel."), false);
                    }, server);
        } else if (operation.equals("install")) {
            check(plan.spec().automatic() == null, "Use /wbsite preview and /wbsite confirm for this site.");
            start(plan, source);
            previews.remove(owner(source));
            source.sendFeedback(() -> Text.literal("Queued at " + bounds(plan) + "."), true);
        } else {
            source.sendFeedback(() -> Text.literal("Site is clear at " + describe(plan) + ". "
                    + plan.changes().size() + " planned edits, " + plan.replaced() + " occupied cells."), false);
        }
        return 1;
    }

    private int confirm(ServerCommandSource source, UUID token) {
        var preview = previews.get(owner(source));
        check(preview != null && token.equals(preview.token()) && server.getTicks() <= preview.deadline(),
                "Preview missing, expired or confirmation token differs.");
        check(source.getWorld() == world && journal.pending.isEmpty() && !occupied(preview.plan().spec()),
                "STALE_PLAN: world, reservation or registration changed.");
        verifyPlayers(preview.plan());
        var current = validate(preview.plan(), source);
        start(current, source);
        previews.remove(owner(source));
        source.sendFeedback(() -> Text.literal("Queued at " + bounds(current) + "."), false);
        return 1;
    }

    private QuestSitePlacement.Plan validate(QuestSitePlacement.Plan plan, ServerCommandSource source) {
        QuestSitePlacement.Plan current;
        try {
            if (plan.mode() == QuestSitePlacement.Mode.OPERATOR_FORCE) {
                QuestSitePlacement.loaded(world, plan.minCheck(), plan.maxCheck());
                QuestSitePlacement.protect(world, plan.origin(), plan.minCheck(), plan.maxCheck(), true);
                verifyProtection(plan, source);
                plan.evidence().entrySet().forEach(this::verifyEvidence);
                return plan;
            }
            current = inspect(plan.spec(), plan.origin(), plan.mode(), plan.discovery(), source);
        } catch (IllegalArgumentException error) {
            if (error.getMessage().startsWith("STALE_PLAN:")) throw error;
            throw QuestJson.invalid("STALE_PLAN: " + error.getMessage());
        }
        check(current.equals(plan), "STALE_PLAN: terrain, support or edits changed; run find again");
        return current;
    }

    private void verifyEvidence(Map.Entry<BlockPos, BlockState> sample) {
        var pos = sample.getKey();
        var chunk = world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) throw QuestJson.invalid("STALE_PLAN: chunk unloaded at " + pos.toShortString());
        var current = chunk.getBlockState(pos);
        if (!current.equals(sample.getValue())) throw QuestJson.invalid("STALE_PLAN: " + pos.toShortString()
                + " expected " + sample.getValue() + ", found " + current);
    }

    boolean repair(StoryNpcEntity actor) {
        var site = specs.values().stream().filter(spec -> spec.npc().id().equals(actor.profileId())).findFirst().orElse(null);
        if (site == null || actor.getWorld() != world || site.legacyStorage() == null
                || !server.getDataCommandStorage().get(site.legacyStorage()).getBoolean("placed")
                || journal.installed.contains(site.id().toString())
                || QuestServer.adventure(server).hasScene(site.quest().id())) return false;
        // The legacy function added 15.5 to a centered command source, leaving both actor axes at integers.
        var from = actor.getBlockPos();
        boolean legacyCenter = actor.getX() == from.getX() && actor.getZ() == from.getZ();
        if (matches(site, from)) {
            remember(site, from.subtract(site.actor()), 0);
            return true;
        }
        if (!legacyCenter) return false;
        var correct = from.add(-1, 0, -1);
        if (!matches(site, correct) || !world.isSpaceEmpty(actor,
                actor.getBoundingBox().offset(Vec3d.ofBottomCenter(correct).subtract(actor.getPos())))) return false;
        actor.requestTeleport(correct.getX() + .5, correct.getY(), correct.getZ() + .5);
        actor.anchorAt(correct);
        remember(site, correct.subtract(site.actor()), 0);
        QuestServer.LOG.info("Repaired centered-command placement for {} at {}", site.id(), correct.toShortString());
        return true;
    }

    private boolean matches(QuestSiteSpec spec, BlockPos actor) {
        var location = spec.quest().locations().values().iterator().next();
        for (var site : QuestLocations.sites(spec.quest().nodes().values())) {
            if (site.block() == null) continue;
            var pos = actor.subtract(spec.actor()).add(spec.markerOffset(location.points().get(site.point())));
            if (world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) == null
                    || !net.minecraft.registry.Registries.BLOCK.getId(world.getBlockState(pos).getBlock()).toString().equals(site.block()))
                return false;
        }
        return true;
    }

    private void remember(QuestSiteSpec spec, BlockPos base, int revision) {
        remember(spec, base, revision, false);
    }

    private void remember(QuestSiteSpec spec, BlockPos base, int revision, boolean finishPlacement) {
        var row = new NbtCompound();
        row.putInt("Revision", revision);
        row.putLong("Origin", base.asLong());
        row.putLong("Max", base.add(spec.size()).add(-1, -1, -1).asLong());
        if (!journal.pending.isEmpty() && spec.id().toString().equals(journal.pending.getString("Site"))) {
            row.putBoolean("NativeActor", true);
            row.putLong("ProtectionMin", journal.pending.getLong("Origin"));
            row.putLong("ProtectionMax", journal.pending.getLong("Max"));
        }
        var previous = journal.installed.get(spec.id().toString());
        var pending = journal.pending;
        if (finishPlacement) journal.pending = new NbtCompound();
        journal.installed.put(spec.id().toString(), row);
        try { save(); }
        catch (RuntimeException error) {
            journal.pending = pending;
            if (previous == null) journal.installed.remove(spec.id().toString());
            else journal.installed.put(spec.id().toString(), previous);
            throw error;
        }
    }

    boolean reservesActor(String profile) {
        return specs.values().stream().anyMatch(spec -> spec.automatic() != null
                && (journal.installed.contains(spec.id().toString()) || spec.id().toString().equals(journal.pending.getString("Site")))
                && spec.actors().stream().anyMatch(actor -> actor.profile().id().equals(profile)));
    }

    BlockPos nativeOrigin(String quest, String location, ServerWorld target, BlockPos giver) {
        if (target != world) return null;
        for (var spec : specs.values()) {
            if (spec.automatic() == null || !spec.quest().id().equals(quest)
                    || !spec.quest().locations().containsKey(location)) continue;
            var row = journal.installed.getCompound(spec.id().toString());
            if (!row.getBoolean("NativeActor")) continue;
            var origin = BlockPos.fromLong(row.getLong("Origin"));
            if (spec.actors().stream().anyMatch(actor -> origin.add(actor.point()).equals(giver))) return origin;
        }
        return null;
    }

    InstalledActor installedPointOrigin(String quest, String location) {
        for (var spec : specs.values()) {
            if (spec.automatic() == null || !spec.quest().id().equals(quest)
                    || !spec.quest().locations().containsKey(location)) continue;
            var row = journal.installed.getCompound(spec.id().toString());
            if (row.getBoolean("NativeActor")) return new InstalledActor(QuestAdventureLocations.dimension(world),
                    BlockPos.fromLong(row.getLong("Origin")), row.getInt("Revision"));
        }
        return installedActor(quest);
    }

    record InstalledActor(String dimension, BlockPos pos, int revision) {}

    InstalledActor installedActor(String quest) {
        for (var spec : specs.values()) {
            if (!spec.quest().id().equals(quest) || !journal.installed.contains(spec.id().toString())) continue;
            var row = journal.installed.getCompound(spec.id().toString());
            return new InstalledActor(QuestAdventureLocations.dimension(world),
                    BlockPos.fromLong(row.getLong("Origin")).add(spec.actor()), row.getInt("Revision"));
        }
        return null;
    }

    boolean protects(ServerWorld target, BlockPos pos) {
        if (target != world) return false;
        if (!journal.pending.isEmpty() && within(pos, journal.pending)) return true;
        return journal.installed.getKeys().stream().anyMatch(key -> within(pos, journal.installed.getCompound(key)));
    }

    private static Box box(NbtCompound area) {
        return Box.enclosing(BlockPos.fromLong(area.getLong(area.contains("ProtectionMin") ? "ProtectionMin" : "Origin")),
                BlockPos.fromLong(area.getLong(area.contains("ProtectionMax") ? "ProtectionMax" : "Max")));
    }

    private static boolean within(BlockPos pos, NbtCompound area) {
        return box(area).contains(pos.toCenterPos());
    }

    void loaded(ServerWorld target, ChunkPos chunk, boolean generated) {
        if (target != world || !discovery || discoveryComplete || specs.isEmpty()) return;
        if (generated) {
            fresh.add(chunk.toLong());
            while (fresh.size() > 4096) fresh.removeFirst();
        }
        if (generated || existingChunks) enqueue(chunk);
    }

    private boolean legacyProbe(ChunkPos chunk) {
        int stride = Math.max(1, spacing / 6);
        int regionX = Math.floorDiv(chunk.x, spacing), regionZ = Math.floorDiv(chunk.z, spacing);
        return Math.floorMod(chunk.x - regionZ, stride) == 0 && Math.floorMod(chunk.z - regionX, stride) == 0;
    }

    private void enqueue(ChunkPos chunk) {
        long key = chunk.toLong();
        if (specs.values().stream().noneMatch(spec -> spec.automatic() == null ? legacyProbe(chunk) : fresh.contains(key))) return;
        if (queue.contains(key) || natural != null && natural.chunk == key
                || surveyed.containsKey(key) && server.getTicks() < surveyed.get(key).nextProbe()) return;
        if (queue.size() == QUEUE_LIMIT) queue.removeFirst();
        queue.add(key);
    }

    private void enqueueDeferred() {
        var next = deferred.firstEntry();
        if (next == null || server.getTicks() < next.getValue() || queue.size() >= QUEUE_LIMIT) return;
        deferred.pollFirstEntry();
        long key = next.getKey();
        if (fresh.contains(key) && anchorLoaded(key))
            enqueue(new ChunkPos(key));
    }

    private void scanLoaded() {
        var players = world.getPlayers();
        if (players.isEmpty()) return;
        int span = 13;
        var player = players.get(Math.floorMod(playerCursor++, players.size()));
        if (playerCursor % players.size() == 0) scanCursor = (scanCursor + 1) % (span * span);
        var center = player.getChunkPos();
        var pos = new ChunkPos(center.x + scanCursor % span - span / 2, center.z + scanCursor / span - span / 2);
        if ((existingChunks || fresh.contains(pos.toLong()))
                && world.getChunkManager().getWorldChunk(pos.x, pos.z) != null) enqueue(pos);
    }

    private boolean anchorLoaded(long key) {
        return world.getChunkManager().getWorldChunk(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)) != null;
    }

    private ChunkPos takeLoadedAnchor() {
        var players = world.getPlayers();
        ChunkPos best = null;
        long bestDistance = Long.MAX_VALUE;
        for (var entries = queue.iterator(); entries.hasNext();) {
            long key = entries.next();
            if (!anchorLoaded(key)) {
                entries.remove();
                continue;
            }
            var pos = new ChunkPos(key);
            long distance = 0;
            if (!players.isEmpty()) {
                distance = Long.MAX_VALUE;
                for (var player : players) {
                    var center = player.getChunkPos();
                    long dx = (long) center.x - pos.x, dz = (long) center.z - pos.z;
                    distance = Math.min(distance, dx * dx + dz * dz);
                }
            }
            if (distance < bestDistance) {
                best = pos;
                bestDistance = distance;
            }
        }
        if (best != null) queue.remove(best.toLong());
        return best;
    }

    private record Candidate(QuestSiteSpec spec, BlockPos position) {}

    private final class Search {
        final Iterator<Candidate> candidates;
        final BlockPos center;
        final ServerCommandSource source;
        final long chunk;
        boolean unavailable;
        boolean retry;
        QuestSitePlacement.Plan best;
        long bestScore = Long.MAX_VALUE;
        String rejection = "no candidates";
        Search(java.util.List<Candidate> candidates, BlockPos center, ServerCommandSource source, long chunk) {
            this.candidates = candidates.iterator();
            this.center = center;
            this.source = source;
            this.chunk = chunk;
        }

        void advance() {
            if (!candidates.hasNext()) return;
            var candidate = candidates.next();
            long started = System.nanoTime();
            checked++;
            try {
                var spec = candidate.spec();
                if (source == null && spec.automatic() != null && !fresh.contains(chunk)) return;
                var plan = inspect(spec, candidate.position(), QuestSitePlacement.Mode.TERRAIN_FIT, source == null, source);
                if (source == null && (spec.automatic() != null ? !freshFootprint(plan)
                        : !existingChunks && ChunkPos.stream(new ChunkPos(plan.minCheck()), new ChunkPos(plan.maxCheck()))
                                .anyMatch(pos -> !fresh.contains(pos.toLong())))) {
                    throw QuestJson.invalid("CHUNKS_UNAVAILABLE: footprint needs newly generated chunks");
                }
                long score = plan.score() + (long) Math.sqrt(center.getSquaredDistance(
                        plan.origin().getX(), center.getY(), plan.origin().getZ()));
                if (score < bestScore) {
                    best = plan;
                    bestScore = score;
                }
            } catch (IllegalArgumentException error) {
                rejected(error);
            } finally {
                analysisNanos += System.nanoTime() - started;
            }
        }

        void rejected(IllegalArgumentException error) {
            rejection = error.getMessage();
            unavailable |= rejection.startsWith("CHUNKS_UNAVAILABLE");
            retry |= rejection.startsWith("A player is inside");
            lastRejection = rejection.startsWith("A player is inside") ? "OCCUPIED"
                    : rejection.replaceFirst("[ :].*", "");
            rejections.merge(lastRejection, 1L, Long::sum);
            if (Boolean.getBoolean("wb.site.profile")) QuestServer.LOG.info("Quest site candidate rejected: {}", rejection);
        }
    }

    private int find(ServerCommandSource source, Identifier id) {
        check(source.getWorld() == world, "Choose a site in the Overworld.");
        check(search == null, "An administrator search is already queued.");
        var spec = spec(id);
        check(!occupied(spec) && journal.pending.isEmpty(), "SITE_ALREADY_EXISTS or placement pending");
        var center = BlockPos.ofFloored(source.getPosition());
        var positions = new ArrayList<BlockPos>();
        positions.add(center);
        for (int x = -searchRadius; x <= searchRadius; x += 8) {
            for (int z = -searchRadius; z <= searchRadius; z += 8) {
                if (x * x + z * z > searchRadius * searchRadius) continue;
                positions.add(center.add(x, 0, z));
            }
        }
        positions.sort(java.util.Comparator.comparingDouble(center::getSquaredDistance));
        var unique = positions.stream().distinct().toList();
        int samples = Math.min(unique.size(), searchCandidates);
        var candidates = new ArrayList<Candidate>(samples);
        for (int index = 0; index < samples; index++) {
            var pos = unique.get(index * (unique.size() - 1) / (samples - 1));
            candidates.add(new Candidate(spec, pos.withY(world.getSeaLevel())));
        }
        search = new Search(candidates, center, source, 0);
        source.sendFeedback(() -> Text.literal("Search queued. Only loaded terrain will be checked."), false);
        return 1;
    }

    void awaitReservationOnShutdown() {
        if (job == null || job.reservation == null) return;
        try { job.reservation.join(); }
        catch (java.util.concurrent.CompletionException error) {
            QuestServer.LOG.error("Could not persist the pending quest-site reservation before shutdown", error);
        }
    }

    void tick() {
        long started = System.nanoTime();
        try { process(); }
        finally { maxTickNanos = Math.max(maxTickNanos, System.nanoTime() - started); }
    }

    private void process() {
        if (server.getTicks() % 100 == 0) restoreMissingActors();
        previews.values().removeIf(preview -> server.getTicks() > preview.deadline());
        if (job == null && !journal.pending.isEmpty()) {
            if (server.getTicks() >= recoveryAfter) job = recover();
            return;
        }
        if (job != null) {
            try { job.tick(); }
            catch (RuntimeException error) {
                QuestServer.LOG.error("Quest-site placement interrupted", error);
                lastState = "Failed: " + error.getMessage();
                job.notifyOperator(lastState);
                var failed = job;
                failed.release();
                job = null;
                if (failed.rollback != null) recoveryAfter = server.getTicks() + 200;
                else if (!journal.pending.isEmpty() && failed.reservation == null) {
                    job = new Job(null, failed.applied.reversed().iterator(), null);
                }
            }
            return;
        }
        if (search != null) {
            search.advance();
            if (!search.candidates.hasNext()) {
                var result = search;
                search = null;
                if (result.best == null) result.source.sendError(Text.literal("No safe site found. Last conflict: " + result.rejection));
                else {
                    previews.put(owner(result.source), new Preview(result.best, UUID.randomUUID(), server.getTicks() + 1200));
                    result.source.sendFeedback(() -> Text.literal("Found " + describe(result.best)
                            + ". Run /wbsite preview " + result.best.spec().id() + " to review."), false);
                }
            }
            return;
        }

        if (!discovery || discoveryComplete || specs.isEmpty()) return;
        if (specs.values().stream().allMatch(this::occupied)) {
            discoveryComplete = true;
            fresh.clear();
            queue.clear();
            surveyed.clear();
            deferred.clear();
            natural = null;
            return;
        }
        if (server.getTicks() % 2 != 0) return;
        enqueueDeferred();
        scanLoaded();
        if (natural != null && !anchorLoaded(natural.chunk)) natural = null;
        if (natural == null && !queue.isEmpty()) {
            long started = System.nanoTime();
            var chunk = takeLoadedAnchor();
            profile.mark(QuestSiteProfile.Phase.CANDIDATE_SEARCH, started);
            if (chunk == null) return;
            long key = chunk.toLong();
            var base = new BlockPos(chunk.getStartX(), world.getSeaLevel(), chunk.getStartZ());
            var candidates = new ArrayList<Candidate>();
            for (var spec : specs.values()) {
                if (spec.automatic() == null ? !legacyProbe(chunk) : !fresh.contains(key)) continue;
                if (occupied(spec) || spec.cells().size() > 8192
                        || spec.size().getX() * spec.size().getY() * spec.size().getZ() > 32768) continue;
                var offsets = spec.automatic() == null ? OFFSETS
                        : autoProbe(spec, chunk) ? AUTOMATIC_OFFSETS : AUTOMATIC_FALLBACK;
                for (var offset : offsets) candidates.add(new Candidate(spec, base.add(offset)));
            }
            natural = new Search(candidates, base, null, key);
        }
        if (natural == null) return;
        natural.advance();
        if (natural.candidates.hasNext()) return;
        var result = natural;
        natural = null;
        if (result.best != null) {
            try {
                start(result.best, null);
                return;
            } catch (IllegalArgumentException error) {
                result.rejected(error);
                result.retry = true;
            }
        }
        // The anchor can be ready before adjacent chunks reach FULL. Give
        // candidates a bounded retry even when generation was driven by tickets.
        var previous = surveyed.get(result.chunk);
        int retries = previous == null ? 0 : previous.generationRetries();
        boolean waitForGeneration = result.unavailable && fresh.contains(result.chunk) && retries < GENERATION_RETRIES;
        int next = server.getTicks() + (waitForGeneration || result.retry || existingChunks && result.unavailable ? GENERATION_RETRY_DELAY : 6000);
        surveyed.put(result.chunk, new Survey(next, retries + (waitForGeneration ? 1 : 0)));
        if (waitForGeneration) {
            deferred.putLast(result.chunk, next);
            while (deferred.size() > QUEUE_LIMIT) deferred.pollFirstEntry();
        }
        while (surveyed.size() > 2048) surveyed.pollFirstEntry();
    }

    private boolean freshFootprint(QuestSitePlacement.Plan plan) {
        return ChunkPos.stream(new ChunkPos(plan.minCheck()), new ChunkPos(plan.maxCheck())).allMatch(pos -> {
            var chunk = world.getChunkManager().getWorldChunk(pos.x, pos.z);
            return fresh.contains(pos.toLong()) && chunk != null && chunk.getInhabitedTime() <= 600;
        });
    }

    private boolean autoProbe(QuestSiteSpec spec, ChunkPos chunk) {
        int stride = spec.automatic().stride();
        int salt = spec.id().hashCode() ^ Long.hashCode(world.getSeed());
        return Math.floorMod(chunk.x, stride) == Math.floorMod(salt, stride)
                && Math.floorMod(chunk.z, stride) == Math.floorMod(salt >>> 8, stride);
    }

    private void start(QuestSitePlacement.Plan plan, ServerCommandSource source) {
        check(source != null || plan.spec().automatic() == null || freshFootprint(plan),
                "CHUNKS_UNAVAILABLE: footprint needs uninhabited newly generated chunks");
        check(journal.pending.isEmpty() && !occupied(plan.spec()), "SITE_ALREADY_EXISTS or placement pending");
        long encoded = System.nanoTime();
        var entries = new NbtList();
        var states = new java.util.IdentityHashMap<BlockState, NbtCompound>();
        plan.changes().forEach((pos, change) -> {
            var row = new NbtCompound();
            row.putLong("Position", pos.asLong());
            row.put("Before", states.computeIfAbsent(change.original(), NbtHelper::fromBlockState));
            row.put("After", states.computeIfAbsent(change.target().state(), NbtHelper::fromBlockState));
            entries.add(row);
        });
        var pending = new NbtCompound();
        pending.putString("Site", plan.spec().id().toString());
        pending.putInt("Revision", plan.spec().revision());
        pending.putLong("Origin", plan.minCheck().asLong());
        pending.putLong("Base", plan.origin().asLong());
        pending.putLong("Max", plan.maxCheck().asLong());
        pending.putUuid("Transaction", UUID.randomUUID());
        pending.put("Changes", entries);
        journal.pending = pending;
        var snapshot = journalSnapshot();
        profile.mark(QuestSiteProfile.Phase.JOURNAL_ENCODE, encoded);
        job = new Job(plan, null, source);
        job.reservation = CompletableFuture.runAsync(() -> writeJournal(snapshot), net.minecraft.util.Util.getIoWorkerExecutor());
        lastState = "Queued";
    }

    private void restoreMissingActors() {
        for (var spec : specs.values()) {
            var row = journal.installed.getCompound(spec.id().toString());
            if (!row.getBoolean("NativeActor")) continue;
            var origin = BlockPos.fromLong(row.getLong("Origin"));
            for (var actor : spec.actors()) {
                var id = actor.profile().id();
                if (checkedActors.contains(id)) continue;
                var pos = origin.add(actor.point());
                // ServerWorld.isChunkLoaded(long) waits for the entity storage load.
                if (!world.isChunkLoaded(new ChunkPos(pos).toLong())
                        || world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) == null) continue;
                if (world.getEntity(StoryNpcSpawns.identity(id)) instanceof StoryNpcEntity) {
                    checkedActors.add(id);
                    continue;
                }
                if (!matches(spec, origin.add(spec.actor()))
                        || !QuestSiteProtection.ALLOW.invoker().allows(world, box(row), null)) continue;
                try {
                    var entity = StoryNpcSpawns.restoreAtRegisteredSite(world, actor.profile(), Vec3d.ofBottomCenter(pos), actor.facing());
                    configureActor(entity, pos);
                    checkedActors.add(id);
                    QuestServer.LOG.info("Restored quest site actor {} at {}", id, pos.toShortString());
                } catch (IllegalArgumentException error) {
                    QuestServer.LOG.debug("Quest site actor restoration deferred: {}", error.getMessage());
                }
            }
        }
    }

    private static void configureActor(StoryNpcEntity actor, BlockPos pos) {
        actor.setAiDisabled(true);
        actor.setInvulnerable(true);
        actor.setPersistent();
        actor.anchorAt(pos);
    }

    private Job recover() {
        var pending = journal.pending;
        var block = world.getRegistryManager().getWrapperOrThrow(RegistryKeys.BLOCK);
        var entries = new ArrayList<Snapshot>();
        for (var element : pending.getList("Changes", NbtElement.COMPOUND_TYPE)) {
            var row = (NbtCompound) element;
            entries.add(new Snapshot(BlockPos.fromLong(row.getLong("Position")), NbtHelper.toBlockState(block, row.getCompound("Before")),
                    NbtHelper.toBlockState(block, row.getCompound("After"))));
        }
        return new Job(null, entries.reversed().iterator(), null);
    }

    private final class Job {
        private final QuestSitePlacement.Plan plan;
        private final ServerCommandSource source;
        private final long startNanos = System.nanoTime();
        private boolean began;
        private CompletableFuture<Void> reservation;
        private Iterator<Map.Entry<BlockPos, BlockState>> preflight;
        private final Iterator<Map.Entry<BlockPos, QuestSitePlacement.Change>> writes;
        private final Iterator<Snapshot> rollback;
        private final java.util.List<Snapshot> applied = new ArrayList<>();
        private final java.util.List<ChunkPos> chunks;
        private final UUID token = UUID.randomUUID();
        private final int started = server.getTicks();
        private Iterator<ChunkPos> saving;
        private final java.util.List<CompletableFuture<Void>> writesToDisk = new ArrayList<>();
        private CompletableFuture<Void> flush;

        Job(QuestSitePlacement.Plan plan, Iterator<Snapshot> rollback, ServerCommandSource source) {
            this.source = source;
            this.plan = plan;
            this.rollback = rollback;
            writes = plan == null ? null : plan.changes().entrySet().iterator();
            chunks = ChunkPos.stream(new ChunkPos(BlockPos.fromLong(journal.pending.getLong("Origin"))),
                    new ChunkPos(BlockPos.fromLong(journal.pending.getLong("Max")))).toList();
            if (rollback != null) {
                recoveryChunkRequests += chunks.stream().filter(chunk ->
                        world.getChunkManager().getWorldChunk(chunk.x, chunk.z) == null).count();
            }
            chunks.forEach(chunk -> world.getChunkManager().addTicket(TICKET, chunk, 0, token));
        }

        void tick() {
            if (reservation != null) {
                if (!reservation.isDone()) return;
                try { reservation.join(); }
                catch (java.util.concurrent.CompletionException error) {
                    journal.pending = new NbtCompound();
                    throw error;
                }
                reservation = null;
                return;
            }
            check(server.getTicks() - started < 1100, "Placement chunk timeout");
            if (chunks.stream().anyMatch(chunk -> world.getChunkManager().getWorldChunk(chunk.x, chunk.z) == null)) return;
            if (!began && plan != null) {
                try {
                    verifyPlayers(plan);
                    if (plan.mode() == QuestSitePlacement.Mode.OPERATOR_FORCE) {
                        if (preflight == null) preflight = plan.evidence().entrySet().iterator();
                        long until = System.nanoTime() + 2_000_000L;
                        for (int count = 0; count < 1024 && preflight.hasNext() && System.nanoTime() < until; count++) {
                            verifyEvidence(preflight.next());
                        }
                        if (preflight.hasNext()) return;
                        QuestSitePlacement.protect(world, plan.origin(), plan.minCheck(), plan.maxCheck(), true);
                        verifyProtection(plan, source);
                    } else validate(plan, source);
                } catch (IllegalArgumentException stale) {
                    complete();
                    lastState = "Failed: " + stale.getMessage();
                    notifyOperator(lastState);
                    return;
                }
                began = true;
                lastState = "Installing";
            }
            if (saving != null) {
                finishSaving();
                return;
            }
            long startedWriting = System.nanoTime();
            long until = startedWriting + 2_000_000L;
            if (rollback != null) {
                if (!began) {
                    var pending = journal.pending;
                    var spec = specs.get(Identifier.tryParse(pending.getString("Site")));
                    if (spec != null && spec.automatic() == null) {
                        var base = BlockPos.fromLong(pending.getLong("Base"));
                        var pos = base.add(spec.actor());
                        if (!world.isChunkLoaded(new ChunkPos(pos).toLong())) return;
                        var actor = world.getEntity(StoryNpcSpawns.identity(spec.npc().id()));
                        var registered = journal.installed.getCompound(spec.id().toString());
                        if (matches(spec, pos) && (registered.contains("Origin") && registered.getLong("Origin") == base.asLong()
                                || actor instanceof StoryNpcEntity npc && npc.profileId().equals(spec.npc().id())
                                        && npc.getBlockPos().equals(pos))) {
                            remember(spec, base, pending.getInt("Revision"), true);
                            release();
                            job = null;
                            lastState = "Installed " + spec.id() + " (recovered)";
                            return;
                        }
                    }
                    began = true;
                }
                for (int count = 0; count < PER_TICK && rollback.hasNext() && System.nanoTime() < until; count++) {
                    var cell = rollback.next();
                    if (world.getBlockState(cell.pos()).equals(cell.after())) write(cell.pos(), cell.before());
                }
                if (!rollback.hasNext()) saving = chunks.iterator();
                return;
            }
            var protectedBox = planBox(plan);
            check(QuestSiteProtection.ALLOW.invoker().allows(world, protectedBox, source), "PROTECTED_REGION: claim changed during installation");
            check(world.getPlayers().stream().noneMatch(player -> protectedBox.intersects(player.getBoundingBox())),
                    "A player entered the placement area.");
            for (int count = 0; count < PER_TICK && writes.hasNext() && System.nanoTime() < until; count++) {
                var next = writes.next();
                var pos = next.getKey();
                var change = next.getValue();
                check(world.getBlockState(pos).equals(change.original()) && world.getBlockEntity(pos) == null,
                        "Block changed during placement at " + pos.toShortString());
                applied.add(new Snapshot(pos, change.original(), change.target().state()));
                write(pos, change.target().state());
                var data = change.target().data();
                if (data != null) {
                    check(world.getBlockEntity(pos) instanceof LootableContainerBlockEntity, "Missing loot container");
                    var container = world.getBlockEntity(pos);
                    container.read(data, world.getRegistryManager());
                    container.markDirty();
                }
            }
            profile.mark(QuestSiteProfile.Phase.BLOCK_WRITES, startedWriting);
            if (writes.hasNext()) return;
            var spec = plan.spec();
            var actorPos = plan.origin().add(spec.actor());
            check(matches(spec, actorPos), "Placed template failed quest marker verification");
            if (spec.automatic() != null) plan.changes().forEach((pos, change) ->
                    check(world.getBlockState(pos).equals(change.target().state()), "Placed block changed at " + pos.toShortString()));
            saving = chunks.iterator();
        }

        private void finishSaving() {
            var storage = world.getChunkManager().chunkLoadingManager;
            if (saving.hasNext()) {
                long started = System.nanoTime();
                var pos = saving.next();
                var chunk = world.getChunkManager().getWorldChunk(pos.x, pos.z);
                writesToDisk.add(storage.setNbt(pos, net.minecraft.world.ChunkSerializer.serialize(world, chunk)));
                profile.mark(QuestSiteProfile.Phase.CHUNK_SNAPSHOT, started);
                return;
            }
            if (flush == null) {
                if (writesToDisk.stream().anyMatch(write -> !write.isDone())) return;
                writesToDisk.forEach(CompletableFuture::join);
                flush = ((net.minecraft.world.storage.StorageIoWorker) storage.getWorker()).completeAll(true);
                long started = System.nanoTime();
                flush.whenComplete((unused, error) -> profile.mark(QuestSiteProfile.Phase.CHUNK_PERSIST, started));
                return;
            }
            if (!flush.isDone()) return;
            flush.join();
            if (rollback != null) {
                complete();
                lastState = "Failed; interrupted placement rolled back";
                QuestServer.LOG.warn("Restored the interrupted quest site.");
                return;
            }
            verifyProtection(plan, source);
            var spec = plan.spec();
            var actorPos = plan.origin().add(spec.actor());
            long started = System.nanoTime();
            if (spec.automatic() == null) {
                var actor = StoryNpcSpawns.spawn(world, spec.npc(), Vec3d.ofBottomCenter(actorPos), spec.facing());
                configureActor(actor, actorPos);
            }
            profile.mark(QuestSiteProfile.Phase.NPC, started);
            remember(spec, plan.origin(), spec.revision(), true);
            release();
            job = null;
            installNanos = System.nanoTime() - startNanos;
            lastState = "Installed " + spec.id() + " at " + plan.origin().toShortString();
            notifyOperator(lastState);
            QuestServer.LOG.info("Quest site {} installed at {}", spec.id(), plan.origin().toShortString());
        }

        private void write(BlockPos pos, BlockState state) {
            if (world.getBlockState(pos).equals(state)) return;
            check(world.setBlockState(pos, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE | Block.SKIP_DROPS)
                    && world.getBlockState(pos).equals(state), "World rejected change at " + pos.toShortString());
        }

        private void complete() {
            var previous = journal.pending;
            journal.pending = new NbtCompound();
            try { save(); }
            catch (RuntimeException error) {
                journal.pending = previous;
                throw error;
            }
            release();
            job = null;
        }

        void notifyOperator(String message) {
            if (source != null) source.sendFeedback(() -> Text.literal(message), false);
        }

        void release() {
            chunks.forEach(chunk -> world.getChunkManager().removeTicket(TICKET, chunk, 0, token));
        }
    }

    @FunctionalInterface private interface Operation { int run(QuestSites service) throws IOException; }

    private static int handle(ServerCommandSource source, Operation action) {
        try {
            var sites = QuestServer.service(source.getServer()).sites;
            long started = System.nanoTime();
            try { return action.run(sites); }
            finally { sites.profile.mark(QuestSiteProfile.Phase.COMMAND, started); }
        } catch (IOException | RuntimeException | com.mojang.brigadier.exceptions.CommandSyntaxException error) {
            String message = error.getMessage() == null ? "Quest site internal state is unavailable." : error.getMessage();
            if (source.getPlayer() != null) source.getPlayer().sendMessage(Text.literal(message).formatted(net.minecraft.util.Formatting.RED), false);
            else {
                source.sendError(Text.literal(message));
                QuestServer.LOG.warn("Quest site command: {}", message);
            }
            return 0;
        }
    }

    static LiteralArgumentBuilder<ServerCommandSource> command() {
        var root = literal("wbsite").requires(source -> source.hasPermissionLevel(2));
        for (String name : java.util.List.of("check", "install", "preview")) {
            var operation = argument("site", IdentifierArgumentType.identifier());
            operation.executes(ctx -> handle(ctx.getSource(), service -> service.manual(ctx.getSource(),
                    IdentifierArgumentType.getIdentifier(ctx, "site"), name, QuestSitePlacement.Mode.TERRAIN_FIT)));
            operation.then(literal("terrain_fit").executes(ctx -> handle(ctx.getSource(), service -> service.manual(
                    ctx.getSource(), IdentifierArgumentType.getIdentifier(ctx, "site"), name, QuestSitePlacement.Mode.TERRAIN_FIT))));
            operation.then(literal("exact").executes(ctx -> handle(ctx.getSource(), service -> service.manual(
                    ctx.getSource(), IdentifierArgumentType.getIdentifier(ctx, "site"), name, QuestSitePlacement.Mode.SAFE))));
            if (name.equals("preview")) operation.then(literal("force").executes(ctx -> handle(ctx.getSource(), service -> service.manual(
                    ctx.getSource(), IdentifierArgumentType.getIdentifier(ctx, "site"), name, QuestSitePlacement.Mode.OPERATOR_FORCE))));
            root.then(literal(name).then(operation));
        }
        root.then(literal("status").executes(ctx -> handle(ctx.getSource(), site -> site.status(ctx.getSource()))));
        root.then(literal("retrogen")
                .then(literal("status").executes(ctx -> handle(ctx.getSource(), site -> site.status(ctx.getSource()))))
                .then(literal("enable").executes(ctx -> handle(ctx.getSource(), site -> site.retrogen(ctx.getSource(), true))))
                .then(literal("disable").executes(ctx -> handle(ctx.getSource(), site -> site.retrogen(ctx.getSource(), false)))));
        root.then(literal("find").then(argument("site", IdentifierArgumentType.identifier()).executes(ctx ->
                handle(ctx.getSource(), site -> site.find(ctx.getSource(), IdentifierArgumentType.getIdentifier(ctx, "site"))))));
        root.then(literal("confirm").then(argument("token", com.mojang.brigadier.arguments.StringArgumentType.word())
                .executes(ctx -> handle(ctx.getSource(), site -> site.confirm(ctx.getSource(),
                        UUID.fromString(com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "token")))))));
        root.then(literal("cancel").executes(ctx -> handle(ctx.getSource(), site -> {
            site.previews.remove(owner(ctx.getSource()));
            return 1;
        })));
        root.then(literal("repair").then(argument("actor", net.minecraft.command.argument.EntityArgumentType.entity())
                .executes(ctx -> {
                    var entity = net.minecraft.command.argument.EntityArgumentType.getEntity(ctx, "actor");
                    return handle(ctx.getSource(), service -> {
                        check(entity instanceof StoryNpcEntity actor && service.repair(actor),
                                "No unambiguous legacy anchor found. Verify the site or check the server log.");
                        return 1;
                    });
                })));
        return root;
    }
}
