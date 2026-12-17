package com.bakaroo.bingo.backend.feature.admin.controller;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DashboardGameOperationsIntegrationTest extends MySqlIntegrationTest {
    @Autowired MockMvc mockMvc;

    @Test
    @WithMockUser(roles = "SUPPORT")
    void supportCanReadAggregatedOperations() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/game-operations"))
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
    @WithMockUser(roles = "PLAYER")
    void playerCannotReadAdminOperations() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/game-operations"))
                .andExpect(status().isForbidden());
    }
}
