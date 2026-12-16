package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.nbt.NbtCompound;

/** The instance and node containing this record also identify the ballot. */
record QuestBallot(String id, Set<String> options, Set<UUID> electorate, Map<UUID, String> votes) {
    QuestBallot {
        options = Set.copyOf(options);
        electorate = Set.copyOf(electorate);
        votes = Map.copyOf(votes);
        if (options.isEmpty() || electorate.isEmpty() || !electorate.containsAll(votes.keySet())
                || !options.containsAll(votes.values())) throw new IllegalArgumentException("Invalid ballot");
    }

    QuestBallot cast(UUID actor, String choice) {
        var updated = new HashMap<>(votes);
        updated.put(actor, choice);
        return new QuestBallot(id, options, electorate, updated);
    }

    Set<String> finalists() {
        var counts = new HashMap<String, Integer>();
        votes.values().forEach(id -> counts.merge(id, 1, Integer::sum));
        int high = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        if (high <= electorate.size() / 2 && votes.size() < electorate.size()) return Set.of();
        var leaders = new HashSet<String>();
        counts.forEach((id, count) -> { if (count == high) leaders.add(id); });
        return leaders;
    }

    NbtCompound write() {
        var row = new NbtCompound();
        row.putString("Id", id);
        var variants = new net.minecraft.nbt.NbtList();
        options.forEach(id -> variants.add(net.minecraft.nbt.NbtString.of(id)));
        row.put("Options", variants);
        row.put("Electorate", QuestLedger.ids(electorate));
        var entries = new NbtCompound();
        votes.forEach((player, choice) -> entries.putString(player.toString(), choice));
        row.put("Votes", entries);
        return row;
    }

    static QuestBallot read(NbtCompound row) {
        var options = new HashSet<String>();
        for (var id : row.getList("Options", net.minecraft.nbt.NbtElement.STRING_TYPE)) options.add(id.asString());
        var entries = row.getCompound("Votes");
        var votes = new HashMap<UUID, String>();
        entries.getKeys().forEach(id -> votes.put(UUID.fromString(id), entries.getString(id)));
        return new QuestBallot(row.getString("Id"), options, QuestLedger.ids(row, "Electorate"), votes);
    }
}
