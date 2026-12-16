package com.witchersbestiary.quest;

import java.util.*;

/** Mutations are confined to the owning Minecraft server thread. */
final class QuestEngine {
    private static final int MAX_ACTIVE = 32;

    enum Offer { AVAILABLE, ACTIVE, PAUSED, BUSY, FINISHED, PENDING_REWARD, REQUIREMENTS, CHANGED, LIMIT, UNAVAILABLE, NO_PARTY, LEADER_ONLY, PARTY_SIZE, PARTY_OFFLINE, PARTY_ACTIVE, PARTY_NOT_ENROLLED }

    private final QuestLedger ledger;
    private final Map<String, QuestDefinition> definitions;

    private final QuestParties parties;
    private final java.util.function.Predicate<UUID> online;
    private final Set<QuestLedger.Key> pendingPause = new HashSet<>();
    interface ProgressListener {
        void updated(QuestLedger.Key key, QuestLedger.Run previous, QuestLedger.Run current);
    }

    private ProgressListener progressListener = (key, previous, current) -> {};

    QuestEngine(QuestLedger ledger, Map<String, QuestDefinition> definitions) {
        this(ledger, definitions, null, id -> false);
    }

    QuestEngine(QuestLedger ledger, Map<String, QuestDefinition> definitions, QuestParties parties,
                java.util.function.Predicate<UUID> online) {
        this.parties = parties;
        this.online = online;
        this.ledger = ledger;
        this.definitions = Map.copyOf(definitions);
    }

    QuestParties parties() { return parties; }

    boolean canEnroll(UUID actor, QuestDefinition definition, QuestTypes.Context context) {
        return ledger.writable() && actorOnline(actor) && meets(definition.requirements(), context)
                && (definition.repeatable() || !ledger.history(actor).containsKey(definition.id()))
                && QuestHistory.restriction(definition, ledger.history(actor), System.currentTimeMillis(), true) == null;
    }

    void onProgress(ProgressListener listener) {
        progressListener = listener;
    }

    QuestLedger.Key key(UUID actor, String quest) {
        var party = parties == null ? null : parties.of(actor);
        var definition = definitions.get(quest);
        if (party != null && ((definition != null && definition.party() != null)
                || ledger.active(party.owner()).containsKey(quest))) return new QuestLedger.Key(party.id(), quest, true);
        return new QuestLedger.Key(actor, quest);
    }

    Map<QuestLedger.Key, QuestLedger.Run> active(UUID actor) {
        var runs = new LinkedHashMap<QuestLedger.Key, QuestLedger.Run>();
        ledger.active(actor).forEach((id, run) -> runs.put(new QuestLedger.Key(actor, id), run));
        var party = parties == null ? null : parties.of(actor);
        if (party != null) ledger.active(party.owner()).forEach((id, run) -> {
            if (run.participants.contains(actor)) runs.put(new QuestLedger.Key(party.id(), id, true), run);
        });
        return runs;
    }

    boolean leader(UUID actor, QuestLedger.Key key) {
        if (!key.party()) return key.player().equals(actor);
        var party = parties == null ? null : parties.byId(key.player());
        return party != null && party.leader().equals(actor);
    }

    boolean quorum(QuestLedger.Key key, QuestLedger.Run run, UUID disconnecting) {
        if (!key.party()) return true;
        var party = parties == null ? null : parties.byId(key.player());
        var definition = definitions.get(key.quest());
        return party != null && parties.writable() && party.members().containsAll(run.participants)
                && compatible(run, definition) && definition.party() != null
                && run.participants.stream().filter(id -> !id.equals(disconnecting) && online.test(id)).count()
                >= definition.party().minPlayers();
    }

    boolean actorOnline(UUID actor) { return online.test(actor); }

    boolean running(QuestLedger.Key key, QuestLedger.Run run) {
        return run != null && !run.paused && !run.itemPending() && !pendingPause.contains(key) && quorum(key, run, null);
    }

    boolean reconcile(QuestLedger.Key key, QuestLedger.Run run, UUID disconnecting) {
        if (!run.paused && (!quorum(key, run, disconnecting) || pendingPause.contains(key))) {
            pendingPause.add(key);
            if (ledger.update(key, run.pauseForQuorum())) {
                pendingPause.remove(key);
                return true;
            }
        }
        return false;
    }

