package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("dev & !prod")
public class DevelopmentDataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final WalletService walletService;
    private final StaffIdentityBootstrapService staffIdentityBootstrap;
    private final boolean enabled;
    private final String adminEmail;
    private final String adminPassword;
    private final String adminPhone;
    private final String adminName;
    private final String playerPhone;
    private final String playerPin;
    private final String playerTwoPhone;
    private final String playerTwoPin;
    private final String playerTwoName;
    private final String playerThreePhone;
    private final String playerThreePin;
    private final String playerThreeName;

    public DevelopmentDataSeeder(UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            WalletService walletService,
            StaffIdentityBootstrapService staffIdentityBootstrap,
            @Value("${app.dev.seed-enabled:false}") boolean enabled,
            @Value("${DEV_ADMIN_EMAIL:}") String adminEmail,
            @Value("${DEV_ADMIN_PASSWORD:}") String adminPassword,
            @Value("${DEV_ADMIN_PHONE:}") String adminPhone,
            @Value("${DEV_ADMIN_NAME:}") String adminName,
            @Value("${DEV_PLAYER_PHONE:}") String playerPhone,
            @Value("${DEV_PLAYER_PIN:}") String playerPin,
            @Value("${DEV_PLAYER_TWO_PHONE:}") String playerTwoPhone,
            @Value("${DEV_PLAYER_TWO_PIN:}") String playerTwoPin,
            @Value("${DEV_PLAYER_TWO_NAME:Local Player Two}") String playerTwoName,
            @Value("${DEV_PLAYER_THREE_PHONE:}") String playerThreePhone,
            @Value("${DEV_PLAYER_THREE_PIN:}") String playerThreePin,
            @Value("${DEV_PLAYER_THREE_NAME:Local Player Three}") String playerThreeName) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.walletService = walletService;
        this.staffIdentityBootstrap = staffIdentityBootstrap;
        this.enabled = enabled;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.adminPhone = adminPhone;
        this.adminName = adminName;
        this.playerPhone = playerPhone;
        this.playerPin = playerPin;
        this.playerTwoPhone = playerTwoPhone;
        this.playerTwoPin = playerTwoPin;
        this.playerTwoName = playerTwoName;
        this.playerThreePhone = playerThreePhone;
        this.playerThreePin = playerThreePin;
        this.playerThreeName = playerThreeName;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (!enabled) {
            return;
        }
        requireConfigured("DEV_ADMIN_EMAIL", adminEmail);
        requireConfigured("DEV_ADMIN_PASSWORD", adminPassword);
        requireConfigured("DEV_ADMIN_PHONE", adminPhone);
        requireConfigured("DEV_ADMIN_NAME", adminName);
        requireConfigured("DEV_PLAYER_PHONE", playerPhone);
        requireConfigured("DEV_PLAYER_PIN", playerPin);
        validateOptionalPlayer("DEV_PLAYER_TWO", playerTwoPhone, playerTwoPin);
        validateOptionalPlayer("DEV_PLAYER_THREE", playerThreePhone, playerThreePin);
        requireDistinctPlayerPhones();

        Instant now = Instant.now();
        User admin = upsertAdmin(now);
        User player = upsertPlayer(playerPhone, "Dev Player", playerPin, now);

        walletService.createWalletIfMissing(player);
        seedOptionalPlayer(playerTwoPhone, playerTwoName, playerTwoPin, now);
        seedOptionalPlayer(playerThreePhone, playerThreeName, playerThreePin, now);
    }

    private User upsertAdmin(Instant now) {
        return userRepository.findByEmail(adminEmail)
                .or(() -> userRepository.findByNormalizedPhoneAndIdentityType(adminPhone, UserIdentityType.STAFF))
                .map(existing -> {
                    if (existing.getIdentityType() != UserIdentityType.STAFF) {
                        throw new IllegalStateException("Development admin configuration matches a non-staff identity.");
                    }
                    existing.setNormalizedPhone(adminPhone);
                    existing.setEmail(adminEmail);
                    existing.setDisplayName(adminName);
                    existing.setPasswordHash(passwordEncoder.encode(adminPassword));
                    existing.setStatus(AccountStatus.ACTIVE);
                    staffIdentityBootstrap.assignSystemAdmin(existing);
                    return userRepository.save(existing);
                })
                .orElseGet(() -> {
                    User admin = User.create(
                            adminPhone,
                            adminName,
                            passwordEncoder.encode(adminPassword),
                            AccountStatus.ACTIVE,
                            UserIdentityType.STAFF,
                            Set.of(),
                            now);
                    admin.setEmail(adminEmail);
                    staffIdentityBootstrap.assignSystemAdmin(admin);
                    return userRepository.save(admin);
                });
    }

    private User upsertPlayer(String phone, String name, String pin, Instant now) {
        User player = userRepository.findByNormalizedPhoneAndIdentityType(phone, UserIdentityType.PLAYER)
                .map(existing -> {
                    if (!existing.isPlayerIdentity()) {
                        throw new IllegalStateException("Configured development player phone belongs to another identity type");
                    }
                    existing.setDisplayName(name);
                    existing.setPasswordHash(passwordEncoder.encode(pin));
                    existing.setStatus(AccountStatus.ACTIVE);
                    existing.setRoles(new LinkedHashSet<>(Set.of(UserRole.PLAYER)));
                    return userRepository.save(existing);
                })
                .orElseGet(() -> {
                    if (userRepository.findByNormalizedPhone(phone).isPresent()) {
                        throw new IllegalStateException("Configured development player phone belongs to another identity type");
                    }
                    return userRepository.save(User.create(
                        phone,
                        name,
                        passwordEncoder.encode(pin),
                        AccountStatus.ACTIVE,
                        UserIdentityType.PLAYER,
                        Set.of(UserRole.PLAYER),
                        now));
                });
        return player;
    }

    private void seedOptionalPlayer(String phone, String name, String pin, Instant now) {
        if (phone == null || phone.isBlank()) {
            return;
        }
        User player = upsertPlayer(phone, name, pin, now);
        walletService.createWalletIfMissing(player);
    }

    private void validateOptionalPlayer(String prefix, String phone, String pin) {
        boolean hasPhone = phone != null && !phone.isBlank();
        boolean hasPin = pin != null && !pin.isBlank();
        if (!hasPhone && !hasPin) {
            return;
        }
        if (!hasPhone || !hasPin) {
            throw new IllegalStateException(prefix + "_PHONE and " + prefix + "_PIN must be set together");
        }
        if (!phone.matches("\\d{9,15}")) {
            throw new IllegalStateException(prefix + "_PHONE must be a normalized phone number containing 9-15 digits");
        }
        if (!pin.matches("\\d{6}")) {
            throw new IllegalStateException(prefix + "_PIN must be a six-digit PIN");
        }
    }

    private void requireDistinctPlayerPhones() {
        Set<String> phones = new LinkedHashSet<>();
        for (String phone : new String[] {adminPhone, playerPhone, playerTwoPhone, playerThreePhone}) {
            if (phone != null && !phone.isBlank() && !phones.add(phone)) {
                throw new IllegalStateException("Development account phone numbers must be unique");
            }
        }
    }

    private void requireConfigured(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be set when development seeding is enabled");
        }
    }
}
