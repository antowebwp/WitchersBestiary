package com.witchersbestiary.quest;

import java.util.*;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

final class QuestDirector {
    record Topic(QuestDefinition quest, QuestOfferRegistry.Offer offer) {}
    record Topics(List<Topic> stories, boolean preparing) {}
    record Weighted<T>(T value, int weight) {}
    private record Candidate(QuestDefinition quest, QuestLedger.Key key, String state, boolean manual) {
        boolean ready() { return state.equals("READY"); }
        boolean preparing() { return state.equals("PREPARING"); }
    }
    private record Member(QuestTypes.Context context, Map<String, QuestHistory.Completion> history, List<String> recent) {}
    private record Selection(List<Topic> topics, boolean preparing, boolean requested) {}

    private final MinecraftServer server;
    private final Map<String, QuestDefinition> catalog;
    private final QuestLedger ledger;
    private final QuestEngine engine;
    private final QuestAdventureLocations locations;
    private final QuestOfferRegistry offers;
    private final Map<String, List<QuestDefinition>> pools;
    private static final boolean PROFILE = Boolean.getBoolean("wb.director.profile");
    private String metrics = "No selections yet";

    QuestDirector(MinecraftServer server, Map<String, QuestDefinition> catalog, QuestLedger ledger, QuestEngine engine,
                  QuestAdventureLocations locations, Collection<QuestNpc> profiles) {
        this.server = server;
        this.catalog = catalog;
        this.ledger = ledger;
        this.engine = engine;
        this.locations = locations;
        offers = QuestOfferRegistry.get(server);
        var indexed = new HashMap<String, List<QuestDefinition>>();
        for (var npc : profiles) if (npc.pool() != null && !indexed.containsKey(npc.id())) {
            indexed.put(npc.id(), catalog.values().stream().filter(quest -> npc.pool().selects(quest, npc.entity(), npc.tag()))
                    .sorted(Comparator.comparing(QuestDefinition::id)).limit(64).toList());
        }
        pools = Map.copyOf(indexed);
    }

    static QuestHistory.Origin origin(Entity entity) {
        return new QuestHistory.Origin(QuestDirectorRules.Source.STORY_NPC, entity.getUuid());
    }

    private static QuestOfferRegistry.Key key(QuestLedger.Owner owner, Entity entity, QuestNpc npc) {
        return new QuestOfferRegistry.Key(owner, origin(entity), npc.id());
    }

    private Member member(UUID id) {
        var player = server.getPlayerManager().getPlayer(id);
        var history = ledger.history(id);
        return new Member(player == null ? null : QuestServer.context(player, null), history, QuestHistory.recent(history, 16));
    }

    private Candidate evaluate(ServerPlayerEntity player, Entity entity, QuestDefinition quest, boolean manual,
                               Map<UUID, Member> subjects, long now) {
        var id = player.getUuid();
        var key = engine.key(id, quest.id());
        var state = engine.offer(id, key, quest, subjects.computeIfAbsent(id, this::member).context(), false);
        if (state != QuestEngine.Offer.AVAILABLE) return new Candidate(quest, key, state.name(), manual);
        var rules = quest.director();
        if (!rules.dimensions().isEmpty() && !rules.dimensions().contains(QuestAdventureLocations.dimension(entity.getWorld())))
            return new Candidate(quest, key, "DIMENSION", manual);
        for (var person : engine.roster(key)) {
            var member = subjects.computeIfAbsent(person, this::member);
            var reason = QuestHistory.restriction(quest, member.history(), now, manual, member.recent());
            if (reason != null) return new Candidate(quest, key, reason, manual);
            if (member.context() == null || !QuestEngine.meets(quest.requirements(), member.context()))
                return new Candidate(quest, key, "REQUIREMENTS", manual);
        }
        if (quest.location() != null && QuestServer.location(server, quest.id()) == null)
            return new Candidate(quest, key, "REQUIRES_OPERATOR", manual);
        if (quest.locations().isEmpty()) return new Candidate(quest, key, "READY", manual);
        var status = locations.status(quest, player.getServerWorld(), entity.getBlockPos());
        return new Candidate(quest, key, switch (status) {
            case AVAILABLE, PREPARING -> "PREPARING";
            case READY -> "READY";
            case BLOCKED_REQUIRES_OPERATOR -> "REQUIRES_OPERATOR";
            case TEMPORARILY_UNAVAILABLE -> "TEMPORARILY_UNAVAILABLE";
        }, manual);
    }

