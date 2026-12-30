package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountActivationTokenGenerator;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountNotificationService;
import com.bakaroo.bingo.backend.feature.auth.service.AdminPasswordGenerator;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

/** Performs the explicitly authorized, one-time initial administrator bootstrap and invitation recovery. */
@Service
public class DeploymentAdminBootstrapService {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Duration ACTIVATION_LIFETIME = Duration.ofHours(24);

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final AdminPasswordGenerator passwordGenerator;
    private final AdminAccountActivationTokenGenerator activationTokenGenerator;
    private final AdminAccountNotificationService notifications;
    private final StaffIdentityBootstrapService staffIdentityBootstrap;
    private final JdbcTemplate jdbc;
    private final String activationUrl;

    public DeploymentAdminBootstrapService(UserRepository users, PasswordEncoder encoder,
            AdminPasswordGenerator passwordGenerator,
            AdminAccountActivationTokenGenerator activationTokenGenerator,
            AdminAccountNotificationService notifications,
            StaffIdentityBootstrapService staffIdentityBootstrap,
            JdbcTemplate jdbc,
            @Value("${app.admin-account-email.activation-url:http://localhost:5173/activate-account}") String activationUrl) {
        this.users = users;
        this.encoder = encoder;
        this.passwordGenerator = passwordGenerator;
        this.activationTokenGenerator = activationTokenGenerator;
        this.notifications = notifications;
        this.staffIdentityBootstrap = staffIdentityBootstrap;
        this.jdbc = jdbc;
        this.activationUrl = activationUrl;
    }

    public boolean isInitialBootstrapCompleted() {
        return jdbc.queryForObject(
                "select count(*) from staff_admin_initial_bootstrap where singleton_id=1", Long.class) > 0;
    }

    /** Reconciles only the recipients recorded by the immutable initial-bootstrap evidence. */
    @Transactional
    public int reconcileInitialBootstrapAuthorization() {
        lockInitializationState();
        if (!isInitialBootstrapCompleted()) {
            throw new IllegalStateException("Initial administrator bootstrap has not been completed.");
        }
        staffIdentityBootstrap.requireSystemAdminTemplate();
        List<Map<String, Object>> recipients = jdbc.queryForList("""
                select target_user_id, target_email, authorized_operator, approving_operator,
                       identity_verification_reference, approval_reference,
                       system_admin_permissions_sha256, completed_at
                from staff_admin_initial_bootstrap_targets
                order by recipient_order
                """);
        if (recipients.isEmpty()) {
            throw new IllegalStateException("Initial administrator bootstrap has no recorded recipients.");
        }

        int repaired = 0;
        for (Map<String, Object> recipient : recipients) {
            Object idValue = recipient.get("target_user_id");
            Object emailValue = recipient.get("target_email");
            if (!(idValue instanceof Number id) || !(emailValue instanceof String recordedEmail)) {
                throw new IllegalStateException("Initial administrator bootstrap recipient evidence is invalid.");
            }
            validateRecipientApprovalEvidence(recipient);
            User target = users.findByIdForUpdate(id.longValue())
                    .orElseThrow(() -> new IllegalStateException(
                            "A recorded initial administrator account is missing."));
            if (target.getIdentityType() != UserIdentityType.STAFF
                    || !normalizeEmail(target.getEmail()).equals(normalizeEmail(recordedEmail))) {
                throw new IllegalStateException(
                        "A recorded initial administrator no longer matches its staff identity evidence.");
            }
            if (target.getStatus() != AccountStatus.PENDING && target.getStatus() != AccountStatus.ACTIVE) {
                continue;
            }
            if (staffIdentityBootstrap.ensureSystemAdminAssignment(target)) {
                target = users.saveAndFlush(target);
                repaired++;
            }
            requirePersistedSystemAdminAssignment(target);
        }
        return repaired;
    }

