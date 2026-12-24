package com.bakaroo.bingo.backend.feature.reporting.api;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.reporting.service.ReportManagementService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class ReportManagementControllerAuthorizationTest {
    private final AnnotationConfigApplicationContext context=new AnnotationConfigApplicationContext(Config.class);

    @AfterEach void close(){SecurityContextHolder.clearContext();context.close();}

    @Test void managementRoutesRequireSchedulePermission(){
        ReportManagementController controller=context.getBean(ReportManagementController.class);
        var support=auth("ROLE_SUPPORT");
        SecurityContextHolder.getContext().setAuthentication(support);
        assertThrows(AccessDeniedException.class,()->controller.schedules(support));
    }

    private static UsernamePasswordAuthenticationToken auth(String role){
        return new UsernamePasswordAuthenticationToken("test","ignored",List.of(new SimpleGrantedAuthority(role)));
    }

    @Configuration @EnableMethodSecurity
    static class Config{
        @Bean ReportManagementService reportManagementService(){return mock(ReportManagementService.class);}
        @Bean AuditLogService auditLogService(){return mock(AuditLogService.class);}
        @Bean ReportManagementController reportManagementController(ReportManagementService service,AuditLogService audit){return new ReportManagementController(service,audit);}
    }
}
