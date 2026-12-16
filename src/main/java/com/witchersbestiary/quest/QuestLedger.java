package com.witchersbestiary.quest;

import java.util.*;
import java.io.IOException;
import net.minecraft.util.WorldSavePath;
import net.minecraft.nbt.*;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

final class QuestLedger extends PersistentState {
    private static final Type<QuestLedger> TYPE = new Type<>(QuestLedger::new, QuestLedger::read, null);

    record Owner(UUID id, boolean party) {}
    record Key(UUID player, String quest, boolean party) {
        Key(UUID player, String quest) { this(player, quest, false); }
        Owner owner() { return new Owner(player, party); }
    }
    record Payout(UUID instance, Set<UUID> recipients, Set<UUID> paid) {
        Payout {
            recipients = Set.copyOf(recipients);
            paid = Set.copyOf(paid);
            if (!recipients.containsAll(paid)) throw new IllegalArgumentException("Invalid payout confirmations");
        }

        String receipt() { return "party/" + instance; }
        boolean pending(UUID player) { return recipients.contains(player) && !paid.contains(player); }

        Payout confirm(UUID player) {
            var updated = new HashSet<>(paid);
            updated.add(player);
            return new Payout(instance, recipients, updated);
        }
    }

    record Result(long sequence, String ending, boolean failed, int crowns, boolean delivered,
                  Map<String, String> flags, Set<UUID> participants, Payout payout, QuestParticipation participation,
                  Map<UUID, QuestHistory.Completion> history, List<QuestItemReward> items) {
        Result(long sequence, String ending, boolean failed, int crowns, boolean delivered, Map<String, String> flags,
               Set<UUID> participants, Payout payout, QuestParticipation participation) {
            this(sequence, ending, failed, crowns, delivered, flags, participants, payout, participation, Map.of(), List.of());
        }
        Result(long sequence, String ending, boolean failed, int crowns, boolean delivered, Map<String, String> flags,
               Set<UUID> participants) {
            this(sequence, ending, failed, crowns, delivered, flags, participants, null, QuestParticipation.EMPTY);
        }

        boolean pending(UUID player) { return payout != null && payout.pending(player); }
    }
    static final String ITEM_INTENT = "#item_intent";
    static final class Run {
        final UUID instance;
        final String fingerprint;
        final String lock;
        final int revision;
        final String node;
        final int[] progress;
        final Map<String, String> flags;
        final boolean paused;
        final boolean quorumPause;
        final Set<UUID> participants;
        final Set<UUID> receipts;
        final Map<String, String> enemies;
        final QuestBallot ballot;
        final QuestParticipation participation;
        final QuestHistory.Origin origin;

        Run(UUID instance, String fingerprint, int revision, String lock, String node, int[] progress, Map<String, String> flags) {
            this(instance, fingerprint, revision, lock, node, progress, flags, false, Set.of(), Map.of());
        }

        Run(UUID instance, String fingerprint, int revision, String lock, String node, int[] progress,
            Map<String, String> flags, boolean paused, Set<UUID> receipts, Map<String, String> enemies) {
            this(instance, fingerprint, revision, lock, node, progress, flags, paused, receipts, enemies, false, Set.of());
        }

        Run(UUID instance, String fingerprint, int revision, String lock, String node, int[] progress,
            Map<String, String> flags, boolean paused, Set<UUID> receipts, Map<String, String> enemies,
            boolean quorumPause, Set<UUID> participants) {
            this(instance, fingerprint, revision, lock, node, progress, flags, paused, receipts, enemies,
                    quorumPause, participants, null, QuestParticipation.EMPTY);
        }

        Run(UUID instance, String fingerprint, int revision, String lock, String node, int[] progress,
            Map<String, String> flags, boolean paused, Set<UUID> receipts, Map<String, String> enemies,
            boolean quorumPause, Set<UUID> participants, QuestBallot ballot, QuestParticipation participation) {
            this(instance, fingerprint, revision, lock, node, progress, flags, paused, receipts, enemies,
                    quorumPause, participants, ballot, participation, null);
        }

