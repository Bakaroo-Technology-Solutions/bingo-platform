package com.bakaroo.bingo.backend.feature.playerapp.service;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerSessionDurationRequest;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerSessionDurationResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlayerSessionDurationService {
    private final JdbcTemplate jdbc;
    private final AuditLogService audit;

    public PlayerSessionDurationService(JdbcTemplate jdbc, AuditLogService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PlayerSessionDurationResponse get() {
        return jdbc.query("""
                select player_session_duration_hours, updated_at
                from player_app_settings where id = 1
                """, rs -> rs.next() ? map(rs) : missing());
    }

    @Transactional(readOnly = true)
    public long getDurationSeconds() {
        Integer hours = jdbc.query("""
                select player_session_duration_hours
                from player_app_settings where id = 1
                """, rs -> rs.next() ? rs.getInt(1) : null);
        if (hours == null) {
            throw new NotFoundException("PLAYER_APP_SETTINGS_MISSING", "Player app settings are not initialized");
        }
        return hours.longValue() * 3600;
    }

    @Transactional
    public PlayerSessionDurationResponse update(
            PlayerSessionDurationRequest request, BingoUserPrincipal principal) {
        int previousDuration = Math.toIntExact(getDurationSeconds() / 3600);
        int updated = jdbc.update("""
                update player_app_settings
                set player_session_duration_hours = ?, updated_by_user_id = ?, updated_at = ?
                where id = 1
                """, request.durationHours(), principal.getUser().getId(), Timestamp.from(Instant.now()));
        if (updated != 1) {
            throw new NotFoundException("PLAYER_APP_SETTINGS_MISSING", "Player app settings are not initialized");
        }
        audit.record(principal.getUser(), "UPDATE_PLAYER_SESSION_DURATION", "PLAYER_APP_SETTINGS", 1L,
                null, UUID.randomUUID().toString(), Map.of(
                        "previousDurationHours", previousDuration,
                        "newDurationHours", request.durationHours()));
        return get();
    }

    private static PlayerSessionDurationResponse map(ResultSet rs) throws SQLException {
        Timestamp timestamp = rs.getTimestamp("updated_at");
        return new PlayerSessionDurationResponse(rs.getInt("player_session_duration_hours"),
                timestamp == null ? null : timestamp.toInstant());
    }

    private static PlayerSessionDurationResponse missing() {
        throw new NotFoundException("PLAYER_APP_SETTINGS_MISSING", "Player app settings are not initialized");
    }
}
