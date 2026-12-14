package dev.dblens.explain;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

/**
 * Daily limits for the free AI demo that runs on the operator's key: a per-visitor allowance and an
 * overall cap, both reset at midnight UTC. In memory: a restart resets the counts, which is acceptable
 * for a demo; the provider's own free-tier limits remain the hard ceiling.
 */
public final class DemoQuota {

    /** Bounds memory if many distinct clients appear in one day. */
    static final int MAX_TRACKED_CLIENTS = 100_000;

    private final int perClientDaily;
    private final int globalDaily;
    private final Clock clock;
    private final Map<String, Integer> perClient = new HashMap<>();
    private LocalDate day;
    private int globalUsed;

    public DemoQuota(int perClientDaily, int globalDaily, Clock clock) {
        this.perClientDaily = perClientDaily;
        this.globalDaily = globalDaily;
        this.clock = clock;
        this.day = today();
    }

    public enum Result { GRANTED, CLIENT_LIMIT, GLOBAL_LIMIT }

    /** Takes one request from the client's allowance, if any is left. */
    public synchronized Result tryAcquire(String client) {
        rollOver();
        if (globalUsed >= globalDaily) {
            return Result.GLOBAL_LIMIT;
        }
        int used = perClient.getOrDefault(client, 0);
        if (used >= perClientDaily) {
            return Result.CLIENT_LIMIT;
        }
        if (perClient.size() >= MAX_TRACKED_CLIENTS && !perClient.containsKey(client)) {
            return Result.GLOBAL_LIMIT;
        }
        perClient.put(client, used + 1);
        globalUsed++;
        return Result.GRANTED;
    }

    /** Gives a request back, e.g. when the provider call failed before producing an answer. */
    public synchronized void release(String client) {
        rollOver();
        perClient.computeIfPresent(client, (k, v) -> v > 1 ? v - 1 : null);
        globalUsed = Math.max(0, globalUsed - 1);
    }

    public synchronized int remaining(String client) {
        rollOver();
        int clientLeft = perClientDaily - perClient.getOrDefault(client, 0);
        return Math.max(0, Math.min(clientLeft, globalDaily - globalUsed));
    }

    public int perClientDaily() {
        return perClientDaily;
    }

    private void rollOver() {
        LocalDate now = today();
        if (!now.equals(day)) {
            day = now;
            perClient.clear();
            globalUsed = 0;
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }
}
