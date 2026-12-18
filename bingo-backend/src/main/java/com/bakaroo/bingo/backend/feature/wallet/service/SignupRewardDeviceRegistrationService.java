package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.repository.SignupRewardDeviceRegistrationRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignupRewardDeviceRegistrationService {

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$");
    private final SignupRewardDeviceRegistrationRepository registrations;

    public SignupRewardDeviceRegistrationService(SignupRewardDeviceRegistrationRepository registrations) {
        this.registrations = registrations;
    }

    /** Returns true only for the first registration using this app installation. */
    @Transactional
    public boolean registerDevice(User player, String installationId) {
        if (player == null || installationId == null || !UUID_PATTERN.matcher(installationId).matches()) {
            return false;
        }
        return registrations.reserveIfUnused(fingerprint(installationId), player.getId()) == 1;
    }

    static String fingerprint(String installationId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    ("bingo-signup-device-v1:" + installationId.toLowerCase(Locale.ROOT))
                            .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