    Topics topics(ServerPlayerEntity player, Entity entity, QuestNpc npc, Predicate<QuestDefinition> allowed) {
        long start = System.nanoTime(), now = System.currentTimeMillis();
        var definitions = pools.getOrDefault(npc.id(), List.of());
        var subjects = new HashMap<UUID, Member>();
        long allocatedBefore = historyAllocation();
        subjects.put(player.getUuid(), member(player.getUuid()));
        long allocatedAfter = historyAllocation();
        long historyTime = System.nanoTime() - start;
        long eligibilityStart = System.nanoTime();
        var active = new ArrayList<Topic>();
        var eligible = new LinkedHashMap<QuestOfferRegistry.Key, List<Candidate>>();
        for (var quest : definitions) {
            if (!allowed.test(quest)) continue;
            var candidate = evaluate(player, entity, quest, false, subjects, now);
            switch (candidate.state()) {
                case "ACTIVE", "PAUSED", "PENDING_REWARD", "CHANGED" -> active.add(new Topic(quest, null));
                case "MANUAL_ONLY", "RECENT" -> {
                    if (npc.pool().manual()) candidate = evaluate(player, entity, quest, true, subjects, now);
                }
                default -> { }
            }
            if (candidate.ready() || candidate.preparing())
                eligible.computeIfAbsent(key(candidate.key().owner(), entity, npc), ignored -> new ArrayList<>()).add(candidate);
        }
        long eligibility = System.nanoTime() - eligibilityStart;
        long refreshStart = System.nanoTime();
        boolean requested = false, preparing = false;
        for (var entry : eligible.entrySet()) {
            var selected = select(entry.getKey(), entry.getValue(), npc.pool(), player, entity, subjects, now, !requested);
            active.addAll(selected.topics());
            preparing |= selected.preparing();
            requested |= selected.requested();
        }
        long finished = System.nanoTime();
        metrics = String.format(Locale.ROOT,
                "candidates=%d requests=%d histories=%d entries=%d history=%.3fms historyAlloc=%dB eligibility=%.3fms refresh=%.3fms total=%.3fms avgTick=%.2fms",
                definitions.size(), requested ? 1 : 0, subjects.size(), subjects.values().stream().mapToInt(m -> m.history().size()).sum(),
                historyTime / 1e6, allocatedAfter - allocatedBefore, eligibility / 1e6, (finished - refreshStart) / 1e6,
                (finished - start) / 1e6, server.getAverageTickTime());
        if (PROFILE) QuestServer.LOG.info("Quest Director: {}", metrics);
        return new Topics(List.copyOf(active), preparing);
    }

