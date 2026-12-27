package com.bakaroo.bingo.backend.feature.community.service;

import static com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.*;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrivateGamePolicyService {
  private static final long POLICY_ID = 1L;
  private static final String POLICY_PATH = "/api/v1/admin/game-policy/private-games/policies";

  private final JdbcTemplate jdbc;
  private final IdempotencyService idempotency;
  private final RequestHashService hashes;
  private final AuditLogService audit;
  private final GamePolicyProperties gamePolicy;
  private final TransactionalStaffAuthorizationService staffAuthorization;

  public PrivateGamePolicyService(
      JdbcTemplate jdbc,
      IdempotencyService idempotency,
      RequestHashService hashes,
      AuditLogService audit,
      GamePolicyProperties gamePolicy,
      TransactionalStaffAuthorizationService staffAuthorization) {
    this.jdbc = jdbc;
    this.idempotency = idempotency;
    this.hashes = hashes;
    this.audit = audit;
    this.gamePolicy = gamePolicy;
    this.staffAuthorization = staffAuthorization;
  }

  @Transactional(readOnly = true)
  public PrivateGamePolicyResponse current() {
    return toResponse(readPolicy(false));
  }

  @Transactional(readOnly = true)
  public Page<PrivateGamePolicyItemResponse> history(Pageable pageable) {
    var items =
        jdbc.query(
            """
            select id, winner_payout_percentage, minimum_platform_fee, status, version, reason,
                   created_at, activated_at
            from private_game_policy_items
            order by case when status='ACTIVE' then 0 else 1 end, created_at desc, id desc
            limit ? offset ?
            """,
            (resultSet, rowNumber) -> toItem(resultSet),
            pageable.getPageSize(),
            pageable.getOffset());
    Long total = jdbc.queryForObject("select count(*) from private_game_policy_items", Long.class);
    return new PageImpl<>(items, pageable, total == null ? 0 : total);
  }

  @Transactional
  public IdempotentResult<PrivateGamePolicyItemResponse> createDraft(
      BingoUserPrincipal principal, PrivateGamePolicyDraftRequest request, String idempotencyKey) {
    User actor = requireGamePolicyPermission(principal);
    String operationId = UUID.randomUUID().toString();
    return idempotency.execute(
        actor.getId(),
        idempotencyKey,
        hashes.hash("POST", POLICY_PATH, request),
        operationId,
        HttpStatus.CREATED.value(),
        PrivateGamePolicyItemResponse.class,
        () -> {
          Instant now = Instant.now();
          String reason = request.reason().trim();
          jdbc.update(
              """
              insert into private_game_policy_items (
                  winner_payout_percentage, minimum_platform_fee, status, version, reason,
                  created_by_user_id, created_at, status_changed_by_user_id, status_changed_at
              ) values (?, ?, 'DRAFT', 0, ?, ?, ?, ?, ?)
              """,
              request.winnerPayoutPercentage(),
              request.minimumPlatformFee(),
              reason,
              actor.getId(),
              Timestamp.from(now),
              actor.getId(),
              Timestamp.from(now));
          Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
          if (id == null) {
            throw new IllegalStateException("Unable to read the new private game policy ID");
          }
          audit.record(
              actor,
              "CREATE_PRIVATE_GAME_POLICY_DRAFT",
              "PRIVATE_GAME_POLICY",
              id,
              reason,
              operationId,
              Map.of(
                  "winnerPayoutPercentage", request.winnerPayoutPercentage(),
                  "minimumPlatformFee", request.minimumPlatformFee(),
                  "status", "DRAFT",
                  "version", 0));
          return readItem(id, false);
        });
  }

  @Transactional
  public IdempotentResult<PrivateGamePolicyItemResponse> activate(
      BingoUserPrincipal principal,
      long policyId,
      PrivateGamePolicyTransitionRequest request,
      String idempotencyKey) {
    User actor = requireGamePolicyPermission(principal);
    String path = POLICY_PATH + "/" + policyId + "/activate";
    String operationId = UUID.randomUUID().toString();
    return idempotency.execute(
        actor.getId(),
        idempotencyKey,
        hashes.hash("POST", path, request),
        operationId,
        HttpStatus.OK.value(),
        PrivateGamePolicyItemResponse.class,
        () -> activateDraft(actor, policyId, request, operationId));
  }

  @Transactional
  public IdempotentResult<PrivateGamePolicyItemResponse> deactivate(
      BingoUserPrincipal principal,
      long policyId,
      PrivateGamePolicyTransitionRequest request,
      String idempotencyKey) {
    User actor = requireGamePolicyPermission(principal);
    String path = POLICY_PATH + "/" + policyId + "/deactivate";
    String operationId = UUID.randomUUID().toString();
    return idempotency.execute(
        actor.getId(),
        idempotencyKey,
        hashes.hash("POST", path, request),
        operationId,
        HttpStatus.OK.value(),
        PrivateGamePolicyItemResponse.class,
        () -> deactivateActive(actor, policyId, request, operationId));
  }

  private PrivateGamePolicyItemResponse deactivateActive(
      User actor,
      long policyId,
      PrivateGamePolicyTransitionRequest request,
      String operationId) {
    lockCurrentPolicy();
    PolicyItemState active = readItemState(policyId, true);
    if (!"ACTIVE".equals(active.status())) {
      throw new ConflictException(
          "PRIVATE_GAME_POLICY_NOT_ACTIVE", "Only active private game policies can be deactivated");
    }
    if (request.version() != active.version()) {
      throw new ConflictException(
          "PRIVATE_GAME_POLICY_VERSION_CONFLICT",
          "The private game policy changed; reload it before deactivating");
    }

    Instant now = Instant.now();
    int updated =
        jdbc.update(
            """
            update private_game_policy_items
            set status='INACTIVE', version=version+1, status_changed_by_user_id=?, status_changed_at=?
            where id=? and status='ACTIVE' and version=?
            """,
            actor.getId(),
            Timestamp.from(now),
            active.id(),
            active.version());
    if (updated != 1) {
      throw new ConflictException(
          "PRIVATE_GAME_POLICY_STATUS_CONFLICT",
          "The active private game policy changed; reload the policy list");
    }
    audit.record(
        actor,
        "DEACTIVATE_PRIVATE_GAME_POLICY",
        "PRIVATE_GAME_POLICY",
        active.id(),
        active.reason(),
        operationId,
        Map.of(
            "previousStatus", "ACTIVE",
            "newStatus", "INACTIVE",
            "previousVersion", active.version(),
            "newVersion", active.version() + 1,
            "winnerPayoutPercentage", active.winnerPayoutPercentage(),
            "minimumPlatformFee", active.minimumPlatformFee()));
    return readItem(active.id(), false);
  }

  private PrivateGamePolicyItemResponse activateDraft(
      User actor, long policyId, PrivateGamePolicyTransitionRequest request, String operationId) {
    lockCurrentPolicy();
    PolicyItemState draft = readItemState(policyId, true);
    if (!("DRAFT".equals(draft.status()) || "INACTIVE".equals(draft.status()))) {
      throw new ConflictException(
          "PRIVATE_GAME_POLICY_NOT_ACTIVATABLE",
          "Only draft or inactive private game policies can be activated");
    }
    if (request.version() != draft.version()) {
      throw new ConflictException(
          "PRIVATE_GAME_POLICY_VERSION_CONFLICT",
          "The private game policy changed; reload it before activating");
    }

    PolicyItemState previousActive = readActiveItemForUpdate();
    Instant now = Instant.now();
    if (previousActive != null) {
      int deactivated =
          jdbc.update(
              """
              update private_game_policy_items
              set status='INACTIVE', version=version+1, status_changed_by_user_id=?, status_changed_at=?
              where id=? and status='ACTIVE'
              """,
              actor.getId(),
              Timestamp.from(now),
              previousActive.id());
      if (deactivated != 1) {
        throw new ConflictException(
            "PRIVATE_GAME_POLICY_STATUS_CONFLICT",
            "The active private game policy changed; reload the policy list");
      }
    }

    String previousStatus = draft.status();
    int activated =
        jdbc.update(
            """
            update private_game_policy_items
            set status='ACTIVE', version=version+1, status_changed_by_user_id=?,
                status_changed_at=?, activated_at=?
            where id=? and status=? and version=?
            """,
            actor.getId(),
            Timestamp.from(now),
            Timestamp.from(now),
            draft.id(),
            previousStatus,
            draft.version());
    if (activated != 1) {
      throw new ConflictException(
          "PRIVATE_GAME_POLICY_VERSION_CONFLICT",
          "The private game policy changed; reload it before activating");
    }

    int updated =
        jdbc.update(
            """
            update private_game_policy
            set winner_payout_percentage=?, minimum_platform_fee=?, version=version+1,
                reason=?, changed_by_user_id=?, changed_at=?
            where id=?
            """,
            draft.winnerPayoutPercentage(),
            draft.minimumPlatformFee(),
            draft.reason(),
            actor.getId(),
            Timestamp.from(now),
            POLICY_ID);
    if (updated != 1) {
      throw new NotFoundException(
          "PRIVATE_GAME_POLICY_MISSING", "Private game policy is not initialized");
    }

    Map<String, Object> metadata =
        new java.util.HashMap<>(
            Map.of(
                "previousStatus", previousStatus,
                "newStatus", "ACTIVE",
                "previousVersion", draft.version(),
                "newVersion", draft.version() + 1,
                "winnerPayoutPercentage", draft.winnerPayoutPercentage(),
                "minimumPlatformFee", draft.minimumPlatformFee()));
    if (previousActive != null) {
      metadata.put("previousActivePolicyId", previousActive.id());
      metadata.put("previousActiveVersion", previousActive.version());
      metadata.put("previousActiveStatus", "INACTIVE");
    }
    audit.record(
        actor,
        "ACTIVATE_PRIVATE_GAME_POLICY",
        "PRIVATE_GAME_POLICY",
        draft.id(),
        draft.reason(),
        operationId,
        metadata);
    return readItem(draft.id(), false);
  }

  private void lockCurrentPolicy() {
    Long found =
        jdbc.query(
            "select id from private_game_policy where id=? for update",
            resultSet -> resultSet.next() ? resultSet.getLong(1) : null,
            POLICY_ID);
    if (found == null) {
      throw new NotFoundException(
          "PRIVATE_GAME_POLICY_MISSING", "Private game policy is not initialized");
    }
  }

  private PolicyItemState readActiveItemForUpdate() {
    return jdbc.query(
        """
        select id, winner_payout_percentage, minimum_platform_fee, status, version, reason
        from private_game_policy_items
        where status='ACTIVE'
        for update
        """,
        resultSet -> resultSet.next() ? toItemState(resultSet) : null);
  }

  private PrivateGamePolicyItemResponse readItem(long id, boolean forUpdate) {
    String sql =
        """
        select id, winner_payout_percentage, minimum_platform_fee, status, version, reason,
               created_at, activated_at
        from private_game_policy_items
        where id=?
        """
            + (forUpdate ? " for update" : "");
    return jdbc.query(
        sql,
        resultSet -> {
          if (!resultSet.next()) {
            throw new NotFoundException(
                "PRIVATE_GAME_POLICY_NOT_FOUND", "Private game policy was not found");
          }
          return toItem(resultSet);
        },
        id);
  }

  private PolicyItemState readItemState(long id, boolean forUpdate) {
    String sql =
        """
        select id, winner_payout_percentage, minimum_platform_fee, status, version, reason
        from private_game_policy_items
        where id=?
        """
            + (forUpdate ? " for update" : "");
    return jdbc.query(
        sql,
        resultSet -> {
          if (!resultSet.next()) {
            throw new NotFoundException(
                "PRIVATE_GAME_POLICY_NOT_FOUND", "Private game policy was not found");
          }
          return toItemState(resultSet);
        },
        id);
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
        minimumTicketPrice(state),
        state.version(),
        state.reason(),
        state.changedByUserId(),
        state.changedAt());
  }

  private BigDecimal minimumTicketPrice(PolicyState policy) {
    BigInteger high = BigInteger.ONE;
    BigInteger maximumCents = BigInteger.TEN.pow(19).subtract(BigInteger.ONE);
    while (!isValidTicketPrice(new BigDecimal(high, 2), policy)) {
      if (high.compareTo(maximumCents.divide(BigInteger.TWO)) >= 0) {
        if (!isValidTicketPrice(new BigDecimal(maximumCents, 2), policy)) {
          throw new IllegalStateException("No valid private game ticket price exists for the active policy");
        }
        high = maximumCents;
        break;
      }
      high = high.multiply(BigInteger.TWO);
    }

    BigInteger low = BigInteger.ONE;
    while (low.compareTo(high) < 0) {
      BigInteger middle = low.add(high).shiftRight(1);
      if (isValidTicketPrice(new BigDecimal(middle, 2), policy)) {
        high = middle;
      } else {
        low = middle.add(BigInteger.ONE);
      }
    }
    return new BigDecimal(low, 2);
  }

  private boolean isValidTicketPrice(BigDecimal ticketPrice, PolicyState policy) {
    BigDecimal ticketSales = ticketPrice.multiply(BigDecimal.valueOf(2));
    BigDecimal percentagePool =
        ticketSales
            .multiply(policy.winnerPayoutPercentage())
            .divide(BigDecimal.valueOf(100), 2, RoundingMode.FLOOR);
    BigDecimal percentageRetention =
        ticketSales
            .multiply(BigDecimal.valueOf(gamePolicy.minimumHouseMarginBps()))
            .divide(BigDecimal.valueOf(10000), 2, RoundingMode.CEILING);
    BigDecimal available =
        ticketSales
            .subtract(percentageRetention.max(policy.minimumPlatformFee()))
            .subtract(gamePolicy.sessionCostReserve())
            .max(BigDecimal.ZERO);
    BigDecimal minimumPrize = percentagePool.min(available);
    BigDecimal perTicketPrize =
        ticketPrice
            .multiply(policy.winnerPayoutPercentage())
            .divide(BigDecimal.valueOf(100), 2, RoundingMode.FLOOR);
    return minimumPrize.compareTo(new BigDecimal("0.02")) >= 0
        && perTicketPrize.compareTo(new BigDecimal("0.01")) >= 0;
  }

  private PrivateGamePolicyItemResponse toItem(java.sql.ResultSet resultSet)
      throws java.sql.SQLException {
    Timestamp createdAt = resultSet.getTimestamp("created_at");
    Timestamp activatedAt = resultSet.getTimestamp("activated_at");
    if (createdAt == null) {
      throw new IllegalStateException("Private game policy item has no creation timestamp");
    }
    return new PrivateGamePolicyItemResponse(
        resultSet.getLong("id"),
        resultSet.getBigDecimal("winner_payout_percentage"),
        resultSet.getBigDecimal("minimum_platform_fee"),
        resultSet.getString("status"),
        resultSet.getLong("version"),
        resultSet.getString("reason"),
        createdAt.toInstant(),
        activatedAt == null ? null : activatedAt.toInstant());
  }

  private PolicyItemState toItemState(java.sql.ResultSet resultSet)
      throws java.sql.SQLException {
    return new PolicyItemState(
        resultSet.getLong("id"),
        resultSet.getBigDecimal("winner_payout_percentage"),
        resultSet.getBigDecimal("minimum_platform_fee"),
        resultSet.getString("status"),
        resultSet.getLong("version"),
        resultSet.getString("reason"));
  }

  private User requireGamePolicyPermission(BingoUserPrincipal principal) {
    User actor = principal == null ? null : principal.getUser();
    if (actor == null || principal == null || !principal.isEnabled()) {
      throw new org.springframework.security.access.AccessDeniedException(
          "Active staff account required");
    }
    principal.requirePermission("GAME_POLICY_MANAGE");
    staffAuthorization.requireCurrentPermission(principal, "GAME_POLICY_MANAGE");
    return actor;
  }

  private record PolicyState(
      BigDecimal winnerPayoutPercentage,
      BigDecimal minimumPlatformFee,
      long version,
      String reason,
      Long changedByUserId,
      Instant changedAt) {}

  private record PolicyItemState(
      long id,
      BigDecimal winnerPayoutPercentage,
      BigDecimal minimumPlatformFee,
      String status,
      long version,
      String reason) {}
}
