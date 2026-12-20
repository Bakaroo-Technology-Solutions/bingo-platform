package com.bakaroo.bingo.backend.feature.notification.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.notification.dto.PlayerNotificationPreferences;
import com.bakaroo.bingo.backend.feature.notification.dto.PlayerNotificationPreferences.Category;
import com.bakaroo.bingo.backend.feature.notification.dto.PlayerNotificationPreferences.CategoryPreference;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.ResultSetExtractor;

class NotificationPreferenceServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final GameReminderScheduler gameReminders = mock(GameReminderScheduler.class);
    private final NotificationPreferenceService service = new NotificationPreferenceService(jdbc, gameReminders);

    @Test
    void groupedPlayerToggleIsOnOnlyWhenEveryMappedCategoryIsEnabled() {
        org.junit.jupiter.api.Assertions.assertTrue(NotificationPreferenceService.groupedPreferenceEnabled(
                List.of(true, true, true)));
        org.junit.jupiter.api.Assertions.assertFalse(NotificationPreferenceService.groupedPreferenceEnabled(
                List.of(true, false, true)));
        org.junit.jupiter.api.Assertions.assertFalse(NotificationPreferenceService.groupedPreferenceEnabled(
                Arrays.asList(true, null, true)));
    }

    @Test
    void rejectsInvalidTimezoneBeforeWritingPlayerSettings() {
        assertThrows(BadRequestException.class, () -> service.update(42, request("Not/A_Timezone", false)));
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsDuplicateCategoriesAndUnsupportedEmailChannel() {
        var duplicate = request("Africa/Addis_Ababa", false);
        var repeated = new PlayerNotificationPreferences(duplicate.pushEnabled(), duplicate.timezone(), false,
                null, null, 0, false, false, List.of(
                    new CategoryPreference(Category.FINANCIAL, true, false),
                    new CategoryPreference(Category.FINANCIAL, false, false)));
        assertThrows(BadRequestException.class, () -> service.update(42, repeated));
        var unsupportedEmail = request("Africa/Addis_Ababa", true);
        assertThrows(BadRequestException.class, () -> service.update(42, unsupportedEmail));
        verifyNoInteractions(jdbc);
    }

    @Test
    void persistsGlobalOptInCategoryChoicesAndExplicitPublicOptIn() {
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        when(jdbc.query(anyString(), any(ResultSetExtractor.class), any(Object[].class))).thenReturn(null);
        var categories = Arrays.stream(Category.values()).map(category -> new CategoryPreference(category,
                category == Category.FINANCIAL || category == Category.PUBLIC_GAME_ANNOUNCEMENTS, false)).toList();
        var request = new PlayerNotificationPreferences(true, "Africa/Addis_Ababa", false,
                null, null, 0, true, false, categories);

        service.update(42, request);

        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("player_notification_settings"), any(Object[].class));
        verify(jdbc, atLeastOnce()).update(org.mockito.ArgumentMatchers.contains("notification_preferences"), any(Object[].class));
        org.mockito.Mockito.verify(gameReminders).setPublicOptIn(42, true);
    }

    private static PlayerNotificationPreferences request(String timezone, boolean enableEmail) {
        List<CategoryPreference> categories = Arrays.stream(Category.values())
                .map(category -> new CategoryPreference(category, category == Category.FINANCIAL, enableEmail)).toList();
        return new PlayerNotificationPreferences(true, timezone, true, java.time.LocalTime.of(22, 0),
                java.time.LocalTime.of(7, 0), 4, false, false, categories);
    }
}
