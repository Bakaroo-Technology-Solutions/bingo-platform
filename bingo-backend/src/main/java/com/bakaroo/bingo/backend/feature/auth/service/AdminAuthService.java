package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminAccountActivationValidationResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminAccountActivationRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.ChangePasswordRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AuthResponse;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState;
import com.bakaroo.bingo.backend.feature.user.entity.UserLanguages;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.util.Locale;
import java.time.Instant;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationAttemptThrottleService throttleService;
    private final AdminAccountActivationTokenGenerator activationTokenGenerator;
    private final StaffAccountOnboardingService onboardingService;

    public AdminAuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            AuthenticationAttemptThrottleService throttleService,
            AdminAccountActivationTokenGenerator activationTokenGenerator,
            StaffAccountOnboardingService onboardingService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.throttleService = throttleService;
        this.activationTokenGenerator = activationTokenGenerator;
        this.onboardingService = onboardingService;
    }

    @Transactional
    public AuthResponse login(AdminLoginRequest request) {
        String email = normalizeEmail(request.email());
        throttleService.requireAccountAllowed("admin", email);
        try {
            User user = userRepository.findByEmail(email)
                    .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

            if (!user.isStaffIdentity()) {
                throw new BadCredentialsException("Invalid credentials");
            }

            if (!user.isActive()) {
                throw new BadCredentialsException("Invalid credentials");
            }

            if (user.getAccountActivationTokenHash() != null) {
                throw new BadCredentialsException("Invalid credentials");
            }

            if (user.isMustChangePassword() && user.isTemporaryPasswordExpired(Instant.now())) {
                throw new BadCredentialsException("Invalid credentials");
            }

            if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
                throw new BadCredentialsException("Invalid credentials");
            }

            userRepository.recordLastLoginAt(user.getId(), Instant.now());
            String token = jwtService.generateToken(user);
            return new AuthResponse(token, "Bearer", jwtService.getExpirationSeconds(), toProfile(user));
        } catch (BadCredentialsException exception) {
            throttleService.recordAccountFailure("admin", email);
            throw exception;
        }
    }

    @Transactional
    public void activateAccount(AdminAccountActivationRequest request) {
        String tokenHash = activationTokenGenerator.hashToken(request.token());
        Instant now = Instant.now();
        User user = userRepository.findByAccountActivationTokenHashForUpdate(tokenHash)
                .filter(candidate -> !candidate.isAccountActivationExpired(now))
                .filter(candidate -> candidate.getStatus() == AccountStatus.PENDING
                        && candidate.isStaffIdentity())
                .orElseThrow(() -> new BadCredentialsException("Activation link is invalid or expired"));

        onboardingService.requireReadyForActivation(user);
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.revokeSecurityTokens();
        user.setStatus(AccountStatus.ACTIVE);
        user.setUpdatedByDisplayName(user.getDisplayName());
        user.completePasswordChange();
        userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public AdminAccountActivationValidationResponse validateAccountActivationToken(String token) {
        String tokenHash = activationTokenGenerator.hashToken(token);
        Instant now = Instant.now();
        User user = userRepository.findByAccountActivationTokenHash(tokenHash)
                .filter(candidate -> !candidate.isAccountActivationExpired(now))
                .filter(candidate -> candidate.getStatus() == AccountStatus.PENDING
                        && candidate.isStaffIdentity())
                .orElseThrow(() -> new BadCredentialsException("Activation link is invalid, expired or already used"));
        StaffOnboardingState state = onboardingService.state(user);
        return new AdminAccountActivationValidationResponse(state);
    }

    @Transactional
    public void resetPassword(AdminAccountActivationRequest request) {
        String tokenHash = activationTokenGenerator.hashToken(request.token());
        Instant now = Instant.now();
        User user = userRepository.findByAccountActivationTokenHashForUpdate(tokenHash)
                .filter(candidate -> !candidate.isAccountActivationExpired(now))
                .filter(candidate -> candidate.getStatus() == AccountStatus.ACTIVE
                        && candidate.isMustChangePassword()
                        && candidate.isStaffIdentity())
                .orElseThrow(() -> new BadCredentialsException("Password reset link is invalid or expired"));

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.revokeSecurityTokens();
        user.setUpdatedByDisplayName(user.getDisplayName());
        user.completePasswordChange();
        userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public void validatePasswordResetToken(String token) {
        String tokenHash = activationTokenGenerator.hashToken(token);
        Instant now = Instant.now();
        userRepository.findByAccountActivationTokenHash(tokenHash)
                .filter(candidate -> !candidate.isAccountActivationExpired(now))
                .filter(candidate -> candidate.getStatus() == AccountStatus.ACTIVE
                        && candidate.isMustChangePassword()
                        && candidate.isStaffIdentity())
                .orElseThrow(() -> new BadCredentialsException("Password reset link is invalid or expired"));
    }

    @Transactional
    public void changePassword(BingoUserPrincipal principal, ChangePasswordRequest request) {
        User actor = principal.getUser();
        if (!actor.isActive() || !actor.isStaffIdentity()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "An active staff account is required to change this password");
        }
        User user = userRepository.findByIdForUpdate(actor.getId())
                .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User account not found"));
        if (!user.isActive() || !user.isStaffIdentity()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "An active staff account is required to change this password");
        }

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadCredentialsException("Current password is incorrect");
        }

        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ConflictException("PASSWORD_REUSE_NOT_ALLOWED", "Choose a password different from the current password");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.revokeSecurityTokens();
        user.setUpdatedByDisplayName(user.getDisplayName());
        user.completePasswordChange();
        userRepository.save(user);
    }

    private String normalizeEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    private com.bakaroo.bingo.backend.feature.auth.dto.UserProfileResponse toProfile(User user) {
        return new com.bakaroo.bingo.backend.feature.auth.dto.UserProfileResponse(
                user.getId(),
                user.getDisplayName(),
                user.getEmail(),
                user.getNormalizedPhone(),
                user.getRoles(),
                user.getStatus(),
                user.getCreatedAt(),
                user.getUpdatedAt(),
                user.isMustChangePassword(),
                UserLanguages.resolve(user.getPreferredLanguage()), user.getReferralCode(),
                user.getPreferredCalendar() == null ? "AUTO" : user.getPreferredCalendar(),
                user.isAutoMarkCalledNumbers(), user.getStaffRoleKeys(),
                user.getEffectiveStaffPermissions(), user.getIdentityType());
    }
}
