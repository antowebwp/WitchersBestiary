package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.nbt.*;

record QuestParticipation(Set<UUID> awaitingContribution, Map<UUID, Stats> stats, Map<String, String> decisions) {
    static final QuestParticipation EMPTY = new QuestParticipation(Set.of(), Map.of(), Map.of());

    record Stats(double damage, int kills, Set<String> encounters, Set<String> activities) {
        static final Stats EMPTY = new Stats(0, 0, Set.of(), Set.of());

        Stats record(double damage, int kills, String encounter, String activity) {
            var fought = new HashSet<>(encounters);
            var actions = new HashSet<>(activities);
            if (encounter != null) fought.add(encounter);
            if (activity != null) actions.add(activity);
            return new Stats(this.damage + damage, this.kills + kills, Set.copyOf(fought), Set.copyOf(actions));
        }
    }

    QuestParticipation record(UUID player, double damage, int kills, String encounter, String action) {
        var pending = new HashSet<>(awaitingContribution);
        pending.remove(player);
        var updated = new HashMap<>(stats);
        updated.put(player, stats.getOrDefault(player, Stats.EMPTY).record(damage, kills, encounter, action));
        return new QuestParticipation(Set.copyOf(pending), Map.copyOf(updated), decisions);
    }

    QuestParticipation membership(UUID player, boolean joining) {
        var pending = new HashSet<>(awaitingContribution);
        var updated = new HashMap<>(stats);
        if (joining) pending.add(player);
        else pending.remove(player);
        updated.remove(player);
        return new QuestParticipation(Set.copyOf(pending), Map.copyOf(updated), decisions);
    }

    QuestParticipation decide(String ballot, String option) {
        var resolved = new HashMap<>(decisions);
        resolved.put(ballot, option);
        return new QuestParticipation(awaitingContribution, stats, Map.copyOf(resolved));
    }

    NbtCompound write() {
        var data = new NbtCompound();
        data.put("AwaitingContribution", QuestLedger.ids(awaitingContribution));
        var entries = new NbtCompound();
        stats.forEach((id, value) -> {
            var row = new NbtCompound();
            row.putDouble("Damage", value.damage());
            row.putInt("Kills", value.kills());
            row.put("Encounters", strings(value.encounters()));
            row.put("Activities", strings(value.activities()));
            entries.put(id.toString(), row);
        });
        data.put("Stats", entries);
        var outcomes = new NbtCompound();
        decisions.forEach(outcomes::putString);
        data.put("Decisions", outcomes);
        return data;
    }

    static QuestParticipation read(NbtCompound data) {
        var entries = data.getCompound("Stats");
        var stats = new HashMap<UUID, Stats>();
        for (String id : entries.getKeys()) {
            var row = entries.getCompound(id);
            stats.put(UUID.fromString(id), new Stats(row.getDouble("Damage"), row.getInt("Kills"),
                    strings(row, "Encounters"), strings(row, "Activities")));
        }
        var decisions = new HashMap<String, String>();
        var outcomes = data.getCompound("Decisions");
        outcomes.getKeys().forEach(id -> decisions.put(id, outcomes.getString(id)));
        return new QuestParticipation(QuestLedger.ids(data, "AwaitingContribution"), Map.copyOf(stats), Map.copyOf(decisions));
    }

    private static NbtList strings(Set<String> source) {
        var list = new NbtList();
        source.forEach(value -> list.add(NbtString.of(value)));
        return list;
    }

    private static Set<String> strings(NbtCompound data, String key) {
        var values = new HashSet<String>();
        for (var item : data.getList(key, NbtElement.STRING_TYPE)) values.add(item.asString());
        return Set.copyOf(values);
    }
}
