package com.bakaroo.bingo.backend.feature.auth;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminAccountActivationRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.security.StaffIdentityBootstrapService;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.net.URI;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.security.authentication.account-attempt-limit=20",
        "app.admin-account-email.activation-url=http://localhost:5174/activate-account"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAccountActivationIntegrationTest extends MySqlIntegrationTest {

    private static final String RUN_ID = java.util.UUID.randomUUID().toString().replace("-", "");
    private static final long PHONE_SUFFIX = Math.floorMod(System.nanoTime(), 100_000_000L);
    private static final String OPERATOR_EMAIL = "qa-activation-operator-" + RUN_ID + "@example.invalid";
    private static final String NEW_ADMIN_EMAIL = "qa-activation-admin-" + RUN_ID + "@example.invalid";
    private static final String OPERATOR_PHONE = String.format("2519%08d", PHONE_SUFFIX);
    private static final String NEW_ADMIN_PHONE = String.format("09%08d", (PHONE_SUFFIX + 1) % 100_000_000L);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    UserRepository userRepository;

    @Autowired
    StaffRoleRepository staffRoleRepository;

    @Autowired
    StaffIdentityBootstrapService staffIdentityBootstrapService;

    @Autowired
    EntityManager entityManager;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtService jwtService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    JavaMailSender mailSender;

    private String operatorToken;
    private volatile SimpleMailMessage activationEmail;
    private CountDownLatch activationEmailSent;
    private static final Set<String> reviewerEmails = new java.util.LinkedHashSet<>();
    private static int reviewerSequence;

    @BeforeEach
    void setUp() {
        userRepository.findByEmail(NEW_ADMIN_EMAIL).ifPresent(user -> {
            jdbcTemplate.update("""
                    delete from staff_role_access_requests
                    where target_user_id=? or requester_user_id=? or approver_user_id=?
                    """, user.getId(), user.getId(), user.getId());
            jdbcTemplate.update("delete from audit_log_entries where actor_user_id=?", user.getId());
            jdbcTemplate.update("delete from user_staff_roles where user_id=?", user.getId());
            userRepository.delete(user);
        });
        for (String reviewerEmail : reviewerEmails) {
            userRepository.findByEmail(reviewerEmail).ifPresent(user -> {
                jdbcTemplate.update("""
                        delete from staff_role_access_requests
                        where target_user_id=? or requester_user_id=? or approver_user_id=?
                        """, user.getId(), user.getId(), user.getId());
                jdbcTemplate.update("delete from audit_log_entries where actor_user_id=?", user.getId());
                jdbcTemplate.update("delete from user_staff_roles where user_id=?", user.getId());
                userRepository.delete(user);
            });
        }
        reviewerEmails.clear();
        reviewerSequence = 0;
        activationEmail = null;
        activationEmailSent = new CountDownLatch(1);
        doAnswer(invocation -> {
            activationEmail = invocation.getArgument(0);
            activationEmailSent.countDown();
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        User operator = userRepository.findByEmail(OPERATOR_EMAIL).orElseGet(() -> {
            User created = User.create(
                    OPERATOR_PHONE,
                    "QA Activation Operator",
                    passwordEncoder.encode("Operator-Only-Password-42!"),
                    AccountStatus.ACTIVE,
                    UserIdentityType.STAFF,
                    Set.of(),
                    Instant.now());
            created.setEmail(OPERATOR_EMAIL);
            return created;
        });
        operator.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("SYSTEM_ADMIN"))));
        operatorToken = jwtService.generateToken(userRepository.save(operator));
    }

    @Test
    void roleProvisioningTriggersSingleUseActivationWithoutEmailingPassword() throws Exception {
        String customRoleKey = createNonSensitiveCustomRole();
        String createRequest = """
                {
                  "displayName": "QA Activation Admin",
                  "email": "%s",
                  "phoneNumber": "%s",
                  "status": "ACTIVE"
                }
                """.formatted(NEW_ADMIN_EMAIL, NEW_ADMIN_PHONE);

        String createdResponse = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRequest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("PENDING_ROLE_ASSIGNMENT"))
                .andExpect(jsonPath("$.email").value(NEW_ADMIN_EMAIL))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode createdUser = objectMapper.readTree(createdResponse);
        User storedUser = userRepository.findById(createdUser.path("id").asLong()).orElseThrow();
        assertNull(storedUser.getAccountActivationTokenHash());
        assertNull(activationEmail, "Account creation must wait for initial role provisioning");
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + storedUser.getId())
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                        {"roleKeys":["%s"],"expectedSecurityTokenVersion":0,
                                 "reasonCode":"NEW_STAFF_ONBOARDING","reasonDetails":null}
                                        """.formatted(customRoleKey)))
                .andExpect(status().isOk())
                        .andExpect(jsonPath("$.staffRoles", hasItem(customRoleKey)));
        storedUser = userRepository.findById(storedUser.getId()).orElseThrow();
        assertTrue(storedUser.getStaffRoleKeys().contains(customRoleKey));
        assertTrue(storedUser.isMustChangePassword());
        assertNotNull(storedUser.getAccountActivationTokenHash());
        assertNotNull(storedUser.getAccountActivationExpiresAt());

        assertTrue(activationEmailSent.await(5, TimeUnit.SECONDS),
                "Admin role provisioning should dispatch the activation email");
        assertNotNull(activationEmail, "Admin creation should send the activation email");
        assertNotNull(activationEmail.getTo());
        assertTrue(Set.of(activationEmail.getTo()).contains(NEW_ADMIN_EMAIL));
        String emailText = activationEmail.getText();
        assertFalse(emailText.contains("Password:"));
        String activationLink = emailText.lines()
                .map(String::trim)
                .filter(line -> line.startsWith("http://localhost:5174/activate-account#token="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Onboarding email did not include an activation link"));
        String activationToken = URI.create(activationLink).getFragment().substring("token=".length());
        String newPassword = "QA-New-Admin-Password-42!";

        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", activationToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("READY_FOR_ACTIVATION"));

        mockMvc.perform(post("/api/v1/admin/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AdminAccountActivationRequest(activationToken, newPassword))))
                .andExpect(status().isOk());

        User activatedUser = userRepository.findByEmail(NEW_ADMIN_EMAIL).orElseThrow();
        assertFalse(activatedUser.isMustChangePassword());
        assertNull(activatedUser.getAccountActivationTokenHash());
        assertNull(activatedUser.getAccountActivationExpiresAt());

        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", activationToken))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/admin/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AdminAccountActivationRequest(activationToken, "DifferentPassword-42!"))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdminLoginRequest(NEW_ADMIN_EMAIL, newPassword))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.mustChangePassword").value(false));
    }

    @Test
    void systemAdminBootstrapAssignmentPersistsAndAuthorizesAfterReload() throws Exception {
        String password = "QA-Bootstrap-Admin-Password-42!";
        User bootstrapUser = User.create(null, "QA Bootstrap Admin", passwordEncoder.encode(password),
                AccountStatus.ACTIVE, UserIdentityType.STAFF, Set.of(), Instant.now());
        bootstrapUser.setEmail(NEW_ADMIN_EMAIL);
        staffIdentityBootstrapService.assignSystemAdmin(bootstrapUser);

        User saved = userRepository.saveAndFlush(bootstrapUser);
        entityManager.clear();

        User reloaded = userRepository.findById(saved.getId()).orElseThrow();
        assertEquals(Set.of("SYSTEM_ADMIN"), reloaded.getStaffRoleKeys());
        Set<String> expectedPermissions = StaffRoleTemplate.SYSTEM_ADMIN.permissions().stream()
                .map(Enum::name).collect(Collectors.toSet());
        assertEquals(expectedPermissions,
                reloaded.getEffectiveStaffPermissions());

        String loginResponse = mockMvc.perform(post("/api/v1/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdminLoginRequest(NEW_ADMIN_EMAIL, password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.staffRoles", hasItem("SYSTEM_ADMIN")))
                .andExpect(jsonPath("$.user.effectivePermissions", hasItem("ADMIN_USER_VIEW")))
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(loginResponse).path("accessToken").asText();

        mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void pendingTargetWaitsForIndependentApprovalBeforeActivation() throws Exception {
        String createRequest = """
                {"displayName":"Approval Target","email":"%s","phoneNumber":"%s","status":"PENDING"}
                """.formatted(NEW_ADMIN_EMAIL, NEW_ADMIN_PHONE);
        String created = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRequest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("PENDING_ROLE_ASSIGNMENT"))
                .andReturn().getResponse().getContentAsString();
        long targetId = objectMapper.readTree(created).path("id").asLong();
        User pendingTarget = userRepository.findById(targetId).orElseThrow();
        pendingTarget.setPasswordHash(passwordEncoder.encode("Pending-Login-Password-42!"));
        userRepository.saveAndFlush(pendingTarget);
        mockMvc.perform(post("/api/v1/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AdminLoginRequest(NEW_ADMIN_EMAIL, "Pending-Login-Password-42!"))))
                .andExpect(status().isUnauthorized());

        String assignment = """
                {"roleKeys":["CUSTOMER_SUPPORT"],"expectedSecurityTokenVersion":0,
                 "reasonCode":"NEW_STAFF_ONBOARDING","reasonDetails":null}
                """;
        String assignmentResponse = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessRequestStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long supersededRequestId = objectMapper.readTree(assignmentResponse).path("accessRequestId").asLong();
        mockMvc.perform(get("/api/v1/admin/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.onboardingState").value("AWAITING_INDEPENDENT_APPROVAL"))
                .andExpect(jsonPath("$.staffRoles").isEmpty());
        assertNull(activationEmail, "Sensitive initial roles must be approved before activation is emailed");

        mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + supersededRequestId + "/cancel")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expectedRequestVersion":0,"reason":"Revising the initial role request"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assignmentResponse = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessRequestStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long requestId = objectMapper.readTree(assignmentResponse).path("accessRequestId").asLong();

        String reviewerToken = createReviewerToken();
        mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + requestId + "/approve")
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expectedRequestVersion":0,"reason":"Independent initial-role review completed"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        String activationToken = awaitActivationToken();
        User provisionedTarget = userRepository.findById(targetId).orElseThrow();
        assertEquals(AccountStatus.PENDING, provisionedTarget.getStatus());
        assertTrue(provisionedTarget.getStaffRoleKeys().contains("CUSTOMER_SUPPORT"));

        String systemAdminAssignment = """
                {"roleKeys":["CUSTOMER_SUPPORT","SYSTEM_ADMIN"],"expectedSecurityTokenVersion":%d,
                 "reasonCode":"ADDITIONAL_RESPONSIBILITIES","reasonDetails":null}
                """.formatted(provisionedTarget.getSecurityTokenVersion());
        String systemAdminAssignmentResponse = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(systemAdminAssignment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessRequestStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long systemAdminRequestId = objectMapper.readTree(systemAdminAssignmentResponse)
                .path("accessRequestId").asLong();

        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", activationToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("AWAITING_INDEPENDENT_APPROVAL"));
        mockMvc.perform(post("/api/v1/admin/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AdminAccountActivationRequest(activationToken, "QA-Activation-Password-42!"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STAFF_ROLE_APPROVAL_PENDING"));

        mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + systemAdminRequestId + "/approve")
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expectedRequestVersion":0,"reason":"Independent system-administrator review completed"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", activationToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("READY_FOR_ACTIVATION"));
        String newPassword = "QA-Activation-Password-42!";
        mockMvc.perform(post("/api/v1/admin/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AdminAccountActivationRequest(activationToken, newPassword))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AdminLoginRequest(NEW_ADMIN_EMAIL, newPassword))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.staffRoles").isArray())
                .andExpect(jsonPath("$.user.staffRoles", hasItem("CUSTOMER_SUPPORT")))
                .andExpect(jsonPath("$.user.staffRoles", hasItem("SYSTEM_ADMIN")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "GAME_OPERATOR",
            "FINANCE_OFFICER",
            "FINANCE_MANAGER",
            "PAYMENT_GATEWAY_OPERATOR"
    })
    void protectedRoleOnboardingRequiresIndependentApproval(String roleKey) throws Exception {
        String createRequest = """
                {"displayName":"Role Journey Target","email":"%s","phoneNumber":"%s","status":"PENDING"}
                """.formatted(NEW_ADMIN_EMAIL, NEW_ADMIN_PHONE);
        String created = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRequest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("PENDING_ROLE_ASSIGNMENT"))
                .andReturn().getResponse().getContentAsString();
        long targetId = objectMapper.readTree(created).path("id").asLong();

        String assignment = """
                {"roleKeys":["%s"],"expectedSecurityTokenVersion":0,
                 "reasonCode":"NEW_STAFF_ONBOARDING","reasonDetails":null}
                """.formatted(roleKey, roleKey);
        String response = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessRequestStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long requestId = objectMapper.readTree(response).path("accessRequestId").asLong();
        User beforeApproval = userRepository.findById(targetId).orElseThrow();
        assertEquals(AccountStatus.PENDING, beforeApproval.getStatus());
        assertFalse(beforeApproval.getStaffRoleKeys().contains(roleKey));
        assertNull(activationEmail);
        mockMvc.perform(get("/api/v1/admin/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("AWAITING_INDEPENDENT_APPROVAL"))
                .andExpect(jsonPath("$.staffRoles").isEmpty());

        String reviewerToken = createReviewerToken();
        mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + requestId + "/approve")
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expectedRequestVersion":0,"reason":"Independent role review completed"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        String activationToken = awaitActivationToken();

        mockMvc.perform(get("/api/v1/admin/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.onboardingState").value("READY_FOR_ACTIVATION"))
                .andExpect(jsonPath("$.staffRoles", hasItem(roleKey)));
        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", activationToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("READY_FOR_ACTIVATION"));

        String password = "QA-" + roleKey + "-Password-42!";
        mockMvc.perform(post("/api/v1/admin/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AdminAccountActivationRequest(activationToken, password))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdminLoginRequest(NEW_ADMIN_EMAIL, password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.staffRoles", hasItem(roleKey)));
    }

    @Test
    void rejectedInitialRoleCanBeRetriedAndExpiredActivationCanBeResent() throws Exception {
        String created = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Retry Onboarding Target","email":"%s","phoneNumber":"%s","status":"PENDING"}
                                """.formatted(NEW_ADMIN_EMAIL, NEW_ADMIN_PHONE)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long targetId = objectMapper.readTree(created).path("id").asLong();
        String roleRequest = """
                {"roleKeys":["GAME_OPERATOR"],"expectedSecurityTokenVersion":0,
                 "reasonCode":"NEW_STAFF_ONBOARDING","reasonDetails":null}
                """;
        String pendingRequest = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(roleRequest))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long requestId = objectMapper.readTree(pendingRequest).path("accessRequestId").asLong();
        String reviewerToken = createReviewerToken();

        mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + requestId + "/reject")
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expectedRequestVersion":0,"reason":"Insufficient initial role evidence"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        mockMvc.perform(get("/api/v1/admin/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.onboardingState").value("PENDING_ROLE_ASSIGNMENT"))
                .andExpect(jsonPath("$.staffRoles").isEmpty());
        assertNull(activationEmail);

        String customRole = createNonSensitiveCustomRole();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roleKeys":["%s"],"expectedSecurityTokenVersion":0,
                                 "reasonCode":"ACCESS_CORRECTION","reasonDetails":"Retry with reviewed responsibilities"}
                                """.formatted(customRole)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.staffRoles", hasItem(customRole)));
        String expiredToken = awaitActivationToken();
        User readyTarget = userRepository.findById(targetId).orElseThrow();
        String expiredTokenHash = readyTarget.getAccountActivationTokenHash();
        readyTarget.requireAccountActivation(expiredTokenHash, Instant.now().minusSeconds(1));
        userRepository.saveAndFlush(readyTarget);
        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", expiredToken))))
                .andExpect(status().isUnauthorized());

        activationEmail = null;
        mockMvc.perform(post("/api/v1/admin/users/" + targetId + "/resend-activation")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk());
        String replacementToken = awaitActivationToken();
        awaitActivationEmailStatus(targetId, ActivationEmailStatus.SENT);
        User resentTarget = userRepository.findById(targetId).orElseThrow();
        assertFalse(expiredTokenHash.equals(resentTarget.getAccountActivationTokenHash()));
        assertEquals(0, userRepository.updateActivationEmailStatus(
                targetId, expiredTokenHash, ActivationEmailStatus.FAILED, Instant.now()));
        assertEquals(ActivationEmailStatus.SENT, resentTarget.getActivationEmailStatus());
        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", expiredToken))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/activate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("token", replacementToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardingState").value("READY_FOR_ACTIVATION"));
    }

    @Test
    void concurrentIndependentApprovalsApplyOneRoleChangeAndOneAuditOutcome() throws Exception {
        String created = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Concurrent Approval Target","email":"%s","phoneNumber":"%s","status":"PENDING"}
                                """.formatted(NEW_ADMIN_EMAIL, NEW_ADMIN_PHONE)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long targetId = objectMapper.readTree(created).path("id").asLong();
        String assignment = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/roles/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roleKeys":["CUSTOMER_SUPPORT"],"expectedSecurityTokenVersion":0,
                                 "reasonCode":"NEW_STAFF_ONBOARDING","reasonDetails":null}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long requestId = objectMapper.readTree(assignment).path("accessRequestId").asLong();
        String firstReviewerToken = createReviewerToken();
        String secondReviewerToken = createReviewerToken();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + requestId + "/approve")
                                .header("Authorization", "Bearer " + firstReviewerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"expectedRequestVersion":0,"reason":"First independent approval"}
                                        """))
                        .andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + requestId + "/approve")
                                .header("Authorization", "Bearer " + secondReviewerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"expectedRequestVersion":0,"reason":"Second independent approval"}
                                        """))
                        .andReturn().getResponse().getStatus();
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(200, first.get(20, TimeUnit.SECONDS));
            assertEquals(200, second.get(20, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from user_staff_roles where user_id=? and role_key='CUSTOMER_SUPPORT'",
                Integer.class, targetId));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from audit_log_entries
                where action='STAFF_ROLE_ACCESS_APPROVED'
                  and target_type='STAFF_ROLE_ACCESS_REQUEST' and target_id=?
                """, Integer.class, requestId));
        mockMvc.perform(get("/api/v1/admin/users/" + targetId)
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.onboardingState").value("READY_FOR_ACTIVATION"));
    }

    private String createNonSensitiveCustomRole() throws Exception {
        String response = mockMvc.perform(post("/api/v1/admin/roles")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"QA Onboarding Viewer","description":"Non-sensitive onboarding role",
                                 "permissions":["DASHBOARD_VIEW"],"reason":"Exercise non-sensitive onboarding"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).path("roleKey").asText();
    }

    private String createReviewerToken() {
        reviewerSequence++;
        User reviewer = User.create(
                String.format("2519%08d", (PHONE_SUFFIX + reviewerSequence + 1) % 100_000_000L),
                "Independent Reviewer",
                passwordEncoder.encode("Reviewer-Only-Password-42!"),
                AccountStatus.ACTIVE,
                UserIdentityType.STAFF,
                Set.of(),
                Instant.now());
        String reviewerEmail = "qa-activation-reviewer-" + RUN_ID + "-" + reviewerSequence + "@example.invalid";
        reviewerEmails.add(reviewerEmail);
        reviewer.setEmail(reviewerEmail);
        reviewer.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("SYSTEM_ADMIN"))));
        return jwtService.generateToken(userRepository.saveAndFlush(reviewer));
    }

    private void awaitActivationEmailStatus(long userId, ActivationEmailStatus expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (userRepository.findById(userId).orElseThrow().getActivationEmailStatus() == expected) {
                return;
            }
            Thread.sleep(10);
        }
        assertEquals(expected, userRepository.findById(userId).orElseThrow().getActivationEmailStatus());
    }

    private String awaitActivationToken() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (activationEmail == null && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertNotNull(activationEmail, "Initial role provisioning should send the activation email");
        String prefix = "http://localhost:5174/activate-account#token=";
        String link = activationEmail.getText().lines()
                .map(String::trim)
                .filter(line -> line.startsWith(prefix))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Onboarding email did not include an activation link"));
        return URI.create(link).getFragment().substring("token=".length());
    }
}