    private static void validateRecipientApprovalEvidence(Map<String, Object> recipient) {
        String operator = requiredEvidenceText(recipient, "authorized_operator", 120);
        String approver = requiredEvidenceText(recipient, "approving_operator", 120);
        if (operator.equalsIgnoreCase(approver)) {
            throw new IllegalStateException(
                    "Initial administrator approval evidence does not contain independent operators.");
        }
        requiredEvidenceText(recipient, "identity_verification_reference", 128);
        requiredEvidenceText(recipient, "approval_reference", 128);
        String permissionFingerprint = requiredEvidenceText(recipient, "system_admin_permissions_sha256", 64);
        if (!permissionFingerprint.matches("[a-f0-9]{64}")) {
            throw new IllegalStateException("Initial administrator permission approval evidence is invalid.");
        }
        Object completedAt = recipient.get("completed_at");
        if (!(completedAt instanceof java.util.Date) && !(completedAt instanceof Instant)) {
            throw new IllegalStateException("Initial administrator approval completion evidence is invalid.");
        }
    }

    private static String requiredEvidenceText(Map<String, Object> recipient, String key, int maximumLength) {
        Object value = recipient.get(key);
        if (!(value instanceof String text)) {
            throw new IllegalStateException("Initial administrator bootstrap evidence is missing " + key + ".");
        }
        String normalized = text.trim();
        if (normalized.isEmpty() || normalized.length() > maximumLength
                || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalStateException("Initial administrator bootstrap evidence has invalid " + key + ".");
        }
        return normalized;
    }

    @Transactional
    public boolean initializeInitialAdministrator(
            String rawEmail,
            String authorizedOperator,
            String approvingOperator,
            String identityVerificationReference,
            String approvalReference) {
        return initializeInitialAdministrators(List.of(rawEmail), authorizedOperator, approvingOperator,
                identityVerificationReference, approvalReference);
    }

