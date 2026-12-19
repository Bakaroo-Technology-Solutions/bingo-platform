package com.bakaroo.bingo.backend.feature.admin.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class ScheduledProcessControlServiceTest {
    @Test
    void refusesControlOfUnsafeProcessesBeforeAnyDatabaseMutation() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ScheduledProcessControlService controls = new ScheduledProcessControlService(
                jdbc, mock(AuditLogService.class), new MockEnvironment());

        assertThatThrownBy(() -> controls.setEnabled(
                mock(User.class), "game-draw-sweep", false, "Pause"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("cannot be controlled");
    }

    @Test
    void requiresAnAuditableReasonForMaintenanceControl() {
        ScheduledProcessControlService controls = new ScheduledProcessControlService(
                mock(JdbcTemplate.class), mock(AuditLogService.class), new MockEnvironment());

        assertThatThrownBy(() -> controls.setEnabled(
                mock(User.class), ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP, false, " "))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("reason");
    }
}