        Run(UUID instance, String fingerprint, int revision, String lock, String node, int[] progress,
            Map<String, String> flags, boolean paused, Set<UUID> receipts, Map<String, String> enemies,
            boolean quorumPause, Set<UUID> participants, QuestBallot ballot, QuestParticipation participation, QuestHistory.Origin origin) {
            this.instance = instance;
            this.origin = origin;
            this.fingerprint = fingerprint;
            this.lock = lock;
            this.revision = revision;
            this.node = node;
            this.progress = progress;
            this.flags = Map.copyOf(flags);
            this.paused = paused;
            this.quorumPause = quorumPause;
            this.participants = Set.copyOf(participants);
            this.receipts = Set.copyOf(receipts);
            this.enemies = Map.copyOf(enemies);
            this.ballot = ballot;
            this.participation = participation;
            if ((ballot != null && !participants.equals(ballot.electorate()))
                    || !participants.containsAll(participation.awaitingContribution())
                    || !participants.containsAll(participation.stats().keySet()))
                throw new IllegalArgumentException("Cooperative state does not match roster");
        }

        boolean itemPending() { return flags.containsKey(ITEM_INTENT); }

        Run withFlags(Map<String, String> value) {
            return value == flags ? this : new Run(instance, fingerprint, revision, lock, node, progress, value,
                    paused, receipts, enemies, quorumPause, participants, ballot, participation, origin);
        }

        Run update(int[] progress, boolean paused, Set<UUID> receipts, Map<String, String> enemies) {
            return new Run(instance, fingerprint, revision, lock, node, progress, flags, paused, receipts, enemies,
                    paused && quorumPause, participants, ballot, participation, origin);
        }

        Run pauseForQuorum() {
            return new Run(instance, fingerprint, revision, lock, node, progress, flags, true, receipts, enemies,
                    true, participants, ballot, participation, origin);
        }

        Run cooperative(Set<UUID> participants, QuestBallot ballot, QuestParticipation activity) {
            return new Run(instance, fingerprint, revision, lock, node, progress, flags, paused, receipts, enemies,
                    quorumPause, participants, ballot, activity, origin);
        }
    }

    private final Map<Owner, Map<String, Run>> runs = new HashMap<>();
    private final Map<Owner, Map<String, Result>> results = new HashMap<>();
    private final Map<UUID, Map<Key, QuestHistory.Completion>> partyHistory = new HashMap<>();
    private final Map<String, Key> locks = new HashMap<>();
    private NbtCompound unreadable;
    private QuestJournal journal;
    private boolean journalUnavailable;