    void forget(QuestLedger.Key key) { pendingPause.remove(key); }

    Offer offer(QuestLedger.Key key, QuestDefinition definition, QuestTypes.Context context) {
        return offer(key.player(), key, definition, context);
    }

    Offer offer(UUID actor, QuestLedger.Key key, QuestDefinition definition, QuestTypes.Context context) {
        return offer(actor, key, definition, context, true);
    }

    Offer offer(UUID actor, QuestLedger.Key key, QuestDefinition definition, QuestTypes.Context context, boolean verifyHistory) {
        if (!ledger.writable()) return Offer.UNAVAILABLE;
        if ((definition.party() != null) != key.party()) return Offer.NO_PARTY;
        var run = ledger.run(key);
        var result = ledger.result(key);
        if (key.party()) {
            var party = parties == null ? null : parties.byId(key.player());
            if (party == null || !parties.writable() || !party.members().contains(actor)) return Offer.UNAVAILABLE;
            if (run != null) return run.participants.contains(actor) ? activeOffer(key, run, definition) : Offer.PARTY_NOT_ENROLLED;
            if (result != null && result.pending(actor)) return Offer.PENDING_REWARD;
            if (result != null && !definition.repeatable()) return Offer.FINISHED;
            if (!leader(actor, key)) return Offer.LEADER_ONLY;
            if (party.members().size() < definition.party().minPlayers()
                    || party.members().size() > definition.party().maxPlayers()) return Offer.PARTY_SIZE;
            if (!party.members().stream().allMatch(online)) return Offer.PARTY_OFFLINE;
            var waiting = parties.lobby(party);
            if (parties.active(party) || waiting != null && !waiting.quest().equals(definition.id()))
                return Offer.PARTY_ACTIVE;
            if (definition.location() != null && ledger.activePartyQuest(definition.id())) return Offer.BUSY;
        } else {
            if (!leader(actor, key)) return Offer.UNAVAILABLE;
            if (run != null) return activeOffer(key, run, definition);
        }
        if (result != null && !result.delivered()) return key.party() ? Offer.PARTY_ACTIVE : Offer.PENDING_REWARD;
        if (result != null && !definition.repeatable()) return Offer.FINISHED;
        if (definition.lock() != null && ledger.owner(definition.lock()) != null) return Offer.BUSY;
        if (ledger.active(key.owner()).size() >= MAX_ACTIVE) return Offer.LIMIT;
        if (verifyHistory && definition.director().enabled() && roster(key).stream().anyMatch(member ->
                QuestHistory.restriction(definition, ledger.history(member), System.currentTimeMillis(), true) != null))
            return Offer.REQUIREMENTS;
        return meets(definition.requirements(), context) ? Offer.AVAILABLE : Offer.REQUIREMENTS;
    }

    private Offer activeOffer(QuestLedger.Key key, QuestLedger.Run run, QuestDefinition definition) {
        if (!compatible(run, definition)) return Offer.CHANGED;
        return running(key, run) ? Offer.ACTIVE : Offer.PAUSED;
    }

    boolean start(QuestLedger.Key key, QuestDefinition definition, QuestTypes.Context context) {
        return start(key.player(), key, definition, context);
    }

    Set<UUID> roster(QuestLedger.Key key) {
        var party = key.party() && parties != null ? parties.byId(key.player()) : null;
        return key.party() ? party == null ? Set.of() : party.members() : Set.of(key.player());
    }

    boolean start(UUID actor, QuestLedger.Key key, QuestDefinition definition, QuestTypes.Context context) {
        return start(actor, key, definition, context, null);
    }