    @Transactional
    public boolean initializeInitialAdministrators(
            List<String> rawEmails,
            String authorizedOperator,
            String approvingOperator,
            String identityVerificationReference,
            String approvalReference) {
        lockInitializationState();
        if (isInitialBootstrapCompleted()) {
            return false;
        }

        if (rawEmails == null || rawEmails.isEmpty() || rawEmails.size() > 2) {
            throw new IllegalArgumentException("Initial administrator bootstrap requires one or two email addresses.");
        }
        List<String> emails = rawEmails.stream().map(DeploymentAdminBootstrapService::normalizeEmail).toList();
        if (emails.stream().distinct().count() != emails.size()) {
            throw new IllegalArgumentException("Initial administrator bootstrap email addresses must be distinct.");
        }
        String operator = auditValue(authorizedOperator, "bootstrap operator", 120);
        String approver = auditValue(approvingOperator, "bootstrap approver", 120);
        requireDistinctOperators(operator, approver);
        String identityReference = auditValue(identityVerificationReference, "identity verification reference", 128);
        String authorizationReference = auditValue(approvalReference, "approval reference", 128);
        if ("EXISTING".equals(initializationMode())) {
            return bootstrapExistingDatabaseAdministrators(
                    emails, operator, approver, identityReference, authorizationReference);
        }
        requireFreshEmptyDatabase();
        for (String email : emails) {
            if (users.findByEmailIgnoreCase(email).isPresent()) {
                throw new IllegalStateException(
                        "Initial administrator bootstrap will not promote or modify an existing identity.");
            }
        }
        if (users.count() != 0
                || jdbc.queryForObject(
                        "select count(*) from user_staff_roles where role_key='SYSTEM_ADMIN'", Long.class) != 0) {
            throw new IllegalStateException(
                    "Initial administrator bootstrap requires an empty fresh database with no existing staff roles.");
        }

        Instant now = Instant.now();
        List<InitialInvitation> invitations = new ArrayList<>();
        for (String email : emails) {
            String rawToken = activationTokenGenerator.generateToken();
            User admin = User.create(null, email.substring(0, email.indexOf('@')),
                    encoder.encode(passwordGenerator.generate()), AccountStatus.PENDING,
                    UserIdentityType.STAFF, Set.of(), now);
            staffIdentityBootstrap.assignSystemAdmin(admin);
            admin.setEmail(email);
            admin.requireAccountActivation(activationTokenGenerator.hashToken(rawToken), now.plus(ACTIVATION_LIFETIME));
            admin.setActivationEmailStatus(ActivationEmailStatus.SENDING);
            User saved = users.saveAndFlush(admin);
            requirePersistedSystemAdminAssignment(saved);
            invitations.add(new InitialInvitation(saved, activationLink(rawToken)));
        }
        Instant sentAt = Instant.now();
        for (InitialInvitation invitation : invitations) {
            try {
                notifications.sendActivationLinkSynchronously(invitation.user(), invitation.activationLink());
            } catch (RuntimeException exception) {
                throw new IllegalStateException(
                        "Initial administrator activation email delivery failed; bootstrap was rolled back.");
            }
        }
        for (InitialInvitation invitation : invitations) {
            User saved = invitation.user();
            saved.setActivationEmailStatus(ActivationEmailStatus.SENT);
            saved.setActivationEmailSentAt(sentAt);
            users.saveAndFlush(saved);
            jdbc.update("""
                    insert into staff_admin_initial_bootstrap_targets
                        (target_user_id, target_email, recipient_order, authorized_operator,
                         approving_operator, identity_verification_reference, approval_reference,
                         system_admin_permissions_sha256, completed_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, saved.getId(), saved.getEmail(), invitations.indexOf(invitation) + 1,
                    operator, approver, identityReference, authorizationReference,
                    permissionFingerprint(saved), sentAt);
        }
        User primary = invitations.getFirst().user();
        jdbc.update("""
                insert into staff_admin_initial_bootstrap
                    (singleton_id, target_user_id, target_email, authorized_operator, approving_operator,
                     identity_verification_reference, approval_reference,
                     system_admin_permissions_sha256, completed_at)
                values (1, ?, ?, ?, ?, ?, ?, ?, ?)
                """, primary.getId(), primary.getEmail(), operator, approver, identityReference, authorizationReference,
                permissionFingerprint(primary), sentAt);
        return true;
    }

    private boolean bootstrapExistingDatabaseAdministrators(List<String> emails, String operator, String approver,
            String identityReference, String authorizationReference) {
        staffIdentityBootstrap.requireSystemAdminTemplate();
        String reason = "Dual-control deployment bootstrap for configured administrator recipient";
        Instant now = Instant.now();
        List<InitialInvitation> invitations = new ArrayList<>();
        List<User> recipients = new ArrayList<>();
        List<Long> previousTokenVersions = new ArrayList<>();
        Map<String, Long> priorTokenVersionsByEmail = new java.util.HashMap<>();

        for (String email : emails) {
            User target = users.findByEmailIgnoreCase(email).orElseGet(() -> {
                String rawToken = activationTokenGenerator.generateToken();
                User created = User.create(null, email.substring(0, email.indexOf('@')),
                        encoder.encode(passwordGenerator.generate()), AccountStatus.PENDING,
                        UserIdentityType.STAFF, Set.of(), now);
                created.setEmail(email);
                staffIdentityBootstrap.assignSystemAdmin(created);
                created.requireAccountActivation(activationTokenGenerator.hashToken(rawToken),
                        now.plus(ACTIVATION_LIFETIME));
                created.setActivationEmailStatus(ActivationEmailStatus.SENDING);
                User saved = users.saveAndFlush(created);
                priorTokenVersionsByEmail.put(email, 0L);
                invitations.add(new InitialInvitation(saved, activationLink(rawToken)));
                return saved;
            });

            if (target.getIdentityType() == UserIdentityType.MIGRATION_HOLD
                    && target.getRoles().isEmpty()) {
                target.setIdentityType(UserIdentityType.STAFF);
            }
            if (target.getIdentityType() != UserIdentityType.STAFF
                    || (target.getStatus() != AccountStatus.ACTIVE && target.getStatus() != AccountStatus.PENDING)) {
                throw new IllegalStateException("Configured bootstrap recipient must be an active or pending staff "
                        + "identity; player and suspended identities are not promoted.");
            }
            if (!target.getRoles().isEmpty()) {
                throw new IllegalStateException("Configured staff bootstrap recipient still has player-role rows.");
            }

            long previousVersion = priorTokenVersionsByEmail.getOrDefault(
                    email, target.getSecurityTokenVersion());
            boolean assigned = staffIdentityBootstrap.ensureSystemAdminAssignment(target);
            if (target.getStatus() == AccountStatus.PENDING
                    && (target.getAccountActivationTokenHash() == null
                            || target.isAccountActivationExpired(now))) {
                String rawToken = activationTokenGenerator.generateToken();
                target.requireAccountActivation(activationTokenGenerator.hashToken(rawToken),
                        now.plus(ACTIVATION_LIFETIME));
                target.setActivationEmailStatus(ActivationEmailStatus.SENDING);
                invitations.add(new InitialInvitation(target, activationLink(rawToken)));
            }
            User saved = users.saveAndFlush(target);
            requirePersistedSystemAdminAssignment(saved);
            recipients.add(saved);
            previousTokenVersions.add(previousVersion);
            if (assigned && saved.getSecurityTokenVersion() <= previousVersion) {
                throw new IllegalStateException("SYSTEM_ADMIN assignment did not revoke existing staff tokens.");
            }
        }

        for (InitialInvitation invitation : invitations) {
            try {
                notifications.sendActivationLinkSynchronously(invitation.user(), invitation.activationLink());
            } catch (RuntimeException exception) {
                throw new IllegalStateException(
                        "Initial administrator activation email delivery failed; bootstrap was rolled back.");
            }
        }
        Instant completedAt = Instant.now();
        for (InitialInvitation invitation : invitations) {
            User target = invitation.user();
            target.setActivationEmailStatus(ActivationEmailStatus.SENT);
            target.setActivationEmailSentAt(completedAt);
            users.saveAndFlush(target);
        }

        for (int index = 0; index < recipients.size(); index++) {
            User recipient = recipients.get(index);
            String perRecipientApproval = recipientApprovalReference(authorizationReference, recipient.getId());
            jdbc.update("""
                    insert into staff_rbac_recovery_audit
                        (target_user_id, role_key, authorized_operator, approving_operator,
                         identity_verification_reference, approval_reference, reason, database_actor,
                         previous_security_token_version, resulting_security_token_version, created_at)
                    values (?, 'SYSTEM_ADMIN', ?, ?, ?, ?, ?, current_user(), ?, ?, ?)
                    """, recipient.getId(), operator, approver, identityReference, perRecipientApproval, reason,
                    previousTokenVersions.get(index), recipient.getSecurityTokenVersion(), completedAt);
            jdbc.update("""
                    insert into staff_admin_initial_bootstrap_targets
                        (target_user_id, target_email, recipient_order, authorized_operator,
                         approving_operator, identity_verification_reference, approval_reference,
                         system_admin_permissions_sha256, completed_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, recipient.getId(), recipient.getEmail(), index + 1, operator, approver,
                    identityReference, authorizationReference, permissionFingerprint(recipient), completedAt);
        }
        User primary = recipients.getFirst();
        jdbc.update("""
                insert into staff_admin_initial_bootstrap
                    (singleton_id, target_user_id, target_email, authorized_operator, approving_operator,
                     identity_verification_reference, approval_reference,
                     system_admin_permissions_sha256, completed_at)
                values (1, ?, ?, ?, ?, ?, ?, ?, ?)
                """, primary.getId(), primary.getEmail(), operator, approver, identityReference,
                authorizationReference, permissionFingerprint(primary), completedAt);
        return true;
    }

    private String initializationMode() {
        return jdbc.queryForObject("""
                select initialization_mode
                from staff_rbac_initialization_state
                where singleton_id=1
                """, String.class);
    }

    private static String recipientApprovalReference(String approvalReference, Long recipientId) {
        String suffix = "-bootstrap-" + recipientId;
        int prefixLength = Math.max(0, 128 - suffix.length());
        String prefix = approvalReference.substring(0, Math.min(approvalReference.length(), prefixLength));
        return prefix + suffix;
    }

    private record InitialInvitation(User user, String activationLink) {}

    @Transactional
    public boolean resendExpiredInitialInvitation(
            String authorizedOperator,
            String approvingOperator,
            String identityVerificationReference,
            String approvalReference,
            String reason) {
        lockInitializationState();
        if (!isInitialBootstrapCompleted()) {
            throw new IllegalStateException("Initial administrator bootstrap has not been completed.");
        }
        String operator = auditValue(authorizedOperator, "recovery operator", 120);
        String approver = auditValue(approvingOperator, "recovery approver", 120);
        requireDistinctOperators(operator, approver);
        String identityReference = auditValue(identityVerificationReference, "identity verification reference", 128);
        String authorizationReference = auditValue(approvalReference, "approval reference", 128);
        String recoveryReason = auditValue(reason, "recovery reason", 500);

        Long targetId = jdbc.queryForObject("""
                select target_user_id
                from staff_admin_initial_bootstrap
                where singleton_id=1
                """, Long.class);
        User target = users.findByIdForUpdate(targetId)
                .orElseThrow(() -> new IllegalStateException("The recorded initial administrator is missing."));
        String recordedEmail = jdbc.queryForObject("""
                select target_email
                from staff_admin_initial_bootstrap
                where singleton_id=1
                """, String.class);
        if (!normalizeEmail(target.getEmail()).equals(normalizeEmail(recordedEmail))) {
            throw new IllegalStateException(
                    "The recorded initial administrator email no longer matches the pending account.");
        }
        Instant now = Instant.now();
        if (target.getIdentityType() != UserIdentityType.STAFF
                || target.getStatus() != AccountStatus.PENDING
                || !target.getStaffRoleKeys().equals(Set.of("SYSTEM_ADMIN"))
                || target.getAccountActivationTokenHash() == null
                || !target.isAccountActivationExpired(now)) {
            throw new IllegalStateException(
                    "Only the expired invitation for the unchanged pending initial administrator can be recovered.");
        }
        staffIdentityBootstrap.requireSystemAdminTemplate();
        requirePersistedSystemAdminAssignment(target);
        if (!target.getEffectiveStaffPermissions().equals(systemAdminPermissionKeys())) {
            throw new IllegalStateException("The initial administrator does not have the exact SYSTEM_ADMIN template.");
        }
        if (countActiveSystemAdministrators() != 0) {
            throw new IllegalStateException(
                    "Use normal authorized activation resend after an active administrator is available.");
        }

        Instant previousExpiry = target.getAccountActivationExpiresAt();
        String rawToken = activationTokenGenerator.generateToken();
        Instant resultingExpiry = now.plus(ACTIVATION_LIFETIME);
        target.requireAccountActivation(activationTokenGenerator.hashToken(rawToken), resultingExpiry);
        target.setActivationEmailStatus(ActivationEmailStatus.SENDING);
        User saved = users.saveAndFlush(target);
        try {
            notifications.sendActivationLinkSynchronously(saved, activationLink(rawToken));
        } catch (RuntimeException exception) {
            throw new IllegalStateException(
                    "Initial administrator activation recovery email delivery failed; recovery was rolled back.");
        }
        Instant sentAt = Instant.now();
        saved.setActivationEmailStatus(ActivationEmailStatus.SENT);
        saved.setActivationEmailSentAt(sentAt);
        users.saveAndFlush(saved);
        jdbc.update("""
                insert into staff_admin_bootstrap_recovery_audit
                    (target_user_id, authorized_operator, approving_operator,
                     identity_verification_reference, approval_reference, reason, database_actor,
                     previous_activation_expires_at, resulting_activation_expires_at, created_at)
                values (?, ?, ?, ?, ?, ?, current_user(), ?, ?, ?)
                """, saved.getId(), operator, approver, identityReference, authorizationReference, recoveryReason,
                previousExpiry, resultingExpiry, sentAt);
        return true;
    }

    static String normalizeEmail(String value) {
        String email = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 255 || !EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("Initial administrator bootstrap requires one valid email address.");
        }
        return email;
    }

