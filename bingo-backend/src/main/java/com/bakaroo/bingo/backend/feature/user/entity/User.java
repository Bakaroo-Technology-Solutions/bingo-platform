package com.bakaroo.bingo.backend.feature.user.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;

@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = "uk_users_email", columnNames = "email")
})
public class User {

    private static final String REFERRAL_CODE_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final SecureRandom REFERRAL_CODE_RANDOM = new SecureRandom();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "normalized_phone", length = 32)
    private String normalizedPhone;

    @Column(name = "referral_code", nullable = false, length = 6, unique = true)
    private String referralCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "referred_by_user_id")
    private User referredBy;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;

    @Column(name = "temporary_password_expires_at")
    private Instant temporaryPasswordExpiresAt;

    @Column(name = "account_activation_token_hash", length = 64)
    private String accountActivationTokenHash;

    @Column(name = "account_activation_expires_at")
    private Instant accountActivationExpiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "activation_email_status", nullable = false, length = 20)
    private ActivationEmailStatus activationEmailStatus = ActivationEmailStatus.NOT_SENT;

    @Column(name = "activation_email_sent_at")
    private Instant activationEmailSentAt;

    @Column(name = "activation_email_status_updated_at")
    private Instant activationEmailStatusUpdatedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "password_reset_email_status", nullable = false, length = 20)
    private PasswordResetEmailStatus passwordResetEmailStatus = PasswordResetEmailStatus.NOT_REQUESTED;

    @Column(name = "password_reset_email_status_updated_at")
    private Instant passwordResetEmailStatusUpdatedAt;

    @Column(name = "preferred_language", length = 8)
    private String preferredLanguage;

    @Column(name = "preferred_calendar", nullable = false, length = 16)
    private String preferredCalendar = "AUTO";

    @Column(name = "auto_mark_called_numbers", nullable = false)
    private boolean autoMarkCalledNumbers = true;

    @Column(name = "active_player_session_id", length = 36)
    private String activePlayerSessionId;

    @Column(name = "active_player_session_expires_at")
    private Instant activePlayerSessionExpiresAt;

    @Column(name = "security_token_version", nullable = false)
    private long securityTokenVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "player_verification_status", nullable = false, length = 30)
    private PlayerVerificationStatus playerVerificationStatus = PlayerVerificationStatus.NOT_REVIEWED;

    @Enumerated(EnumType.STRING)
    @Column(name = "player_verification_reason", length = 40)
    private PlayerVerificationReason playerVerificationReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_verification_reviewed_by_user_id")
    private User playerVerificationReviewedBy;

    @Column(name = "player_verification_reviewed_at")
    private Instant playerVerificationReviewedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AccountStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "identity_type", nullable = false, length = 20)
    private UserIdentityType identityType = UserIdentityType.MIGRATION_HOLD;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private Set<UserRole> roles = new LinkedHashSet<>();

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_staff_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_key"))
    private Set<StaffRole> staffRoles = new LinkedHashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_staff_permission_grants", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "permission_key", nullable = false, length = 80)
    private Set<StaffPermission> directStaffPermissions = new LinkedHashSet<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "created_by_display_name", length = 120)
    private String createdByDisplayName;

    @Column(name = "updated_by_display_name", length = 120)
    private String updatedByDisplayName;

    protected User() {
    }

    public static User create(String normalizedPhone, String displayName, String passwordHash, AccountStatus status,
            Set<UserRole> roles, Instant now) {
        if (!Set.of(UserRole.PLAYER).equals(roles)) {
            throw new IllegalArgumentException("Staff identities require an explicit identity type and RBAC assignments.");
        }
        return create(normalizedPhone, displayName, passwordHash, status, UserIdentityType.PLAYER, roles, now);
    }

    public static User create(String normalizedPhone, String displayName, String passwordHash, AccountStatus status,
            UserIdentityType identityType, Set<UserRole> roles, Instant now) {
        if (identityType == null || roles == null) {
            throw new IllegalArgumentException("User identity type and player roles are required.");
        }
        if (identityType == UserIdentityType.STAFF && !roles.isEmpty()) {
            throw new IllegalArgumentException("Staff identities use staff-role assignments, not player roles.");
        }
        User user = new User();
        user.normalizedPhone = normalizedPhone;
        user.displayName = displayName;
        user.passwordHash = passwordHash;
        user.status = status;
        user.identityType = identityType;
        user.roles = new LinkedHashSet<>(roles);
        user.createdAt = now;
        user.updatedAt = now;
        return user;
    }

    @PrePersist
    void prePersist() {
        Instant now = Instant.now();
        if (referralCode == null) {
            referralCode = newReferralCode();
        }
        if (createdAt == null) {
            createdAt = now;
        }
        if (activationEmailStatusUpdatedAt == null) {
            activationEmailStatusUpdatedAt = now;
        }
        updatedAt = now;
    }

    public static String newReferralCode() {
        StringBuilder code = new StringBuilder(6);
        for (int index = 0; index < 6; index++) {
            code.append(REFERRAL_CODE_CHARACTERS.charAt(REFERRAL_CODE_RANDOM.nextInt(REFERRAL_CODE_CHARACTERS.length())));
        }
        return code.toString();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getReferralCode() { return referralCode; }
    public User getReferredBy() { return referredBy; }
    public void setReferralDetails(String referralCode, User referredBy) {
        this.referralCode = referralCode;
        this.referredBy = referredBy;
    }

    public String getNormalizedPhone() {
        return normalizedPhone;
    }

    public void setNormalizedPhone(String normalizedPhone) {
        this.normalizedPhone = normalizedPhone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public boolean isMustChangePassword() {
        return mustChangePassword;
    }

    public Instant getTemporaryPasswordExpiresAt() {
        return temporaryPasswordExpiresAt;
    }

    public String getAccountActivationTokenHash() {
        return accountActivationTokenHash;
    }

    public Instant getAccountActivationExpiresAt() {
        return accountActivationExpiresAt;
    }

    public ActivationEmailStatus getActivationEmailStatus() {
        return activationEmailStatus;
    }

    public void setActivationEmailStatus(ActivationEmailStatus activationEmailStatus) {
        if (this.activationEmailStatus != activationEmailStatus) {
            this.activationEmailStatus = activationEmailStatus;
            this.activationEmailStatusUpdatedAt = Instant.now();
        }
    }

    public Instant getActivationEmailSentAt() {
        return activationEmailSentAt;
    }

    public void setActivationEmailSentAt(Instant activationEmailSentAt) {
        this.activationEmailSentAt = activationEmailSentAt;
    }

    public Instant getActivationEmailStatusUpdatedAt() {
        return activationEmailStatusUpdatedAt;
    }

    public void setActivationEmailStatusUpdatedAt(Instant activationEmailStatusUpdatedAt) {
        this.activationEmailStatusUpdatedAt = activationEmailStatusUpdatedAt;
    }

    public PasswordResetEmailStatus getPasswordResetEmailStatus() {
        return passwordResetEmailStatus;
    }

    public void setPasswordResetEmailStatus(PasswordResetEmailStatus passwordResetEmailStatus) {
        this.passwordResetEmailStatus = passwordResetEmailStatus;
        this.passwordResetEmailStatusUpdatedAt = Instant.now();
    }

    public Instant getPasswordResetEmailStatusUpdatedAt() {
        return passwordResetEmailStatusUpdatedAt;
    }

    public boolean isAccountActivationExpired(Instant now) {
        return accountActivationExpiresAt == null || !accountActivationExpiresAt.isAfter(now);
    }

    public boolean isTemporaryPasswordExpired(Instant now) {
        return temporaryPasswordExpiresAt != null && !temporaryPasswordExpiresAt.isAfter(now);
    }

    public void requirePasswordChangeUntil(Instant expiresAt) {
        requirePasswordChange();
        temporaryPasswordExpiresAt = expiresAt;
    }

    public void requirePasswordChange() {
        mustChangePassword = true;
        temporaryPasswordExpiresAt = null;
        accountActivationTokenHash = null;
        accountActivationExpiresAt = null;
    }

    public void requireAccountActivation(String tokenHash, Instant expiresAt) {
        mustChangePassword = true;
        temporaryPasswordExpiresAt = null;
        accountActivationTokenHash = tokenHash;
        accountActivationExpiresAt = expiresAt;
    }

    public void requirePasswordReset(String tokenHash, Instant expiresAt) {
        // The same one-time token fields are used for activation and reset links.
        // Active status distinguishes a password reset token from a pending invitation.
        mustChangePassword = true;
        temporaryPasswordExpiresAt = null;
        accountActivationTokenHash = tokenHash;
        accountActivationExpiresAt = expiresAt;
    }

    public void completePasswordChange() {
        mustChangePassword = false;
        temporaryPasswordExpiresAt = null;
        accountActivationTokenHash = null;
        accountActivationExpiresAt = null;
    }

    public String getPreferredLanguage() {
        return preferredLanguage;
    }

    public void setPreferredLanguage(String preferredLanguage) {
        this.preferredLanguage = preferredLanguage;
    }

    public String getPreferredCalendar() { return preferredCalendar; }

    public void setPreferredCalendar(String preferredCalendar) { this.preferredCalendar = preferredCalendar; }
    public boolean isAutoMarkCalledNumbers() { return autoMarkCalledNumbers; }
    public void setAutoMarkCalledNumbers(boolean autoMarkCalledNumbers) {
        this.autoMarkCalledNumbers = autoMarkCalledNumbers;
    }

    public String getActivePlayerSessionId() { return activePlayerSessionId; }
    public Instant getActivePlayerSessionExpiresAt() { return activePlayerSessionExpiresAt; }
    public void startPlayerSession(String sessionId, Instant expiresAt) {
        this.activePlayerSessionId = sessionId;
        this.activePlayerSessionExpiresAt = expiresAt;
    }
    public void clearPlayerSession() {
        this.activePlayerSessionId = null;
        this.activePlayerSessionExpiresAt = null;
    }

    public long getSecurityTokenVersion() { return securityTokenVersion; }

    public void revokeSecurityTokens() {
        securityTokenVersion = Math.incrementExact(securityTokenVersion);
    }

    public PlayerVerificationStatus getPlayerVerificationStatus() {
        return playerVerificationStatus;
    }

    public void setPlayerVerificationStatus(PlayerVerificationStatus playerVerificationStatus) {
        this.playerVerificationStatus = playerVerificationStatus;
    }

    public PlayerVerificationReason getPlayerVerificationReason() {
        return playerVerificationReason;
    }

    public void setPlayerVerificationReason(PlayerVerificationReason playerVerificationReason) {
        this.playerVerificationReason = playerVerificationReason;
    }

    public User getPlayerVerificationReviewedBy() {
        return playerVerificationReviewedBy;
    }

    public void setPlayerVerificationReviewedBy(User playerVerificationReviewedBy) {
        this.playerVerificationReviewedBy = playerVerificationReviewedBy;
    }

    public Instant getPlayerVerificationReviewedAt() {
        return playerVerificationReviewedAt;
    }

    public void setPlayerVerificationReviewedAt(Instant playerVerificationReviewedAt) {
        this.playerVerificationReviewedAt = playerVerificationReviewedAt;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public UserIdentityType getIdentityType() {
        return identityType;
    }

    public boolean isPlayerIdentity() {
        return identityType == UserIdentityType.PLAYER;
    }

    public boolean isStaffIdentity() {
        return identityType == UserIdentityType.STAFF;
    }

    public void setIdentityType(UserIdentityType identityType) {
        if (identityType == UserIdentityType.STAFF && !roles.isEmpty()) {
            throw new IllegalArgumentException("A player identity with player roles cannot become a staff identity.");
        }
        this.identityType = identityType;
    }

    public void setStatus(AccountStatus status) {
        this.status = status;
    }

    public Set<UserRole> getRoles() {
        return roles;
    }

    public void setRoles(Set<UserRole> roles) {
        if (roles == null || (isStaffIdentity() && !roles.isEmpty())) {
            throw new IllegalArgumentException("Staff identities use staff-role assignments, not player roles.");
        }
        this.roles = roles;
    }

    public Set<StaffRole> getStaffRoles() {
        return staffRoles;
    }

    public Set<StaffPermission> getDirectStaffPermissions() {
        return Set.copyOf(directStaffPermissions);
    }

    public Set<String> getDirectStaffPermissionKeys() {
        return directStaffPermissions.stream()
                .map(StaffPermission::name)
                .collect(Collectors.toUnmodifiableSet());
    }

    public Set<String> getStaffRoleKeys() {
        return staffRoles.stream().map(StaffRole::getRoleKey).collect(Collectors.toUnmodifiableSet());
    }

    public Set<String> getEffectiveStaffPermissions() {
        Set<String> permissions = staffRoles.stream()
                .filter(StaffRole::isActive)
                .flatMap(role -> role.getPermissions().stream())
                .map(StaffPermission::name)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        directStaffPermissions.stream()
                .map(StaffPermission::name)
                .forEach(permissions::add);
        return Set.copyOf(permissions);
    }

    public boolean hasStaffPermission(StaffPermission permission) {
        return isStaffIdentity() && getEffectiveStaffPermissions().contains(permission.name());
    }

    public boolean grantSensitiveLedgerPermissions(Set<StaffPermission> permissions) {
        if (!isStaffIdentity() || permissions == null || permissions.isEmpty()
                || permissions.stream().anyMatch(permission -> !isSensitiveLedgerPermission(permission))) {
            throw new IllegalArgumentException("Only exceptional ledger permissions may be granted directly to staff.");
        }
        boolean changed = directStaffPermissions.addAll(permissions);
        if (changed) {
            revokeSecurityTokens();
        }
        return changed;
    }

    public boolean revokeDirectLedgerPermission(StaffPermission permission) {
        if (!isLedgerDirectPermission(permission)) {
            throw new IllegalArgumentException("Only direct ledger permissions may be revoked.");
        }
        boolean changed = directStaffPermissions.remove(permission);
        if (changed) {
            revokeSecurityTokens();
        }
        return changed;
    }

    public void replaceStaffRoles(Set<StaffRole> staffRoles) {
        Set<String> currentKeys = getStaffRoleKeys();
        Set<String> requestedKeys = staffRoles.stream()
                .map(StaffRole::getRoleKey)
                .collect(Collectors.toUnmodifiableSet());
        if (!currentKeys.equals(requestedKeys)) {
            this.staffRoles = new LinkedHashSet<>(staffRoles);
            revokeSecurityTokens();
        }
    }

    private static boolean isSensitiveLedgerPermission(StaffPermission permission) {
        return permission == StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW
                || permission == StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE
                || permission == StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE
                || permission == StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE;
    }

    private static boolean isLedgerDirectPermission(StaffPermission permission) {
        return permission == StaffPermission.FINANCE_LEDGER_VIEW || isSensitiveLedgerPermission(permission);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public void setLastLoginAt(Instant lastLoginAt) {
        this.lastLoginAt = lastLoginAt;
    }

    public String getCreatedByDisplayName() {
        return createdByDisplayName;
    }

    public void setCreatedByDisplayName(String createdByDisplayName) {
        this.createdByDisplayName = createdByDisplayName;
    }

    public String getUpdatedByDisplayName() {
        return updatedByDisplayName;
    }

    public void setUpdatedByDisplayName(String updatedByDisplayName) {
        this.updatedByDisplayName = updatedByDisplayName;
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }
}
