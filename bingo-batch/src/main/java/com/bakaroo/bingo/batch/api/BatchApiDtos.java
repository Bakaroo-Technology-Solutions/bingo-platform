package com.bakaroo.bingo.batch.api;

import java.time.Instant;
import java.util.List;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public final class BatchApiDtos {

    private BatchApiDtos() {
    }

    public record JobSummaryResponse(
            String name,
            String description,
            String schedule,
            long intervalSeconds,
            String timeZone,
            boolean enabled,
            String lastExecutionStatus,
            Instant lastStartedAt,
            Instant nextScheduledRun,
            boolean canPause,
            boolean canEditSchedule,
            boolean canEditTimeZone,
            boolean canRunNow,
            boolean canRestart) {
    }

    public record JobExecutionSummaryResponse(
            long executionId,
            String status,
            Instant startedAt,
            Instant endedAt,
            Long durationMillis,
            String failureSummary) {
    }

    public record JobExecutionPageResponse(
            List<JobExecutionSummaryResponse> content,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean first,
            boolean last) {
    }

    public record StepExecutionResponse(
            String name,
            String status,
            Instant startedAt,
            Instant endedAt,
            Long durationMillis,
            long readCount,
            long writeCount,
            long filterCount,
            long commitCount,
            long rollbackCount,
            long skipCount,
            Integer sessionsStarted,
            Integer drawsAdvanced,
            Integer overdueWins,
            Integer stuckSessions) {
    }

    public record JobExecutionDetailResponse(
            long executionId,
            String jobName,
            String status,
            Instant startedAt,
            Instant endedAt,
            Long durationMillis,
            String failureSummary,
            List<StepExecutionResponse> steps) {
    }

    public record ScheduleUpdateRequest(
            @Min(10) @Max(86_400) long intervalSeconds,
            @NotBlank String timeZone,
            @NotBlank String requestId) {
    }

    public record SchedulePreviewResponse(
            String schedule,
            String timeZone,
            Instant nextScheduledRun) {
    }

    public record ScheduleChangeResponse(
            long previousIntervalSeconds,
            String previousTimeZone,
            long intervalSeconds,
            String timeZone,
            Instant nextScheduledRun) {
    }

    public record EnabledStateResponse(
            boolean previousEnabled,
            boolean enabled,
            Instant nextScheduledRun) {
    }

    public record EnabledStateRequest(boolean enabled, @NotBlank String requestId) {
    }

    public record LaunchRequest(@NotBlank String requestId) {
    }

    public record ActionAcceptedResponse(
            String requestId,
            Long executionId,
            String status) {
    }

    public record LiveDrawSweepResult(int sessionsStarted, int drawsAdvanced) {
    }

    public record UnclaimedWinReportResult(int overdueWins, int stuckSessions) {
    }
}