    boolean start(UUID actor, QuestLedger.Key key, QuestDefinition definition, QuestTypes.Context context, QuestHistory.Origin origin) {
        if (offer(actor, key, definition, context) != Offer.AVAILABLE) return false;
        var party = key.party() ? parties.byId(key.player()) : null;
        var roster = party == null ? Set.<UUID>of() : party.members();
        var participation = QuestParticipation.EMPTY;
        var lobby = parties == null ? null : parties.lobby(party);
        if (definition.party() != null && definition.party().lobby() != null) {
            if (lobby == null || !definition.id().equals(lobby.quest())
                    || !definition.fingerprint().equals(lobby.fingerprint())
                    || definition.party().lobby().requireReady()
                    && !parties.consent(lobby).all(roster, definition.party().minPlayers())) return false;
            var slots = new ArrayList<>(new TreeSet<>(roster));
            slots.remove(actor);
            slots.addFirst(actor);
            for (int i = 0; i < slots.size(); i++)
                participation = participation.record(slots.get(i), 0, 0, null, "slot/" + (i + 1));
        } else if (lobby != null) return false;
        return ledger.start(key, new QuestLedger.Run(UUID.randomUUID(), definition.fingerprint(), definition.revision(), definition.lock(),
                definition.start(), new int[definition.nodes().get(definition.start()).objectives().size()],
                definition.prologue() == null ? Map.of() : Map.of("f_accepted", "true"),
                false, Set.of(), Map.of(), false, roster, null, participation, origin));
    }

    void recoverPrologueFlag(UUID player) {
        for (var entry : active(player).entrySet()) {
            var key = entry.getKey();
            var run = entry.getValue();
            var definition = definitions.get(key.quest());
            if (key.party() || !compatible(run, definition) || definition.prologue() == null || run.flags.containsKey("f_accepted")) continue;
            var flags = new HashMap<>(run.flags);
            flags.put("f_accepted", "true");
            ledger.update(key, run.withFlags(flags));
        }
    }

    boolean dispatch(UUID player, QuestTypes.Event event) {
        boolean applied = false;
        for (var entry : active(player).entrySet()) {
            var run = entry.getValue();
            var key = entry.getKey();
            var definition = definitions.get(key.quest());
            if (!compatible(run, definition) || !running(key, run)
                    || (event.instance() != null && !run.instance.equals(event.instance()))) continue;
            if (key.party() && !actorOnline(player)) continue;
            if (event.type().equals("kill") && event.instance() != null) {
                if (event.qualifier() == null || !QuestEncounters.active(run.enemies.get(event.qualifier()))) continue;
                var expected = QuestScene.unique(run.instance, run.node, "enemy", event.qualifier());
                if (!expected.equals(event.subject()) || !expected.equals(event.receipt())) continue;
            }
            var node = definition.nodes().get(run.node);
            UUID receipt = event.receipt();
            if (event.type().equals("talk_to_npc")) {
                receipt = QuestScene.unique(run.instance, run.node, "talk", event.target()+"/"+event.subject()+"/"+event.qualifier());
            }
            if (receipt != null && run.receipts.contains(receipt)) continue;

            int[] progress = null;
            var flags = run.flags;
            for (int i = 0; i < node.objectives().size(); i++) {
                var objective = node.objectives().get(i);
                if (progress(run, node, i) < objective.count() && objective.matches().test(event)
                        && unlocked(run, node, objective.interaction())) {
                    if (progress == null) progress = run.progress.clone();
                    progress[i]++;
                    if (objective.remember() != null) {
                        if (flags == run.flags) flags = new HashMap<>(flags);
                        flags.put(objective.remember(), "true");
                    }
                }
            }
            var enemies = run.enemies;
            if (event.type().equals("kill") && event.instance() != null && event.qualifier() != null
                    && QuestEncounters.active(enemies.get(event.qualifier()))) {
                enemies = new HashMap<>(enemies);
                enemies.put(event.qualifier(), QuestEncounters.DEFEATED);
            }
            if (progress == null && enemies == run.enemies) continue;
            var receipts = new HashSet<>(run.receipts);
            if (receipt != null) receipts.add(receipt);
            var updated = run.update(progress == null ? run.progress : progress, false, receipts, enemies).withFlags(flags);
            if (key.party() && (progress != null || enemies != run.enemies)) {
                int kills = enemies != run.enemies ? 1 : 0;
                updated = updated.cooperative(run.participants, run.ballot, run.participation.record(player, 0, kills,
                        kills > 0 ? run.node : null, event.type()));
            }
            if (node.autoAdvance() && ready(updated, node)
                    && encountersDefeated(updated, node)) {
                var choice = node.choices().getFirst();
                var nextFlags = new HashMap<>(updated.flags);
                choice.actions().forEach(action -> action.apply(nextFlags));
                updated = next(definition, updated, choice.next(), nextFlags);
            }
            if (ledger.update(key, updated)) {
                applied = true;
                progressListener.updated(key, run, updated);
            }
        }
        return applied;
    }

