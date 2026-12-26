package com.bakaroo.bingo.backend.feature.admin.controller;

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
class DashboardGameOperationsIntegrationTest extends MySqlIntegrationTest {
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
    void supportCanReadAggregatedOperations() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/game-operations")
                .header("Authorization", tokens.bearerForStaffRole("CUSTOMER_SUPPORT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessTimezone").value("Africa/Addis_Ababa"))
                .andExpect(jsonPath("$.activeSessions").isNumber())
                .andExpect(jsonPath("$.upcomingSessions").isNumber())
                .andExpect(jsonPath("$.sessionsWithOpenTicketSales").isNumber())
                .andExpect(jsonPath("$.sessionsCompletedToday").isNumber())
                .andExpect(jsonPath("$.sessionsCancelledToday").isNumber())
                .andExpect(jsonPath("$.ticketsSoldToday").isNumber())
                .andExpect(jsonPath("$.liveSessions").isArray())
                .andExpect(jsonPath("$.upcomingSessionList").isArray());
    }

    @Test
    void playerCannotReadAdminOperations() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/game-operations")
                .header("Authorization", tokens.bearerFor(UserRole.PLAYER)))
                .andExpect(status().isForbidden());
    }
}
