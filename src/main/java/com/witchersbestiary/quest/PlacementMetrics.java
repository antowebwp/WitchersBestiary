package com.witchersbestiary.quest;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.server.MinecraftServer;

final class PlacementMetrics {
    private static final java.lang.management.ThreadMXBean CPU = ManagementFactory.getThreadMXBean();
    private final long start = System.nanoTime();
    private final long[] slices = new long[900];
    private int count;
    private long cpu;
    int candidates, requests, coldRequests, generated, reads, offsets, cacheHits;
    private final java.util.Map<String, Integer> rejected = new java.util.TreeMap<>();

    void reject(String reason) {
        if (reason == null) return;
        String key = reason.split(" at ", 2)[0];
        if (rejected.size() < 20 || rejected.containsKey(key)) rejected.merge(key, 1, Integer::sum);
    }
    long validation, writes, journal, flush;

    long cpuNow() {
        return CPU.isCurrentThreadCpuTimeSupported() ? CPU.getCurrentThreadCpuTime() : 0;
    }

    void sample(long start, long cpuBefore) {
        if (count < slices.length) slices[count++] = System.nanoTime() - start;
        cpu += Math.max(0, cpuNow() - cpuBefore);
    }

    String report(MinecraftServer server) {
        var times = Arrays.stream(server.getTickTimes()).filter(time -> time > 0).sorted().toArray();
        var work = Arrays.copyOf(slices, count);
        Arrays.sort(work);
        return String.format(Locale.ROOT,
                "elapsed=%.1fms ticks=%d candidates=%d offsets=%d requests=%d cold=%d generated=%d reads=%d cache=%d work(mean/p95/max)=%.3f/%.3f/%.3fms cpu=%.1fms tick(mean/p95/p99/max)=%.2f/%.2f/%.2f/%.2fms validate=%.2fms write=%.2fms journal=%.2fms flush=%.2fms heap=%dMiB rejected=%s",
                ms(System.nanoTime() - start), count, candidates, offsets, requests, coldRequests, generated, reads, cacheHits,
                Arrays.stream(work).average().orElse(0) / 1_000_000, ms(at(work, .95)), ms(at(work, 1)), ms(cpu),
                Arrays.stream(times).average().orElse(0) / 1_000_000, ms(at(times, .95)), ms(at(times, .99)), ms(at(times, 1)), ms(validation), ms(writes), ms(journal), ms(flush),
                (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024), rejected);
    }

    private static long at(long[] values, double percentile) {
        return values.length == 0 ? 0 : values[(int) Math.ceil(values.length * percentile) - 1];
    }

    private static double ms(long nanos) { return nanos / 1_000_000.0; }
}
