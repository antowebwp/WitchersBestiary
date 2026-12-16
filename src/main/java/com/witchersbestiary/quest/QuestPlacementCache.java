package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.util.math.BlockPos;

final class QuestPlacementCache {
    static final int RULES_VERSION = 1;
    record Key(String quest, String fingerprint, String dimension, BlockPos giver) {}
    record Entry(Map<String, QuestAdventureLocations.Location> plan, String reason, int generation, int expires, int rules) {
        boolean ready() { return !plan.isEmpty(); }
    }
    private final Map<Key, Entry> entries = new LinkedHashMap<>(64, .75f, true);

    Entry get(Key key, int tick) {
        var compatible = entries.keySet().stream().filter(cached -> cached.quest().equals(key.quest())
                && cached.fingerprint().equals(key.fingerprint()) && cached.dimension().equals(key.dimension())
                && cached.giver().isWithinDistance(key.giver(), 4)).findFirst().orElse(key);
        var entry = entries.get(compatible);
        if (entry != null && (entry.rules() != RULES_VERSION || tick >= entry.expires())) {
            entries.remove(compatible);
            return null;
        }
        return entry;
    }

    void put(Key key, Map<String, QuestAdventureLocations.Location> plan, String failure, int tick) {
        remove(key);
        entries.put(key, new Entry(Map.copyOf(plan), failure, tick, tick + (plan.isEmpty() ? 200 : 600), RULES_VERSION));
        while (entries.size() > 64 || entries.values().stream().mapToInt(value -> value.plan().values().stream()
                .mapToInt(location -> location.blocks().size()).sum()).sum() > 65536)
            entries.remove(entries.keySet().iterator().next());
    }

    void remove(Key key) {
        entries.keySet().removeIf(cached -> cached.quest().equals(key.quest())
                && cached.dimension().equals(key.dimension()) && cached.giver().isWithinDistance(key.giver(), 4));
    }

    List<String> inspect(String quest, int tick) {
        return entries.entrySet().stream().filter(entry -> entry.getKey().quest().equals(quest) && entry.getValue().expires() > tick)
                .map(entry -> {
                    var value = entry.getValue();
                    return "Cache generation " + value.generation() + ", expires in " + (value.expires() - tick)
                            + " ticks: " + (value.ready() ? value.plan().entrySet().stream()
                            .map(site -> site.getKey() + " " + site.getValue().origin().toShortString()
                                    + " variant=" + site.getValue().variant() + " bounds=" + site.getValue().box()).toList() : value.reason());
                }).toList();
    }
}
