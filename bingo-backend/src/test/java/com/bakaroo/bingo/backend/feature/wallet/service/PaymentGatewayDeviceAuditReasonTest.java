package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceAuditResponse;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;

class PaymentGatewayDeviceAuditReasonTest {
    @Test
    void returnsTheReasonStoredInAuditMetadata() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentGatewayAdminQueryService service = new PaymentGatewayAdminQueryService(
                jdbc,
                mock(AuditLogService.class),
                mock(PaymentGatewayHealthSettingsService.class),
                mock(PaymentGatewayHealthPolicy.class),
                mock(PaymentGatewayReferenceLockService.class),
                mock(PaymentGatewayProcessingBacklogService.class));

        when(jdbc.query(
                contains("select id from payment_gateway_devices"),
                org.mockito.ArgumentMatchers.<ResultSetExtractor<Long>>any(),
                eq("gateway-qa-01"))).thenAnswer(invocation -> {
                    ResultSetExtractor<Long> extractor = invocation.getArgument(1);
                    ResultSet result = mock(ResultSet.class);
                    when(result.next()).thenReturn(true, false);
                    when(result.getLong(1)).thenReturn(42L);
                    return extractor.extractData(result);
                });
        when(jdbc.query(
                contains("JSON_UNQUOTE(JSON_EXTRACT(metadata_json, '$.reason'))"),
                org.mockito.ArgumentMatchers.<RowMapper<PaymentGatewayDeviceAuditResponse>>any(),
                eq(42L))).thenAnswer(invocation -> {
                    RowMapper<PaymentGatewayDeviceAuditResponse> mapper = invocation.getArgument(1);
                    ResultSet result = mock(ResultSet.class);
                    when(result.getLong("id")).thenReturn(10L);
                    when(result.getLong("actor_user_id")).thenReturn(7L);
                    when(result.wasNull()).thenReturn(false);
                    when(result.getString("action")).thenReturn("DEVICE_SUSPENDED");
                    when(result.getString("reason")).thenReturn("Pause during review");
                    when(result.getTimestamp("occurred_at"))
                            .thenReturn(Timestamp.from(Instant.parse("2026-04-15T12:30:00Z")));
                    return List.of(mapper.mapRow(result, 0));
                });

        List<PaymentGatewayDeviceAuditResponse> history = service.deviceAudit("gateway-qa-01");

        assertThat(history).singleElement()
                .extracting(PaymentGatewayDeviceAuditResponse::reason)
                .isEqualTo("Pause during review");
    }
}
