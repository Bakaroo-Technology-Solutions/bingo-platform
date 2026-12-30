package com.bakaroo.bingo.backend.feature.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.notification.controller.AdminNotificationController;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.bakaroo.bingo.backend.feature.notification.service.NoopPushNotificationSender;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeliverySender;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class AdminNotificationControllerTest {
    @Test
    void notificationEndpointsRequireExplicitPermissions() throws NoSuchMethodException {
        assertEquals("denyAll()", AdminNotificationController.class.getAnnotation(PreAuthorize.class).value());
        assertEquals("hasAuthority('NOTIFICATION_VIEW')",
                AdminNotificationController.class.getMethod("overview").getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void essentialInAppFinancialRuleCannotBeDisabled() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class); AuditLogService audit=mock(AuditLogService.class);
        AdminNotificationController controller=new AdminNotificationController(jdbc,audit);
        ResponseStatusException error=assertThrows(ResponseStatusException.class,
                ()->controller.updateRule("DEPOSIT","IN_APP",Map.of("enabled",false),null));
        assertEquals(HttpStatus.BAD_REQUEST,error.getStatusCode());
        verify(jdbc,never()).update(anyString(),org.mockito.ArgumentMatchers.<Object[]>any());
    }

    @Test
    void everyMandatoryHistoryCategoryRejectsAnAdminInAppOptOut() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        AdminNotificationController controller=new AdminNotificationController(jdbc,mock(AuditLogService.class));
        for (String category : List.of("DEPOSIT", "WITHDRAWAL", "WIN_CLAIM", "PRIZE", "WALLET", "TICKET", "ACCOUNT", "SECURITY")) {
            ResponseStatusException error=assertThrows(ResponseStatusException.class,
                    ()->controller.updateRule(category,"IN_APP",Map.of("enabled",false),null));
            assertEquals(HttpStatus.BAD_REQUEST,error.getStatusCode());
        }
        verify(jdbc,never()).update(anyString(),org.mockito.ArgumentMatchers.<Object[]>any());
    }

    @Test
    void notificationDetailQueryScopesTheRecipientToRequestedPlayer() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class); AdminNotificationController controller=new AdminNotificationController(jdbc,mock(AuditLogService.class));
        when(jdbc.queryForList(anyString(),eq(31L),eq(9001L))).thenReturn(List.of());
        ResponseStatusException error=assertThrows(ResponseStatusException.class,()->controller.notificationDetail(31,9001));
        assertEquals(HttpStatus.NOT_FOUND,error.getStatusCode());
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("where n.id=? and nr.user_id=?"),eq(31L),eq(9001L));
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("u.identity_type='PLAYER'"),eq(31L),eq(9001L));
    }

    @Test
    void administrativeRetryRequiresAnAuditableReason() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        AdminNotificationController controller=new AdminNotificationController(jdbc,mock(AuditLogService.class));
        ResponseStatusException error=assertThrows(ResponseStatusException.class,
                ()->controller.retry(7,new AdminNotificationController.RetryRequest("  "),null));
        assertEquals(HttpStatus.BAD_REQUEST,error.getStatusCode());
        verify(jdbc,never()).update(anyString(),org.mockito.ArgumentMatchers.<Object[]>any());
    }

    @Test
    void pushHealthDoesNotReportConfiguredWhenOnlyTheDisabledNoopSenderExists() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of());
        when(jdbc.queryForList(anyString())).thenReturn(List.of());
        AdminNotificationController controller=new AdminNotificationController(jdbc,mock(AuditLogService.class));
        ReflectionTestUtils.setField(controller,"externalDeliveryEnabled",true);
        ReflectionTestUtils.setField(controller,"deliverySenders",List.of(new NoopPushNotificationSender()));

        @SuppressWarnings("unchecked")
        Map<String,Object> health=(Map<String,Object>)controller.overview().get("health");

        assertEquals("UNAVAILABLE",health.get("pushProvider"));
    }

    @Test
    void pushHealthReportsConfiguredOnlyForAnAvailablePushSender() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of());
        when(jdbc.queryForList(anyString())).thenReturn(List.of());
        NotificationDeliverySender sender=mock(NotificationDeliverySender.class);
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        AdminNotificationController controller=new AdminNotificationController(jdbc,mock(AuditLogService.class));
        ReflectionTestUtils.setField(controller,"externalDeliveryEnabled",true);
        ReflectionTestUtils.setField(controller,"deliverySenders",List.of(sender));

        @SuppressWarnings("unchecked")
        Map<String,Object> health=(Map<String,Object>)controller.overview().get("health");

        assertEquals("CONFIGURED",health.get("pushProvider"));
    }
}
