package com.bakaroo.bingo.backend.feature.reporting.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.feature.reporting.export.ReportCsvExporter;
import com.bakaroo.bingo.backend.feature.reporting.export.ReportDocumentExporter;
import com.bakaroo.bingo.backend.feature.reporting.registry.ReportRegistry;
import com.bakaroo.bingo.backend.feature.reporting.registry.ReportingDefinitionsConfiguration;
import com.bakaroo.bingo.backend.feature.reporting.service.ReportExecutionService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class ReportingControllerAuthorizationTest {
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfig.class);

    @AfterEach
    void closeContext() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    @Test
    void directApiCallRequiresReportingPermissionForStaff() {
        ReportingController controller = context.getBean(ReportingController.class);
        var player = authentication("ROLE_PLAYER");
        SecurityContextHolder.getContext().setAuthentication(player);
        assertThrows(AccessDeniedException.class, () -> controller.categories(player));

        var staffWithoutPermission = authentication("STAFF_IDENTITY");
        SecurityContextHolder.getContext().setAuthentication(staffWithoutPermission);
        assertThrows(AccessDeniedException.class,
                () -> controller.categories(staffWithoutPermission));

        var staffWithReportPermissions = authentication("STAFF_IDENTITY", "REPORT_VIEW", "SUPPORT_TICKET_VIEW", "GAME_SESSION_VIEW",
                "PLAYER_VIEW");
        SecurityContextHolder.getContext().setAuthentication(staffWithReportPermissions);
        assertEquals(3, controller.catalog(staffWithReportPermissions).size());
    }

    private static UsernamePasswordAuthenticationToken authentication(String role, String... permissions) {
        var authorities = new java.util.ArrayList<SimpleGrantedAuthority>();
        authorities.add(new SimpleGrantedAuthority(role));
        for (String permission : permissions) {
            authorities.add(new SimpleGrantedAuthority(permission));
        }
        return new UsernamePasswordAuthenticationToken("test", "ignored",
                authorities);
    }

    @Configuration
    @EnableMethodSecurity
    @Import(ReportingDefinitionsConfiguration.class)
    static class TestConfig {
        @Bean
        ReportRegistry reportRegistry(ReportingDefinitionsConfiguration configuration) {
            return new ReportRegistry(configuration);
        }

        @Bean
        ReportExecutionService reportExecutionService() {
            return org.mockito.Mockito.mock(ReportExecutionService.class);
        }

        @Bean
        ReportCsvExporter reportCsvExporter() {
            return new ReportCsvExporter();
        }

        @Bean ReportDocumentExporter reportDocumentExporter(){return new ReportDocumentExporter();}

        @Bean
        AuditLogService auditLogService() {
            return org.mockito.Mockito.mock(AuditLogService.class);
        }

        @Bean
        ReportingController reportingController(ReportRegistry registry, ReportExecutionService execution,
                ReportCsvExporter exporter, ReportDocumentExporter documents, AuditLogService audit) {
            return new ReportingController(registry, execution, exporter, documents, audit);
        }
    }
}
