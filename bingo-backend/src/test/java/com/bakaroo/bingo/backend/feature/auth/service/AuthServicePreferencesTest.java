package com.bakaroo.bingo.backend.feature.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.config.JwtProperties;
import com.bakaroo.bingo.backend.feature.auth.dto.UpdateMyPreferencesRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.ChangePlayerPinRequest;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.SignupRewardService;
import com.bakaroo.bingo.backend.feature.wallet.service.SignupRewardDeviceRegistrationService;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class AuthServicePreferencesTest {

    UserRepository userRepository;
    AuthService service;
    User player;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        service = new AuthService(
                userRepository,
                mock(PasswordEncoder.class),
                mock(AuthenticationManager.class),
                new EthiopianPhoneNormalizer(),
                new JwtService(new JwtProperties("01234567890123456789012345678901", 3600L)),
                mock(WalletService.class),
                mock(SignupRewardService.class),
                mock(SignupRewardDeviceRegistrationService.class),
                mock(AuthenticationAttemptThrottleService.class));

        player = User.create("251911000003", "Player One", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(player, "id", 13L);
    }

    @Test
    void accountsWithoutStoredPreferenceResolveToEnglish() {
        when(userRepository.findById(13L)).thenReturn(Optional.of(player));

        var response = service.me(new BingoUserPrincipal(player));

        assertThat(response.user().preferredLanguage()).isEqualTo("en");
    }

    @Test
    void savesSupportedPreferenceForTheRequestingUser() {
        when(userRepository.findByIdForUpdate(13L)).thenReturn(Optional.of(player));
        when(userRepository.save(player)).thenReturn(player);

        var response = service.updateMyPreferences(new BingoUserPrincipal(player),
                new UpdateMyPreferencesRequest("am", null));

        assertThat(player.getPreferredLanguage()).isEqualTo("am");
        assertThat(response.user().preferredLanguage()).isEqualTo("am");
        verify(userRepository).save(player);
    }

    @Test
    void savesCalendarPreferenceWithoutOverwritingLanguageAndResolvesMissingCalendarToAuto() {
        player.setPreferredLanguage("am");
        when(userRepository.findById(13L)).thenReturn(Optional.of(player));
        when(userRepository.findByIdForUpdate(13L)).thenReturn(Optional.of(player));
        when(userRepository.save(player)).thenReturn(player);

        var response = service.updateMyPreferences(new BingoUserPrincipal(player),
                new UpdateMyPreferencesRequest(null, "GREGORIAN"));

        assertThat(player.getPreferredLanguage()).isEqualTo("am");
        assertThat(player.getPreferredCalendar()).isEqualTo("GREGORIAN");
        assertThat(response.user().preferredCalendar()).isEqualTo("GREGORIAN");
        player.setPreferredCalendar(null);
        assertThat(service.me(new BingoUserPrincipal(player)).user().preferredCalendar()).isEqualTo("AUTO");
    }

    @Test
    void switchingBackToEnglishIsPersisted() {
        player.setPreferredLanguage("am");
        when(userRepository.findByIdForUpdate(13L)).thenReturn(Optional.of(player));
        when(userRepository.save(player)).thenReturn(player);

        var response = service.updateMyPreferences(new BingoUserPrincipal(player),
                new UpdateMyPreferencesRequest("en", null));

        assertThat(player.getPreferredLanguage()).isEqualTo("en");
        assertThat(response.user().preferredLanguage()).isEqualTo("en");
    }

    @Test
    void rejectsUnsupportedLanguagesWithoutSaving() {
        when(userRepository.findByIdForUpdate(13L)).thenReturn(Optional.of(player));

        assertThrows(BadRequestException.class,
                () -> service.updateMyPreferences(new BingoUserPrincipal(player),
                        new UpdateMyPreferencesRequest("fr", null)));

        assertThat(player.getPreferredLanguage()).isNull();
        verify(userRepository, never()).save(any());
    }

    @Test
    void rejectsUnknownUsers() {
        when(userRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());
        User missing = User.create("251911000099", "Missing", "hash", AccountStatus.ACTIVE,
                UserIdentityType.PLAYER, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(missing, "id", 99L);

        assertThrows(NotFoundException.class,
                () -> service.updateMyPreferences(new BingoUserPrincipal(missing),
                        new UpdateMyPreferencesRequest("am", null)));
    }

    @Test
    void playerOnlyPinFlowRejectsStaffBeforeChangingCredentials() {
        User staff = User.create("251911000004", "Staff User", "staff-hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(staff, "id", 14L);
        when(userRepository.findByIdForUpdate(14L)).thenReturn(Optional.of(staff));

        assertThrows(BadRequestException.class,
                () -> service.changeMyPin(new BingoUserPrincipal(staff),
                        new ChangePlayerPinRequest("123456", "654321")));

        assertThat(staff.getPasswordHash()).isEqualTo("staff-hash");
        assertThat(staff.getSecurityTokenVersion()).isZero();
        verify(userRepository, never()).save(any());
    }

    @Test
    void profileAndPreferencesRejectMigrationHoldIdentities() {
        User held = User.create("251911000005", "Held User", "hold-hash", AccountStatus.ACTIVE,
                UserIdentityType.MIGRATION_HOLD, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(held, "id", 15L);
        when(userRepository.findByIdForUpdate(15L)).thenReturn(Optional.of(held));
        when(userRepository.findById(15L)).thenReturn(Optional.of(held));

        assertThrows(NotFoundException.class,
                () -> service.updateMyPreferences(new BingoUserPrincipal(held), new UpdateMyPreferencesRequest("am", null)));
        assertThrows(NotFoundException.class, () -> service.updateMyProfile(new BingoUserPrincipal(held),
                new com.bakaroo.bingo.backend.feature.auth.dto.UpdateMyProfileRequest("Changed", "0911000005")));
        assertThrows(NotFoundException.class, () -> service.me(new BingoUserPrincipal(held)));

        assertThat(held.getPreferredLanguage()).isNull();
        assertThat(held.getDisplayName()).isEqualTo("Held User");
        assertThat(held.getIdentityType()).isEqualTo(UserIdentityType.MIGRATION_HOLD);
        verify(userRepository, never()).save(any());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void staffSelfProfileUpdateKeepsStaffIdentityAndReturnsStaffToken() {
        User staff = User.create("251911000006", "Staff User", "staff-hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(staff, "id", 16L);
        when(userRepository.findByIdForUpdate(16L)).thenReturn(Optional.of(staff));
        when(userRepository.saveAndFlush(staff)).thenReturn(staff);

        var result = service.updateMyProfile(new BingoUserPrincipal(staff),
                new com.bakaroo.bingo.backend.feature.auth.dto.UpdateMyProfileRequest("Updated Staff", "0911000006"));

        assertThat(result.user().displayName()).isEqualTo("Updated Staff");
        assertThat(result.user().identityType()).isEqualTo(UserIdentityType.STAFF);
        assertThat(staff.getIdentityType()).isEqualTo(UserIdentityType.STAFF);
        assertThat(result.accessToken()).isNotBlank();
    }
}
