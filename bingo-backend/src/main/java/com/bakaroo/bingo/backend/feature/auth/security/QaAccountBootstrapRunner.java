package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.dto.RegisterRequest;
import com.bakaroo.bingo.backend.feature.auth.service.AuthService;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.sql.Connection;
import java.time.Instant;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** One-shot local QA bootstrap. Disabled by default and refuses any non-empty/non-QA database. */
@Component
@Profile("qa")
@Order(10)
public class QaAccountBootstrapRunner implements ApplicationRunner {
    private final DataSource dataSource;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final EthiopianPhoneNormalizer phoneNormalizer;
    private final AuthService authService;
    private final StaffIdentityBootstrapService staffIdentityBootstrap;
    private final boolean enabled;
    private final String confirmation;
    private final String adminPhone;
    private final String adminPassword;
    private final String player001Phone;
    private final String player001Pin;
    private final String player002Phone;
    private final String player002Pin;

    public QaAccountBootstrapRunner(DataSource dataSource, UserRepository users,
            PasswordEncoder passwordEncoder, EthiopianPhoneNormalizer phoneNormalizer, AuthService authService,
            StaffIdentityBootstrapService staffIdentityBootstrap,
            @Value("${app.qa.bootstrap.enabled:false}") boolean enabled,
            @Value("${BINGO_QA_BOOTSTRAP_CONFIRMATION:}") String confirmation,
            @Value("${BINGO_QA_ADMIN_PHONE:}") String adminPhone,
            @Value("${BINGO_QA_ADMIN_PASSWORD:}") String adminPassword,
            @Value("${BINGO_QA_PLAYER_001_PHONE:}") String player001Phone,
            @Value("${BINGO_QA_PLAYER_001_PIN:}") String player001Pin,
            @Value("${BINGO_QA_PLAYER_002_PHONE:}") String player002Phone,
            @Value("${BINGO_QA_PLAYER_002_PIN:}") String player002Pin) {
        this.dataSource = dataSource;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.phoneNormalizer = phoneNormalizer;
        this.authService = authService;
        this.staffIdentityBootstrap = staffIdentityBootstrap;
        this.enabled = enabled;
        this.confirmation = confirmation;
        this.adminPhone = adminPhone;
        this.adminPassword = adminPassword;
        this.player001Phone = player001Phone;
        this.player001Pin = player001Pin;
        this.player002Phone = player002Phone;
        this.player002Pin = player002Pin;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) return;
        require(confirmation.equals("bingo_qa"), "BINGO_QA_BOOTSTRAP_CONFIRMATION must equal bingo_qa");
        try (Connection connection = dataSource.getConnection()) {
            require("bingo_qa".equals(connection.getCatalog()), "Refusing bootstrap outside bingo_qa");
        }
        require(users.count() == 0,
                "Refusing bootstrap: bingo_qa already contains users; no rows were changed");
        String adminNormalized = phoneNormalizer.normalize(adminPhone);
        String player001Normalized = phoneNormalizer.normalize(player001Phone);
        String player002Normalized = phoneNormalizer.normalize(player002Phone);
        require(Set.of(adminNormalized, player001Normalized, player002Normalized).size() == 3,
                "QA bootstrap phone numbers must all be distinct");
        require(adminPassword.length() >= 16, "QA admin password must be at least 16 characters");
        requirePin(player001Pin);
        requirePin(player002Pin);

        Instant now = Instant.now();
        User admin = users.save(User.create(adminNormalized, "QA Admin", passwordEncoder.encode(adminPassword),
                AccountStatus.ACTIVE, UserIdentityType.STAFF, Set.of(), now));
        staffIdentityBootstrap.assignSystemAdmin(admin);
        admin.setEmail("qa-admin@example.test");
        users.save(admin);

        authService.register(new RegisterRequest("QA Player 001", player001Phone, player001Pin));
        authService.register(new RegisterRequest("QA Player 002", player002Phone, player002Pin));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void requirePin(String pin) {
        require(pin != null && pin.matches("\\d{6}"), "QA player PINs must be six digits");
    }
}
