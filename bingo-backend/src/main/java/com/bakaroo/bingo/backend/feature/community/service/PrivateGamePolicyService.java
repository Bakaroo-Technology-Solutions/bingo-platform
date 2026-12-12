package com.bakaroo.bingo.backend.feature.community.service;

import static com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.*;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrivateGamePolicyService {
  private static final long POLICY_ID = 1L;
  private static final String POLICY_PATH = "/api/v1/admin/game-policy/private-games";

  private final JdbcTemplate jdbc;
  private final IdempotencyService idempotency;
  private final RequestHashService hashes;
  private final AuditLogService audit;

  public PrivateGamePolicyService(
      JdbcTemplate jdbc,
      IdempotencyService idempotency,
      RequestHashService hashes,
      AuditLogService audit) {
    this.jdbc = jdbc;
    this.idempotency = idempotency;
    this.hashes = hashes;
    this.audit = audit;
  }

  @Transactional(readOnly = true)
  public PrivateGamePolicyResponse current() {
    return toResponse(readPolicy(false));
  }

  @Transactional
  public IdempotentResult<PrivateGamePolicyResponse> update(
      BingoUserPrincipal principal, PrivateGamePolicyRequest request, String idempotencyKey) {
    User actor = requireAdmin(principal);
    String operationId = UUID.randomUUID().toString();
    return idempotency.execute(
        actor.getId(),
        idempotencyKey,
        hashes.hash("PUT", POLICY_PATH, request),
        operationId,
        HttpStatus.OK.value(),
        PrivateGamePolicyResponse.class,
        () -> {
          PolicyState before = readPolicy(true);
          if (request.version() != before.version()) {
            throw new ConflictException(
                "PRIVATE_GAME_POLICY_VERSION_CONFLICT",
                "The private game policy changed; reload it before saving again");
          }

          String reason = request.reason().trim();
          int updated =
              jdbc.update(
                  """
                  update private_game_policy
                  set winner_payout_percentage=?, minimum_platform_fee=?, version=version+1,
                      reason=?, changed_by_user_id=?, changed_at=?
                  where id=? and version=?
                  """,
                  request.winnerPayoutPercentage(),
                  request.minimumPlatformFee(),
                  reason,
                  actor.getId(),
                  Timestamp.from(Instant.now()),
                  POLICY_ID,
                  before.version());
          if (updated != 1) {
            throw new ConflictException(
                "PRIVATE_GAME_POLICY_VERSION_CONFLICT",
                "The private game policy changed; reload it before saving again");
          }

          audit.record(
              actor,
              "UPDATE_PRIVATE_GAME_POLICY",
              "PRIVATE_GAME_POLICY",
              POLICY_ID,
              reason,
              operationId,
              Map.of(
                  "previousWinnerPayoutPercentage", before.winnerPayoutPercentage(),
                  "newWinnerPayoutPercentage", request.winnerPayoutPercentage(),
                  "previousMinimumPlatformFee", before.minimumPlatformFee(),
                  "newMinimumPlatformFee", request.minimumPlatformFee(),
                  "previousVersion", before.version(),
                  "newVersion", before.version() + 1));
          return current();
        });
  }

  private PolicyState readPolicy(boolean forUpdate) {
    String sql =
        """
        select winner_payout_percentage, minimum_platform_fee, version, reason,
               changed_by_user_id, changed_at
        from private_game_policy where id=?
        """
            + (forUpdate ? " for update" : "");
    return jdbc.query(
        sql,
        resultSet -> {
          if (!resultSet.next()) {
            throw new NotFoundException(
                "PRIVATE_GAME_POLICY_MISSING", "Private game policy is not initialized");
          }
          long actorId = resultSet.getLong("changed_by_user_id");
          Long changedByUserId = resultSet.wasNull() ? null : actorId;
          Timestamp changedAt = resultSet.getTimestamp("changed_at");
          if (changedAt == null) {
            throw new IllegalStateException("Private game policy has no change timestamp");
          }
          return new PolicyState(
              resultSet.getBigDecimal("winner_payout_percentage"),
              resultSet.getBigDecimal("minimum_platform_fee"),
              resultSet.getLong("version"),
              resultSet.getString("reason"),
              changedByUserId,
              changedAt.toInstant());
        },
        POLICY_ID);
  }

  private PrivateGamePolicyResponse toResponse(PolicyState state) {
    return new PrivateGamePolicyResponse(
        state.winnerPayoutPercentage(),
        state.minimumPlatformFee(),
        state.version(),
        state.reason(),
        state.changedByUserId(),
        state.changedAt());
  }

  private User requireAdmin(BingoUserPrincipal principal) {
    User actor = principal == null ? null : principal.getUser();
    if (actor == null || !actor.isActive() || !actor.hasRole(UserRole.ADMIN)) {
      throw new org.springframework.security.access.AccessDeniedException(
          "Active admin account required");
    }
    return actor;
  }

  private record PolicyState(
      BigDecimal winnerPayoutPercentage,
      BigDecimal minimumPlatformFee,
      long version,
      String reason,
      Long changedByUserId,
      Instant changedAt) {}
}
