package com.bakaroo.bingo.backend.feature.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import org.junit.jupiter.api.Test;

class NotificationTimingPolicyTest {
    @Test
    void financialAndSecurityCategoriesAreImmediateAtEveryPriority() {
        for (var category : new NotificationCategory[] {NotificationCategory.DEPOSIT, NotificationCategory.WITHDRAWAL,
                NotificationCategory.WIN_CLAIM, NotificationCategory.PRIZE, NotificationCategory.SECURITY}) {
            for (var priority : NotificationPriority.values()) {
                assertThat(NotificationTimingPolicy.timing(category, "ANY_EVENT", priority))
                        .isEqualTo(NotificationTimingPolicy.Timing.IMMEDIATE);
            }
        }
    }

    @Test
    void categoryDefaultsAndPriorityOverridesAreExplicit() {
        assertThat(NotificationTimingPolicy.timing(NotificationCategory.SUPPORT, "SUPPORT_REPLY_RECEIVED", NotificationPriority.NORMAL))
                .isEqualTo(NotificationTimingPolicy.Timing.CONFIGURABLE);
        assertThat(NotificationTimingPolicy.timing(NotificationCategory.ACCOUNT, "ACCOUNT_STATUS_CHANGED", NotificationPriority.NORMAL))
                .isEqualTo(NotificationTimingPolicy.Timing.CONFIGURABLE);
        for (var category : new NotificationCategory[] {NotificationCategory.GAME, NotificationCategory.PRIVATE_GAME,
                NotificationCategory.ANNOUNCEMENT, NotificationCategory.REWARD}) {
            assertThat(NotificationTimingPolicy.timing(category, "EVENT", NotificationPriority.NORMAL))
                    .isEqualTo(NotificationTimingPolicy.Timing.FREQUENCY_LIMITED);
            assertThat(NotificationTimingPolicy.timing(category, "EVENT", NotificationPriority.HIGH))
                    .isEqualTo(NotificationTimingPolicy.Timing.IMMEDIATE);
            assertThat(NotificationTimingPolicy.timing(category, "EVENT", NotificationPriority.CRITICAL))
                    .isEqualTo(NotificationTimingPolicy.Timing.IMMEDIATE);
        }
        assertThat(NotificationTimingPolicy.timing(NotificationCategory.ACCOUNT, "PLAYER_SECURITY_EVENT", NotificationPriority.NORMAL))
                .isEqualTo(NotificationTimingPolicy.Timing.IMMEDIATE);
    }

    @Test
    void frequencyBucketsAreCategorySpecific() {
        assertThat(NotificationTimingPolicy.frequencyBucket(NotificationCategory.GAME))
                .isNotEqualTo(NotificationTimingPolicy.frequencyBucket(NotificationCategory.ANNOUNCEMENT));
        assertThat(NotificationTimingPolicy.frequencyBucket(NotificationCategory.GAME))
                .isEqualTo("GAME");
    }
}
