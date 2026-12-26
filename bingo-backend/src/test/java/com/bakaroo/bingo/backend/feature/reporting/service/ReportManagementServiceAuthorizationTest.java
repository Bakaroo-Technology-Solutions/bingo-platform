package com.bakaroo.bingo.backend.feature.reporting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.reporting.export.ReportCsvExporter;
import com.bakaroo.bingo.backend.feature.reporting.export.ReportDocumentExporter;
import com.bakaroo.bingo.backend.feature.reporting.registry.ReportRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

class ReportManagementServiceAuthorizationTest {
    @Test
    void scheduledExecutionUsesOnlyCurrentActiveStaffPermissions() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ReportManagementService service = service(jdbc);
        when(jdbc.queryForList(anyString(), eq(String.class), eq(41L)))
                .thenReturn(List.of("REPORT_SCHEDULE_MANAGE", "REPORT_VIEW"));

        var authentication = service.currentOwnerAuthentication(41L);

        assertThat(authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority()).toList())
                .contains("REPORT_SCHEDULE_MANAGE", "REPORT_VIEW");
        verify(jdbc).queryForList(
                org.mockito.ArgumentMatchers.contains("userAccount.status = 'ACTIVE'"),
                eq(String.class),
                eq(41L));
    }

    @Test
    void scheduledExecutionIsDeniedWhenOwnerLostScheduleManagementPermission() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ReportManagementService service = service(jdbc);
        when(jdbc.queryForList(anyString(), eq(String.class), eq(41L)))
                .thenReturn(List.of("REPORT_VIEW"));

        assertThatThrownBy(() -> service.currentOwnerAuthentication(41L))
                .isInstanceOf(AccessDeniedException.class);
    }

    private static ReportManagementService service(JdbcTemplate jdbc) {
        return new ReportManagementService(
                jdbc,
                new ObjectMapper(),
                mock(ReportRegistry.class),
                mock(ReportExecutionService.class),
                mock(ReportCsvExporter.class),
                mock(ReportDocumentExporter.class));
    }
}