    private void lockInitializationState() {
        String mode = jdbc.queryForObject("""
                select initialization_mode
                from staff_rbac_initialization_state
                where singleton_id=1
                for update
                """, String.class);
        if (mode == null) {
            throw new IllegalStateException("RBAC initialization state is missing.");
        }
    }

    private void requireFreshEmptyDatabase() {
        String mode = jdbc.queryForObject("""
                select initialization_mode from staff_rbac_initialization_state where singleton_id=1
                """, String.class);
        Long usersAtMigration = jdbc.queryForObject("""
                select users_at_migration from staff_rbac_initialization_state where singleton_id=1
                """, Long.class);
        if (!"FRESH".equals(mode) || usersAtMigration == null || usersAtMigration != 0) {
            throw new IllegalStateException("Deployment bootstrap is restricted to a fresh database initialization.");
        }
    }

    private long countActiveSystemAdministrators() {
        return jdbc.queryForObject("""
                select count(distinct u.id)
                from users u
                join user_staff_roles assignment on assignment.user_id=u.id
                join staff_roles role on role.role_key=assignment.role_key
                join staff_role_permissions permission on permission.role_key=role.role_key
                where u.identity_type='STAFF'
                  and u.status='ACTIVE'
                  and role.role_key='SYSTEM_ADMIN'
                  and role.system_protected=true
                  and role.active=true
                  and permission.permission_key='ADMIN_ROLE_MANAGE'
                """, Long.class);
    }

