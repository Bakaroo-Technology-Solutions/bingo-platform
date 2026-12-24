package com.bakaroo.bingo.backend.feature.auth.dto;

import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import java.time.Instant;
import java.util.Set;

public record UserProfileResponse(
        Long id,
        String displayName,
        String email,
        String phoneNumber,
        Set<UserRole> roles,
        AccountStatus status,
        Instant createdAt,
        Instant updatedAt,
        boolean mustChangePassword,
        String preferredLanguage,
        String referralCode,
        String preferredCalendar,
        boolean autoMarkCalledNumbers,
        Set<String> staffRoles,
        Set<String> effectivePermissions,
        UserIdentityType identityType) {

    public UserProfileResponse(Long id, String displayName, String email, String phoneNumber,
            Set<UserRole> roles, AccountStatus status, Instant createdAt, Instant updatedAt,
            boolean mustChangePassword, String preferredLanguage, String referralCode,
            String preferredCalendar) {
        this(id, displayName, email, phoneNumber, roles, status, createdAt, updatedAt,
                mustChangePassword, preferredLanguage, referralCode, preferredCalendar, true, Set.of(), Set.of(),
                roles.contains(UserRole.PLAYER) ? UserIdentityType.PLAYER : UserIdentityType.STAFF);
    }

    public UserProfileResponse(Long id, String displayName, String email, String phoneNumber,
            Set<UserRole> roles, AccountStatus status, Instant createdAt, Instant updatedAt,
            boolean mustChangePassword, String preferredLanguage, String referralCode,
            String preferredCalendar, boolean autoMarkCalledNumbers) {
        this(id, displayName, email, phoneNumber, roles, status, createdAt, updatedAt,
                mustChangePassword, preferredLanguage, referralCode, preferredCalendar,
                autoMarkCalledNumbers, Set.of(), Set.of(),
                roles.contains(UserRole.PLAYER) ? UserIdentityType.PLAYER : UserIdentityType.STAFF);
    }

    public UserProfileResponse(Long id, String displayName, String email, String phoneNumber,
            Set<UserRole> roles, AccountStatus status, Instant createdAt, Instant updatedAt,
            boolean mustChangePassword, String preferredLanguage, String referralCode,
            String preferredCalendar, boolean autoMarkCalledNumbers, Set<String> staffRoles,
            Set<String> effectivePermissions) {
        this(id, displayName, email, phoneNumber, roles, status, createdAt, updatedAt,
                mustChangePassword, preferredLanguage, referralCode, preferredCalendar,
                autoMarkCalledNumbers, staffRoles, effectivePermissions,
                roles.contains(UserRole.PLAYER) ? UserIdentityType.PLAYER : UserIdentityType.STAFF);
    }
}