    private Selection select(QuestOfferRegistry.Key key, List<Candidate> candidates, QuestStoryPool pool,
                             ServerPlayerEntity player, Entity entity, Map<UUID, Member> members, long now, boolean mayRequest) {
        var old = offers.get(key);
        var roster = engine.roster(candidates.getFirst().key());
        boolean stable = old != null && old.expires() > now && old.roster().equals(roster);
        long expires = stable ? old.expires() : now + pool.ttlMinutes() * 60_000L;
        var byId = new LinkedHashMap<String, Candidate>();
        candidates.forEach(candidate -> byId.put(candidate.quest().id(), candidate));
        var saved = new ArrayList<QuestOfferRegistry.Offer>();
        String pending = stable && byId.containsKey(old.pending()) ? old.pending() : null;
        String fallback = pending == null ? null : old.fallback();
        if (stable) for (var offer : old.offers()) {
            var candidate = byId.get(offer.quest());
            if (candidate == null || candidate.manual() != offer.manual()
                    || !candidate.quest().fingerprint().equals(offer.fingerprint())) continue;
            // Keep the same slot and ID while the placement cache is reacquired.
            String layout = candidate.ready() ? locations.directorLayout(candidate.quest(), player.getServerWorld(), entity.getBlockPos())
                    : offer.layout();
            saved.add(layout.equals(offer.layout()) ? offer : new QuestOfferRegistry.Offer(offer.id(), offer.quest(),
                    offer.fingerprint(), offer.manual(), layout));
            byId.remove(offer.quest());
            if (candidate.preparing() && pending == null) pending = offer.quest();
            if (candidate.ready() && offer.quest().equals(pending)) {
                pending = null;
                fallback = null;
            }
        }
        var recent = new ArrayList<>(old == null ? List.<String>of() : old.recent());
        var histories = roster.stream().map(members::get).toList();
        var scales = new HashMap<String, QuestPlacementRules.Size>();
        java.util.function.Function<String, QuestPlacementRules.Size> scale = id -> {
            if (!scales.containsKey(id)) {
                var quest = catalog.get(id);
                scales.put(id, quest == null ? null : locations.directorScale(quest, player.getServerWorld(), entity.getBlockPos()));
            }
            return scales.get(id);
        };
        Random random = null;
        for (boolean manual : new boolean[]{false, true}) {
            if (manual && !pool.manual()) continue;
            long count = saved.stream().filter(offer -> offer.manual() == manual).count();
            var preferred = byId.get(pending);
            if (preferred != null && preferred.ready() && preferred.manual() == manual) {
                int replace = fallbackSlot(saved, fallback, manual);
                if (count < pool.count() || replace >= 0) {
                    var offer = create(preferred, player, entity);
                    if (count < pool.count()) {
                        saved.add(offer);
                        count++;
                    } else saved.set(replace, offer);
                    remember(recent, pending);
                    byId.remove(pending);
                    pending = null;
                    fallback = null;
                }
            }
            while (count < pool.count()) {
                boolean allowPreparation = pending == null;
                var options = byId.values().stream()
                        .filter(candidate -> candidate.manual() == manual && (candidate.ready() || allowPreparation))
                        .map(candidate -> new Weighted<>(candidate, weightFor(candidate.quest(), histories, catalog, recent, scale))).toList();
                if (options.isEmpty()) break;
                if (random == null) random = new Random(server.getOverworld().getRandom().nextLong());
                var choice = draw(options, random);
                String id = choice.quest().id();
                byId.remove(id);
                if (choice.preparing()) {
                    pending = id;
                    continue;
                }
                saved.add(create(choice, player, entity));
                remember(recent, id);
                count++;
                if (count == pool.count() && pendingInMode(candidates, pending, manual))
                    fallback = id;
            }
        }
        boolean requested = false;
        if (mayRequest && pending != null) {
            var quest = catalog.get(pending);
            var world = player.getServerWorld();
            var owner = engine.key(player.getUuid(), quest.id());
            requested = locations.prewarm(quest, world, entity.getBlockPos(), () -> !player.isRemoved() && player.isAlive()
                    && entity.isAlive() && player.getServerWorld() == world && player.squaredDistanceTo(entity) <= 144
                    && owner.equals(engine.key(player.getUuid(), quest.id())) && engine.roster(owner).equals(roster), true);
        }
        var visibleIds = new HashSet<String>();
        candidates.stream().filter(Candidate::ready).forEach(candidate -> visibleIds.add(candidate.quest().id()));
        offers.put(key, new QuestOfferRegistry.Batch(expires, roster, saved, pending, fallback, recent));
        return new Selection(saved.stream().filter(offer -> visibleIds.contains(offer.quest()))
                .map(offer -> new Topic(catalog.get(offer.quest()), offer)).toList(), pending != null, requested);
    }

    private static boolean pendingInMode(List<Candidate> candidates, String id, boolean manual) {
        return id != null && candidates.stream().anyMatch(candidate -> candidate.quest().id().equals(id) && candidate.manual() == manual);
    }

    private static int fallbackSlot(List<QuestOfferRegistry.Offer> saved, String id, boolean manual) {
        if (id != null) for (int i = 0; i < saved.size(); i++) {
            var offer = saved.get(i);
            if (offer.quest().equals(id) && offer.manual() == manual) return i;
        }
        return -1;
    }

    private QuestOfferRegistry.Offer create(Candidate candidate, ServerPlayerEntity player, Entity entity) {
        var quest = candidate.quest();
        return new QuestOfferRegistry.Offer(UUID.randomUUID(), quest.id(), quest.fingerprint(), candidate.manual(),
                locations.directorLayout(quest, player.getServerWorld(), entity.getBlockPos()));
    }

    private static void remember(List<String> recent, String id) {
        recent.remove(id);
        recent.addFirst(id);
        if (recent.size() > 16) recent.removeLast();
    }

    String fixed(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest, boolean prepare) {
        if (!quest.director().sources().contains(QuestDirectorRules.Source.STORY_NPC)) return "WRONG_SOURCE";
        var candidate = evaluate(player, entity, quest, false, new HashMap<>(), System.currentTimeMillis());
        if (prepare && candidate.preparing()) {
            var world = player.getServerWorld();
            locations.prewarm(quest, world, entity.getBlockPos(), () -> player.isAlive() && !player.isRemoved()
                    && entity.isAlive() && npc.matches(entity) && player.getServerWorld() == world
                    && player.squaredDistanceTo(entity) <= 144, true);
        }
        return candidate.state();
    }

