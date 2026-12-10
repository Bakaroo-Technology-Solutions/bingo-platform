package com.bakaroo.bingo.backend.feature.auth.security;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;

class DeploymentAdminBootstrapRunnerTest {
    private final DeploymentAdminBootstrapService service = mock(DeploymentAdminBootstrapService.class);

    @Test
    void checksEveryConfiguredAccountAndDeduplicatesEmails() {
        new DeploymentAdminBootstrapRunner(service,
                "apps@bakaroo.com,equarhishe@gmail.com, APPS@bakaroo.com ").run(null);
        verify(service).bootstrap("apps@bakaroo.com");
        verify(service).bootstrap("equarhishe@gmail.com");
        verifyNoMoreInteractions(service);
    }

    @Test
    void validatesEntireListBeforeWriting() {
        assertThrows(IllegalArgumentException.class,
                () -> new DeploymentAdminBootstrapRunner(service, "apps@bakaroo.com,broken").run(null));
        verifyNoInteractions(service);
    }

    @Test
    void requiresEmails() {
        assertThrows(IllegalStateException.class,
                () -> new DeploymentAdminBootstrapRunner(service, "").run(null));
        verifyNoInteractions(service);
    }
}
