package com.witchersbestiary.quest;

import java.util.EnumMap;
import java.util.StringJoiner;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;

final class QuestSiteProfile {
    enum Phase { COMMAND, AUDIT_FORMAT, AUDIT_IO, CANDIDATE_SEARCH, HEIGHTS, BLOCK_CHECKS, PROTECTION, PLAN, JOURNAL_ENCODE,
        JOURNAL_IO, BLOCK_WRITES, CHUNK_SNAPSHOT, CHUNK_PERSIST, NPC }

    private record Times(LongAdder count, LongAdder total, LongAccumulator peak) {
        Times() { this(new LongAdder(), new LongAdder(), new LongAccumulator(Long::max, 0)); }
    }

    private final EnumMap<Phase, Times> phases = new EnumMap<>(Phase.class);

    QuestSiteProfile() {
        for (var phase : Phase.values()) phases.put(phase, new Times());
    }

    long mark(Phase phase, long since) {
        long now = System.nanoTime();
        var times = phases.get(phase);
        times.count().increment();
        times.total().add(now - since);
        times.peak().accumulate(now - since);
        return now;
    }

    String describe() {
        var out = new StringJoiner(", ", "phases [", "] (count/total/max us)");
        phases.forEach((phase, times) -> {
            if (times.count().sum() != 0) out.add(phase + "=" + times.count().sum()
                    + "/" + times.total().sum() / 1000 + "/" + times.peak().get() / 1000);
        });
        return out.toString();
    }
}
