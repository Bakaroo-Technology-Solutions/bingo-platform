package com.bakaroo.bingo.backend.feature.accounting.controller;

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
class AdminDashboardFinancialControllerIntegrationTest extends MySqlIntegrationTest {
    @Autowired MockMvc mockMvc;

    @Test
    @WithMockUser(roles = "SUPPORT")
    void supportCannotReadFinancialTotals() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/finance")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminReceivesAggregateOnlyWithoutPlayerOrBankDetails() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/finance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("ETB"))
                .andExpect(jsonPath("$.grossGamingRevenue").isString())
                .andExpect(jsonPath("$.verifiedDepositsToday.count").isNumber())
                .andExpect(jsonPath("$.playerId").doesNotExist())
                .andExpect(jsonPath("$.bankAccount").doesNotExist());
    }

    @Test
    @WithMockUser(roles = "SUPPORT")
    void supportCannotReadSystemHealth() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/system-health"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminReceivesSanitizedSystemHealthIndicators() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/system-health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generatedAt").isString())
                .andExpect(jsonPath("$.indicators").isArray())
                .andExpect(jsonPath("$.indicators[0].details").doesNotExist())
                .andExpect(jsonPath("$.failureDetail").doesNotExist())
                .andExpect(jsonPath("$.databaseCredentials").doesNotExist());
    }
}
