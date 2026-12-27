package com.bakaroo.bingo.backend.feature.community.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.PrivateGamePolicyItemResponse;
import com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class PrivateGamePolicyServiceTest {
  @Test
  void returnsLifecyclePolicyItemsFromThePersistentHistory() throws Exception {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    ResultSet resultSet = mock(ResultSet.class);
    Instant createdAt = Instant.parse("2026-12-01T12:00:00Z");
    when(resultSet.getLong("id")).thenReturn(7L);
    when(resultSet.getBigDecimal("winner_payout_percentage")).thenReturn(new BigDecimal("75.00"));
    when(resultSet.getBigDecimal("minimum_platform_fee")).thenReturn(new BigDecimal("6.50"));
    when(resultSet.getString("status")).thenReturn("ACTIVE");
    when(resultSet.getLong("version")).thenReturn(2L);
    when(resultSet.getString("reason")).thenReturn("Adjust game economics");
    when(resultSet.getTimestamp("created_at")).thenReturn(Timestamp.from(createdAt));
    when(resultSet.getTimestamp("activated_at")).thenReturn(Timestamp.from(createdAt));
    doAnswer(
            invocation -> {
              RowMapper<PrivateGamePolicyItemResponse> mapper = invocation.getArgument(1);
              return List.of(mapper.mapRow(resultSet, 0));
            })
        .when(jdbc)
        .query(
            anyString(),
            ArgumentMatchers.<RowMapper<PrivateGamePolicyItemResponse>>any(),
            any(Object[].class));
    when(jdbc.queryForObject("select count(*) from private_game_policy_items", Long.class))
        .thenReturn(1L);
    var service =
        new PrivateGamePolicyService(
            jdbc,
            mock(IdempotencyService.class),
            mock(RequestHashService.class),
            mock(AuditLogService.class),
            new GamePolicyProperties(1000, new BigDecimal("0.00"), java.time.Duration.ofHours(24)),
            mock(TransactionalStaffAuthorizationService.class));

    var history = service.history(PageRequest.of(0, 20));

    assertEquals(
        List.of(
            new PrivateGamePolicyItemResponse(
                7,
                new BigDecimal("75.00"),
                new BigDecimal("6.50"),
                "ACTIVE",
                2,
                "Adjust game economics",
                createdAt,
                createdAt)),
        history.getContent());
    assertEquals(1, history.getTotalElements());
  }
}
