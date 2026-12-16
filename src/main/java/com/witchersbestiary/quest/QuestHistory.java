package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

final class QuestHistory {
    record Origin(QuestDirectorRules.Source source, UUID provider) {
        void write(NbtCompound data) {
            data.putString("Source", source.name());
            if (provider != null) data.putUuid("Provider", provider);
        }

        static Origin read(NbtCompound data) {
            return data.contains("Source", NbtElement.STRING_TYPE)
                    ? new Origin(QuestDirectorRules.Source.valueOf(data.getString("Source")),
                            data.containsUuid("Provider") ? data.getUuid("Provider") : null) : null;
        }
    }

    record Completion(long count, long first, long last, String ending, boolean failed, Map<String, String> decisions, Origin origin) {
        Completion {
            if (count < 1 || first < 0 || last < first || decisions.size() > 16) throw QuestJson.invalid("Invalid quest history");
            decisions = Map.copyOf(decisions);
        }

        Completion merge(Completion other) {
            var latest = last >= other.last ? this : other;
            return new Completion(Math.addExact(count, other.count), Math.min(first, other.first),
                    latest.last, latest.ending, latest.failed, latest.decisions, latest.origin);
        }
    }

    static Map<String, String> decisions(Map<String, String> flags, Map<String, String> votes) {
        var result = new HashMap<String, String>();
        votes.entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(16)
                .forEach(entry -> result.put("vote:" + entry.getKey(), entry.getValue()));
        flags.entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(16 - result.size())
                .forEach(entry -> result.put(entry.getKey(), entry.getValue()));
        return Map.copyOf(result);
    }

    static Map<UUID, Completion> migrate(QuestLedger.Key key, QuestLedger.Result result) {
        if (result == null) return Map.of();
        if (!result.history().isEmpty()) return result.history();
        var old = new Completion(key.party() ? 1 : result.sequence(), 0, 0, result.ending(), result.failed(),
                decisions(result.flags(), result.participation().decisions()), null);
        if (!key.party()) return Map.of(key.player(), old);
        var migrated = new HashMap<UUID, Completion>();
        result.participants().forEach(player -> migrated.put(player, old));
        return migrated;
    }

    static Map<UUID, Completion> finish(QuestLedger.Key key, QuestLedger.Result previous, Set<UUID> participants,
                                        QuestDefinition.Ending ending, Map<String, String> choices, Origin origin, long time) {
        var updated = new HashMap<>(migrate(key, previous));
        for (var player : key.party() ? participants : Set.of(key.player())) {
            var old = updated.get(player);
            long last = old == null ? time : Math.max(time, old.last() + 1);
            updated.put(player, new Completion(old == null ? 1 : Math.incrementExact(old.count()),
                    old == null ? time : old.first(), last, ending.id(), ending.failed(), choices, origin));
        }
        return Map.copyOf(updated);
    }

    static void write(NbtCompound row, Map<UUID, Completion> values) {
        if (values.isEmpty()) return;
        var compound = new NbtCompound();
        values.forEach((player, result) -> {
            var data = new NbtCompound();
            data.putLong("Count", result.count());
            data.putLong("First", result.first());
            data.putLong("Last", result.last());
            data.putString("Ending", result.ending());
            data.putBoolean("Failed", result.failed());
            var choices = new NbtCompound();
            result.decisions().forEach(choices::putString);
            data.put("Decisions", choices);
            if (result.origin() != null) result.origin().write(data);
            compound.put(player.toString(), data);
        });
        row.put("History", compound);
    }

    static Map<UUID, Completion> read(NbtCompound row) {
        var compound = row.getCompound("History");
        var values = new HashMap<UUID, Completion>();
        for (var id : compound.getKeys()) {
            var data = compound.getCompound(id);
            var decisions = data.getCompound("Decisions");
            var choices = new HashMap<String, String>();
            decisions.getKeys().forEach(key -> choices.put(key, decisions.getString(key)));
            values.put(UUID.fromString(id), new Completion(data.getLong("Count"), data.getLong("First"),
                    data.getLong("Last"), data.getString("Ending"), data.getBoolean("Failed"), choices, Origin.read(data)));
        }
        return Map.copyOf(values);
    }

    static String restriction(QuestDefinition quest, Map<String, Completion> history, long now, boolean manual) {
        return restriction(quest, history, now, manual, manual ? List.of() : recent(history, 16));
    }

    static String restriction(QuestDefinition quest, Map<String, Completion> history, long now, boolean manual,
                              List<String> recent) {
        var rules = quest.director();
        if (!rules.enabled()) return null;
        for (var requirement : rules.requires()) {
            var previous = history.get(requirement.quest());
            if (previous == null || previous.failed()
                    || requirement.ending() != null && !requirement.ending().equals(previous.ending())
                    || requirement.flag() != null && !requirement.value().equals(previous.decisions().get(requirement.flag()))
                    || requirement.decision() != null && !requirement.value().equals(previous.decisions().get("vote:" + requirement.decision())))
                return "PREREQUISITE";
        }
        var finished = history.get(quest.id());
        if (finished == null) return null;
        var repeat = rules.repeat();
        if (repeat.mode() == QuestDirectorRules.Mode.ONCE) return "ONCE";
        if (repeat.mode() == QuestDirectorRules.Mode.MANUAL_ONLY && !manual) return "MANUAL_ONLY";
        if (repeat.mode() == QuestDirectorRules.Mode.AFTER_COOLDOWN
                && (finished.last() != 0 && now - finished.last() < repeat.cooldownMinutes() * 60_000L
                || history.entrySet().stream().filter(entry -> !entry.getKey().equals(quest.id())
                        && !entry.getValue().failed() && entry.getValue().last() > finished.last()).count() < repeat.minimumOtherQuests()))
            return "COOLDOWN";
        if (!manual && recent.stream().limit(repeat.recentLimit()).anyMatch(quest.id()::equals)) return "RECENT";
        return null;
    }

    static List<String> recent(Map<String, Completion> history, int limit) {
        return history.entrySet().stream().filter(entry -> entry.getValue().last() > 0)
                .sorted(Comparator.<Map.Entry<String, Completion>>comparingLong(entry -> entry.getValue().last()).reversed()
                        .thenComparing(Map.Entry::getKey)).limit(limit).map(Map.Entry::getKey).toList();
    }
}
