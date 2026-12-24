package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;

import com.bakaroo.bingo.backend.config.JwtProperties;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class JwtServiceConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JwtConfiguration.class)
            .withPropertyValues("app.security.jwt.access-token-ttl-seconds=3600");

    @Test
    void applicationCannotStartWithoutSigningSecret() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void applicationCannotStartWithBlankOrWeakSigningSecret() {
        contextRunner.withPropertyValues("app.security.jwt.secret= ")
                .run(context -> assertThat(context).hasFailed());

        contextRunner.withPropertyValues("app.security.jwt.secret=too-short")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure().getMessage()).doesNotContain("too-short");
                });
    }

    @Test
    void strongSecretStartsAndUsesHs256() {
        contextRunner.withPropertyValues("app.security.jwt.secret=01234567890123456789012345678901")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    JwtService jwtService = context.getBean(JwtService.class);
                    User user = User.create(
                            "251911000001",
                            "Test user",
                            "hash",
                            AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                            Set.of(UserRole.PLAYER),
                            Instant.now());
                    String token = jwtService.generateToken(user);
                    String header = new String(
                            Base64.getUrlDecoder().decode(token.split("\\.")[0]),
                            StandardCharsets.UTF_8);
                    assertThat(header).contains("\"alg\":\"HS256\"");

                    String playerToken = jwtService.generateToken(user, "player-session");
                    assertThat(jwtService.getPlayerExpirationSeconds()).isEqualTo(259200);
                    assertThat(jwtService.extractExpiration(playerToken))
                            .isBetween(Instant.now().plusSeconds(259199), Instant.now().plusSeconds(259201));
                    assertThat(jwtService.extractExpiration(token))
                            .isBetween(Instant.now().plusSeconds(3599), Instant.now().plusSeconds(3601));
                });
    }

    @Test
    void tokenVersionRevokesPreviouslyIssuedTokens() {
        contextRunner.withPropertyValues("app.security.jwt.secret=01234567890123456789012345678901")
                .run(context -> {
                    JwtService jwtService = context.getBean(JwtService.class);
                    User user = User.create("251911000001", "Test user", "hash", AccountStatus.ACTIVE,                    UserIdentityType.STAFF,
                    Set.of(), Instant.now());
                    ReflectionTestUtils.setField(user, "id", 41L);

                    String token = jwtService.generateToken(user);
                    assertThat(jwtService.isTokenValidForUser(token, 41L, user.getSecurityTokenVersion())).isTrue();

                    user.revokeSecurityTokens();

                    assertThat(jwtService.isTokenValidForUser(token, 41L, user.getSecurityTokenVersion())).isFalse();
                });
    }

    @Test
    void userTokensRemainValidUntilTheirTokenVersionIsRevoked() {
        contextRunner.withPropertyValues("app.security.jwt.secret=01234567890123456789012345678901")
                .run(context -> {
                    JwtService jwtService = context.getBean(JwtService.class);
                    User user = User.create("251911000002", "Test user", "hash", AccountStatus.ACTIVE,                    UserIdentityType.STAFF,
                    Set.of(), Instant.now());
                    ReflectionTestUtils.setField(user, "id", 42L);

                    String token = jwtService.generateToken(user);
                    assertThat(jwtService.isTokenValidForUser(token, 42L, user.getSecurityTokenVersion())).isTrue();

                    user.revokeSecurityTokens();

                    assertThat(jwtService.isTokenValidForUser(token, 42L, user.getSecurityTokenVersion())).isFalse();
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(JwtProperties.class)
    static class JwtConfiguration {

        @Bean
        JwtService jwtService(JwtProperties properties) {
            return new JwtService(properties);
        }
    }
}
