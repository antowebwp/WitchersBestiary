package com.witchersbestiary.quest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

public final class QuestAdventureLocationTests implements FabricGameTest {
    private static final QuestTypes.Context EMPTY = new QuestTypes.Context(Map.of(), item -> 0);

    private static int fixtureIndex;

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06c-terrain")
    public void protectsRegisteredAndInhabitedTerrainAndJournalsPlants(TestContext test) throws Exception {
        var world = test.getWorld();
        var quest = QuestJson.parse(source());
        var spec = quest.locations().get("camp");
        var blueprint = QuestStructure.load(world.getServer(), spec);
        var origin = test.getAbsolutePos(new BlockPos(5, 3, 5)).withY(220);
        var at = QuestAdventureLocations.layout(QuestAdventureLocations.dimension(world), spec, origin, BlockRotation.NONE, blueprint);
        for (var pos : BlockPos.iterate(at.min().down(4), at.max().withY(at.min().getY() - 1)))
            world.setBlockState(pos, Blocks.STONE.getDefaultState());
        var rules = QuestPlacementRules.parse(QuestJson.document("""
                {"placement":{"clearPlants":true}}
                """));
        var plant = origin;
        world.setBlockState(plant, Blocks.SHORT_GRASS.getDefaultState());
        var planned = QuestTerrainAnalyzer.check(world, at, spec, rules, null);
        test.assertTrue(planned.get(plant).isOf(Blocks.SHORT_GRASS) && world.getBlockState(plant).isOf(Blocks.SHORT_GRASS),
                "Plant clearing is scheduled before writes");
        test.assertTrue(QuestAdventureLocations.decode(QuestAdventureLocations.encode(new QuestAdventureLocations.Scene(
                quest.fingerprint(), false, Map.of("camp", at.withPlants(planned)))), world.getRegistryManager())
                .locations().get("camp").plants().equals(planned), "Prepared plans save the original plant state");
        world.setBlockState(plant, Blocks.OAK_LOG.getDefaultState());
        rejected(test, () -> QuestTerrainAnalyzer.check(world, at, spec, rules, null), "Tree must block placement");
        world.setBlockState(plant, Blocks.AIR.getDefaultState());
        var hollow = at.min().down(2);
        world.setBlockState(hollow, Blocks.AIR.getDefaultState());
        rejected(test, () -> QuestTerrainAnalyzer.check(world, at, spec, rules, null), "Unsupported subsurface");
        world.setBlockState(hollow, Blocks.STONE.getDefaultState());
        var chest = origin.east(4);
        world.setBlockState(chest, Blocks.CHEST.getDefaultState());
        rejected(test, () -> QuestWorldProtection.check(world, at, rules, null), "Nearby storage");
        world.setBlockState(chest, Blocks.AIR.getDefaultState());

        var registry = world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.STRUCTURE);
        var owner = world.getChunk(origin);
        for (String id : List.of("minecraft:village_plains", "witchersbestiary:ancient_vampire_tomb")) {
            var structure = registry.get(net.minecraft.util.Identifier.of(id));
            var pos = origin.east(24);
            var box = new net.minecraft.util.math.BlockBox(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 3, pos.getY() + 3, pos.getZ() + 3);
            var piece = new net.minecraft.structure.StructurePiece(net.minecraft.structure.StructurePieceType.MINESHAFT_ROOM, 0, box) {
                @Override protected void writeNbt(net.minecraft.structure.StructureContext c, net.minecraft.nbt.NbtCompound nbt) {}
                @Override public void generate(net.minecraft.world.StructureWorldAccess w, net.minecraft.world.gen.StructureAccessor a,
                        net.minecraft.world.gen.chunk.ChunkGenerator g, net.minecraft.util.math.random.Random r,
                        net.minecraft.util.math.BlockBox b, net.minecraft.util.math.ChunkPos p, BlockPos j) {}
            };
            var previous = owner.getStructureStart(structure);
            owner.setStructureStart(structure, new net.minecraft.structure.StructureStart(structure, owner.getPos(), 0,
                    new net.minecraft.structure.StructurePiecesList(List.of(piece))));
            try {
                rejected(test, () -> QuestWorldProtection.check(world, at, rules, null), "Protected start " + id);
            } finally {
                if (previous == null) {
                    var starts = new HashMap<>(owner.getStructureStarts());
                    starts.remove(structure);
                    owner.setStructureStarts(starts);
                } else owner.setStructureStart(structure, previous);
            }
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06c-planner")
    public void radiusBudgetsCategoriesAndCacheExpiry(TestContext test) throws Exception {
        var quest = QuestJson.parse(QuestCatalog.readSource(Objects.requireNonNull(
                getClass().getResourceAsStream("/witchersbestiary/quests/roadside_trail.json")))
                .replaceFirst("\"min\": 200,\\s*\"max\": 350", "\"min\":200,\"max\":800"));
        var world = test.getWorld();
        var spec = quest.locations().get("camp");
        var template = QuestStructure.load(world.getServer(), spec);
        var start = test.getAbsolutePos(BlockPos.ORIGIN);
        var candidates = QuestPlacementPlanner.candidates(world, start, spec, template, quest.placement(), 24);
        test.assertTrue(candidates.size() <= 24 && candidates.stream().map(QuestPlacementPlanner.Candidate::chunk).distinct().count() == candidates.size()
                && horizontal(start, candidates.getFirst().origin()) <= 300
                && horizontal(start, candidates.getLast().origin()) > 500, "Bounded distinct adaptive zones");
        var sizes = List.of(new net.minecraft.util.math.Vec3i(6, 5, 7), new net.minecraft.util.math.Vec3i(12, 8, 12),
                new net.minecraft.util.math.Vec3i(24, 16, 24), new net.minecraft.util.math.Vec3i(64, 32, 48));
        for (int i = 0; i < sizes.size(); i++) test.assertTrue(
                QuestPlacementRules.Size.classify(sizes.get(i), 100) == QuestPlacementRules.Size.values()[i], "Size uses actual dimensions");
        var cache = new QuestPlacementCache();
        var key = new QuestPlacementCache.Key(quest.id(), quest.fingerprint(), "minecraft:overworld", start);
        cache.put(key, Map.of(), "blocked", 20);
        test.assertTrue(cache.get(key, 219) != null && cache.get(key, 220) == null, "Negative cache expires");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06a-json")
    public void validatesNamedPointsAndPreservesLegacyLocations(TestContext test) throws Exception {
        var quest = QuestJson.parse(source());
        test.assertTrue(quest.locations().keySet().equals(Set.of("village", "camp", "chapel"))
                && quest.nodes().get("return").speakerSite().point().equals("giver"), "Independent named scenes parsed");
        rejected(test, () -> QuestJson.parse(source().replace("\"point\": \"blood\"", "\"point\": \"unknown\"")), "Unknown point");
        rejected(test, () -> QuestJson.parse(source().replace("\"from\": \"village\"", "\"from\": \"chapel\"")), "Forward parent");
        var world = test.getWorld();
        var spec = quest.locations().get("chapel");
        var template = QuestStructure.load(world.getServer(), spec.structure());
        template.validate(spec, QuestLocations.sites(quest.nodes().values()));
        var rotated = QuestAdventureLocations.layout("minecraft:overworld", newSpec(spec, Map.of("outside", new BlockPos(7, 1, 2))),
                new BlockPos(10, 80, 4), BlockRotation.CLOCKWISE_90, template);
        test.assertTrue(rotated.points().get("outside").equals(new BlockPos(8, 81, 11)), "Rotation uses the local origin");
        var chapel = QuestAdventureLocations.layout("minecraft:overworld", spec,
                new BlockPos(10, 80, 4), BlockRotation.CLOCKWISE_90, template);
        test.assertTrue(chapel.points().get("document").equals(new BlockPos(8, 81, 7))
                && chapel.blocks().get(chapel.points().get("document")).isOf(Blocks.CHISELED_STONE_BRICKS)
                && chapel.min().equals(new BlockPos(7, 80, 4)) && chapel.max().equals(new BlockPos(10, 83, 7)),
                "Blocks, named points and bounds rotate together");
        rejected(test, () -> template.validate(newSpec(spec, Map.of("outside", new BlockPos(7, 1, 2))), List.of()),
                "Outside template");
        test.assertTrue(QuestInteractions.direction(-100, -200).equals("northwest")
                && QuestInteractions.direction(200, 0).equals("east") && QuestInteractions.direction(4, 2).equals("near"),
                "Approximate HUD headings follow the actual target");
        try (var input = getClass().getResourceAsStream("/witchersbestiary/quests/bell_for_the_dead.json")) {
            var bell = QuestCatalog.decode(Objects.requireNonNull(input));
            test.assertTrue(bell.locations().isEmpty() && bell.location().actors().size() == 3
                    && QuestLocations.sites(bell.nodes().values()).stream().anyMatch(site -> bell.id().equals(site.anchor())),
                    "Legacy single anchor sites and NPC layouts still load");
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06a-search", tickLimit = 940)
    public void searchesRemoteChunksAndCommitsOneScene(TestContext test) throws Exception {
        var world = test.getWorld();
        var quest = QuestJson.parse(source());
        var service = new QuestAdventureLocations(world.getServer(), List.of(quest),
                new QuestJournal(folder(test).resolve("search")));
        var start = test.getAbsolutePos(BlockPos.ORIGIN);
        service.accept(quest, world, start, () -> true, ok -> {
            test.assertTrue(ok, "Bounded remote search: " + service.inspect(quest.id()));
            var camp = quest.nodes().get("camp").objectives().getFirst().interaction().site();
            var chapel = quest.nodes().get("document").objectives().getFirst().interaction().site();
            var blood = service.resolve(camp).pos();
            var note = service.resolve(chapel).pos();
            test.assertTrue(horizontal(start, blood) >= 198 && horizontal(start, blood) <= 352
                    && horizontal(blood, note) >= 344 && horizontal(blood, note) <= 606
                    && world.getBlockState(note).isOf(Blocks.CHISELED_STONE_BRICKS), "Remote generated targets have real blocks");
            service.accept(quest, world, start, () -> true,
                    reused -> test.assertTrue(reused && service.resolve(camp).pos().equals(blood), "Reaccept keeps original anchors"));
            test.complete();
        });
        test.runAtEveryTick(service::tick);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06c-fallback", tickLimit = 940)
    public void prewarmFallsBackAndPersistsVariantWithoutWritingBeforeAcceptance(TestContext test) throws Exception {
        var world = test.getWorld();
        var document = QuestJson.document(source());
        document.add("placement", QuestJson.document("""
                {"strategy":"PREPARE_NEAR_NPC","maxCandidates":4,"siteBuffer":0}
                """));
        var camp = document.getAsJsonArray("locations").get(1).getAsJsonObject();
        var options = QuestJson.document("""
                {"biomes":[{"id":"minecraft:the_end"}],
                "variants":[{"id":"field","structure":"witchersbestiary:qe06a/abandoned_camp","biomes":[],"category":"MICRO"}]}
                """);
        camp.add("biomes", options.get("biomes"));
        camp.add("variants", options.get("variants"));
        for (int i = 1; i < 3; i++) {
            document.getAsJsonArray("locations").get(i).getAsJsonObject()
                    .add("distance", QuestJson.document("{\"min\":32,\"max\":40}"));
        }
        var quest = QuestJson.parse(document.toString());
        var journal = new QuestJournal(folder(test).resolve("fallback"));
        var service = new QuestAdventureLocations(world.getServer(), List.of(quest), journal);
        var start = test.getAbsolutePos(BlockPos.ORIGIN).east(256);
        // A flat, pre-generated fixture keeps the variant test independent of cold
        // chunk generation on GameTest's accelerated clock. Both sites still use the planner.
        for (var chunk : net.minecraft.util.math.ChunkPos.stream(new net.minecraft.util.math.ChunkPos(start), 6).toList()) {
            world.getChunk(chunk.x, chunk.z);
        }
        service.prewarm(quest, world, start, () -> true);
        var accepting = new java.util.concurrent.atomic.AtomicBoolean();
        test.runAtEveryTick(() -> {
            service.tick();
            var status = service.status(quest, world, start);
            test.assertTrue(accepting.get() || status != QuestAdventureLocations.Status.TEMPORARILY_UNAVAILABLE,
                    "Prewarm exhausted candidates: " + service.inspect(quest.id()));
            if (status != QuestAdventureLocations.Status.READY
                    || !accepting.compareAndSet(false, true)) return;
            test.assertTrue(service.registered().isEmpty() && service.inspect(quest.id()).stream()
                    .anyMatch(line -> line.contains("variant=field")), "Warm fallback is ready with no durable reservation");
            service.accept(quest, world, start, () -> true, ok -> {
                test.assertTrue(ok, "Fallback succeeds: " + service.inspect(quest.id()));
                var loaded = new QuestAdventureLocations(world.getServer(), List.of(quest), journal);
                test.assertTrue(loaded.inspect(quest.id()).stream().anyMatch(line -> line.contains("variant field")),
                        "Selected variant survives restart");
                test.complete();
            });
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06c-load", tickLimit = 940)
    public void profilesWarmFootprintsThroughTheBoundedQueue(TestContext test) throws Exception {
        var world = test.getWorld();
        var categories = QuestPlacementRules.Size.values();
        var quests = new ArrayList<QuestDefinition>();
        for (var category : categories) {
            String name = category.name().toLowerCase(Locale.ROOT);
            quests.add(QuestJson.parse("""
                    {"schemaVersion":1,"id":"profile:%s","type":"PERSONAL","title":"Profile","description":"Placement benchmark",
                    "npc":{"entity":"minecraft:villager","tag":"profile"},
                    "access":{"mode":"EXCLUSIVE","lock":"profile:%s"},"repeatable":false,"start":"begin",
                    "locations":[{"id":"home","name":"Home","mode":"EXISTING","points":[{"id":"entry","x":0,"y":0,"z":0}]},
                    {"id":"site","name":"Site","mode":"GENERATED","from":"home","policy":"OPERATOR_APPROVED",
                    "structure":"witchersbestiary:qe06c/%s","category":"%s","distance":{"min":70,"max":90},
                    "points":[{"id":"entry","x":1,"y":1,"z":1}]}],
                    "nodes":[{"id":"begin","line":"Done","choices":[{"label":"Done","ending":{"id":"done","text":"Done","crowns":0,"failed":false}}]}]}
                    """.formatted(name, name, name, category.name())));
        }
        var journal = new QuestJournal(folder(test).resolve("profile"), 16 * 1024 * 1024);
        var service = new QuestAdventureLocations(world.getServer(), quests, journal);
        var base = test.getAbsolutePos(BlockPos.ORIGIN).withY(-60);
        var forced = new HashSet<net.minecraft.util.math.ChunkPos>();
        for (int i = 0; i < quests.size(); i++) {
            var home = base.add(0, 0, i * 128);
            var site = home.east(80);
            for (var pos : net.minecraft.util.math.ChunkPos.stream(new net.minecraft.util.math.ChunkPos(site),
                    new net.minecraft.util.math.ChunkPos(site.add(47, 25, 39))).toList()) forced.add(pos);
            forced.add(new net.minecraft.util.math.ChunkPos(home));
        }
        for (var chunk : forced) {
            world.setChunkForced(chunk.x, chunk.z, true);
            world.getChunk(chunk.x, chunk.z);
        }
        var finished = new ArrayList<String>();
        test.runAtEveryTick(service::tick);
        test.runAtTick(30, () -> {
            for (int i = 0; i < quests.size(); i++) {
                var quest = quests.get(i);
                var home = base.add(0, 0, i * 128);
                service.approve(quest, "site", world, home.east(80), BlockRotation.NONE);
                service.accept(quest, world, home, () -> true, ok -> {
                    test.assertTrue(ok, "Warm footprint: " + service.inspect(quest.id()));
                    finished.add(quest.id());
                    if (finished.size() != quests.size()) return;
                    test.assertTrue(finished.equals(quests.stream().map(QuestDefinition::id).toList()), "Accepted queue is FIFO");
                    forced.forEach(chunk -> world.setChunkForced(chunk.x, chunk.z, false));
                    test.complete();
                });
            }
            test.assertTrue(service.inspect(quests.getLast().id()).stream().anyMatch(line -> line.contains("QUEUED (4/4)")),
                    "All four accepted jobs use one bounded scheduler");
        });
    }

    private static double horizontal(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06b-multi-chunk", tickLimit = 240)
    public void multiChunkPlacementBudgetsWritesAndPersistsEveryPiece(TestContext test) throws Exception {
        var world = test.getWorld();
        var server = world.getServer();
        String json;
        try (var stream = getClass().getResourceAsStream("/quest-fixtures/qe06b/forest_mystery.json")) {
            json = QuestCatalog.readSource(Objects.requireNonNull(stream));
        }
        var document = QuestJson.document(json);
        var distance = document.getAsJsonArray("locations").get(1).getAsJsonObject().getAsJsonObject("distance");
        distance.addProperty("min", 32);
        distance.addProperty("max", 64);
        var quest = QuestJson.parse(document.toString());
        var journal = new QuestJournal(folder(test).resolve("composite"), 16 * 1024 * 1024);
        var service = new QuestAdventureLocations(server, List.of(quest), journal);
        var base = test.getAbsolutePos(BlockPos.ORIGIN);
        // Use a separate area outside the protection buffers of other quest fixtures.
        var start = new BlockPos((base.getX() & ~15) + 7, 190, (base.getZ() & ~15) + 1031);
        var home = QuestAdventureLocations.layout(QuestAdventureLocations.dimension(world), quest.locations().get("home"),
                start, BlockRotation.NONE, null);
        var spec = quest.locations().get("hall");
        var blueprint = QuestStructure.load(server, spec);
        var hall = QuestAdventureLocations.layout(home.dimension(), spec, start.east(48), BlockRotation.CLOCKWISE_90, blueprint);
        var plan = Map.of("home", home, "hall", hall);
        test.assertTrue(hall.parts().size() == 4 && hall.blocks().size() == 546
                && hall.points().get("blood").equals(hall.origin().add(-5, 1, 6)), "Four parts share rotated points");
        var stair = hall.blocks().get(hall.origin().south(8));
        test.assertTrue(stair.isOf(Blocks.OAK_STAIRS)
                && stair.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING) == net.minecraft.util.math.Direction.WEST,
                "Palette properties rotate with the complete structure");
        var hallChunks = net.minecraft.util.math.ChunkPos.stream(new net.minecraft.util.math.ChunkPos(hall.min()),
                new net.minecraft.util.math.ChunkPos(hall.max()));
        var chunks = java.util.stream.Stream.concat(java.util.stream.Stream.of(new net.minecraft.util.math.ChunkPos(start)),
                hallChunks).distinct().toList();
        for (var chunk : chunks) {
            world.setChunkForced(chunk.x, chunk.z, true);
            world.getChunk(chunk.x, chunk.z);
        }
        test.runAtTick(40, () -> {
            try {
                for (var pos : BlockPos.iterate(hall.min().down(4), hall.max().withY(hall.min().getY() - 1)))
                    world.setBlockState(pos, Blocks.STONE.getDefaultState());
                world.setBlockState(hall.min(), Blocks.DIAMOND_BLOCK.getDefaultState());
                rejected(test, () -> service.prepare(quest, plan), "Obstacle in a non-anchor chunk");
                test.assertTrue(world.getBlockState(hall.min()).isOf(Blocks.DIAMOND_BLOCK)
                        && service.registered().isEmpty(), "Obstacle survives without reservation");
                world.setBlockState(hall.min(), Blocks.AIR.getDefaultState());
                var placement = service.prepare(quest, plan);
                test.assertTrue(!placement.step() && QuestAdventureLocations.matches(world, hall) == 256,
                        "First production placement step writes precisely one block budget");
                var restarted = new QuestAdventureLocations(server, List.of(quest), journal);
                test.assertTrue(!restarted.available(quest)
                        && restarted.verify(quest.id(), false, quest).contains("hall 256/546 expected blocks"),
                        "Reopened installation reports each saved part and refuses acceptance");
                rejected(test, () -> restarted.verify(quest.id(), true, quest), "Cannot confirm partial installation");
                rejected(test, () -> restarted.prepare(quest, plan), "Cannot duplicate reserved footprint");
                test.assertTrue(QuestAdventureLocations.matches(world, hall) == 256, "Recovery does not replay writes");
                test.assertTrue(!placement.step() && placement.step(), "Remaining writes consume two bounded steps");
                var finished = new QuestAdventureLocations(server, List.of(quest), journal);
                test.assertTrue(finished.available(quest) && finished.verify(quest.id(), false, quest).size() == 6,
                        "Reopened installed scene preserves the original piece checks");
                chunks.forEach(chunk -> world.setChunkForced(chunk.x, chunk.z, false));
                test.complete();
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06a-placement")
    public void occupiedTerrainRefusesPlacementAndInstalledPlanReusesAnchors(TestContext test) throws Exception {
        var fixture = new Fixture(test);
        var camp = fixture.plan.get("camp");
        var obstruction = camp.points().get("blood");
        fixture.world.setBlockState(obstruction, Blocks.DIAMOND_BLOCK.getDefaultState());
        rejected(test, () -> fixture.service.install(fixture.quest, fixture.plan), "Occupied footprint");
        test.assertTrue(fixture.world.getBlockState(obstruction).isOf(Blocks.DIAMOND_BLOCK)
                && fixture.service.registered().isEmpty(), "Player block and scene journal remain intact");
        fixture.world.setBlockState(obstruction, Blocks.WATER.getDefaultState());
        rejected(test, () -> fixture.service.install(fixture.quest, fixture.plan), "Wet footprint");
        fixture.world.setBlockState(obstruction, Blocks.AIR.getDefaultState());
        fixture.world.setBlockState(camp.min().down(), Blocks.OAK_PLANKS.getDefaultState());
        rejected(test, () -> fixture.service.install(fixture.quest, fixture.plan), "Non-natural footing");
        fixture.prepareSupport();

        fixture.service.install(fixture.quest, fixture.plan);
        var replacement = new QuestAdventureLocations(fixture.world.getServer(), List.of(fixture.quest), fixture.journal);
        var blood = fixture.quest.nodes().get("camp").objectives().getFirst().interaction().site();
        test.assertTrue(replacement.resolve(blood).pos().equals(obstruction)
                && fixture.world.getBlockState(obstruction).isOf(Blocks.RED_WOOL), "Installed placement persists on disk");
        var accepted = new ArrayList<Boolean>();
        replacement.accept(fixture.quest, fixture.world, fixture.plan.get("village").origin(), () -> true, accepted::add);
        test.assertTrue(accepted.equals(List.of(true)), "Another run reuses the exact plan");
        rejected(test, () -> replacement.install(fixture.quest, fixture.plan), "Duplicate reservation");
        fixture.world.setBlockState(obstruction, Blocks.EMERALD_BLOCK.getDefaultState());
        replacement.accept(fixture.quest, fixture.world, fixture.plan.get("village").origin(), () -> true, accepted::add);
        test.assertTrue(accepted.equals(List.of(true, true)) && fixture.world.getBlockState(obstruction).isOf(Blocks.EMERALD_BLOCK),
                "Reuse preserves edits");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06a-recovery")
    public void detectsPartialPlacementAndNeverReplaysWrites(TestContext test) throws Exception {
        var fixture = new Fixture(test);
        var scene = new QuestAdventureLocations.Scene(fixture.quest.fingerprint(), false, fixture.plan);
        fixture.journal.write(new QuestLedger.Key(new UUID(0, 0), fixture.quest.id()), QuestAdventureLocations.encode(scene));
        var camp = fixture.plan.get("camp");
        var sample = camp.blocks().entrySet().iterator().next();
        fixture.world.setBlockState(sample.getKey(), sample.getValue());
        var replacement = new QuestAdventureLocations(fixture.world.getServer(), List.of(fixture.quest), fixture.journal);
        var report = replacement.verify(fixture.quest.id(), false, fixture.quest);
        test.assertTrue(report.contains("camp 1/" + camp.blocks().size() + " expected blocks")
                && !replacement.available(fixture.quest), "Prepared scene remains reserved and partial blocks are counted");
        rejected(test, () -> replacement.verify(fixture.quest.id(), true, fixture.quest), "Partial confirmation");
        test.assertTrue(QuestAdventureLocations.matches(fixture.world, camp) == 1, "No partial placement replay");
        fixture.plan.values().forEach(at -> at.blocks().forEach(fixture.world::setBlockState));
        replacement.verify(fixture.quest.id(), true, fixture.quest);
        var confirmed = new QuestAdventureLocations(fixture.world.getServer(), List.of(fixture.quest), fixture.journal);
        test.assertTrue(confirmed.available(fixture.quest), "Exact finished placement can be confirmed after interruption");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06a-personal")
    public void privateRouteReturnsToGiverAndPaysOnce(TestContext test) throws Exception {
        var quest = QuestJson.parse(source());
        var ledger = new QuestLedger();
        ledger.openJournal(new QuestJournal(folder(test).resolve("runs")));
        var engine = new QuestEngine(ledger, Map.of(quest.id(), quest));
        var owner = UUID.randomUUID();
        var outsider = UUID.randomUUID();
        var key = engine.key(owner, quest.id());
        test.assertTrue(engine.start(key, quest, EMPTY) && !engine.start(engine.key(outsider, quest.id()), quest, EMPTY),
                "A permanent scene is locked to one personal run at a time");
        var instance = ledger.run(key).instance;
        var clue = event(quest, "camp", instance);
        test.assertTrue(!engine.dispatch(outsider, clue) && engine.dispatch(owner, clue)
                && ledger.run(key).node.equals("document") && !engine.dispatch(owner, clue), "Only the owner advances and receipts are unique");
        test.assertTrue(engine.dispatch(owner, event(quest, "document", instance)) && ledger.run(key).node.equals("battle"),
                "The note starts the fight without an interim NPC");
        var run = ledger.run(key);
        ledger.update(key, run.update(run.progress, false, run.receipts, Map.of("guard", QuestEncounters.ISSUED)));
        var enemy = QuestScene.unique(instance, "battle", "enemy", "guard");
        test.assertTrue(engine.dispatch(owner, new QuestTypes.Event("kill", "minecraft:zombie", instance, enemy, "guard", enemy))
                && ledger.run(key).node.equals("return"), "A bound encounter clears the route to the giver");
        test.assertTrue(engine.choose(key, quest, instance, "return", 0, EMPTY)
                && !engine.choose(key, quest, instance, "return", 0, EMPTY), "Finish exactly once from the return node");
        var player = QuestHardeningTests.player(test, owner, false);
        java.util.function.BiPredicate<Long, Integer> reward =
                (sequence, crowns) -> QuestRewards.deliver(player, quest.id(), sequence, crowns);
        test.assertTrue(engine.claim(key, reward) && !engine.claim(key, reward)
                && QuestItemRewardTests.walletCrowns(player) == 4, "Award four crowns once");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe06a-cooperative")
    public void onePartySceneAndOneSharedProgressRecord(TestContext test) throws Exception {
        var json = QuestJson.document(source());
        json.addProperty("type", "COOPERATIVE");
        var partySpec = new com.google.gson.JsonObject();
        partySpec.addProperty("minPlayers", 2);
        partySpec.addProperty("maxPlayers", 2);
        json.add("party", partySpec);
        var quest = QuestJson.parse(json.toString());
        var fixture = new Fixture(test, quest);
        fixture.service.install(fixture.quest, fixture.plan);
        var ledger = new QuestLedger();
        ledger.openJournal(new QuestJournal(folder(test).resolve("party-runs")));
        var parties = new QuestParties(folder(test).resolve("parties.dat"), ledger);
        var leader = UUID.randomUUID();
        var member = UUID.randomUUID();
        parties.create(leader, 1);
        parties.invite(leader, member, 2);
        parties.respond(member, leader, true, 3);
        var engine = new QuestEngine(ledger, Map.of(quest.id(), fixture.quest), parties, ignored -> true);
        var key = engine.key(leader, quest.id());
        test.assertTrue(engine.start(leader, key, fixture.quest, EMPTY) && key.equals(engine.key(member, quest.id())),
                "Both players share the party run");
        var clue = event(fixture.quest, "camp", ledger.run(key).instance);
        test.assertTrue(engine.dispatch(member, clue) && engine.active(leader).get(key).node.equals("document")
                && !engine.dispatch(leader, clue) && fixture.service.registered().size() == 1, "One shared advance and one scene");
        test.complete();
    }

    private static QuestLocationSpec newSpec(QuestLocationSpec old, Map<String, BlockPos> points) {
        return new QuestLocationSpec(old.id(), old.name(), points, old.existing(), old.structure(), old.from(),
                old.minDistance(), old.maxDistance(), old.biomes());
    }

    private static QuestTypes.Event event(QuestDefinition quest, String node, UUID instance) {
        var interaction = quest.nodes().get(node).objectives().getFirst().interaction();
        return new QuestTypes.Event(interaction.type(), interaction.id(), instance, null, null,
                QuestScene.unique(instance, node, interaction.type(), interaction.id()));
    }

    private static String source() throws Exception {
        try (var stream = QuestAdventureLocationTests.class.getResourceAsStream("/witchersbestiary/quests/roadside_trail.json")) {
            return QuestCatalog.readSource(Objects.requireNonNull(stream));
        }
    }

    private static Path folder(TestContext test) throws Exception {
        return Files.createTempDirectory(test.getWorld().getServer().getSavePath(WorldSavePath.ROOT), "qe06a-test-");
    }

    @FunctionalInterface private interface Checked { void run() throws Exception; }

    private static void rejected(TestContext test, Checked action, String diagnostic) throws Exception {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        test.assertTrue(false, "Expected rejection: " + diagnostic);
    }

    private static final class Fixture {
        final QuestDefinition quest;
        final ServerWorld world;
        final QuestJournal journal;
        final QuestAdventureLocations service;
        final Map<String, QuestAdventureLocations.Location> plan = new LinkedHashMap<>();

        Fixture(TestContext test) throws Exception { this(test, QuestJson.parse(source())); }

        Fixture(TestContext test, QuestDefinition original) throws Exception {
            world = test.getWorld();
            var json = QuestJson.document(source());
            json.addProperty("type", original.scope().name());
            if (original.party() != null) {
                var size = new com.google.gson.JsonObject();
                size.addProperty("minPlayers", original.party().minPlayers());
                size.addProperty("maxPlayers", original.party().maxPlayers());
                json.add("party", size);
            }
            for (var row : json.getAsJsonArray("locations")) {
                var distance = row.getAsJsonObject().getAsJsonObject("distance");
                if (distance == null) continue;
                distance.addProperty("min", 32);
                distance.addProperty("max", 64);
            }
            quest = QuestJson.parse(json.toString());
            journal = new QuestJournal(folder(test).resolve("scenes"));
            service = new QuestAdventureLocations(world.getServer(), List.of(quest), journal);
            var base = test.getAbsolutePos(BlockPos.ORIGIN);
            var origin = new BlockPos((base.getX() & ~15) + 7, 72 + 24 * fixtureIndex++, (base.getZ() & ~15) + 7);
            for (var spec : quest.locations().values()) {
                var template = spec.structure() == null ? null : QuestStructure.load(world.getServer(), spec.structure());
                plan.put(spec.id(), QuestAdventureLocations.layout(QuestAdventureLocations.dimension(world),
                        spec, origin, BlockRotation.CLOCKWISE_90, template));
                origin = origin.east(32);
            }
            prepareSupport();
        }

        void prepareSupport() {
            for (var at : plan.values()) {
                if (at.blocks().isEmpty()) continue;
                for (var pos : BlockPos.iterate(at.min().down(4), at.max().withY(at.min().getY() - 1))) {
                    world.setBlockState(pos, Blocks.STONE.getDefaultState());
                }
            }
        }
    }
}
