package com.bakaroo.bingo.backend.feature.wallet.security;

import com.bakaroo.bingo.backend.common.api.ApiErrorResponseWriter;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayRequestAuthenticationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class PaymentGatewayAuthenticationFilter extends OncePerRequestFilter {
    public static final String DEVICE_HEADER = "X-Gateway-Device-Id";
    public static final String KEY_ID_HEADER = "X-Gateway-Key-Id";
    public static final String TIMESTAMP_HEADER = "X-Gateway-Timestamp";
    public static final String NONCE_HEADER = "X-Gateway-Nonce";
    public static final String SIGNATURE_HEADER = "X-Gateway-Signature";
    private static final long MAX_BODY_BYTES = 64 * 1024;
    private static final String ENROLLMENT_PATH = "/api/v1/payment-gateway/enrollments";
    private static final Pattern DEVICE_PATH = Pattern.compile(
            "^/api/v1/payment-gateway/devices/([A-Za-z0-9._-]{3,80})/(?:events|events:batch|heartbeat|credential:rotate)$");

    private final PaymentGatewayRequestAuthenticationService authenticationService;
    private final ApiErrorResponseWriter errorWriter;

    public PaymentGatewayAuthenticationFilter(
            PaymentGatewayRequestAuthenticationService authenticationService,
            ObjectMapper objectMapper) {
        this.authenticationService = authenticationService;
        this.errorWriter = new ApiErrorResponseWriter(objectMapper);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !ENROLLMENT_PATH.equals(path) && !path.startsWith("/api/v1/payment-gateway/devices/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (ENROLLMENT_PATH.equals(request.getRequestURI())) {
            filterEnrollmentRequest(request, response, filterChain);
            return;
        }
        Matcher path = DEVICE_PATH.matcher(request.getRequestURI());
        if (!"POST".equals(request.getMethod()) || !path.matches()
                || request.getQueryString() != null
                || StringUtils.hasText(request.getHeader(HttpHeaders.AUTHORIZATION))) {
            reject(response, HttpStatus.UNAUTHORIZED, "GATEWAY_AUTHENTICATION_FAILED", request);
            return;
        }

        String contentType = request.getContentType();
        if (contentType == null || !contentType.toLowerCase(java.util.Locale.ROOT).startsWith("application/json")) {
            reject(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "GATEWAY_JSON_REQUIRED", request);
            return;
        }
        byte[] body = readBody(request, response);
        if (body == null) return;

        String deviceId = request.getHeader(DEVICE_HEADER);
        String keyId = request.getHeader(KEY_ID_HEADER);
        String timestamp = request.getHeader(TIMESTAMP_HEADER);
        String nonce = request.getHeader(NONCE_HEADER);
        String signature = request.getHeader(SIGNATURE_HEADER);
        if (!path.group(1).equals(deviceId)) {
            reject(response, HttpStatus.UNAUTHORIZED, "GATEWAY_AUTHENTICATION_FAILED", request);
            return;
        }

        byte[] canonical = PaymentGatewayRequestAuthenticationService.canonicalRequest(
                request.getMethod(), request.getRequestURI(), timestamp, nonce, keyId, body);
        try {
            GatewayDevicePrincipal principal = authenticationService.authenticate(
                    deviceId, keyId, timestamp, nonce, signature, canonical);
            var authentication = UsernamePasswordAuthenticationToken.authenticated(
                    principal, null, List.of(new SimpleGrantedAuthority("ROLE_PAYMENT_GATEWAY")));
            SecurityContextHolder.clearContext();
            SecurityContextHolder.getContext().setAuthentication(authentication);
            filterChain.doFilter(new CachedBodyRequest(request, body), response);
        } catch (GatewayRequestRejectedException rejected) {
            SecurityContextHolder.clearContext();
            reject(response, rejected.getStatus(), rejected.getCode(), request);
        }
    }

    private void filterEnrollmentRequest(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws IOException, ServletException {
        if (!"POST".equals(request.getMethod()) || request.getQueryString() != null) {
            reject(response, HttpStatus.METHOD_NOT_ALLOWED, "GATEWAY_ENROLLMENT_METHOD_INVALID", request);
            return;
        }
        String contentType = request.getContentType();
        if (contentType == null
                || !contentType.toLowerCase(java.util.Locale.ROOT).startsWith("application/json")) {
            reject(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "GATEWAY_JSON_REQUIRED", request);
            return;
        }
        if (!authenticationService.allowEnrollmentAttempt(request.getRemoteAddr())) {
            reject(response, HttpStatus.TOO_MANY_REQUESTS, "GATEWAY_ENROLLMENT_RATE_LIMITED", request);
            return;
        }
        byte[] body = readBody(request, response);
        if (body != null) {
            filterChain.doFilter(new CachedBodyRequest(request, body), response);
        }
    }

    private byte[] readBody(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            reject(response, HttpStatus.PAYLOAD_TOO_LARGE, "GATEWAY_REQUEST_TOO_LARGE", request);
            return null;
        }
        byte[] body = request.getInputStream().readNBytes((int) MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            reject(response, HttpStatus.PAYLOAD_TOO_LARGE, "GATEWAY_REQUEST_TOO_LARGE", request);
            return null;
        }
        return body;
    }

    private void reject(HttpServletResponse response, HttpStatus status, String code,
            HttpServletRequest request) throws IOException {
        SecurityContextHolder.clearContext();
        errorWriter.write(response, status.value(), code, "Gateway request was rejected",
                request.getRequestURI(), ApiErrorResponseWriter.resolveCorrelationId(request));
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return input.read();
                }

                @Override
                public boolean isFinished() {
                    return input.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("Asynchronous gateway request reads are unsupported");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
