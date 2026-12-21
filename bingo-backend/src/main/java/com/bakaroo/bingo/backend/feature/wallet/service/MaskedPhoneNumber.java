package com.bakaroo.bingo.backend.feature.wallet.service;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record MaskedPhoneNumber(String visiblePrefix, String maskedPortion, String visibleSuffix) {
    private static final Pattern STRUCTURE = Pattern.compile("^([0-9]{2,6})([*xX•]{1,12})([0-9]{2,6})$");

    public String canonical() {
        return visiblePrefix + maskedPortion + visibleSuffix;
    }

    public boolean isConsistentWith(String normalizedPhoneNumber) {
        return normalizedPhoneNumber != null
                && normalizedPhoneNumber.startsWith(visiblePrefix)
                && normalizedPhoneNumber.endsWith(visibleSuffix)
                && normalizedPhoneNumber.length() >= visiblePrefix.length()
                        + maskedPortion.length() + visibleSuffix.length();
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
            int digit = Character.digit(codePoint, 10);
            if (digit >= 0) {
                compact.append((char) ('0' + digit));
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
        return Optional.of(new MaskedPhoneNumber(match.group(1), match.group(2), match.group(3)));
    }

    public static PayerPhoneValidationResult validate(String maskedValue, String normalizedFullNumber) {
        if (maskedValue == null || maskedValue.isBlank()) {
            return PayerPhoneValidationResult.NUMBER_UNAVAILABLE;
        }
        MaskedPhoneNumber masked = parse(maskedValue).orElse(null);
        if (masked == null) {
            return PayerPhoneValidationResult.INVALID_MASKED_NUMBER;
        }
        if (normalizedFullNumber == null || normalizedFullNumber.isBlank()) {
            return PayerPhoneValidationResult.NUMBER_UNAVAILABLE;
        }
        return masked.isConsistentWith(normalizedFullNumber)
                ? PayerPhoneValidationResult.MASKED_NUMBER_CONSISTENT
                : PayerPhoneValidationResult.NUMBER_MISMATCH;
    }
}
