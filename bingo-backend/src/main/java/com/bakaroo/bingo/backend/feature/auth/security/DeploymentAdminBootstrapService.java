package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountActivationTokenGenerator;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountNotificationService;
import com.bakaroo.bingo.backend.feature.auth.service.AdminPasswordGenerator;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

/** Each missing email is created in its own transaction; existing identities are never modified. */
@Service
public class DeploymentAdminBootstrapService {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final AdminPasswordGenerator passwordGenerator;
    private final AdminAccountActivationTokenGenerator activationTokenGenerator;
    private final AdminAccountNotificationService notifications;
    private final StaffIdentityBootstrapService staffIdentityBootstrap;
    private final String activationUrl;

    public DeploymentAdminBootstrapService(UserRepository users, PasswordEncoder encoder,
            AdminPasswordGenerator passwordGenerator,
            AdminAccountActivationTokenGenerator activationTokenGenerator,
            AdminAccountNotificationService notifications,
            StaffIdentityBootstrapService staffIdentityBootstrap,
            @Value("${app.admin-account-email.activation-url:http://localhost:5173/activate-account}") String activationUrl) {
        this.users = users;
        this.encoder = encoder;
        this.passwordGenerator = passwordGenerator;
        this.activationTokenGenerator = activationTokenGenerator;
        this.notifications = notifications;
        this.staffIdentityBootstrap = staffIdentityBootstrap;
        this.activationUrl = activationUrl;
    }

    @Transactional
    public boolean bootstrap(String rawEmail) {
        String email = normalizeEmail(rawEmail);
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            return false;
        }
        String password = passwordGenerator.generate();
        String activationToken = activationTokenGenerator.generateToken();
        Instant now = Instant.now();
        User admin = User.create(null, email.substring(0, email.indexOf('@')), encoder.encode(password),
                AccountStatus.PENDING, UserIdentityType.STAFF, Set.of(), now);
        staffIdentityBootstrap.assignSystemAdmin(admin);
        admin.setEmail(email);
        admin.requireAccountActivation(activationTokenGenerator.hashToken(activationToken),
                now.plus(Duration.ofHours(24)));
        admin.setActivationEmailStatus(ActivationEmailStatus.SENDING);
        users.saveAndFlush(admin);

        String activationLink = UriComponentsBuilder.fromUriString(activationUrl)
                .fragment("token=" + activationToken)
                .build()
                .toUriString();
        try {
            notifications.sendActivationLinkSynchronously(admin, activationLink);
        } catch (RuntimeException exception) {
            throw new IllegalStateException(
                    "Deployment admin activation email delivery failed; account creation rolled back. Check email provider configuration.");
        }
        Instant sentAt = Instant.now();
        admin.setActivationEmailStatus(ActivationEmailStatus.SENT);
        admin.setActivationEmailSentAt(sentAt);
        return true;
    }

    static String normalizeEmail(String value) {
        String email = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 255 || !EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("Deployment admin bootstrap requires valid email addresses.");
        }
        return email;
    }

}
