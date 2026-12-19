package com.bakaroo.bingo.backend.feature.admin.service;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

@Component
public class ScheduledProcessHealthRegistry {
    public static final String GAME_DRAW_SWEEP = "game-draw-sweep";
    public static final String OVERDUE_WIN_SWEEP = "overdue-win-sweep";

    private static final Heartbeat EMPTY = new Heartbeat(null, null, null, 0, null, null, null, null, null);
    private final ConcurrentHashMap<String, AtomicReference<Heartbeat>> heartbeats = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ProcessDefinition> definitions = new ConcurrentHashMap<>();
    private final AtomicReference<OverdueWinSnapshot> overdueWins = new AtomicReference<>();

    public Heartbeat heartbeat(String process) {
        return heartbeats.computeIfAbsent(process, ignored -> new AtomicReference<>(EMPTY)).get();
    }

    public void register(ProcessDefinition definition) {
        definitions.put(definition.id(), definition);
    }

    public List<ProcessDefinition> definitions() {
        return definitions.values().stream().sorted(java.util.Comparator.comparing(ProcessDefinition::id)).toList();
    }

    public ProcessDefinition definition(String process) {
        return definitions.get(process);
    }

    // Called from frequent scheduled jobs; this in-memory heartbeat must not be mutation-audited.
    public void started(String process, Instant at) {
        reference(process).updateAndGet(current ->
                new Heartbeat(at, current.completedAt(), current.lastSucceededAt(), current.consecutiveFailures(),
                        current.lastFailedAt(), current.lastFailure(), current.durationMillis(),
                        current.recordsProcessed(), current.backlog()));
    }

    public void succeeded(String process, Instant at) {
        succeeded(process, at, null, null);
    }

    public void succeeded(String process, Instant at, Long recordsProcessed, Long backlog) {
        reference(process).updateAndGet(current -> new Heartbeat(
                current.startedAt(), at, at, 0, current.lastFailedAt(), current.lastFailure(),
                durationMillis(current.startedAt(), at), recordsProcessed, backlog));
    }

    public void failed(String process, Instant at) {
        failed(process, at, null);
    }

    public void failed(String process, Instant at, Throwable failure) {
        reference(process).updateAndGet(current -> new Heartbeat(
                current.startedAt(), at, current.lastSucceededAt(), current.consecutiveFailures() + 1,
                at, failure == null ? null : failure.getClass().getSimpleName(),
                durationMillis(current.startedAt(), at), current.recordsProcessed(), current.backlog()));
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

    private static Long durationMillis(Instant startedAt, Instant completedAt) {
        return startedAt == null ? null : Math.max(0, java.time.Duration.between(startedAt, completedAt).toMillis());
    }

    public record ProcessDefinition(String id, String name, long intervalMillis, long initialDelayMillis,
            boolean enabled, boolean adminControllable, Instant registeredAt) { }

    public record Heartbeat(Instant startedAt, Instant completedAt, Instant lastSucceededAt,
            int consecutiveFailures, Instant lastFailedAt, String lastFailure, Long durationMillis,
            Long recordsProcessed, Long backlog) { }

    public record OverdueWinSnapshot(int overdueWins, int stuckClosedSessions, Instant observedAt) { }
}