    boolean accepts(ServerPlayerEntity player, Entity entity, QuestDefinition quest, QuestNpc npc, QuestOfferRegistry.Offer offer) {
        if (offer == null || !quest.id().equals(offer.quest()) || !quest.fingerprint().equals(offer.fingerprint())
                || !npc.pool().selects(quest, npc.entity(), npc.tag()) || offer.manual() && !npc.pool().manual()) return false;
        var owner = engine.key(player.getUuid(), quest.id());
        var batch = offers.get(key(owner.owner(), entity, npc));
        long now = System.currentTimeMillis();
        return batch != null && batch.expires() > now && batch.roster().equals(engine.roster(owner))
                && batch.offers().contains(offer) && evaluate(player, entity, quest, offer.manual(), new HashMap<>(), now).ready();
    }

    String explain(ServerPlayerEntity player, Entity entity, QuestDefinition quest, boolean manual) {
        if (!quest.director().sources().contains(QuestDirectorRules.Source.STORY_NPC)) return "WRONG_SOURCE";
        return evaluate(player, entity, quest, manual, new HashMap<>(), System.currentTimeMillis()).state();
    }

    List<String> eligibility(ServerPlayerEntity player, Entity entity, QuestNpc profile) {
        var subjects = new HashMap<UUID, Member>();
        long now = System.currentTimeMillis();
        return pools.getOrDefault(profile.id(), List.of()).stream().map(quest ->
                quest.id() + " " + (QuestEngine.meets(profile.requirements(), QuestServer.context(player, null))
                        ? evaluate(player, entity, quest, false, subjects, now).state() : "NPC_REQUIREMENTS")).toList();
    }

    List<String> inspect(ServerPlayerEntity player, Entity entity, boolean refresh) {
        var keys = new LinkedHashSet<QuestOfferRegistry.Key>();
        var provider = origin(entity);
        keys.addAll(offers.keys(new QuestLedger.Owner(player.getUuid(), false), provider));
        catalog.values().stream().filter(quest -> quest.party() != null).findFirst().ifPresent(quest ->
                keys.addAll(offers.keys(engine.key(player.getUuid(), quest.id()).owner(), provider)));
        if (refresh) keys.forEach(offers::refresh);
        return keys.stream().map(key -> key + " " + offers.get(key)).toList();
    }

    String metrics() { return metrics; }

    private static long historyAllocation() {
        if (PROFILE && java.lang.management.ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean
                && bean.isThreadAllocatedMemoryEnabled()) return bean.getCurrentThreadAllocatedBytes();
        return 0;
    }

    static int weight(QuestDefinition quest, List<Map<String, QuestHistory.Completion>> histories,
                      Map<String, QuestDefinition> catalog, Collection<String> recentOffers) {
        return weightFor(quest, histories.stream()
                .map(history -> new Member(null, history, QuestHistory.recent(history, 4))).toList(), catalog, recentOffers, ignored -> null);
    }

    private static int weightFor(QuestDefinition quest, List<Member> members,
                                 Map<String, QuestDefinition> catalog, Collection<String> recentOffers,
                                 java.util.function.Function<String, QuestPlacementRules.Size> scale) {
        var size = scale.apply(quest.id());
        double sum = 0;
        var current = quest.director();
        for (var member : members) {
            double repetition = 0;
            for (var id : member.recent().stream().limit(4).toList()) {
                var past = catalog.get(id);
                if (past == null) continue;
                var previous = past.director();
                if (!Collections.disjoint(previous.themes(), current.themes())) repetition += .4;
                if (!Collections.disjoint(previous.mechanics(), current.mechanics())) repetition += .3;
                if (previous.category().equals(current.category())) repetition += .2;
                if (previous.journey() == current.journey()) repetition += .1;
                if (size != null && size == scale.apply(id)) repetition += .15;
                if (Math.abs(previous.estimatedMinutes() - current.estimatedMinutes()) <= 5) repetition += .1;
            }
            sum += (member.history().containsKey(quest.id()) ? 1 : 3) / (1 + repetition);
        }
        return Math.max(1, (int) Math.round(100 * current.weight() * sum / Math.max(1, members.size())
                * (recentOffers.contains(quest.id()) ? .75 : 1)));
    }

    static <T> T draw(List<Weighted<T>> candidates, RandomGenerator random) {
        int ticket = random.nextInt(candidates.stream().mapToInt(Weighted::weight).sum());
        for (var candidate : candidates) {
            ticket -= candidate.weight();
            if (ticket < 0) return candidate.value();
        }
        throw new IllegalStateException("Invalid weighted candidates");
    }
}
