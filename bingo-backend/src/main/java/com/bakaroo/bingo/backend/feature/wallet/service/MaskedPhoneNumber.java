package com.bakaroo.bingo.backend.feature.wallet.service;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record MaskedPhoneNumber(String visiblePrefix, String maskedPortion, String visibleSuffix) {
    private static final Pattern STRUCTURE = Pattern.compile("^(251[79][0-9]{0,4})([*xX•]{1,8})([0-9]{2,6})$");

    public String canonical() {
        return visiblePrefix + maskedPortion + visibleSuffix;
    }

    public boolean isConsistentWith(String normalizedPhoneNumber) {
        return normalizedPhoneNumber != null
                && normalizedPhoneNumber.startsWith(visiblePrefix)
                && normalizedPhoneNumber.endsWith(visibleSuffix)
                && normalizedPhoneNumber.length() == 12;
    }

    public static boolean containsMaskMarker(String value) {
        return value != null && value.chars().anyMatch(character ->
                character == '*' || character == 'x' || character == 'X' || character == '•');
    }

    public static Optional<MaskedPhoneNumber> parse(String value) {
        if (value == null || value.length() > 40) {
            return Optional.empty();
        }
        StringBuilder compact = new StringBuilder(value.length());
        for (int offset = 0; offset < value.length();) {
            int codePoint = value.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint >= '0' && codePoint <= '9') {
                compact.append((char) codePoint);
            } else if (codePoint == '*' || codePoint == 'x' || codePoint == 'X' || codePoint == '•') {
                compact.appendCodePoint(codePoint);
            } else if (codePoint == '+' || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                    || codePoint == '-' || codePoint == '(' || codePoint == ')' || codePoint == '.') {
                continue;
            } else {
                return Optional.empty();
            }
        }
        Matcher match = STRUCTURE.matcher(compact);
        if (!match.matches()) {
            return Optional.empty();
        }
        if (match.group(1).length() + match.group(3).length() >= 12) return Optional.empty();
        return Optional.of(new MaskedPhoneNumber(match.group(1), match.group(2), match.group(3)));
    }

    public static PayerPhoneValidationResult validate(String maskedValue, String normalizedFullNumber) {
        if (maskedValue == null || maskedValue.isBlank()) {
            return PayerPhoneValidationResult.NUMBER_UNAVAILABLE;
        }
        if (normalizedFullNumber == null || normalizedFullNumber.isBlank()) {
            return PayerPhoneValidationResult.NUMBER_UNAVAILABLE;
        }
        String expected = normalizeFullNumber(normalizedFullNumber);
        if (expected == null) {
            return PayerPhoneValidationResult.NUMBER_MISMATCH;
        }
        if (!containsMaskMarker(maskedValue)) {
            String supplied = normalizeFullNumber(maskedValue);
            return supplied != null && supplied.equals(expected)
                    ? PayerPhoneValidationResult.FULL_NUMBER_MATCH
                    : PayerPhoneValidationResult.NUMBER_MISMATCH;
        }
        MaskedPhoneNumber masked = parse(maskedValue).orElse(null);
        if (masked == null) {
            return PayerPhoneValidationResult.INVALID_MASKED_NUMBER;
        }
        return masked.isConsistentWith(expected)
                ? PayerPhoneValidationResult.MASKED_NUMBER_CONSISTENT
                : PayerPhoneValidationResult.NUMBER_MISMATCH;
    }

    private static String normalizeFullNumber(String raw) {
        String value = raw.trim().replaceAll("[\\s\\-().]", "");
        if (value.startsWith("+")) value = value.substring(1);
        if (value.matches("0[79][0-9]{8}")) value = "251" + value.substring(1);
        else if (value.matches("[79][0-9]{8}")) value = "251" + value;
        else if (value.matches("00251[79][0-9]{8}")) value = value.substring(2);
        return value.matches("251[79][0-9]{8}") ? value : null;
    }
}
