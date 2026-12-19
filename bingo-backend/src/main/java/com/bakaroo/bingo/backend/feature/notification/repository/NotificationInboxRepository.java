package com.bakaroo.bingo.backend.feature.notification.repository;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.entity.PlayerNotification;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class NotificationInboxRepository {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public NotificationInboxRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    @Transactional
    public void syncPublishedAnnouncements(long userId) {
        Instant now = Instant.now();
        jdbc.update("""
                insert into notifications(legacy_announcement_id, category, priority, title_en, title_am,
                    body_en, body_am, deep_link, created_at)
                select id, 'ANNOUNCEMENT', 'NORMAL', title_en, title_am, body_en, body_am,
                    '/messages', created_at
                from player_announcements where published = true
                on duplicate key update legacy_announcement_id = values(legacy_announcement_id)
                """);
        jdbc.update("""
                update notifications n join player_announcements a on a.id = n.legacy_announcement_id
                set n.title_en = a.title_en, n.title_am = a.title_am, n.body_en = a.body_en,
                    n.body_am = a.body_am, n.deep_link = '/messages'
                where a.published = true and (
                    not (n.title_en <=> a.title_en) or not (n.title_am <=> a.title_am)
                    or not (n.body_en <=> a.body_en) or not (n.body_am <=> a.body_am)
                    or not (n.deep_link <=> '/messages'))
                """);
        jdbc.update("""
                insert ignore into notification_recipients(notification_id, user_id, read_at, created_at)
                select n.id, ?, ar.read_at, n.created_at from notifications n
                join player_announcements a on a.id = n.legacy_announcement_id and a.published = true
                left join player_announcement_reads ar on ar.announcement_id = a.id and ar.user_id = ?
                where n.legacy_announcement_id is not null
                """, userId, userId);
        jdbc.update("""
                update notification_recipients nr
                join notifications n on n.id = nr.notification_id and n.legacy_announcement_id is not null
                join player_announcement_reads ar on ar.announcement_id = n.legacy_announcement_id and ar.user_id = nr.user_id
                set nr.read_at = ar.read_at where nr.user_id = ?
                """, userId);
    }

    public long unreadCount(long userId, Instant now) {
        return jdbc.queryForObject("""
                select count(*) from notification_recipients nr join notifications n on n.id = nr.notification_id
                where nr.user_id = ? and nr.read_at is null and (n.expires_at is null or n.expires_at > ?)
                    and (n.legacy_announcement_id is null or exists (
                        select 1 from player_announcements a where a.id = n.legacy_announcement_id and a.published = true))
                """, Long.class, userId, Timestamp.from(now));
    }

    public long count(long userId, NotificationCategory category, Boolean read, Instant from, Instant to,
            Instant now) {
        StringBuilder sql = new StringBuilder("""
                select count(*) from notification_recipients nr join notifications n on n.id = nr.notification_id
                where nr.user_id = :userId and (n.expires_at is null or n.expires_at > :now)
                    and (n.legacy_announcement_id is null or exists (
                        select 1 from player_announcements a where a.id = n.legacy_announcement_id and a.published = true))
                """);
        MapSqlParameterSource params = filterParams(userId, category, read, from, to, now);
        addFilters(sql, params, category, read, from, to);
        return named.queryForObject(sql.toString(), params, Long.class);
    }

    public List<PlayerNotification> list(long userId, NotificationCategory category, Boolean read,
            Instant from, Instant to, Instant now, int limit, long offset) {
        StringBuilder sql = new StringBuilder("""
                select n.id, n.category, n.priority, n.title_en, n.title_am, n.title_ti,
                    n.body_en, n.body_am, n.body_ti, n.action_label_en, n.action_label_am, n.action_label_ti,
                    n.deep_link, nr.created_at, n.expires_at, nr.read_at, n.group_key
                from notification_recipients nr join notifications n on n.id = nr.notification_id
                where nr.user_id = :userId and (n.expires_at is null or n.expires_at > :now)
                    and (n.legacy_announcement_id is null or exists (
                        select 1 from player_announcements a where a.id = n.legacy_announcement_id and a.published = true))
                """);
        MapSqlParameterSource params = filterParams(userId, category, read, from, to, now)
                .addValue("limit", limit).addValue("offset", offset);
        addFilters(sql, params, category, read, from, to);
        sql.append(" order by nr.created_at desc, nr.id desc limit :limit offset :offset");
        return named.query(sql.toString(), params, (rs, row) -> new PlayerNotification(
                rs.getLong("id"), NotificationCategory.valueOf(rs.getString("category")),
                NotificationPriority.valueOf(rs.getString("priority")), rs.getString("title_en"),
                rs.getString("title_am"), rs.getString("title_ti"), rs.getString("body_en"),
                rs.getString("body_am"), rs.getString("body_ti"), rs.getString("action_label_en"),
                rs.getString("action_label_am"), rs.getString("action_label_ti"), rs.getString("deep_link"),
                rs.getTimestamp("created_at").toInstant(), instant(rs.getTimestamp("expires_at")),
                instant(rs.getTimestamp("read_at")),rs.getString("group_key")));
    }

    public PlayerNotification find(long userId, long id, Instant now) {
        List<PlayerNotification> rows = named.query("""
                select n.id, n.category, n.priority, n.title_en, n.title_am, n.title_ti,
                    n.body_en, n.body_am, n.body_ti, n.action_label_en, n.action_label_am, n.action_label_ti,
                    n.deep_link, nr.created_at, n.expires_at, nr.read_at, n.group_key
                from notification_recipients nr join notifications n on n.id = nr.notification_id
                where nr.user_id = :userId and n.id = :id and (n.expires_at is null or n.expires_at > :now)
                    and (n.legacy_announcement_id is null or exists (
                        select 1 from player_announcements a where a.id = n.legacy_announcement_id and a.published = true))
                """, new MapSqlParameterSource().addValue("userId", userId).addValue("id", id)
                        .addValue("now", Timestamp.from(now)), (rs, row) -> new PlayerNotification(
                                rs.getLong("id"), NotificationCategory.valueOf(rs.getString("category")),
                                NotificationPriority.valueOf(rs.getString("priority")), rs.getString("title_en"),
                                rs.getString("title_am"), rs.getString("title_ti"), rs.getString("body_en"),
                                rs.getString("body_am"), rs.getString("body_ti"), rs.getString("action_label_en"),
                                rs.getString("action_label_am"), rs.getString("action_label_ti"), rs.getString("deep_link"),
                                rs.getTimestamp("created_at").toInstant(), instant(rs.getTimestamp("expires_at")),
                                instant(rs.getTimestamp("read_at")),rs.getString("group_key")));
        return rows.stream().findFirst().orElse(null);
    }

    public boolean markRead(long userId, long id, Instant now) {
        int updated = jdbc.update("""
                update notification_recipients nr join notifications n on n.id = nr.notification_id
                set nr.read_at = coalesce(nr.read_at, ?)
                where nr.user_id = ? and n.id = ? and (n.expires_at is null or n.expires_at > ?)
                """, Timestamp.from(now), userId, id, Timestamp.from(now));
        if (updated == 0) {
            updated = jdbc.queryForObject("""
                    select count(*) from notification_recipients nr
                    join notifications n on n.id = nr.notification_id
                    where nr.user_id = ? and n.id = ? and (n.expires_at is null or n.expires_at > ?)
                    """, Integer.class, userId, id, Timestamp.from(now));
        }
        if (updated > 0) {
            jdbc.update("""
                    insert ignore into player_announcement_reads(announcement_id, user_id, read_at)
                    select n.legacy_announcement_id, ?, ? from notification_recipients nr
                    join notifications n on n.id = nr.notification_id
                    where nr.user_id = ? and n.id = ? and n.legacy_announcement_id is not null
                    """, userId, Timestamp.from(now), userId, id);
        }
        return updated > 0;
    }

    public int markAllRead(long userId, Instant now) {
        int updated = jdbc.update("""
                update notification_recipients nr join notifications n on n.id = nr.notification_id
                set nr.read_at = ? where nr.user_id = ? and nr.read_at is null
                    and (n.expires_at is null or n.expires_at > ?)
                    and (n.legacy_announcement_id is null or exists (
                        select 1 from player_announcements a where a.id = n.legacy_announcement_id and a.published = true))
                """, Timestamp.from(now), userId, Timestamp.from(now));
        jdbc.update("""
                insert ignore into player_announcement_reads(announcement_id, user_id, read_at)
                select n.legacy_announcement_id, ?, nr.read_at from notification_recipients nr
                join notifications n on n.id = nr.notification_id
                where nr.user_id = ? and n.legacy_announcement_id is not null and nr.read_at is not null
                """, userId, userId);
        return updated;
    }

    private static MapSqlParameterSource filterParams(long userId, NotificationCategory category, Boolean read,
            Instant from, Instant to, Instant now) {
        return new MapSqlParameterSource().addValue("userId", userId).addValue("now", Timestamp.from(now))
                .addValue("category", category == null ? null : category.name())
                .addValue("read", read).addValue("from", from == null ? null : Timestamp.from(from))
                .addValue("to", to == null ? null : Timestamp.from(to));
    }

    private static void addFilters(StringBuilder sql, MapSqlParameterSource params, NotificationCategory category,
            Boolean read, Instant from, Instant to) {
        if (category != null) sql.append(" and n.category = :category");
        if (read != null) sql.append(read ? " and nr.read_at is not null" : " and nr.read_at is null");
        if (from != null) sql.append(" and nr.created_at >= :from");
        if (to != null) sql.append(" and nr.created_at < :to");
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
