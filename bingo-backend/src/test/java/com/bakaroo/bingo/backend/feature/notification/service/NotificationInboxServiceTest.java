package com.bakaroo.bingo.backend.feature.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.entity.PlayerNotification;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationInboxRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NotificationInboxServiceTest {
    private NotificationInboxRepository repository;
    private NotificationInboxService service;

    @BeforeEach
    void setUp() {
        repository = mock(NotificationInboxRepository.class);
        service = new NotificationInboxService(repository);
    }

    @Test
    void localizesTigrinyaAndUsesEnglishFallback() {
        var notification = notification("", null, "ሰላም", "English body", null, "ትግርኛ");
        when(repository.find(org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(14L),
                org.mockito.ArgumentMatchers.any())).thenReturn(notification);

        var localized = service.get(9L, 14L, "ti-ET, en;q=0.8");

        assertThat(localized.title()).isEqualTo("ሰላም");
        assertThat(localized.body()).isEqualTo("ትግርኛ");
        verify(repository).syncPublishedAnnouncements(9L);
    }

    @Test
    void missingOwnershipIsReturnedAsNotFound() {
        when(repository.find(org.mockito.ArgumentMatchers.eq(22L), org.mockito.ArgumentMatchers.eq(14L),
                org.mockito.ArgumentMatchers.any())).thenReturn(null);

        assertThrows(NotFoundException.class, () -> service.get(22L, 14L, "en"));
    }

    @Test
    void rejectsInvalidDateRangeBeforeQuery() {
        Instant start = Instant.parse("2026-01-02T00:00:00Z");
        assertThrows(BadRequestException.class,
                () -> service.list(9L, 0, 20, null, null, start, start, "en"));
    }

    @Test
    void appliesStablePaginationAndCategoryFilter() {
        when(repository.count(org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(NotificationCategory.GAME),
                org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.any())).thenReturn(1L);
        when(repository.list(org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(NotificationCategory.GAME),
                org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(100), org.mockito.ArgumentMatchers.eq(0L)))
                .thenReturn(List.of(notification("Title", null, null, "Body", null, null)));

        var page = service.list(9L, -1, 1000, NotificationCategory.GAME, false, null, null, "en");

        assertThat(page.size()).isEqualTo(100);
        assertThat(page.content()).hasSize(1);
        assertThat(page.content().getFirst().title()).isEqualTo("Title");
    }

    private static PlayerNotification notification(String titleEn, String titleAm, String titleTi,
            String bodyEn, String bodyAm, String bodyTi) {
        return new PlayerNotification(14L, NotificationCategory.GAME, NotificationPriority.NORMAL,
                titleEn, titleAm, titleTi, bodyEn, bodyAm, bodyTi, null, null, null,
                "/games", Instant.EPOCH, null, null,null);
    }
}