    private static boolean encountersDefeated(QuestLedger.Run run, QuestDefinition.Node node) {
        return node.encounters().stream().allMatch(spawn -> QuestEncounters.DEFEATED.equals(run.enemies.get(spawn.tag())));
    }

    static boolean unlocked(QuestLedger.Run run, QuestDefinition.Node node, QuestScene.Interaction entry) {
        if (entry == null || entry.order() == 0) return true;
        for (int i = 0; i < node.objectives().size(); i++) {
            var other = node.objectives().get(i).interaction();
            if (other != null && other.order() > 0 && other.order() < entry.order()
                    && progress(run, node, i) < node.objectives().get(i).count()) return false;
        }
        return true;
    }

    boolean pause(QuestLedger.Key key, boolean recentCombat) {
        var run = ledger.run(key);
        var definition = definitions.get(key.quest());
        if (recentCombat || !running(key, run) || !compatible(run, definition)) return false;
        var node = definition.nodes().get(run.node);
        if (!node.checkpoint() || node.encounters().stream().anyMatch(e ->
                !QuestEncounters.DEFEATED.equals(run.enemies.get(e.tag())))) return false;
        return ledger.update(key, run.update(run.progress, true, run.receipts, run.enemies));
    }

    boolean resume(QuestLedger.Key key) {
        var run = ledger.run(key);
        return run != null && run.paused && quorum(key, run, null) && compatible(run, definitions.get(key.quest()))
                && ledger.update(key, run.update(run.progress, false, run.receipts, run.enemies));
    }

    static boolean compatible(QuestLedger.Run run, QuestDefinition definition) {
        if (run == null || definition == null || !definition.accepts(run.fingerprint)) return false;
        var node = definition.nodes().get(run.node);
        return node != null && node.objectives().size() == run.progress.length;
    }

    static int progress(QuestLedger.Run run, QuestDefinition.Node node, int index) {
        var goal = node.objectives().get(index);
        return goal.remember() != null && "true".equals(run.flags.get(goal.remember())) ? goal.count() : run.progress[index];
    }

    static int completedObjectives(QuestLedger.Run run, QuestDefinition.Node node) {
        int completed = 0;
        for (int i = 0; i < run.progress.length; i++) {
            var goal = node.objectives().get(i);
            if (!goal.optional() && progress(run, node, i) >= goal.count()) completed++;
        }
        return completed;
    }

    static boolean ready(QuestLedger.Run run, QuestDefinition.Node node) {
        return cluesRead(run, node) == node.personalClues().size() && completedObjectives(run, node) >= node.minimumObjectives() && node.encounters().stream()
                .filter(QuestEncounters.Spawn::defeatAll)
                .allMatch(spawn -> QuestEncounters.DEFEATED.equals(run.enemies.get(spawn.tag())));
    }

    static int cluesRead(QuestLedger.Run run, QuestDefinition.Node node) {
        return (int) node.personalClues().stream().filter(clue -> run.participants.stream().anyMatch(
                player -> hasActivity(run, player, clueKey(run.node, clue)))).count();
    }

    static boolean hasActivity(QuestLedger.Run run, UUID actor, String activity) {
        return run.participation.stats().getOrDefault(actor, QuestParticipation.Stats.EMPTY).activities().contains(activity);
    }

    static String clueKey(String node, QuestDefinition.PersonalClue clue) {
        return "clue/" + node + "/" + clue.id();
    }

    boolean readClue(UUID actor, QuestLedger.Key key, QuestDefinition definition, UUID instance,
                     String node, QuestDefinition.PersonalClue clue) {
        var run = ledger.run(key);
        if (!key.party() || !running(key, run) || !compatible(run, definition) || !run.instance.equals(instance)
                || !run.node.equals(node) || !run.participants.contains(actor) || !actorOnline(actor)
                || !definition.nodes().get(node).personalClues().contains(clue)
                || !hasActivity(run, actor, "slot/" + clue.slot())) return false;
        String activity = clueKey(node, clue);
        if (hasActivity(run, actor, activity)) return true;
        var updated = run.cooperative(run.participants, run.ballot,
                run.participation.record(actor, 0, 0, null, activity));
        if (!ledger.update(key, updated)) return false;
        progressListener.updated(key, run, updated);
        return true;
    }

