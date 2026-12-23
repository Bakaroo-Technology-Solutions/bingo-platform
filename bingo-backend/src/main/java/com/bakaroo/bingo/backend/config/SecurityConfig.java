package com.bakaroo.bingo.backend.config;

import com.bakaroo.bingo.backend.common.api.ApiErrorResponseWriter;
import com.bakaroo.bingo.backend.common.api.RequestLogSupport;
import com.bakaroo.bingo.backend.feature.auth.security.JwtAuthenticationFilter;
import com.bakaroo.bingo.backend.feature.wallet.security.PaymentGatewayAuthenticationFilter;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserDetailsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

        private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

        private final List<String> allowedOrigins;
        private final boolean performanceTestProfile;

        public SecurityConfig(
                        @Value("${app.cors.allowed-origins:${CORS_ALLOWED_ORIGINS:http://localhost:5173,http://127.0.0.1:5173,http://localhost:3001,http://127.0.0.1:3001}}") String allowedOrigins,
                        Environment environment) {
                this.allowedOrigins = parseOrigins(allowedOrigins);
                this.performanceTestProfile = environment.acceptsProfiles(Profiles.of("performance-test"));
        }

        @Bean
        public CorsConfigurationSource corsConfigurationSource() {
                CorsConfiguration configuration = new CorsConfiguration();
                configuration.setAllowedOrigins(allowedOrigins);
                configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                configuration.setAllowedHeaders(
                                List.of("Authorization", "Content-Type", "X-Correlation-Id", "Idempotency-Key",
                                                "X-Gateway-Device-Id", "X-Gateway-Key-Id", "X-Gateway-Timestamp",
                                                "X-Gateway-Nonce", "X-Gateway-Signature"));
                configuration.setExposedHeaders(List.of("X-Correlation-Id"));
                configuration.setAllowCredentials(true);

                UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                source.registerCorsConfiguration("/**", configuration);
                return source;
        }

        @Bean
        public DaoAuthenticationProvider daoAuthenticationProvider(BingoUserDetailsService userDetailsService,
                        PasswordEncoder passwordEncoder) {
                DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
                provider.setPasswordEncoder(passwordEncoder);
                return provider;
        }

        @Bean
        public SecurityFilterChain securityFilterChain(HttpSecurity http,
                        JwtAuthenticationFilter jwtAuthenticationFilter,
                        PaymentGatewayAuthenticationFilter paymentGatewayAuthenticationFilter,
                        ObjectMapper objectMapper,
                        DaoAuthenticationProvider daoAuthenticationProvider) throws Exception {
                ApiErrorResponseWriter errorWriter = new ApiErrorResponseWriter(objectMapper);

                http.csrf(csrf -> csrf.disable())
                                .cors(Customizer.withDefaults())
                                .formLogin(formLogin -> formLogin.disable())
                                .httpBasic(httpBasic -> httpBasic.disable())
                                .authenticationProvider(daoAuthenticationProvider)
                                .sessionManagement(session -> session
                                                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                                .authorizeHttpRequests(authorize -> {
                                        if (performanceTestProfile) {
                                                authorize.requestMatchers(HttpMethod.GET,
                                                                "/api/v1/admin/performance-target").permitAll();
                                        }
                                        authorize
                                                .requestMatchers(HttpMethod.GET, "/download-apk")
                                                .permitAll()
                                                .requestMatchers(HttpMethod.HEAD, "/download-apk")
                                                .permitAll()
                                                .requestMatchers("/api/v1/me", "/api/v1/me/preferences", "/api/v1/auth/me")
                                                .hasAnyRole("PLAYER", "ADMIN", "SUPPORT")
                                                .requestMatchers("/api/v1/auth/**", "/api/v1/admin/login",
                                                                "/api/v1/admin/activate",
                                                                "/api/v1/admin/activate/validate",
                                                                "/api/v1/admin/reset-password",
                                                                "/api/v1/admin/reset-password/validate",
                                                                "/v3/api-docs/**",
                                                                "/swagger-ui/**", "/swagger-ui.html",
                                                                "/actuator/health", "/ws", "/")
                                                .permitAll()
                                                .requestMatchers(HttpMethod.POST, "/api/v1/payment-gateway/enrollments")
                                                .permitAll()
                                                .requestMatchers("/api/v1/payment-gateway/devices/**")
                                                .hasRole("PAYMENT_GATEWAY")
                                                .requestMatchers("/api/v1/payment-gateway/**").denyAll()
                                                .requestMatchers("/api/v1/admin/payment-gateway/**")
                                                .hasRole("ADMIN")
                                                .requestMatchers("/actuator/**").hasRole("ADMIN")
                                                .requestMatchers("/api/v1/admin/me/password").hasAnyRole("ADMIN", "SUPPORT")
                                                .requestMatchers("/api/v1/admin/support/**")
                                                .hasAnyRole("ADMIN", "SUPPORT")
                                                .requestMatchers(HttpMethod.GET, "/api/v1/admin/prize-entitlements/report")
                                                .hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.GET, "/api/v1/admin/prize-entitlements/*")
                                                .hasAnyRole("ADMIN", "SUPPORT")
                                                .requestMatchers("/api/v1/admin/prize-entitlements/**")
                                                .hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.POST, "/api/v1/admin/win-claims/*/reject")
                                                .hasRole("ADMIN")
                                                .requestMatchers("/api/v1/admin/win-claims", "/api/v1/admin/win-claims/**")
                                                .hasAnyRole("ADMIN", "SUPPORT")
                                                .requestMatchers(
                                                                "/api/v1/admin/deposits/**",
                                                                "/api/v1/admin/players/*/wallet-adjustments/requests",
                                                                "/api/v1/admin/deposit-bank-accounts/**",
                                                                "/api/v1/admin/wallet-adjustment-requests/**")
                                                .hasAnyRole("ADMIN", "SUPPORT")
                                                .requestMatchers(
                                                                "/api/v1/admin/rooms", "/api/v1/admin/rooms/**",
                                                                "/api/v1/admin/audit-logs", "/api/v1/admin/audit-logs/**",
                                                                "/api/v1/admin/reports/audit-activity",
                                                                "/api/v1/admin/players/*/win-claims",
                                                                "/api/v1/admin/wallet/transfers/settings",
                                                                "/api/v1/admin/wallet/transfers/settings/**",
                                                                "/api/v1/admin/users", "/api/v1/admin/users/**")
                                                .hasRole("ADMIN")
                                                .requestMatchers("/api/v1/admin/wallet/signup-rewards/settings",
                                                                "/api/v1/admin/wallet/signup-rewards/settings/**")
                                                .hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.GET,
                                                                "/api/v1/admin/wallet/signup-rewards/grants")
                                                .hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.POST,
                                                                "/api/v1/admin/wallet/signup-rewards/campaigns")
                                                .hasRole("ADMIN")
                                                .requestMatchers("/api/v1/admin/**").hasAnyRole("ADMIN", "SUPPORT")
                                                .anyRequest().authenticated();
                                })
                                .exceptionHandling(exception -> {
                                        exception.authenticationEntryPoint(
                                                                (request, response, authException) -> {
                                                                        logSecurityRejection(request,
                                                                                        HttpStatus.UNAUTHORIZED.value(),
                                                                                        "authentication_required");
                                                                        errorWriter.write(
                                                                                response,
                                                                                HttpStatus.UNAUTHORIZED.value(),
                                                                                "UNAUTHORIZED",
                                                                                "Authentication is required",
                                                                                request.getRequestURI(),
                                                                                ApiErrorResponseWriter
                                                                                                .resolveCorrelationId(
                                                                                                                request));
                                                                });
                                        exception.accessDeniedHandler((request, response,
                                                                accessDeniedException) -> {
                                                                        logSecurityRejection(request,
                                                                                        HttpStatus.FORBIDDEN.value(),
                                                                                        "authorization_denied");
                                                                        errorWriter.write(
                                                                                response,
                                                                                HttpStatus.FORBIDDEN.value(),
                                                                                "FORBIDDEN",
                                                                                "You do not have permission to access this resource",
                                                                                request.getRequestURI(),
                                                                                ApiErrorResponseWriter
                                                                                                .resolveCorrelationId(
                                                                                                                request));
                                                                });
                                })
                                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                                .addFilterBefore(paymentGatewayAuthenticationFilter, JwtAuthenticationFilter.class);
                return http.build();
        }

        private static List<String> parseOrigins(String rawOrigins) {
                return Arrays.stream(rawOrigins.split(","))
                                .map(String::trim)
                                .filter(origin -> !origin.isEmpty())
                                .distinct()
                                .collect(Collectors.toList());
        }

        private static void logSecurityRejection(jakarta.servlet.http.HttpServletRequest request, int status,
                        String operation) {
                request.setAttribute(RequestLogSupport.FAILURE_LOGGED_ATTRIBUTE, true);
                RequestLogSupport.withRequestFields(log.atWarn(), request, operation, "rejected", status)
                                .log("Security request rejected");
        }

        @Bean
        public AuthenticationManager authenticationManager(DaoAuthenticationProvider daoAuthenticationProvider) {
                return new ProviderManager(daoAuthenticationProvider);
        }
}
