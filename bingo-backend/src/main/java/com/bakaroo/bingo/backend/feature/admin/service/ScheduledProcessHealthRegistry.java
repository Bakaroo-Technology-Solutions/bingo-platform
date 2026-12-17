package com.bakaroo.bingo.backend.feature.admin.service;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

@Component
public class ScheduledProcessHealthRegistry {
    public static final String GAME_DRAW_SWEEP = "game-draw-sweep";
    public static final String OVERDUE_WIN_SWEEP = "overdue-win-sweep";

    private static final Heartbeat EMPTY = new Heartbeat(null, null, null, 0);
    private final ConcurrentHashMap<String, AtomicReference<Heartbeat>> heartbeats = new ConcurrentHashMap<>();
    private final AtomicReference<OverdueWinSnapshot> overdueWins = new AtomicReference<>();

    public Heartbeat heartbeat(String process) {
        return heartbeats.computeIfAbsent(process, ignored -> new AtomicReference<>(EMPTY)).get();
    }

    // Called from frequent scheduled jobs; this in-memory heartbeat must not be mutation-audited.
    public void started(String process, Instant at) {
        reference(process).updateAndGet(current ->
                new Heartbeat(at, current.completedAt(), current.lastSucceededAt(), current.consecutiveFailures()));
    }

    public void succeeded(String process, Instant at) {
        reference(process).updateAndGet(current -> new Heartbeat(
                current.startedAt(), at, at, 0));
    }

    public void failed(String process, Instant at) {
        reference(process).updateAndGet(current -> new Heartbeat(
                current.startedAt(), at, current.lastSucceededAt(), current.consecutiveFailures() + 1));
    }

    public void recordOverdueWins(int overdueWins, int stuckClosedSessions, Instant observedAt) {
        overdueWins = Math.max(0, overdueWins);
        stuckClosedSessions = Math.max(0, stuckClosedSessions);
        this.overdueWins.set(new OverdueWinSnapshot(overdueWins, stuckClosedSessions, observedAt));
    }

    public OverdueWinSnapshot overdueWins() {
        return overdueWins.get();
    }

    private AtomicReference<Heartbeat> reference(String process) {
        return heartbeats.computeIfAbsent(process, ignored -> new AtomicReference<>(EMPTY));
    }

    public record Heartbeat(Instant startedAt, Instant completedAt, Instant lastSucceededAt,
            int consecutiveFailures) { }

    public record OverdueWinSnapshot(int overdueWins, int stuckClosedSessions, Instant observedAt) { }
}