    static boolean meets(List<java.util.function.Predicate<QuestTypes.Context>> conditions, QuestTypes.Context context) {
        return conditions.stream().allMatch(condition -> condition.test(context));
    }

    boolean choose(QuestLedger.Key key, QuestDefinition definition, UUID instance, String nodeId, int index,
                   QuestTypes.Context context) {
        return choose(key.player(), key, definition, instance, nodeId, index, context);
    }

    boolean choose(UUID actor, QuestLedger.Key key, QuestDefinition definition, UUID instance, String nodeId, int index,
                   QuestTypes.Context context) {
        return choose(actor, key, definition, instance, nodeId, index, context, null);
    }

    boolean chooseDialogue(net.minecraft.server.network.ServerPlayerEntity player, QuestLedger.Key key,
                           QuestDefinition definition, UUID instance, String nodeId, int index) {
        var context = QuestServer.context(player, ledger.run(key));
        return choose(player.getUuid(), key, definition, instance, nodeId, index, context, player);
    }

    private boolean choose(UUID actor, QuestLedger.Key key, QuestDefinition definition, UUID instance, String nodeId,
                           int index, QuestTypes.Context context, net.minecraft.server.network.ServerPlayerEntity player) {
        var run = ledger.run(key);
        if (!key.quest().equals(definition.id()) || !leader(actor, key) || !ledger.writable() || !running(key, run) || !run.instance.equals(instance) || !run.node.equals(nodeId)
                || !compatible(run, definition)) return false;
        var node = definition.nodes().get(nodeId);
        if (node.autoAdvance() || node.voteId() != null || index < 0 || index >= node.choices().size() || !ready(run, node)) return false;
        var choice = node.choices().get(index);
        var plan = QuestItems.plan(player, node.items());
        if (!choiceEnabled(run, index, choice, context, plan)) return false;
        if (!choice.changesItems()) return commitChoice(key, definition, run, choice);
        if (player == null || !player.getServer().isOnThread() || !player.isAlive() || player.isSpectator()
                || key.party() || definition.scope() != QuestDefinition.Scope.PERSONAL) return false;

        long revision = QuestRewards.nextRevision(player);
        var flags = new HashMap<>(run.flags);
        flags.put(QuestLedger.ITEM_INTENT, index + "/" + revision);
        if (!ledger.prepareItems(key, run.withFlags(flags))) return false;
        try {
            QuestRewards.exchange(player, key.quest(), revision,
                    choice.transferItems() ? plan.removals() : new int[0], choice.grantItems());
        } catch (java.io.IOException | RuntimeException e) {
            QuestServer.LOG.error("Quest item exchange failed for {}", key, e);
        }
        boolean committed = recoverItems(player, key, definition);
        if (committed) QuestRewards.showOverflow(player);
        return committed;
    }

    static boolean choiceEnabled(QuestLedger.Run run, int index, QuestDefinition.Choice choice,
                                 QuestTypes.Context context, QuestItems.Plan plan) {
        return !run.itemPending()
                && (!choice.changesItems() || !run.flags.containsKey(itemChoice(run, index)))
                && (!choice.transferItems() || plan.status() == QuestItems.Status.COMPLETE)
                && (choice.itemStatus() == null || plan.status() == choice.itemStatus())
                && meets(choice.conditions(), context);
    }

    private static String itemChoice(QuestLedger.Run run, int index) { return "#items/" + run.node + "/" + index; }

    boolean recoverItems(net.minecraft.server.network.ServerPlayerEntity player, QuestLedger.Key key,
                         QuestDefinition definition) {
        var run = ledger.run(key);
        if (run == null || !run.itemPending()) return false;
        var intent = run.flags.get(QuestLedger.ITEM_INTENT).split("/", -1);
        try {
            int index = Integer.parseInt(intent[0]);
            long revision = Long.parseLong(intent[1]);
            var flags = new HashMap<>(run.flags);
            flags.remove(QuestLedger.ITEM_INTENT);
            if (!QuestRewards.hasItemReceipt(player, key.quest(), revision)) {
                ledger.settleItems(key, run.withFlags(flags));
                return false;
            }
            if (!compatible(run, definition)) return false;
            var choice = definition.nodes().get(run.node).choices().get(index);
            if (!choice.changesItems()) return false;
            flags.put(itemChoice(run, index), "true");
            return commitChoice(key, definition, run.withFlags(flags), choice, true);
        } catch (java.io.IOException | RuntimeException e) {
            QuestServer.LOG.error("Could not reconcile quest item exchange for {}", key, e);
            return false;
        }
    }

