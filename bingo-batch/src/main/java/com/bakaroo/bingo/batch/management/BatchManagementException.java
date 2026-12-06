package com.bakaroo.bingo.batch.management;

import org.springframework.http.HttpStatus;

public class BatchManagementException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public BatchManagementException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
