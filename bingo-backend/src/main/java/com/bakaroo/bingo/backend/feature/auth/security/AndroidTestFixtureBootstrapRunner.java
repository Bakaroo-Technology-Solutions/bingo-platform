package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.dto.RegisterRequest;
import com.bakaroo.bingo.backend.feature.auth.service.AuthService;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.net.URI;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Opt-in, create-only Android-test fixtures. Never resets credentials or mutates existing accounts. */
@Component
@Profile("qa")
@ConditionalOnProperty(prefix = "app.qa", name = "lane", havingValue = "local-functional")
@Order(Ordered.LOWEST_PRECEDENCE)
public class AndroidTestFixtureBootstrapRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AndroidTestFixtureBootstrapRunner.class);
    private static final Pattern USAGE_GRANT = Pattern.compile(
            "(?i)^GRANT USAGE ON \\*\\.\\* TO .+$");
    private static final Pattern TEST_SCHEMA_GRANT = Pattern.compile(
            "(?is)^GRANT ALL PRIVILEGES ON `bingo\\\\_qa\\\\_test`\\.\\* TO .+$");
    private static final Pattern TEST_JDBC_URL = Pattern.compile(
            "^jdbc:mysql://127\\.0\\.0\\.1:3306/bingo_qa_test\\?([^#]+)$",
            Pattern.CASE_INSENSITIVE);
    private static final String EXPECTED_DATABASE = "bingo_qa_test";

    private final DataSource dataSource;
    private final Environment environment;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final EthiopianPhoneNormalizer phoneNormalizer;
    private final AuthService authService;
    private final StaffIdentityBootstrapService staffIdentityBootstrap;
    private final boolean enabled;
    private final String confirmation;
    private final String playerPhone;
    private final String playerPin;
    private final String adminPhone;
    private final String adminEmail;
    private final String adminPassword;

    public AndroidTestFixtureBootstrapRunner(
            DataSource dataSource,
            Environment environment,
            UserRepository users,
            PasswordEncoder passwordEncoder,
            EthiopianPhoneNormalizer phoneNormalizer,
            AuthService authService,
            StaffIdentityBootstrapService staffIdentityBootstrap,
            @Value("${app.qa.android-test-fixtures-bootstrap-enabled:false}") boolean enabled,
            @Value("${BINGO_ANDROID_TEST_FIXTURES_CONFIRMATION:}") String confirmation,
            @Value("${BINGO_QA_PLAYER_001_PHONE:}") String playerPhone,
            @Value("${BINGO_QA_PLAYER_001_PIN:}") String playerPin,
            @Value("${BINGO_ANDROID_TEST_ADMIN_PHONE:}") String adminPhone,
            @Value("${BINGO_E2E_ADMIN_EMAIL:}") String adminEmail,
            @Value("${BINGO_E2E_ADMIN_PASSWORD:}") String adminPassword) {
        this.dataSource = dataSource;
        this.environment = environment;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.phoneNormalizer = phoneNormalizer;
        this.authService = authService;
        this.staffIdentityBootstrap = staffIdentityBootstrap;
        this.enabled = enabled;
        this.confirmation = confirmation;
        this.playerPhone = playerPhone;
        this.playerPin = playerPin;
        this.adminPhone = adminPhone;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) {
            return;
        }

        verifyRuntimeTarget();
        validateSettings();

        List<FixtureIdentity> fixtures = new ArrayList<>();
        fixtures.add(ensurePlayer());
        fixtures.add(ensureAdmin());
        log.info("ANDROID_TEST_FIXTURES_READY {}", fixtures);
    }

    private void verifyRuntimeTarget() throws Exception {
        if (!java.util.Arrays.equals(environment.getActiveProfiles(), new String[] {"qa"})
                || !"local-functional".equals(environment.getProperty("app.qa.lane"))) {
            throw new IllegalStateException("Fixture bootstrap requires the local-functional QA lane.");
        }
        require("bingo_qa_test".equals(confirmation),
                "Fixture bootstrap confirmation must identify bingo_qa_test.");
        requireDisabled("app.wallet.deposit-simulation-enabled");
        requireDisabled("app.wallet.adjustment-simulation-enabled");
        requireDisabled("app.qa.synthetic-financial-tests-enabled");

        try (Connection connection = dataSource.getConnection()) {
            String jdbcUrl = connection.getMetaData().getURL();
            var urlMatch = TEST_JDBC_URL.matcher(jdbcUrl);
            require(urlMatch.matches()
                            && urlMatch.group(1).matches("(?i).*(?:^|&)createDatabaseIfNotExist=false(?:&|$).*"),
                    "Fixture bootstrap datasource must be local bingo_qa_test with database creation disabled.");
            require(EXPECTED_DATABASE.equals(connection.getCatalog()),
                    "Fixture bootstrap connection catalog is not bingo_qa_test.");

            try (Statement statement = connection.createStatement();
                    ResultSet identity = statement.executeQuery(
                            "SELECT DATABASE(), CURRENT_USER(), @@port")) {
                require(identity.next()
                                && EXPECTED_DATABASE.equals(identity.getString(1))
                                && identity.getString(2) != null
                                && isLocalMysqlAccount(identity.getString(2))
                                && identity.getInt(3) == 3306,
                        "Fixture bootstrap live MySQL identity is not the approved local test database.");
            }

            verifySchemaScopedGrants(connection);
        }
    }

    private void verifySchemaScopedGrants(Connection connection) throws Exception {
        List<String> grantLines = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet grants = statement.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
            while (grants.next()) {
                grantLines.add(grants.getString(1));
            }
        }
        verifySchemaScopedGrants(grantLines);
    }

    static void verifySchemaScopedGrants(List<String> grantLines) {
        require(grantLines != null && grantLines.size() == 2,
                "Fixture bootstrap MySQL account must have only USAGE and its schema-scoped grant.");
        boolean hasUsage = false;
        boolean hasSchemaGrant = false;
        for (String line : grantLines) {
            String grant = line == null ? "" : line.trim();
            if (USAGE_GRANT.matcher(grant.replace("`", "")).matches()) {
                hasUsage = true;
            } else if (TEST_SCHEMA_GRANT.matcher(grant).matches() && !grant.contains("GRANT OPTION")) {
                hasSchemaGrant = true;
            } else {
                throw new IllegalStateException(
                        "Fixture bootstrap MySQL account has a global or cross-schema grant.");
            }
        }
        require(hasUsage && hasSchemaGrant,
                "Fixture bootstrap MySQL account lacks the exact scoped grants.");
    }

    private boolean isLocalMysqlAccount(String currentUser) {
        String[] parts = currentUser.split("@", 2);
        return parts.length == 2 && Set.of("localhost", "127.0.0.1").contains(parts[1]);
    }

    private void requireDisabled(String property) {
        require(!environment.getProperty(property, Boolean.class, true),
                "Fixture bootstrap requires disabled safety property: " + property);
    }

    private void validateSettings() {
        require(playerPin != null && playerPin.matches("\\d{6}"), "Player PIN configuration is invalid.");
        require(adminPassword != null && adminPassword.length() >= 20,
                "Admin password configuration is invalid.");
        require(adminEmail != null && adminEmail.matches("(?i)^[^@\\s]+@example\\.test$"),
                "Admin email must use the example.test domain.");

        Set<String> normalizedPhones = Set.of(
                normalize(playerPhone),
                normalize(adminPhone));
        require(normalizedPhones.size() == 2, "Android-test fixture phone numbers must be distinct.");
        require(adminEmail.equals(adminEmail.trim().toLowerCase(Locale.ROOT)),
                "Android-test Admin email must be normalized.");
    }

    private FixtureIdentity ensurePlayer() {
        String phone = normalize(playerPhone);
        User existing = users.findByNormalizedPhone(phone).orElse(null);
        if (existing != null) {
            require(existing.isPlayerIdentity()
                            && existing.getRoles().equals(Set.of(UserRole.PLAYER))
                            && existing.getStatus() == AccountStatus.ACTIVE
                            && passwordEncoder.matches(playerPin, existing.getPasswordHash()),
                    "Existing Player identity conflicts with the configured fixture; no account was changed.");
            return new FixtureIdentity("player", existing.getId(), "ACTIVE", "reused");
        }

        authService.register(new RegisterRequest("QA Android Test Player", playerPhone, playerPin));
        User created = users.findByNormalizedPhoneAndIdentityType(phone, UserIdentityType.PLAYER)
                .orElseThrow(() -> new IllegalStateException("Player registration did not persist its account."));
        return new FixtureIdentity("player", created.getId(), "ACTIVE", "created");
    }

    private FixtureIdentity ensureAdmin() {
        String phone = normalize(adminPhone);
        User byPhone = users.findByNormalizedPhoneAndIdentityType(phone, UserIdentityType.STAFF).orElse(null);
        User byEmail = users.findByEmail(adminEmail).orElse(null);
        require(byPhone == null || byEmail == null || byPhone.getId().equals(byEmail.getId()),
                "Existing Admin phone and email identify different accounts; no account was changed.");
        User existing = byPhone != null ? byPhone : byEmail;
        if (existing != null) {
            require(existing.getNormalizedPhone().equals(phone)
                            && adminEmail.equalsIgnoreCase(existing.getEmail())
                            && existing.getIdentityType() == UserIdentityType.STAFF
                            && existing.getRoles().isEmpty()
                            && existing.getStaffRoleKeys().contains("SYSTEM_ADMIN")
                            && existing.getStatus() == AccountStatus.ACTIVE
                            && existing.getAccountActivationTokenHash() == null
                            && passwordEncoder.matches(adminPassword, existing.getPasswordHash()),
                    "Existing Admin identity conflicts with the configured fixture; no account was changed.");
            return new FixtureIdentity("admin", existing.getId(), "ACTIVE", "reused");
        }

        User created = User.create(phone, "QA Android Test Admin", passwordEncoder.encode(adminPassword),
                AccountStatus.ACTIVE, UserIdentityType.STAFF, Set.of(), Instant.now());
        staffIdentityBootstrap.assignSystemAdmin(created);
        created.setEmail(adminEmail);
        created = users.save(created);
        return new FixtureIdentity("admin", created.getId(), "ACTIVE", "created");
    }

    private String normalize(String phone) {
        return phoneNormalizer.normalize(phone);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private record FixtureIdentity(String purpose, Long userId, String status, String action) {
    }
}