    boolean enterDialogue(QuestLedger.Key key, QuestDefinition definition, String profile) {
        var run = ledger.run(key);
        if (!ledger.writable() || !running(key, run) || !compatible(run, definition)) return false;
        String target = definition.nodes().get(run.node).dialogueEntries().get(profile);
        return target != null && ledger.update(key, next(definition, run, target, run.flags));
    }

    private boolean commitChoice(QuestLedger.Key key, QuestDefinition definition, QuestLedger.Run run,
                                 QuestDefinition.Choice choice) {
        return commitChoice(key, definition, run, choice, false);
    }

    private boolean commitChoice(QuestLedger.Key key, QuestDefinition definition, QuestLedger.Run run,
                                 QuestDefinition.Choice choice, boolean settlingItems) {
        var flags = new HashMap<>(run.flags);
        choice.actions().forEach(action -> action.apply(flags));
        if (choice.ending() != null) return ledger.finish(key, choice.ending(), flags, run, settlingItems);
        var next = next(definition, run, choice.next(), flags);
        return settlingItems ? ledger.settleItems(key, next) : ledger.update(key, next);
    }

    private static QuestLedger.Run next(QuestDefinition definition, QuestLedger.Run run, String node, Map<String, String> flags) {
        return new QuestLedger.Run(run.instance, run.fingerprint, run.revision, run.lock,
                node, new int[definition.nodes().get(node).objectives().size()], flags,
                false, Set.of(), Map.of(), false, run.participants, null, run.participation, run.origin);
    }

    QuestBallot openBallot(UUID actor, QuestLedger.Key key, QuestDefinition definition,
                           java.util.function.Function<UUID, QuestTypes.Context> contexts) {
        var run = ledger.run(key);
        if (!canVote(actor, key, run, definition)) return null;
        if (run.ballot != null) return run.ballot;
        var node = definition.nodes().get(run.node);
        var options = new HashSet<String>();
        var present = run.participants.stream().filter(online).map(contexts).filter(Objects::nonNull).toList();
        for (var choice : node.choices())
            if ((node.unanimous()
                    ? present.size() == run.participants.size() && present.stream().allMatch(context -> meets(choice.conditions(), context))
                    : present.stream().anyMatch(context -> meets(choice.conditions(), context)))) options.add(choice.id());
        if (options.isEmpty()) return null;
        var ballot = new QuestBallot(node.voteId(), options, run.participants, Map.of());
        return ledger.update(key, run.cooperative(run.participants, ballot, run.participation)) ? ballot : null;
    }

    private boolean canVote(UUID actor, QuestLedger.Key key, QuestLedger.Run run, QuestDefinition definition) {
        if (!key.party() || !running(key, run) || !compatible(run, definition)
                || !run.participants.contains(actor) || !actorOnline(actor)) return false;
        var node = definition.nodes().get(run.node);
        return node.voteId() != null && ready(run, node);
    }

    record Vote(boolean accepted, int committedChoice, boolean disagreement) {
        Vote(boolean accepted, int committedChoice) { this(accepted, committedChoice, false); }
        static final Vote REJECTED = new Vote(false, -1);
        static final Vote WAITING = new Vote(true, -1);
    }

