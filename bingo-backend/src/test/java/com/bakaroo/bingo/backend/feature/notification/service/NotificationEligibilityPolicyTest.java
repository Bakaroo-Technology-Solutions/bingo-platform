package com.bakaroo.bingo.backend.feature.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import org.junit.jupiter.api.Test;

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
}
