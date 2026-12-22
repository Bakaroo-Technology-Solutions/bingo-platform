package com.bakaroo.bingo.backend.feature.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

class NotificationEligibilityPolicyTest {
    @Test
    void everyAdminEventAndPlayerSettingCombinationIsEnforcedPerChannel() {
        for (NotificationChannel channel : NotificationChannel.values()) {
            for (boolean eventDefault : new boolean[] {false, true})
                for (boolean adminRule : new boolean[] {false, true})
                    for (boolean playerPreference : new boolean[] {false, true})
                        for (boolean globalPush : new boolean[] {false, true})
                        for (boolean externalEnabled : new boolean[] {false, true}) {
                            boolean expected = eventDefault && adminRule && playerPreference
                                    && (channel != NotificationChannel.PUSH || globalPush)
                                    && (channel == NotificationChannel.IN_APP || externalEnabled);
                            assertThat(NotificationEligibilityPolicy.allows(channel, eventDefault, adminRule,
                                    playerPreference, globalPush, externalEnabled))
                                    .as("channel=%s eventDefault=%s adminRule=%s playerPreference=%s globalPush=%s externalEnabled=%s",
                                            channel, eventDefault, adminRule, playerPreference, globalPush, externalEnabled)
                                    .isEqualTo(expected);
                        }
        }
    }

    @Test
    void durableFinancialTicketClaimPrizeAndSecurityHistoryCannotBeFiltered() {
        for (NotificationCategory category : new NotificationCategory[] {NotificationCategory.DEPOSIT,
                NotificationCategory.WITHDRAWAL, NotificationCategory.WIN_CLAIM, NotificationCategory.PRIZE,
                NotificationCategory.WALLET, NotificationCategory.TICKET, NotificationCategory.ACCOUNT,
                NotificationCategory.SECURITY}) {
            assertThat(NotificationEligibilityPolicy.mandatoryHistory(category)).isTrue();
        }
        for (NotificationCategory category : new NotificationCategory[] {NotificationCategory.GAME,
                NotificationCategory.PRIVATE_GAME, NotificationCategory.REWARD, NotificationCategory.SUPPORT,
                NotificationCategory.ANNOUNCEMENT, NotificationCategory.SYSTEM}) {
            assertThat(NotificationEligibilityPolicy.mandatoryHistory(category)).isFalse();
        }
    }

    @Test
    void publicGameDiscoveryUsesItsExplicitOptInOnlyForPush() {
        for (String event : new String[] {"NEXT_GAME_AVAILABLE", "GAME_AVAILABLE", "GAME_REGISTRATION_OPENED"}) {
            assertThat(NotificationEligibilityPolicy.usesPublicGameOptIn(event, NotificationChannel.PUSH)).isTrue();
            assertThat(NotificationEligibilityPolicy.usesPublicGameOptIn(event, NotificationChannel.IN_APP)).isFalse();
            assertThat(NotificationEligibilityPolicy.usesPublicGameOptIn(event, NotificationChannel.EMAIL)).isFalse();
        }
    }

    @Test
    void registeredRemindersAndEssentialGameUpdatesDoNotUsePublicDiscoveryOptIn() {
        for (String event : new String[] {"GAME_UPCOMING_REMINDER", "GAME_SESSION_CANCELLED_REFUND",
                "GAME_CANCELLED", "PRIVATE_GAME_INVITATION", "GAME_SESSION_SCHEDULE_CHANGED"}) {
            assertThat(NotificationEligibilityPolicy.usesPublicGameOptIn(event, NotificationChannel.PUSH)).isFalse();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void publicGamePushRechecksDedicatedOptInAndDoesNotUseReminderCategoryPreference() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(contains("notification_event_channel_defaults"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.query(contains("notification_rules"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.query(contains("player_game_reminder_preferences"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.query(contains("player_notification_settings"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);

        assertThat(new NotificationEligibilityPolicy(jdbc).external(71L, NotificationCategory.GAME,
                "GAME_AVAILABLE", NotificationChannel.PUSH, true)).isTrue();

        verify(jdbc).query(contains("player_game_reminder_preferences"), any(ResultSetExtractor.class), any(Object[].class));
        verify(jdbc, never()).query(contains("notification_preferences"), any(ResultSetExtractor.class), any(Object[].class));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void optedOutPublicPlayerFailsFinalEligibilityEvenWhenOtherPushControlsAreEnabled() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(contains("notification_event_channel_defaults"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.query(contains("notification_rules"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.query(contains("player_game_reminder_preferences"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(false);
        when(jdbc.query(contains("player_notification_settings"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);

        assertThat(new NotificationEligibilityPolicy(jdbc).external(71L, NotificationCategory.GAME,
                "GAME_REGISTRATION_OPENED", NotificationChannel.PUSH, true)).isFalse();
    }
}