    private String activationLink(String rawToken) {
        return UriComponentsBuilder.fromUriString(activationUrl)
                .fragment("token=" + rawToken)
                .build()
                .toUriString();
    }

    private static Set<String> systemAdminPermissionKeys() {
        return StaffRoleTemplate.SYSTEM_ADMIN.permissions().stream()
                .map(Enum::name)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private void requirePersistedSystemAdminAssignment(User user) {
        Long assignedRoleCount = jdbc.queryForObject("""
                select count(*)
                from user_staff_roles
                where user_id = ?
                  and role_key = 'SYSTEM_ADMIN'
                """, Long.class, user.getId());
        Long mappedPermissionCount = jdbc.queryForObject("""
                select count(*)
                from user_staff_roles assignment
                join staff_roles role on role.role_key = assignment.role_key
                join staff_role_permissions permission on permission.role_key = role.role_key
                where assignment.user_id = ?
                  and role.role_key = 'SYSTEM_ADMIN'
                  and role.active = true
                  and role.system_protected = true
                """, Long.class, user.getId());
        int expectedPermissions = systemAdminPermissionKeys().size();
        if (user.getIdentityType() != UserIdentityType.STAFF
                || !user.getRoles().isEmpty()
                || assignedRoleCount == null || assignedRoleCount != 1
                || mappedPermissionCount == null || mappedPermissionCount != expectedPermissions
                || !user.getStaffRoleKeys().contains("SYSTEM_ADMIN")
                || !user.getEffectiveStaffPermissions().containsAll(systemAdminPermissionKeys())) {
            throw new IllegalStateException(
                    "Initial administrator SYSTEM_ADMIN role and permissions were not persisted correctly.");
        }
    }

    private static String permissionFingerprint(User user) {
        try {
            String canonical = String.join("\n", new TreeSet<>(user.getEffectiveStaffPermissions()));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable for bootstrap evidence.", exception);
        }
    }

    private static String auditValue(String value, String label, int maximumLength) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maximumLength
                || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("A valid " + label + " is required for administrator bootstrap.");
        }
        return normalized;
    }

    private static void requireDistinctOperators(String operator, String approver) {
        if (operator.equalsIgnoreCase(approver)) {
            throw new IllegalArgumentException("Administrator bootstrap requires independent operator and approver.");
        }
    }
}