    static QuestLedger get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "witchersbestiary_quests");
    }

    boolean writable() { return unreadable == null && !journalUnavailable; }
    Map<String, Run> active(UUID player) { return active(new Owner(player, false)); }
    Map<String, Result> results(UUID player) { return results(new Owner(player, false)); }
    Map<String, Run> active(Owner owner) { return runs.getOrDefault(owner, Map.of()); }
    Map<String, Result> results(Owner owner) { return results.getOrDefault(owner, Map.of()); }
    Run run(Key key) { return active(key.owner()).get(key.quest()); }
    Result result(Key key) { return results(key.owner()).get(key.quest()); }

    Map<Key, Result> partyResults(UUID participant) {
        var completed = new HashMap<Key, Result>();
        results.forEach((owner, entries) -> {
            if (owner.party()) entries.forEach((quest, result) -> {
                if (result.participants().contains(participant)) completed.put(new Key(owner.id(), quest, true), result);
            });
        });
        return completed;
    }

    Map<String, QuestHistory.Completion> history(UUID player) {
        var all = new HashMap<String, QuestHistory.Completion>();
        results(player).forEach((quest, result) -> all.put(quest, QuestHistory.migrate(new Key(player, quest), result).get(player)));
        partyHistory.getOrDefault(player, Map.of()).forEach((key, entry) ->
                all.merge(key.quest(), entry, QuestHistory.Completion::merge));
        return Map.copyOf(all);
    }

    private void reindex(Key key, Result before, Result after) {
        if (!key.party() || before == after) return;
        var previous = QuestHistory.migrate(key, before);
        var next = QuestHistory.migrate(key, after);
        if (previous.equals(next)) return;
        previous.keySet().forEach(player -> {
            var index = partyHistory.get(player);
            index.remove(key);
            if (index.isEmpty()) partyHistory.remove(player);
        });
        next.forEach((player, entry) -> partyHistory.computeIfAbsent(player, ignored -> new HashMap<>()).put(key, entry));
    }

    boolean pendingPartyPayments(Owner owner) {
        return results(owner).values().stream().anyMatch(result -> !result.delivered());
    }

    boolean activePartyQuest(String quest) {
        return runs.entrySet().stream().anyMatch(e -> e.getKey().party() && e.getValue().containsKey(quest));
    }
    Key owner(String lock) { return locks.get(lock); }
    Map<String, Key> locks() { return Collections.unmodifiableMap(locks); }

    void openJournal(MinecraftServer server) {
        openJournal(new QuestJournal(server.getSavePath(WorldSavePath.ROOT).resolve("witchersbestiary-quest-journal")));
    }

    void openJournal(QuestJournal journal) {
        if (!writable() || this.journal != null) return;
        try {
            var records = journal.read();
            var snapshots = new HashMap<Key, QuestLedger>();
            for (var record : records) {
                var state = read(record.state(), null);
                var key = record.key();
                if (!state.writable() || state.runs.size() != (state.run(key) == null ? 0 : 1)
                        || state.results.size() != (state.result(key) == null ? 0 : 1)
                        || state.active(key.owner()).size() > 1 || state.results(key.owner()).size() > 1)
                    throw new IOException("Invalid journal state for " + key);
                snapshots.put(key, state);
            }
            // Remove old lock ownership for all overlaid keys before reconstructing current locks.
            for (var key : snapshots.keySet()) replace(key, null, null);
            snapshots.forEach((key, value) -> replace(key, value.run(key), value.result(key)));
            this.journal = journal;
            if (!records.isEmpty()) markDirty();
        } catch (IOException | RuntimeException e) {
            journalUnavailable = true;
            QuestServer.LOG.error("Quest journal could not be restored", e);
        }
    }

    boolean start(Key key, Run run) {
        if (!writable() || run(key) != null || (run.lock != null && locks.containsKey(run.lock))) return false;
        return commit(key, run, result(key));
    }

    private void insert(Key key, Run run) {
        if (run.lock != null && locks.putIfAbsent(run.lock, key) != null)
            throw new IllegalArgumentException("Duplicate quest lock " + run.lock);
        runs.computeIfAbsent(key.owner(), ignored -> new HashMap<>()).put(key.quest(), run);
    }

    private void replace(Key key, Run run, Result result) {
        var old = remove(runs, key);
        if (old != null && old.lock != null) locks.remove(old.lock, key);
        reindex(key, remove(results, key), result);
        if (run != null) insert(key, run);
        if (result != null) results.computeIfAbsent(key.owner(), ignored -> new HashMap<>()).put(key.quest(), result);
    }

    private static <T> T remove(Map<Owner, Map<String, T>> values, Key key) {
        var existing = values.get(key.owner());
        if (existing == null) return null;
        var previous = existing.remove(key.quest());
        if (existing.isEmpty()) values.remove(key.owner());
        return previous;
    }

    boolean abandon(Key key) {
        return run(key) != null && commit(key, null, result(key));
    }

    boolean finish(Key key, QuestDefinition.Ending ending, Map<String, String> flags) {
        return finish(key, ending, flags, run(key));
    }

    boolean finish(Key key, QuestDefinition.Ending ending, Map<String, String> flags, Run run) {
        return finish(key, ending, flags, run, false);
    }

    boolean finish(Key key, QuestDefinition.Ending ending, Map<String, String> flags, Run run, boolean settlingItems) {
        var old = result(key);
        long sequence = old == null ? 1 : Math.incrementExact(old.sequence());
        if (key.party() && run == null) return false;
        var roster = run == null ? Set.<UUID>of() : run.participants;
        Payout payout = null;
        if (key.party()) {
            var recipients = new HashSet<>(roster);
            recipients.removeAll(run.participation.awaitingContribution());
            if (!ending.hasReward()) recipients.clear();
            payout = new Payout(run.instance, recipients, Set.of());
        }
        var participation = run == null ? QuestParticipation.EMPTY : run.participation;
        return commit(key, null, new Result(sequence, ending.id(), ending.failed(), ending.crowns(),
                !ending.hasReward() || payout != null && payout.recipients().isEmpty(),
                Map.copyOf(flags), roster, payout, participation,
                QuestHistory.finish(key, old, roster, ending, QuestHistory.decisions(flags, participation.decisions()),
                        run == null ? null : run.origin, System.currentTimeMillis()), ending.items()), settlingItems);
    }

    boolean delivered(Key key, Result result) {
        if (key.party() || result(key) != result) return false;
        return commit(key, run(key), new Result(result.sequence(), result.ending(), result.failed(),
                result.crowns(), true, result.flags(), result.participants(), null, result.participation(), result.history(), result.items()));
    }

    boolean confirm(Key key, Result result, UUID player) {
        if (!key.party() || result(key) != result || !result.pending(player)) return false;
        var payout = result.payout().confirm(player);
        return commit(key, run(key), new Result(result.sequence(), result.ending(), result.failed(), result.crowns(),
                payout.paid().equals(payout.recipients()), result.flags(), result.participants(), payout, result.participation(), result.history(), result.items()));
    }

    boolean update(Key key, Run run) { return commit(key, run, result(key)); }

    boolean prepareItems(Key key, Run run) {
        return journal != null && !key.party() && run.itemPending() && update(key, run);
    }

    boolean settleItems(Key key, Run run) {
        return commit(key, run, result(key), true);
    }

    private boolean commit(Key key, Run run, Result result) {
        return commit(key, run, result, false);
    }

    private boolean commit(Key key, Run run, Result result, boolean settlingItems) {
        var current = run(key);
        if (!writable() || settlingItems != (current != null && current.itemPending())) return false;
        if (journal != null) {
            var snapshot = new QuestLedger();
            snapshot.replace(key, run, result);
            try {
                journal.write(key, snapshot.writeNbt(new NbtCompound(), null));
            } catch (IOException e) {
                QuestServer.LOG.error("Quest change could not be committed for {}", key, e);
                return false;
            }
        }
        replace(key, run, result);
        markDirty();
        return true;
    }

    static QuestLedger read(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        var ledger = new QuestLedger();
        try {
            if (nbt.getInt("Version") != 1 || !nbt.contains("Runs", NbtElement.LIST_TYPE)
                    || !nbt.contains("Results", NbtElement.LIST_TYPE))
                throw new IllegalArgumentException("Unsupported quest save format");
            for (var tag : nbt.getList("Runs", NbtElement.COMPOUND_TYPE)) {
                var row = (NbtCompound) tag;
                var key = key(row);
                if (ledger.run(key) != null) throw new IllegalArgumentException("Duplicate quest run");
                ledger.insert(key, new Run(row.getUuid("Instance"), row.getString("Fingerprint"),
                        Math.max(1, row.getInt("Revision")),
                        row.contains("Lock", NbtElement.STRING_TYPE) ? row.getString("Lock") : null,
                        row.getString("Node"), row.getIntArray("Progress"), flags(row), row.getBoolean("Paused"),
                        ids(row, "Receipts"), strings(row.getCompound("Enemies")), row.getBoolean("QuorumPause"),
                        participants(row, key), row.contains("Ballot", NbtElement.COMPOUND_TYPE)
                                ? QuestBallot.read(row.getCompound("Ballot")) : null,
                        QuestParticipation.read(row.getCompound("Participation")), QuestHistory.Origin.read(row)));
            }
            for (var tag : nbt.getList("Results", NbtElement.COMPOUND_TYPE)) {
                var row = (NbtCompound) tag;
                var key = key(row);
                long sequence = row.getLong("Sequence");
                int crowns = row.getInt("Crowns");
                var rewardJson = new com.google.gson.JsonObject();
                if (row.contains("ItemRewards", NbtElement.STRING_TYPE))
                    rewardJson.add("rewards", com.google.gson.JsonParser.parseString(row.getString("ItemRewards")));
                var items = QuestJson.list(rewardJson, "rewards", 0, 8, QuestItemReward::restore);
                var roster = participants(row, key);
                var payout = row.contains("PayoutInstance", NbtElement.INT_ARRAY_TYPE)
                        ? new Payout(row.getUuid("PayoutInstance"), ids(row, "Recipients"), ids(row, "Paid")) : null;
                boolean delivered = row.getBoolean("Delivered");
                if (ledger.result(key) != null || sequence < 1 || crowns < 0 || crowns > QuestRewards.MAX_CROWNS
                        || key.party() && (crowns > 0 || !items.isEmpty()) && payout == null
                        || payout != null && (!key.party() || !roster.containsAll(payout.recipients())
                        || delivered != payout.paid().equals(payout.recipients())))
                    throw new IllegalArgumentException("Invalid quest result");
                var history = QuestHistory.read(row);
                if (!key.party() && !history.isEmpty() && !history.keySet().equals(Set.of(key.player())))
                    throw QuestJson.invalid("Personal history owner mismatch");
                var result = new Result(sequence, row.getString("Ending"), row.getBoolean("Failed"), crowns,
                        delivered, Map.copyOf(flags(row)), roster, payout,
                        QuestParticipation.read(row.getCompound("Participation")), history, items);
                ledger.results.computeIfAbsent(key.owner(), ignored -> new HashMap<>()).put(key.quest(), result);
                ledger.reindex(key, null, result);
            }
        } catch (RuntimeException e) {
            QuestServer.LOG.error("Quest save is unavailable. Preserving its original contents.", e);
            ledger.unreadable = nbt.copy();
            ledger.runs.clear();
            ledger.results.clear();
            ledger.locks.clear();
            ledger.partyHistory.clear();
        }
        return ledger;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        if (unreadable != null) return unreadable.copy();
        var savedRuns = new NbtList();
        runs.forEach((player, entries) -> entries.forEach((id, run) -> {
            var row = row(player, id, run.flags);
            row.putUuid("Instance", run.instance);
            row.putString("Fingerprint", run.fingerprint);
            row.putInt("Revision", run.revision);
            if (run.lock != null) row.putString("Lock", run.lock);
            row.putString("Node", run.node);
            row.putIntArray("Progress", run.progress);
            row.putBoolean("Paused", run.paused);
            if (run.origin != null) run.origin.write(row);
            if (player.party()) {
                row.putBoolean("QuorumPause", run.quorumPause);
                row.put("Participants", ids(run.participants));
                row.put("Participation", run.participation.write());
                if (run.ballot != null) row.put("Ballot", run.ballot.write());
            }
            var receipts = new NbtList();
            run.receipts.forEach(receipt -> receipts.add(NbtString.of(receipt.toString())));
            row.put("Receipts", receipts);
            var enemies = new NbtCompound();
            run.enemies.forEach(enemies::putString);
            row.put("Enemies", enemies);
            savedRuns.add(row);
        }));
        var savedResults = new NbtList();
        results.forEach((player, entries) -> entries.forEach((id, result) -> {
            var row = row(player, id, result.flags());
            row.putLong("Sequence", result.sequence());
            row.putString("Ending", result.ending());
            row.putBoolean("Failed", result.failed());
            row.putInt("Crowns", result.crowns());
            if (!result.items().isEmpty()) {
                var items = new com.google.gson.JsonArray();
                result.items().forEach(reward -> items.add(reward.write()));
                row.putString("ItemRewards", items.toString());
            }
            row.putBoolean("Delivered", result.delivered());
            if (player.party()) {
                row.put("Participants", ids(result.participants()));
                row.put("Participation", result.participation().write());
            }
            if (result.payout() != null) {
                row.putUuid("PayoutInstance", result.payout().instance());
                row.put("Recipients", ids(result.payout().recipients()));
                row.put("Paid", ids(result.payout().paid()));
            }
            QuestHistory.write(row, result.history());
            savedResults.add(row);
        }));
        nbt.putInt("Version", 1);
        nbt.put("Runs", savedRuns);
        nbt.put("Results", savedResults);
        return nbt;
    }

    private static Key key(NbtCompound row) {
        return new Key(row.getUuid("Player"), row.getString("Quest"), row.getBoolean("Party"));
    }

    private static Set<UUID> participants(NbtCompound row, Key key) {
        var members = ids(row, "Participants");
        if (key.party() && (members.isEmpty() || members.size() > QuestParties.MAX_MEMBERS))
            throw new IllegalArgumentException("Invalid cooperative roster");
        return members;
    }

    static NbtList ids(Collection<UUID> values) {
        var list = new NbtList();
        values.forEach(id -> list.add(NbtString.of(id.toString())));
        return list;
    }

    static Set<UUID> ids(NbtCompound row, String name) {
        var result = new HashSet<UUID>();
        for (var id : row.getList(name, NbtElement.STRING_TYPE)) result.add(UUID.fromString(id.asString()));
        return result;
    }

    private static Map<String, String> flags(NbtCompound row) { return strings(row.getCompound("Flags")); }

    private static Map<String, String> strings(NbtCompound flags) {
        var map = new HashMap<String, String>();
        flags.getKeys().forEach(key -> map.put(key, flags.getString(key)));
        return map;
    }

    private static NbtCompound row(Owner player, String id, Map<String, String> flags) {
        var row = new NbtCompound();
        row.putUuid("Player", player.id());
        if (player.party()) row.putBoolean("Party", true);
        row.putString("Quest", id);
        var values = new NbtCompound();
        flags.forEach(values::putString);
        row.put("Flags", values);
        return row;
    }
}
