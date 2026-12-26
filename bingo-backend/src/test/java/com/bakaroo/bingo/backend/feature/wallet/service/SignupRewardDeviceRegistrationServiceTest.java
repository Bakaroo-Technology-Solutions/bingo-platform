package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.wallet.repository.SignupRewardDeviceRegistrationRepository;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class SignupRewardDeviceRegistrationServiceTest {

    private static final String INSTALLATION_ID = "65a3b630-c3f9-4ee8-a675-490ceb579cb6";

    @Test
    void allowsOnlyTheFirstRegistrationForAnInstallation() {
        SignupRewardDeviceRegistrationRepository repository = mock(SignupRewardDeviceRegistrationRepository.class);
        User player = player(41L);
        when(repository.reserveIfUnused(SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID), 41L))
                .thenReturn(1);
        SignupRewardDeviceRegistrationService service = new SignupRewardDeviceRegistrationService(repository);

        assertTrue(service.registerDevice(player, INSTALLATION_ID));

        verify(repository).reserveIfUnused(SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID), 41L);
        assertFalse(SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID).contains(INSTALLATION_ID));
        assertEquals(64, SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID).length());
    }

    @Test
    void duplicateOrMissingInstallationIdentityDoesNotQualifyForBonus() {
        SignupRewardDeviceRegistrationRepository repository = mock(SignupRewardDeviceRegistrationRepository.class);
        User player = player(42L);
        when(repository.reserveIfUnused(SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID), 42L))
                .thenReturn(0);
        SignupRewardDeviceRegistrationService service = new SignupRewardDeviceRegistrationService(repository);

        assertFalse(service.registerDevice(player, INSTALLATION_ID));
        assertFalse(service.registerDevice(player, null));
        assertFalse(service.registerDevice(player, "not-a-uuid"));
        verify(repository).reserveIfUnused(SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID), 42L);
    }

    @Test
    void canonicalizesUuidCaseBeforeFingerprinting() {
        assertEquals(SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID),
                SignupRewardDeviceRegistrationService.fingerprint(INSTALLATION_ID.toUpperCase()));
    }

    private static User player(long id) {
        User player = User.create("251911000001", "Player", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), Instant.now());
        ReflectionTestUtils.setField(player, "id", id);
        return player;
    }
}
