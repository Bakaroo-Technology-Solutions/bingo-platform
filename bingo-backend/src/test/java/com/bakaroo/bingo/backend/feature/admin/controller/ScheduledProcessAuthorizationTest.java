package com.bakaroo.bingo.backend.feature.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class ScheduledProcessAuthorizationTest {
    @Test
    void scheduledProcessMonitoringRemainsAdminOnly() {
        PreAuthorize authorization = ScheduledProcessController.class.getAnnotation(PreAuthorize.class);
        assertThat(authorization).isNotNull();
        assertThat(authorization.value()).isEqualTo("hasRole('ADMIN')");
    }
}
