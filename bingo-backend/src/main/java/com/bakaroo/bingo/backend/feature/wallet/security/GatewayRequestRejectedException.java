package com.bakaroo.bingo.backend.feature.wallet.security;

import org.springframework.http.HttpStatus;

public class GatewayRequestRejectedException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public GatewayRequestRejectedException(HttpStatus status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
