package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.game.dto.HistoricalClaimRecoveryAssessmentResponse;
import com.bakaroo.bingo.backend.feature.game.dto.HistoricalClaimRecoveryAssessmentSummary;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.HistoricalClaimRecoveryStatus;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class HistoricalClaimRecoveryService {

    private static final int MAX_BATCH_SIZE = 50;

    private final JdbcTemplate jdbc;
    private final GameSessionRepository sessions;
    private final HistoricalClaimReconciliationService reconciliation;
    private final BingoGameService games;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate isolatedSessionTransaction;
    private final TransactionalStaffAuthorizationService staffAuthorization;

    public HistoricalClaimRecoveryService(
            JdbcTemplate jdbc,
            GameSessionRepository sessions,
            HistoricalClaimReconciliationService reconciliation,
            BingoGameService games,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.reconciliation = reconciliation;
        this.games = games;
        this.objectMapper = objectMapper;
        this.staffAuthorization = staffAuthorization;
        this.isolatedSessionTransaction = new TransactionTemplate(transactionManager);
        this.isolatedSessionTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @PreAuthorize("hasAuthority('GAME_CLAIM_RECOVERY')")
    public List<HistoricalClaimRecoveryAssessmentSummary> assessNextBatch(
            BingoUserPrincipal principal, long afterSessionId, int limit) {
        requireBatchLimit(limit);
        if (afterSessionId < 0) {
            throw new BadRequestException("INVALID_RECOVERY_CURSOR", "The recovery cursor cannot be negative");
        }
        Long actorId = requireActor(principal).getId();
        List<Long> sessionIds = jdbc.queryForList("""
                select session_id
                from bingo_historical_claim_recovery_sessions
                where session_id > ? and status <> 'COMPLETED'
                order by session_id
                limit ?
                """, Long.class, afterSessionId, limit);
        List<HistoricalClaimRecoveryAssessmentSummary> results = new ArrayList<>(sessionIds.size());
        for (Long sessionId : sessionIds) {
            HistoricalClaimRecoveryAssessmentSummary summary = isolatedSessionTransaction.execute(
                    status -> {
                        staffAuthorization.requireCurrentPermission(principal, "GAME_CLAIM_RECOVERY");
                        return assessSession(sessionId, actorId);
                    });
            if (summary != null) {
                results.add(summary);
            }
        }
        return List.copyOf(results);
    }

    @PreAuthorize("hasAuthority('GAME_CLAIM_RECOVERY')")
    public HistoricalClaimRecoveryAssessmentResponse getAssessment(Long assessmentId) {
        return readAssessment(assessmentId);
    }

    @PreAuthorize("hasAuthority('GAME_CLAIM_RECOVERY')")
    public HistoricalClaimRecoveryAssessmentResponse processAssessment(
            Long assessmentId, BingoUserPrincipal principal, String expectedReportSha256) {
        if (expectedReportSha256 == null || !expectedReportSha256.matches("[0-9a-f]{64}")) {
            throw new BadRequestException("INVALID_RECOVERY_REPORT_HASH",
                    "A lowercase SHA-256 hash from the reviewed assessment report is required");
        }
        Long actorId = requireActor(principal).getId();
        HistoricalClaimRecoveryAssessmentResponse response = isolatedSessionTransaction.execute(
                status -> {
                    staffAuthorization.requireCurrentPermission(principal, "GAME_CLAIM_RECOVERY");
                    return processAssessmentInTransaction(assessmentId, actorId, expectedReportSha256);
                });
        if (response == null) {
            throw new IllegalStateException("Historical claim recovery returned no processing result");
        }
        return response;
    }

    private HistoricalClaimRecoveryAssessmentSummary assessSession(Long sessionId, Long actorId) {
        SessionState sessionState = lockRecoverySession(sessionId);
        if (sessionState.status() == HistoricalClaimRecoveryStatus.COMPLETED) {
            return null;
        }
        GameSession session = sessions.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        HistoricalClaimReconciliationService.Assessment report = reconciliation.assess(session);
        String reportJson = serialize(report);
        String reportHash = sha256(reportJson);
        HistoricalClaimRecoveryStatus resultStatus = assessmentStatus(report);
        Instant assessedAt = Instant.now();
        Long assessmentId = insertAssessment(sessionId, actorId, assessedAt, resultStatus, reportHash, reportJson);
        jdbc.update("""
                update bingo_historical_claim_recovery_sessions
                set status = ?, latest_assessment_id = ?, updated_at = UTC_TIMESTAMP(6)
                where session_id = ?
                """, resultStatus.name(), assessmentId, sessionId);
        return summary(assessmentId, sessionId, resultStatus, reportHash, report, assessedAt);
    }

    private HistoricalClaimRecoveryAssessmentResponse processAssessmentInTransaction(
            Long assessmentId, Long actorId, String expectedReportSha256) {
        StoredAssessment stored = lockAssessment(assessmentId);
        SessionState sessionState = lockRecoverySession(stored.sessionId());
        if (stored.status() == HistoricalClaimRecoveryStatus.COMPLETED
                && sessionState.status() == HistoricalClaimRecoveryStatus.COMPLETED) {
            return response(stored);
        }
        if (!MessageDigest.isEqual(
                stored.reportSha256().getBytes(StandardCharsets.US_ASCII),
                expectedReportSha256.getBytes(StandardCharsets.US_ASCII))) {
            throw new ConflictException("RECOVERY_REPORT_HASH_MISMATCH",
                    "The submitted report hash does not match the stored assessment");
        }
        if (!Objects.equals(sessionState.latestAssessmentId(), assessmentId)
                || (sessionState.status() != HistoricalClaimRecoveryStatus.READY_FOR_RECOVERY
                        && sessionState.status() != HistoricalClaimRecoveryStatus.READY_FOR_COMPLETION)) {
            throw new ConflictException("RECOVERY_ASSESSMENT_NOT_PROCESSABLE",
                    "Only the latest safe assessment can be processed");
        }

        GameSession session = sessions.findByIdForUpdate(stored.sessionId())
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        HistoricalClaimReconciliationService.Assessment currentReport = reconciliation.assess(session);
        if (!stored.reportSha256().equals(sha256(serialize(currentReport)))) {
            jdbc.update("""
                    update bingo_historical_claim_recovery_assessments
                    set status = 'STALE'
                    where id = ?
                    """, assessmentId);
            jdbc.update("""
                    update bingo_historical_claim_recovery_sessions
                    set status = 'ASSESSMENT_REQUIRED', updated_at = UTC_TIMESTAMP(6)
                    where session_id = ?
                    """, stored.sessionId());
            StoredAssessment stale = loadAssessment(assessmentId);
            return response(stale);
        }
        if (!currentReport.safeToRecover()) {
            jdbc.update("""
                    update bingo_historical_claim_recovery_assessments
                    set status = 'INVESTIGATION_REQUIRED'
                    where id = ?
                    """, assessmentId);
            jdbc.update("""
                    update bingo_historical_claim_recovery_sessions
                    set status = 'INVESTIGATION_REQUIRED', updated_at = UTC_TIMESTAMP(6)
                    where session_id = ?
                    """, stored.sessionId());
            return response(loadAssessment(assessmentId));
        }

        int createdClaims = currentReport.hasMissingClaims()
                ? games.createHistoricalAutomaticWinClaims(stored.sessionId())
                : 0;
        HistoricalClaimReconciliationService.Assessment finalReport = reconciliation.assess(session);
        if (!finalReport.complete()) {
            throw new ConflictException("RECOVERY_DID_NOT_RECONCILE",
                    "Recovered claims did not resolve every eligible winning obligation; no completion marker was written");
        }

        session.setAutomaticClaimSweepCompletedAt(Instant.now());
        sessions.saveAndFlush(session);
        Instant processedAt = Instant.now();
        jdbc.update("""
                update bingo_historical_claim_recovery_sessions
                set status = 'COMPLETED', processed_by_user_id = ?, processed_at = ?,
                    updated_at = UTC_TIMESTAMP(6)
                where session_id = ?
                """, actorId, Timestamp.from(processedAt), stored.sessionId());
        jdbc.update("""
                update bingo_historical_claim_recovery_assessments
                set status = 'COMPLETED', processed_by_user_id = ?, processed_at = ?,
                    claims_created = ?, final_report_json = ?
                where id = ?
                """, actorId, Timestamp.from(processedAt), createdClaims, serialize(finalReport), assessmentId);
        return response(loadAssessment(assessmentId));
    }

    private HistoricalClaimRecoveryAssessmentSummary summary(
            Long assessmentId,
            Long sessionId,
            HistoricalClaimRecoveryStatus status,
            String reportHash,
            HistoricalClaimReconciliationService.Assessment report,
            Instant assessedAt) {
        long inconsistencies = report.count(HistoricalClaimReconciliationService.Classification.INCONSISTENT_RECORDS)
                + report.recordIssues().size()
                + report.financialExceptions().values().stream().mapToLong(Long::longValue).sum();
        return new HistoricalClaimRecoveryAssessmentSummary(
                assessmentId,
                sessionId,
                status,
                reportHash,
                report.eligibleWins().size(),
                report.count(HistoricalClaimReconciliationService.Classification.MISSING_CLAIM),
                inconsistencies,
                assessedAt);
    }

    private HistoricalClaimRecoveryStatus assessmentStatus(
            HistoricalClaimReconciliationService.Assessment report) {
        if (!report.safeToRecover()) {
            return HistoricalClaimRecoveryStatus.INVESTIGATION_REQUIRED;
        }
        return report.hasMissingClaims()
                ? HistoricalClaimRecoveryStatus.READY_FOR_RECOVERY
                : HistoricalClaimRecoveryStatus.READY_FOR_COMPLETION;
    }

    private HistoricalClaimRecoveryAssessmentResponse readAssessment(Long assessmentId) {
        return response(loadAssessment(assessmentId));
    }

    private HistoricalClaimRecoveryAssessmentResponse response(StoredAssessment stored) {
        return new HistoricalClaimRecoveryAssessmentResponse(
                stored.id(),
                stored.sessionId(),
                stored.assessedBy(),
                stored.assessedAt(),
                stored.status(),
                stored.reportSha256(),
                deserialize(stored.reportJson()),
                stored.processedBy(),
                stored.processedAt(),
                stored.claimsCreated(),
                stored.finalReportJson() == null ? null : deserialize(stored.finalReportJson()));
    }

    private StoredAssessment lockAssessment(Long assessmentId) {
        return jdbc.query("""
                select id, session_id, assessed_by_user_id, assessed_at, status, report_sha256,
                       report_json, processed_by_user_id, processed_at, claims_created, final_report_json
                from bingo_historical_claim_recovery_assessments
                where id = ?
                for update
                """, this::mapAssessment, assessmentId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "RECOVERY_ASSESSMENT_NOT_FOUND", "Historical claim recovery assessment not found"));
    }

    private StoredAssessment loadAssessment(Long assessmentId) {
        return jdbc.query("""
                select id, session_id, assessed_by_user_id, assessed_at, status, report_sha256,
                       report_json, processed_by_user_id, processed_at, claims_created, final_report_json
                from bingo_historical_claim_recovery_assessments
                where id = ?
                """, this::mapAssessment, assessmentId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "RECOVERY_ASSESSMENT_NOT_FOUND", "Historical claim recovery assessment not found"));
    }

    private StoredAssessment mapAssessment(java.sql.ResultSet resultSet, int rowNum)
            throws java.sql.SQLException {
        return new StoredAssessment(
                resultSet.getLong("id"),
                resultSet.getLong("session_id"),
                resultSet.getLong("assessed_by_user_id"),
                resultSet.getTimestamp("assessed_at").toInstant(),
                HistoricalClaimRecoveryStatus.valueOf(resultSet.getString("status")),
                resultSet.getString("report_sha256"),
                resultSet.getString("report_json"),
                nullableLong(resultSet, "processed_by_user_id"),
                nullableInstant(resultSet, "processed_at"),
                resultSet.getInt("claims_created"),
                resultSet.getString("final_report_json"));
    }

    private SessionState lockRecoverySession(Long sessionId) {
        return jdbc.query("""
                select status, latest_assessment_id
                from bingo_historical_claim_recovery_sessions
                where session_id = ?
                for update
                """, (resultSet, rowNum) -> new SessionState(
                                HistoricalClaimRecoveryStatus.valueOf(resultSet.getString("status")),
                                nullableLong(resultSet, "latest_assessment_id")),
                sessionId).stream().findFirst().orElseThrow(() -> new NotFoundException(
                                "HISTORICAL_RECOVERY_SESSION_NOT_FOUND",
                                "The session is not staged for historical claim recovery"));
    }

    private Long insertAssessment(
            Long sessionId, Long actorId, Instant assessedAt, HistoricalClaimRecoveryStatus status,
            String reportHash, String reportJson) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    insert into bingo_historical_claim_recovery_assessments
                        (session_id, assessed_by_user_id, assessed_at, status, report_sha256, report_json)
                    values (?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, sessionId);
            statement.setLong(2, actorId);
            statement.setTimestamp(3, Timestamp.from(assessedAt));
            statement.setString(4, status.name());
            statement.setString(5, reportHash);
            statement.setString(6, reportJson);
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("MySQL did not return an ID for the recovery assessment");
        }
        return key.longValue();
    }

    private String serialize(HistoricalClaimReconciliationService.Assessment report) {
        try {
            return objectMapper.writeValueAsString(report);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize historical claim reconciliation report", exception);
        }
    }

    private HistoricalClaimReconciliationService.Assessment deserialize(String reportJson) {
        try {
            return objectMapper.readValue(reportJson, HistoricalClaimReconciliationService.Assessment.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to deserialize stored historical claim report", exception);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private User requireActor(BingoUserPrincipal principal) {
        if (principal == null || principal.getUser() == null || !principal.isEnabled()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "An active staff account is required for historical claim recovery");
        }
        principal.requirePermission("GAME_CLAIM_RECOVERY");
        return principal.getUser();
    }

    private static void requireBatchLimit(int limit) {
        if (limit < 1 || limit > MAX_BATCH_SIZE) {
            throw new BadRequestException("INVALID_RECOVERY_BATCH_SIZE",
                    "Historical claim recovery batches must contain between 1 and 50 sessions");
        }
    }

    private static Long nullableLong(java.sql.ResultSet resultSet, String column) throws java.sql.SQLException {
        long value = resultSet.getLong(column);
        return resultSet.wasNull() ? null : value;
    }

    private static Instant nullableInstant(java.sql.ResultSet resultSet, String column)
            throws java.sql.SQLException {
        Timestamp timestamp = resultSet.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private record SessionState(HistoricalClaimRecoveryStatus status, Long latestAssessmentId) {
    }

    private record StoredAssessment(
            Long id,
            Long sessionId,
            Long assessedBy,
            Instant assessedAt,
            HistoricalClaimRecoveryStatus status,
            String reportSha256,
            String reportJson,
            Long processedBy,
            Instant processedAt,
            Integer claimsCreated,
            String finalReportJson) {
    }
}
