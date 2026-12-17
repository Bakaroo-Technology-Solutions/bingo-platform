package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationReadAllResponse;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationResponse;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationUnreadCountResponse;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.PlayerNotification;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationInboxRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationInboxService {
    private static final int MAX_PAGE_SIZE = 100;
    private final NotificationInboxRepository inbox;
    private final ApplicationEventPublisher applicationEvents;

    public NotificationInboxService(NotificationInboxRepository inbox) {
        this(inbox, null);
    }

    @Autowired
    public NotificationInboxService(NotificationInboxRepository inbox, ApplicationEventPublisher applicationEvents) {
        this.inbox = inbox;
        this.applicationEvents = applicationEvents;
    }

    @Transactional
    public PageResponse<NotificationResponse> list(long userId, int page, int size, NotificationCategory category,
            Boolean read, Instant from, Instant to, String acceptLanguage) {
        validateRange(from, to);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        Instant now = Instant.now();
        inbox.syncPublishedAnnouncements(userId);
        long total = inbox.count(userId, category, read, from, to, now);
        List<NotificationResponse> result = inbox.list(userId, category, read, from, to, now, safeSize,
                        (long) safePage * safeSize).stream()
                .map(item -> localize(item, acceptLanguage)).toList();
        return PageResponse.from(new PageImpl<>(result,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))),
                total));
    }

    @Transactional
    public NotificationResponse get(long userId, long id, String acceptLanguage) {
        inbox.syncPublishedAnnouncements(userId);
        PlayerNotification notification = inbox.find(userId, id, Instant.now());
        if (notification == null) throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found");
        return localize(notification, acceptLanguage);
    }

    @Transactional
    public NotificationResponse markRead(long userId, long id, String acceptLanguage) {
        inbox.syncPublishedAnnouncements(userId);
        if (!inbox.markRead(userId, id, Instant.now())) {
            throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found");
        }
        publishReadState(userId, "NOTIFICATION_READ", id);
        return get(userId, id, acceptLanguage);
    }

    @Transactional
    public NotificationUnreadCountResponse unreadCount(long userId) {
        inbox.syncPublishedAnnouncements(userId);
        return new NotificationUnreadCountResponse(inbox.unreadCount(userId, Instant.now()));
    }

    @Transactional
    public NotificationReadAllResponse markAllRead(long userId) {
        inbox.syncPublishedAnnouncements(userId);
        int updated = inbox.markAllRead(userId, Instant.now());
        if (updated > 0) publishReadState(userId, "ALL_NOTIFICATIONS_READ", null);
        return new NotificationReadAllResponse(updated);
    }

    private void publishReadState(long userId, String type, Long notificationId) {
        if (applicationEvents != null) applicationEvents.publishEvent(
                new PlayerNotificationRealtimeEvent(userId, type, notificationId));
    }

    private static NotificationResponse localize(PlayerNotification item, String acceptLanguage) {
        String language = Locale.forLanguageTag(acceptLanguage == null ? "en" : acceptLanguage.split(",")[0].trim())
                .getLanguage();
        String title = language.equals("am") && item.titleAm() != null && !item.titleAm().isBlank()
                ? item.titleAm() : language.equals("ti") && item.titleTi() != null && !item.titleTi().isBlank()
                    ? item.titleTi() : item.titleEn();
        String body = language.equals("am") && item.bodyAm() != null && !item.bodyAm().isBlank()
                ? item.bodyAm() : language.equals("ti") && item.bodyTi() != null && !item.bodyTi().isBlank()
                    ? item.bodyTi() : item.bodyEn();
        String actionLabel = language.equals("am") && item.actionLabelAm() != null && !item.actionLabelAm().isBlank()
                ? item.actionLabelAm() : language.equals("ti") && item.actionLabelTi() != null && !item.actionLabelTi().isBlank()
                    ? item.actionLabelTi() : item.actionLabelEn();
        return new NotificationResponse(item.id(), item.category(), item.priority(), title, body, actionLabel,
                item.deepLink(), item.createdAt(), item.expiresAt(), item.readAt(), item.readAt() != null,item.groupKey());
    }

    private static void validateRange(Instant from, Instant to) {
        if (from != null && to != null && !to.isAfter(from)) {
            throw new BadRequestException("INVALID_NOTIFICATION_DATE_RANGE", "The end date must follow the start date");
        }
    }
}
