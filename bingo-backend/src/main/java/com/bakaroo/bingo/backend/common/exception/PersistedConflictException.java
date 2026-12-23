package com.bakaroo.bingo.backend.common.exception;

/** A conflict response whose associated transaction changes must commit. */
public class PersistedConflictException extends ConflictException {
    public PersistedConflictException(String code, String message) {
        super(code, message);
    }
}
