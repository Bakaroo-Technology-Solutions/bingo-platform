package com.bakaroo.bingo.backend.feature.accounting.controller;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.TestUserTokens;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminDashboardFinancialControllerIntegrationTest extends MySqlIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired StaffRoleRepository staffRoleRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired EthiopianPhoneNormalizer phoneNormalizer;
    @Autowired JwtService jwtService;

    private TestUserTokens tokens;

    @BeforeEach
    void setUp() {
        tokens = new TestUserTokens(userRepository, passwordEncoder, phoneNormalizer, jwtService, staffRoleRepository);
    }

    @AfterEach
    void cleanUp() {
        tokens.cleanUp();
    }

    @Test
    void supportCannotReadFinancialTotals() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/finance")
                .header("Authorization", tokens.bearerForStaffRole("CUSTOMER_SUPPORT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void financeOfficerReceivesAggregateOnlyWithoutPlayerOrBankDetails() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/finance")
                .header("Authorization", tokens.bearerForStaffRole("FINANCE_OFFICER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("ETB"))
                .andExpect(jsonPath("$.grossGamingRevenue").isString())
                .andExpect(jsonPath("$.verifiedDepositsToday.count").isNumber())
                .andExpect(jsonPath("$.playerId").doesNotExist())
                .andExpect(jsonPath("$.bankAccount").doesNotExist());
    }

    @Test
    void supportCannotReadSystemHealth() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/system-health")
                .header("Authorization", tokens.bearerForStaffRole("CUSTOMER_SUPPORT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminReceivesSanitizedSystemHealthIndicators() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/system-health")
                .header("Authorization", tokens.bearerForStaffRole("SYSTEM_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generatedAt").isString())
                .andExpect(jsonPath("$.indicators").isArray())
                .andExpect(jsonPath("$.indicators[0].details").doesNotExist())
                .andExpect(jsonPath("$.failureDetail").doesNotExist())
                .andExpect(jsonPath("$.databaseCredentials").doesNotExist());
    }
}
