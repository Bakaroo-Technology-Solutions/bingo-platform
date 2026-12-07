package com.bakaroo.bingo.batch.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

class BatchManagementTokenFilterTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesMatchingManagementToken() throws Exception {
        var filter = new BatchManagementTokenFilter("service-secret");
        var request = request();
        request.addHeader("X-Bingo-Batch-Token", "service-secret");
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals("ROLE_BATCH_MANAGEMENT",
                SecurityContextHolder.getContext().getAuthentication().getAuthorities().iterator().next().getAuthority());
        verify(chain).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void leavesInvalidOrMissingTokenUnauthenticated() throws Exception {
        var filter = new BatchManagementTokenFilter("service-secret");
        var request = request();
        request.addHeader("X-Bingo-Batch-Token", "wrong");
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        SecurityContextHolder.clearContext();
        filter.doFilter(request(), new MockHttpServletResponse(), chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void skipsTokenCheckOutsideManagementPathAndWhenSecretIsNotConfigured() throws Exception {
        var chain = mock(FilterChain.class);
        var filter = new BatchManagementTokenFilter("service-secret");
        var healthRequest = new MockHttpServletRequest("GET", "/actuator/health");
        filter.doFilter(healthRequest, new MockHttpServletResponse(), chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        new BatchManagementTokenFilter(" ")
                .doFilter(request(), new MockHttpServletResponse(), chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("GET", "/internal/management/jobs");
    }
}
