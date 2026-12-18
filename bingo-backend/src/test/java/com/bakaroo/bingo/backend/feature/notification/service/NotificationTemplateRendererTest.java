package com.bakaroo.bingo.backend.feature.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationTemplateRendererTest {
    private final NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();

    @Test
    void rendersUnicodeAndLocalizedRejectionReasonsForAllSupportedLanguages() {
        for (String language : new String[] {"en", "am", "ti"}) {
            var rendered = renderer.render("DEPOSIT_REJECTED", language, "Deposit update", "Reason: {rejectionReason}",
                    "View", "Sunset Bingo", "Your deposit status has been updated.",
                    Map.of("rejectionReason", "INVALID_DETAILS"));
            assertThat(rendered.body()).contains(language.equals("en") ? "Some details" : language.equals("am") ? "የተሳሳተ" : "ጌጋ");
            assertThat(rendered.pushBody()).isEqualTo("Your deposit status has been updated.");
        }
    }

    @Test
    void formatsAmountsUsingThePlayerLocaleAndCurrencyCodeConvention() {
        var rendered = renderer.render("DEPOSIT_APPROVED", "en", "Approved", "Your deposit of {amount} {currency} was approved.",
                null, "Sunset Bingo", "Your deposit status has been updated.", Map.of("amount", "500", "currency", "ETB"));
        assertThat(rendered.body()).isEqualTo("Your deposit of 500 ETB was approved.");
    }

    @Test
    void rejectsMissingUnsupportedAndUnsafeVariables() {
        assertThrows(BadRequestException.class, () -> renderer.render("DEPOSIT_APPROVED", "en", "Title", "{amount}",
                null, "Safe", "Safe", Map.of("currency", "ETB")));
        assertThrows(BadRequestException.class, () -> renderer.render("DEPOSIT_APPROVED", "en", "Title", "{amount}",
                null, "Safe", "Safe", Map.of("amount", 5, "password", "secret")));
        assertThrows(BadRequestException.class, () -> renderer.render("DEPOSIT_APPROVED", "en", "Your password", "Safe",
                null, "Safe", "Safe", Map.of()));
        assertThrows(BadRequestException.class, () -> renderer.render("DEPOSIT_REJECTED", "ti", "Title", "{rejectionReason}",
                null, "Safe", "Safe", Map.of("rejectionReason", "internal-review-note")));
    }

    @Test
    void rejectsExpressionSyntaxAndInvalidTimeValues() {
        assertThrows(BadRequestException.class, () -> renderer.render("ACCOUNT_STATUS_CHANGED", "en", "${T(java.lang.Runtime)}", "Safe",
                null, "Safe", "Safe", Map.of()));
        assertThrows(BadRequestException.class, () -> renderer.render("GAME_UPCOMING_REMINDER", "am", "Title", "At {scheduledStartTime}",
                null, "Safe", "Safe", Map.of("scheduledStartTime", "not-a-date")));
    }

    @Test
    void rendersGameAndTicketNotificationVariablesInEverySupportedLanguage() {
        for (String language : new String[] {"en", "am", "ti"}) {
            var claim = renderer.render("WIN_CLAIM_APPROVED", language,
                    "Claim approved", "Your claim for {gameName} was approved and {amount} {currency} credited.",
                    "View", "Sunset Bingo", "Your claim and prize were updated.",
                    Map.of("gameName", "Evening Game", "amount", "25.00", "currency", "ETB",
                            "claimReference", "claim-123"));
            assertThat(claim.body()).contains("25").contains("ETB");
            var ticket = renderer.render("WINNING_TICKET_IDENTIFIED", language,
                    "Winner", "Ticket {ticketCode} was identified for {gameName}.",
                    "View", "Sunset Bingo", "A potential winning ticket was identified.",
                    Map.of("ticketCode", "SB123456", "gameName", "Evening Game"));
            assertThat(ticket.body()).contains("SB123456");
        }
    }

    @Test
    void rendersWalletAndPromotionalRewardEventsInAllSupportedLanguages() {
        for (String language : new String[] {"en", "am", "ti"}) {
            var sent = renderer.render("WALLET_TRANSFER_SENT", language, "Transfer", "Sent {amount} {currency}.",
                    "View", "Sunset Bingo", "A wallet transfer was completed.",
                    Map.of("amount", "25.00", "currency", "ETB", "safeTransactionReference", "123"));
            assertThat(sent.body()).contains("25").contains("ETB");
            var received = renderer.render("WALLET_TRANSFER_RECEIVED", language, "Transfer", "Received {amount} {currency}.",
                    "View", "Sunset Bingo", "A wallet transfer was received.",
                    Map.of("amount", "25.00", "currency", "ETB", "safeTransactionReference", "123"));
            assertThat(received.body()).contains("25").contains("ETB");
            var reward = renderer.render("PROMOTIONAL_REWARD_CREDITED", language, "Reward", "{rewardName}: {rewardAmount} {currency} added to your promotional balance.",
                    "View", "Sunset Bingo", "A promotional reward was added to your account.",
                    Map.of("rewardName", "Campaign reward", "rewardAmount", "15", "currency", "ETB"));
            assertThat(reward.body()).contains("Campaign reward").contains("ETB");
        }
    }

    @Test
    void walletRewardEventAllowlistRejectsUnsupportedVariablesAndUnknownEvents() {
        assertThrows(BadRequestException.class, () -> renderer.render("WALLET_ADJUSTMENT_CREDITED", "en",
                "Wallet", "Credited {amount} {currency}.", null, "Sunset Bingo", "Wallet updated.",
                Map.of("amount", "15", "currency", "ETB", "reviewNote", "private note")));
        assertThrows(BadRequestException.class, () -> renderer.render("WALLET_TRANSFER_FAILED", "en",
                "Transfer", "Failed", null, "Sunset Bingo", "Transfer update.", Map.of()));
    }

    @Test
    void rendersAccountSecurityPrivateGameAndSupportTemplatesInEveryLanguage() {
        for (String language : new String[] {"en", "am", "ti"}) {
            var invite = renderer.render("PRIVATE_GAME_INVITATION_RECEIVED", language,
                    "Private game invitation", "Join {gameName} in {roomName} at {scheduledStartTime}.",
                    "View", "Sunset Bingo", "You received a private game invitation.",
                    Map.of("gameName", "Evening Game", "roomName", "Friends", "scheduledStartTime", "2026-12-18T00:00:00Z"));
            assertThat(invite.body()).contains("Evening Game", "Friends");
            assertThat(invite.pushBody()).contains("invitation");

            var verification = renderer.render("ACCOUNT_VERIFICATION_REJECTED", language,
                    "Verification update", "{rejectionReason}.", "View", "Sunset Bingo",
                    "Your verification status changed.", Map.of("rejectionReason", "IDENTITY_MISMATCH"));
            assertThat(verification.body()).isNotBlank();

            var support = renderer.render("SUPPORT_TICKET_REPLIED", language,
                    "Support replied", "Reply to {supportTicketNumber}.", "View", "Sunset Bingo",
                    "Support replied to your request.", Map.of("supportTicketNumber", "SB-123"));
            assertThat(support.body()).contains("SB-123");
        }
    }

    @Test
    void confidentialNotificationEventsDoNotAllowCredentialsOrDeviceIdentifiers() {
        assertThrows(BadRequestException.class, () -> renderer.render("PIN_CHANGED", "en", "Security", "Changed",
                null, "Sunset Bingo", "Safe", Map.of("pin", "123456")));
        assertThrows(BadRequestException.class, () -> renderer.render("PLAYER_SESSION_REPLACED", "en", "Security", "Changed",
                null, "Sunset Bingo", "Safe", Map.of("deviceId", "device-123")));
        assertThrows(BadRequestException.class, () -> renderer.render("SUPPORT_TICKET_REPLIED", "en", "Support", "{supportTicketNumber}",
                null, "Sunset Bingo", "Safe", Map.of("supportTicketNumber", "SB-123", "internalNote", "private")));
    }
}