    Vote vote(UUID actor, QuestLedger.Key key, QuestDefinition definition, UUID instance, String nodeId,
              String decisionId, String option, boolean resolveTie, QuestTypes.Context context) {
        var run = ledger.run(key);
        if (!canVote(actor, key, run, definition) || !run.instance.equals(instance) || !run.node.equals(nodeId))
            return Vote.REJECTED;
        var node = definition.nodes().get(run.node);
        var ballot = run.ballot;
        if (ballot == null || !ballot.id().equals(decisionId) || !decisionId.equals(node.voteId())
                || !ballot.options().contains(option)) return Vote.REJECTED;
        var finalists = ballot.finalists();
        if (resolveTie) {
            if (node.unanimous()) return Vote.REJECTED;
            if (finalists.size() < 2 || !leader(actor, key) || !finalists.contains(option)) return Vote.REJECTED;
        } else {
            if ((!node.unanimous() && !finalists.isEmpty()) || ballot.votes().containsKey(actor)) return Vote.REJECTED;
            String submitted = option;
            var choice = node.choices().stream().filter(reply -> submitted.equals(reply.id())).findFirst().orElse(null);
            if (choice == null || !meets(choice.conditions(), context)) return Vote.REJECTED;
            ballot = ballot.cast(actor, option);
            if (node.unanimous()) {
                if (ballot.votes().size() < ballot.electorate().size()) finalists = Set.of();
                else if (new HashSet<>(ballot.votes().values()).size() > 1) {
                    var reset = new QuestBallot(ballot.id(), ballot.options(), ballot.electorate(), Map.of());
                    return ledger.update(key, run.cooperative(run.participants, reset, run.participation))
                            ? new Vote(true, -1, true) : Vote.REJECTED;
                } else finalists = Set.of(option);
            } else finalists = ballot.finalists();
            run = run.cooperative(run.participants, ballot, run.participation.record(actor, 0, 0, null, "vote"));
            if (finalists.size() != 1) return ledger.update(key, run) ? Vote.WAITING : Vote.REJECTED;
            option = finalists.iterator().next();
        }
        for (int i = 0; i < node.choices().size(); i++) {
            var choice = node.choices().get(i);
            if (option.equals(choice.id())) {
                var resolved = run.cooperative(run.participants, null, run.participation.decide(decisionId, option));
                return commitChoice(key, definition, resolved, choice) ? new Vote(true, i) : Vote.REJECTED;
            }
        }
        return Vote.REJECTED;
    }

    boolean safeMembership(QuestParties.Party party) {
        return ledger.active(party.owner()).entrySet().stream().allMatch(entry ->
                safeMembership(new QuestLedger.Key(party.id(), entry.getKey(), true), entry.getValue()));
    }

    private boolean safeMembership(QuestLedger.Key key, QuestLedger.Run run) {
        var definition = definitions.get(key.quest());
        if (!compatible(run, definition) || definition.party() == null || !definition.party().checkpointMembership()
                || run.ballot != null || ledger.pendingPartyPayments(key.owner())) return false;
        var node = definition.nodes().get(run.node);
        return node.checkpoint() && node.encounters().stream().allMatch(spawn ->
                QuestEncounters.DEFEATED.equals(run.enemies.get(spawn.tag())));
    }

    String membership(UUID actor, QuestLedger.Key key, boolean join) {
        var party = parties.of(actor);
        var run = ledger.run(key);
        if (!key.party() || party == null || !key.player().equals(party.id()) || run == null) return "no_run";
        if (!safeMembership(key, run) || !actorOnline(actor)) return "checkpoint_required";
        var participants = new HashSet<>(run.participants);
        if (join) {
            if (participants.contains(actor)) return "already_enrolled";
            if (participants.size() >= definitions.get(key.quest()).party().maxPlayers()) return "full";
            if (QuestHistory.restriction(definitions.get(key.quest()), ledger.history(actor), System.currentTimeMillis(), true) != null)
                return "requirements";
            participants.add(actor);
        } else {
            if (!participants.contains(actor)) return "not_enrolled";
            if (party.leader().equals(actor)) return "transfer_first";
            participants.remove(actor);
        }
        var updated = run.cooperative(participants, null, run.participation.membership(actor, join));
        if (!updated.paused && !quorum(key, updated, null)) updated = updated.pauseForQuorum();
        if (!ledger.update(key, updated)) return "unavailable";
        return join ? "run_joined" : "run_left";
    }

    boolean claimParty(QuestLedger.Key key, UUID actor, java.util.function.BiPredicate<String, Integer> deliver) {
        var result = ledger.result(key);
        return key.party() && ledger.writable() && result != null && result.pending(actor)
                && deliver.test(result.payout().receipt(), result.crowns())
                && ledger.confirm(key, result, actor);
    }

    boolean claim(QuestLedger.Key key, java.util.function.BiPredicate<Long, Integer> deliver) {
        var result = ledger.result(key);
        if (key.party() || !ledger.writable() || result == null || result.delivered()
                || !deliver.test(result.sequence(), result.crowns())) return false;
        return ledger.delivered(key, result);
    }
}
