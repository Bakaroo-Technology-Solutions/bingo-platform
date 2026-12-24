package com.bakaroo.bingo.backend.feature.wallet;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DepositBankAccountIntegrationTest extends MySqlIntegrationTest {
    private static final String ENDPOINT = "/api/v1/admin/deposit-bank-accounts";
    private static final String REQUEST = """
            {"bankName":"Test Bank","accountNumber":"1234 5678","accountHolderName":"Test Holder","currency":"ETB"}
            """;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserRepository userRepository;

    @Autowired
    StaffRoleRepository staffRoleRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    EthiopianPhoneNormalizer phoneNormalizer;

    @Autowired
    JwtService jwtService;

    private final List<User> testUsers = new ArrayList<>();
    private User admin;
    private User support;
    private User player;

    @BeforeEach
    void setUp() {
        admin = createUser(Set.of(UserRole.ADMIN));
        support = createUser(Set.of(UserRole.SUPPORT));
        player = createUser(Set.of(UserRole.PLAYER));
    }

    @AfterEach
    void cleanUp() {
        if (testUsers.isEmpty()) {
            return;
        }
        List<Long> userIds = testUsers.stream().map(User::getId).toList();
        String placeholders = String.join(",", java.util.Collections.nCopies(userIds.size(), "?"));
        jdbc.update("delete from deposit_receiving_bank_accounts where created_by_user_id in ("
                + placeholders + ") or updated_by_user_id in (" + placeholders + ")",
                java.util.stream.Stream.concat(userIds.stream(), userIds.stream()).toArray());
        jdbc.update("delete from audit_log_entries where actor_user_id in (" + placeholders + ")",
                userIds.toArray());
        userRepository.deleteAllByIdInBatch(userIds);
        testUsers.clear();
    }

    @Test
    void adminCanListCreateAndToggleAccountsInRenamedTable() throws Exception {
        String adminToken = token(admin);
        JsonNode created = createAccount(adminToken);
        long accountId = created.get("id").asLong();

        assertTrue(created.get("active").asBoolean());
        assertFalse(created.get("playerDepositsEnabled").asBoolean());
        assertTrue(created.path("paymentProviderCode").isNull());
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from deposit_receiving_bank_accounts
                where id=? and bank_name='Test Bank' and payment_provider_code is null
                  and masked_account_number='••••5678'
                """, Integer.class, accountId));
        String ciphertext = jdbc.queryForObject("""
                select account_number_ciphertext from deposit_receiving_bank_accounts where id=?
                """, String.class, accountId);
        assertNotNull(ciphertext);
        assertNotEquals("12345678", ciphertext);
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='deposit_receiving_bank_accounts'
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='float_receiving_bank_accounts'
                """, Integer.class));

        assertListedAccount(adminToken, accountId);
        mockMvc.perform(put(ENDPOINT + "/" + accountId + "/active?active=false")
                .header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        mockMvc.perform(put(ENDPOINT + "/" + accountId + "/active?active=true")
                .header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
        mockMvc.perform(put(ENDPOINT + "/" + accountId + "/player-deposit-eligibility?enabled=true")
                .header("Authorization", bearer(adminToken)))
                .andExpect(status().isConflict());

        JsonNode playerAccounts = objectMapper.readTree(mockMvc.perform(get("/api/v1/wallet/deposits/receiving-accounts")
                .header("Authorization", bearer(token(player))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        boolean containsConfiguredAccount = false;
        for (JsonNode account : playerAccounts) {
            if (account.path("id").asLong() == accountId
                    && "12345678".equals(account.path("accountNumber").asText())
                    && "Test Holder".equals(account.path("accountHolderName").asText())) {
                containsConfiguredAccount = true;
            }
        }
        assertFalse(containsConfiguredAccount);

        mockMvc.perform(put(ENDPOINT + "/" + accountId + "/active?active=false")
                .header("Authorization", bearer(adminToken))).andExpect(status().isOk());
        JsonNode remainingPlayerAccounts = objectMapper.readTree(mockMvc.perform(
                get("/api/v1/wallet/deposits/receiving-accounts")
                        .header("Authorization", bearer(token(player))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode account : remainingPlayerAccounts) {
            assertNotEquals(accountId, account.path("id").asLong());
        }
    }

    @Test
    void adminCanConfigureTelebirrNumbersAndPlayersReceiveActiveEntries() throws Exception {
        String adminToken = token(admin);
        JsonNode created = objectMapper.readTree(mockMvc.perform(post(ENDPOINT + "/telebirr")
                .header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName":"Ephrem Tesfaye","phoneNumber":"0914 708-903"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Ephrem Tesfaye"))
                .andExpect(jsonPath("$.phoneNumber").value("0914708903"))
                .andExpect(jsonPath("$.paymentProviderCode").value("TELEBIRR"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.playerDepositsEnabled").value(true))
                .andReturn().getResponse().getContentAsString());
        long accountId = created.get("id").asLong();

        assertEquals(1, jdbc.queryForObject("""
                select count(*) from deposit_receiving_bank_accounts
                where id=? and bank_name='Telebirr' and payment_provider_code='TELEBIRR'
                  and player_deposits_enabled=true
                """, Integer.class, accountId));
        String ciphertext = jdbc.queryForObject("""
                select account_number_ciphertext from deposit_receiving_bank_accounts where id=?
                """, String.class, accountId);
        assertNotNull(ciphertext);
        assertNotEquals("0914708903", ciphertext);
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from audit_log_entries
                where actor_user_id=? and target_type='DEPOSIT_RECEIVING_ACCOUNT'
                  and target_id=? and action='RECEIVING_ACCOUNT_CREATED'
                """, Integer.class, admin.getId(), accountId));

        JsonNode adminRecipients = objectMapper.readTree(mockMvc.perform(
                get(ENDPOINT + "/telebirr")
                        .header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        boolean adminCanSeeRecipient = false;
        for (JsonNode recipient : adminRecipients) {
            if (recipient.path("id").asLong() == accountId
                    && "0914708903".equals(recipient.path("phoneNumber").asText())) {
                adminCanSeeRecipient = true;
            }
        }
        assertTrue(adminCanSeeRecipient);

        JsonNode playerAccounts = objectMapper.readTree(mockMvc.perform(
                get("/api/v1/wallet/deposits/receiving-accounts")
                        .header("Authorization", bearer(token(player))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        boolean containsRecipient = false;
        for (JsonNode account : playerAccounts) {
            if (account.path("id").asLong() == accountId
                    && "0914708903".equals(account.path("accountNumber").asText())
                    && "Ephrem Tesfaye".equals(account.path("accountHolderName").asText())) {
                containsRecipient = true;
            }
        }
        assertTrue(containsRecipient);

        mockMvc.perform(put(ENDPOINT + "/telebirr/" + accountId + "/enabled?enabled=false")
                .header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.playerDepositsEnabled").value(false));
        assertEquals(2, jdbc.queryForObject("""
                select configuration_version from deposit_receiving_bank_accounts where id=?
                """, Integer.class, accountId));
        JsonNode inactivePlayerAccounts = objectMapper.readTree(mockMvc.perform(
                get("/api/v1/wallet/deposits/receiving-accounts")
                        .header("Authorization", bearer(token(player))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode account : inactivePlayerAccounts) {
            assertNotEquals(accountId, account.path("id").asLong());
        }
        mockMvc.perform(put(ENDPOINT + "/telebirr/" + accountId + "/enabled?enabled=true")
                .header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.playerDepositsEnabled").value(true));
        assertEquals(3, jdbc.queryForObject("""
                select configuration_version from deposit_receiving_bank_accounts where id=?
                """, Integer.class, accountId));
    }

    @Test
    void telebirrManagementRequiresAnAdminAndValidPhoneNumber() throws Exception {
        String supportToken = token(support);
        mockMvc.perform(get(ENDPOINT + "/telebirr")
                .header("Authorization", bearer(supportToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ENDPOINT + "/telebirr")
                .header("Authorization", bearer(supportToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName":"Ephrem Tesfaye","phoneNumber":"091234"}
                        """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(ENDPOINT + "/telebirr/1/enabled?enabled=false")
                .header("Authorization", bearer(supportToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(ENDPOINT + "/telebirr")
                .header("Authorization", bearer(token(admin)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName":"Ephrem Tesfaye","phoneNumber":"091234"}
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void providerAwareReceivingAccountManagementMasksIdentifiersAndRejectsStaleOrDuplicateChanges()
            throws Exception {
        String adminToken = token(admin);
        String endpoint = "/api/v1/admin/payment-gateway/receiving-accounts";
        String request = """
                {
                  "paymentProviderCode":"TELEBIRR",
                  "accountType":"Merchant",
                  "accountHolderName":"Sunset Bingo",
                  "accountIdentifier":"0914000001",
                  "currency":"ETB",
                  "internalDescription":"QA account",
                  "active":true,
                  "playerDepositsEnabled":true,
                  "gatewayAssignmentEnabled":false,
                  "reason":"Create isolated QA receiving account"
                }
                """;
        mockMvc.perform(post(endpoint)
                .header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentProviderCode").value("TELEBIRR"))
                .andExpect(jsonPath("$.maskedAccountNumber").value("••••0001"))
                .andExpect(jsonPath("$.configurationVersion").value(1))
                .andExpect(jsonPath("$.auditHistory[0].action").value("RECEIVING_ACCOUNT_CREATED"))
                .andExpect(jsonPath("$.accountIdentifier").doesNotExist());
        long accountId = jdbc.queryForObject("""
                select id from deposit_receiving_bank_accounts
                where payment_provider_code='TELEBIRR' and account_identifier_fingerprint is not null
                  and masked_account_number='••••0001' and created_by_user_id=?
                """, Long.class, admin.getId());
        String ciphertext = jdbc.queryForObject("""
                select account_number_ciphertext from deposit_receiving_bank_accounts where id=?
                """, String.class, accountId);
        assertNotNull(ciphertext);
        assertNotEquals("0914000001", ciphertext);

        mockMvc.perform(post(endpoint)
                .header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(request))
                .andExpect(status().isConflict());

        String update = """
                {
                  "expectedConfigurationVersion":1,
                  "internalDescription":"Temporarily paused",
                  "active":true,
                  "playerDepositsEnabled":false,
                  "gatewayAssignmentEnabled":false,
                  "reason":"Pause deposits during QA"
                }
                """;
        mockMvc.perform(put(endpoint + "/" + accountId)
                .header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.playerDepositsEnabled").value(false))
                .andExpect(jsonPath("$.configurationVersion").value(2))
                .andExpect(jsonPath("$.auditHistory.length()").value(2));
        mockMvc.perform(put(endpoint + "/" + accountId)
                .header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(update))
                .andExpect(status().isConflict());
    }

    @Test
    void supportCanUseTheRoutesAuthorizedByTheController() throws Exception {
        String supportToken = token(support);
        JsonNode created = createAccount(supportToken);
        long accountId = created.get("id").asLong();

        assertListedAccount(supportToken, accountId);
        mockMvc.perform(put(ENDPOINT + "/" + accountId + "/active?active=false")
                .header("Authorization", bearer(supportToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        mockMvc.perform(put(ENDPOINT + "/" + accountId + "/active?active=true")
                .header("Authorization", bearer(supportToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
        mockMvc.perform(put(ENDPOINT + "/" + accountId + "/player-deposit-eligibility?enabled=true")
                .header("Authorization", bearer(supportToken)))
                .andExpect(status().isConflict());
        assertFalse(jdbc.queryForObject(
                "select player_deposits_enabled from deposit_receiving_bank_accounts where id=?",
                Boolean.class, accountId));
    }

    @Test
    void playerCannotAccessAnyManagementRoute() throws Exception {
        String playerToken = token(player);

        mockMvc.perform(get(ENDPOINT).header("Authorization", bearer(playerToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ENDPOINT).header("Authorization", bearer(playerToken))
                .contentType(MediaType.APPLICATION_JSON).content(REQUEST))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(ENDPOINT + "/1/active?active=false")
                .header("Authorization", bearer(playerToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ENDPOINT + "/telebirr")
                .header("Authorization", bearer(playerToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ENDPOINT + "/telebirr")
                .header("Authorization", bearer(playerToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"fullName":"Ephrem Tesfaye","phoneNumber":"0914708903"}
                        """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(ENDPOINT + "/telebirr/1/enabled?enabled=false")
                .header("Authorization", bearer(playerToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(ENDPOINT + "/1/player-deposit-eligibility?enabled=true")
                .header("Authorization", bearer(playerToken)))
                .andExpect(status().isForbidden());
    }

    private JsonNode createAccount(String token) throws Exception {
        String response = mockMvc.perform(post(ENDPOINT)
                .header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response);
    }

    private void assertListedAccount(String token, long accountId) throws Exception {
        String response = mockMvc.perform(get(ENDPOINT).header("Authorization", bearer(token)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertTrue(objectMapper.readTree(response).findValuesAsText("id")
                .contains(Long.toString(accountId)));
    }

    private User createUser(Set<UserRole> roles) {
        String phone = "091" + String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000));
        User user = User.create(phoneNormalizer.normalize(phone), "Bank Account Test User",
                passwordEncoder.encode("TestPass123!"), AccountStatus.ACTIVE, roles, Instant.now());
        if (roles.contains(UserRole.PLAYER)) {
            user.startPlayerSession(jwtService.newPlayerSessionId(), jwtService.tokenExpiresAt());
        } else if (roles.contains(UserRole.ADMIN)) {
            user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("PAYMENT_GATEWAY_OPERATOR"))));
        } else if (roles.contains(UserRole.SUPPORT)) {
            user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("CUSTOMER_SUPPORT"))));
        }
        user = userRepository.save(user);
        testUsers.add(user);
        return user;
    }

    private String token(User user) {
        return jwtService.generateToken(user, user.getActivePlayerSessionId());
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
