package com.bakaroo.bingo.backend.feature.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class ScheduledProcessAuthorizationTest {
    @Test
    void scheduledProcessMonitoringRequiresItsExplicitPermission() throws NoSuchMethodException {
        PreAuthorize authorization = ScheduledProcessController.class.getAnnotation(PreAuthorize.class);
        assertThat(authorization).isNotNull();
        assertThat(authorization.value()).isEqualTo("denyAll()");
        assertThat(ScheduledProcessController.class.getMethod("get")
                .getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAuthority('ADMIN_SCHEDULER_MANAGE')");
        assertThat(ScheduledProcessController.class.getMethod("update", String.class,
                com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessControlRequest.class,
                com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal.class)
                .getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAuthority('ADMIN_SCHEDULER_MANAGE')");
    }
}
