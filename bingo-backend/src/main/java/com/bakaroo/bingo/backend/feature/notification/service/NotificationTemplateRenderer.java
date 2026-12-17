package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic literal substitution only. No expression language or template engine is used. */
public final class NotificationTemplateRenderer {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z][A-Za-z0-9]{0,39})}");
    private static final Set<String> LANGUAGES = Set.of("en", "am", "ti");
    private static final Pattern SAFE_TEXT = Pattern.compile("[\\p{L}\\p{N} .,_:/+#&'()!?-]{1,180}");

    public Rendered render(String eventType, String language, String title, String body, String actionLabel,
            String pushTitle, String pushBody, Map<String, ?> variables) {
        var definition = NotificationTemplateCatalog.get(eventType);
        if (definition == null) throw invalid("Unknown notification event type");
        final String languageCode = language == null || !LANGUAGES.contains(language) ? "en" : language;
        Map<String, ?> args = variables == null ? Map.of() : variables;
        if (!definition.variables().containsAll(args.keySet())) throw invalid("Unsupported template variable for event type");
        Set<String> used = Set.copyOf(placeholders(title + " " + body + " " + nullToEmpty(actionLabel)
                + " " + pushTitle + " " + pushBody));
        if (!definition.variables().containsAll(used)) throw invalid("Template contains an unsupported variable");
        if (!args.keySet().containsAll(used)) throw invalid("A required template variable is missing");
        validateContent(title); validateContent(body); validateContent(actionLabel); validateContent(pushTitle); validateContent(pushBody);
        Map<String, String> values = new java.util.HashMap<>();
        args.forEach((key, value) -> values.put(key, safeValue(key, value, languageCode)));
        return new Rendered(substitute(title, values), substitute(body, values), optional(substitute(nullToEmpty(actionLabel), values)),
                substitute(pushTitle, values), substitute(pushBody, values));
    }

    public static String formatAmount(Object amount, String language) {
        BigDecimal value;
        try { value = amount instanceof BigDecimal d ? d : new BigDecimal(String.valueOf(amount)); }
        catch (RuntimeException ex) { throw invalid("Amount is invalid"); }
        if (value.signum() < 0 || value.precision() > 18 || value.scale() > 4) throw invalid("Amount is invalid");
        NumberFormat format = NumberFormat.getNumberInstance(locale(language));
        format.setMinimumFractionDigits(Math.min(value.stripTrailingZeros().scale(), 2));
        format.setMaximumFractionDigits(2);
        return format.format(value);
    }

    private static String safeValue(String key, Object value, String language) {
        if (value == null) throw invalid("Template variable is missing");
        if (key.equals("amount") || key.equals("rewardAmount")) return formatAmount(value, language);
        if (key.equals("minutesRemaining")) {
            try { int n = Integer.parseInt(String.valueOf(value)); if (n < 0 || n > 10080) throw new NumberFormatException(); return Integer.toString(n); }
            catch (NumberFormatException ex) { throw invalid("Time value is invalid"); }
        }
        if (key.equals("scheduledStartTime")) {
            try { return DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm 'UTC'", locale(language)).withZone(ZoneOffset.UTC).format(Instant.parse(String.valueOf(value))); }
            catch (RuntimeException ex) { throw invalid("Scheduled time must be an ISO-8601 instant"); }
        }
        String text = String.valueOf(value).trim();
        if (key.equals("rejectionReason")) return localizedReason(text, language);
        if (key.equals("currency") && !text.matches("[A-Z]{3}")) throw invalid("Currency is invalid");
        if (key.equals("safeTransactionReference") && !text.matches("[A-Za-z0-9_-]{1,32}")) throw invalid("Transaction reference is invalid");
        if (!SAFE_TEXT.matcher(text).matches() || text.toLowerCase(Locale.ROOT).matches(".*(password|token|pin|account|secret).*")) throw invalid("Template variable contains unsafe content");
        return text;
    }

    private static String localizedReason(String value, String language) {
        return switch (value) {
            case "INVALID_DETAILS" -> switch (language) { case "am" -> "የተሳሳተ መረጃ"; case "ti" -> "ጌጋ ሓበሬታ"; default -> "Some details could not be verified"; };
            case "DUPLICATE_REQUEST" -> switch (language) { case "am" -> "ተመሳሳይ ጥያቄ አስቀድሞ ቀርቧል"; case "ti" -> "ተመሳሳሊ ሕቶ ቀደም ኢሉ ቀሪቡ"; default -> "This request was already submitted"; };
            case "NOT_ELIGIBLE" -> switch (language) { case "am" -> "ለዚህ ጥያቄ ብቁ አይደሉም"; case "ti" -> "ንዚ ሕቶ ብቑዕ ኣይኮንካን"; default -> "This request did not meet the requirements"; };
            case "PAYMENT_NOT_SETTLED" -> switch (language) { case "am" -> "ክፍያው ገና አልተጠናቀቀም"; case "ti" -> "እቲ ክፍሊት ገና ኣይተዛዘመን"; default -> "The payment has not settled"; };
            case "REQUESTED_CANCELLATION" -> switch (language) { case "am" -> "ጥያቄው በተጫዋቹ ተሰርዟል"; case "ti" -> "እቲ ሕቶ ብተጻዋታይ ተሰሪዙ"; default -> "The request was cancelled by the player"; };
            case "INFORMATION_REQUIRED" -> switch (language) { case "am" -> "ተጨማሪ መረጃ ያስፈልጋል"; case "ti" -> "ተወሳኺ ሓበሬታ የድሊ"; default -> "More information is required"; };
            case "IDENTITY_MISMATCH" -> switch (language) { case "am" -> "የመረጃዎ ማረጋገጫ አልተሳካም"; case "ti" -> "ምርግጋጽ መንነት ኣይተሳኸዐን"; default -> "We could not verify the submitted details"; };
            case "AGE_NOT_VERIFIED" -> switch (language) { case "am" -> "የዕድሜ ማረጋገጫ አልተሳካም"; case "ti" -> "ዕድመ ኣይተረጋገጸን"; default -> "We could not verify the age requirement"; };
            default -> throw invalid("Rejection reason is not an approved public reason code");
        };
    }

    private static java.util.List<String> placeholders(String text) {
        java.util.ArrayList<String> found = new java.util.ArrayList<>(); Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) found.add(matcher.group(1));
        String residue = PLACEHOLDER.matcher(text).replaceAll("");
        if (residue.contains("{") || residue.contains("}")) throw invalid("Template placeholder syntax is invalid");
        return found;
    }
    private static String substitute(String text, Map<String, String> values) {
        Matcher matcher = PLACEHOLDER.matcher(text); StringBuffer output = new StringBuffer();
        while (matcher.find()) matcher.appendReplacement(output, Matcher.quoteReplacement(values.get(matcher.group(1))));
        matcher.appendTail(output); return output.toString();
    }
    private static void validateContent(String value) {
        if (value == null) return;
        String lower = value.toLowerCase(Locale.ROOT);
        if (value.length() > 2000 || lower.matches("(?s).*(password|authentication token|full bank|internal review|\\{\\{.*|\\$\\{).*"))
            throw invalid("Template content contains unsafe or executable content");
    }
    private static Locale locale(String lang) { return Locale.forLanguageTag(LANGUAGES.contains(lang) ? lang : "en"); }
    private static String nullToEmpty(String value) { return value == null ? "" : value; }
    private static String optional(String value) { return value.isBlank() ? null : value; }
    private static BadRequestException invalid(String message) { return new BadRequestException("INVALID_NOTIFICATION_TEMPLATE", message); }
    public record Rendered(String title, String body, String actionLabel, String pushTitle, String pushBody) { }
}
