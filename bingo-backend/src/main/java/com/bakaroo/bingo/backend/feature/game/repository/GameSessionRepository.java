package com.bakaroo.bingo.backend.feature.game.repository;

import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.admin.dto.AdminSessionSummaryResponse;
import com.bakaroo.bingo.backend.feature.support.entity.SupportLinkedEntityType;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface GameSessionRepository extends JpaRepository<GameSession, Long> {

        @Query("select case when count(s)>0 then true else false end from GameSession s "
                        + "where s.id=:sessionId and s.state in ("
                        + "com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.CLOSED, "
                        + "com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.SETTLED)")
        boolean isClosedOrSettled(@Param("sessionId") Long sessionId);

        @Query("""
                        select s from GameSession s
                        where (:state is null or s.state = :state)
                                and (:roomId is null or s.room.id = :roomId)
                                and (:query is null
                                        or lower(s.sessionName) like concat('%', :query, '%')
                                        or lower(s.room.name) like concat('%', :query, '%')
                                        or (:sessionId is not null and s.id = :sessionId))
                                and (:upcoming is null
                                        or (:upcoming = true and s.scheduledStartAt >= :now)
                                        or (:upcoming = false and s.scheduledStartAt < :now))
                        order by s.scheduledStartAt desc, s.id desc
                        """)
        Page<GameSession> searchAdminSessions(@Param("query") String query, @Param("sessionId") Long sessionId,
                        @Param("state") GameSessionState state, @Param("roomId") Long roomId,
                        @Param("upcoming") Boolean upcoming, @Param("now") Instant now, Pageable pageable);

        Page<GameSession> findByScheduledStartAtGreaterThanEqualAndScheduledStartAtLessThanOrderByScheduledStartAtDescIdDesc(
                        Instant from, Instant to, Pageable pageable);

        @Query(value = """
                        select new com.bakaroo.bingo.backend.feature.admin.dto.AdminSessionSummaryResponse(
                                s.id, s.room.id, s.room.name, s.sessionName, s.state, s.scheduledStartAt,
                                s.startedAt, s.endedAt, s.ticketPriceSnapshot, s.prizePercentageSnapshot, s.currencySnapshot,
                                s.sessionCapacitySnapshot,
                                (select count(t) from Ticket t where t.session.id = s.id),
                                (select count(d) from DrawEvent d where d.session.id = s.id),
                                (select count(c) from WinClaim c where c.session.id = s.id),
                                (select count(st) from SupportTicket st
                                        where st.linkedEntityType = :linkedEntityType and st.linkedEntityId = s.id),
                                s.version)
                        from GameSession s
                        where s.scheduledStartAt >= :from and s.scheduledStartAt < :to
                                and (:state is null or s.state = :state)
                                and (:query is null
                                        or lower(s.sessionName) like concat('%', :query, '%')
                                        or lower(s.room.name) like concat('%', :query, '%')
                                        or (:numericQuery is not null and s.id = :numericQuery))
                        """,
                        countQuery = """
                        select count(s) from GameSession s
                        where s.scheduledStartAt >= :from and s.scheduledStartAt < :to
                                and (:state is null or s.state = :state)
                                and (:query is null
                                        or lower(s.sessionName) like concat('%', :query, '%')
                                        or lower(s.room.name) like concat('%', :query, '%')
                                        or (:numericQuery is not null and s.id = :numericQuery))
                        """)
        Page<AdminSessionSummaryResponse> reportAdminSessions(
                        @Param("from") Instant from,
                        @Param("to") Instant to,
                        @Param("query") String query,
                        @Param("numericQuery") Long numericQuery,
                        @Param("state") GameSessionState state,
                        @Param("linkedEntityType") SupportLinkedEntityType linkedEntityType,
                        Pageable pageable);

        Optional<GameSession> findByIdAndStateIn(Long id, List<GameSessionState> states);

        @Query("""
                        select s from GameSession s join fetch s.room r
                        where s.state = com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.OPEN
                                and r.active = true and r.privateRoom = false
                        order by s.scheduledStartAt asc, s.id asc
                        """)
        List<GameSession> findOpenPublicRoomSessions();

        @Query("""
                        select s from GameSession s join fetch s.room r
                        where s.state <> com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.DRAFT
                                and r.privateRoom = false and r.active = true
                        order by s.scheduledStartAt desc, s.id desc
                        """)
        List<GameSession> findPlayerVisibleSessions();

        List<GameSession> findByRoomIdOrderByScheduledStartAtDesc(Long roomId);

        @Query("""
                        select s from GameSession s
                        where s.state = :state
                                and s.hostManualStart = false
                                and s.scheduledStartAt >= :graceCutoff
                                and s.scheduledStartAt <= :now
                        order by s.scheduledStartAt asc, s.id asc
                        """)
        List<GameSession> findDueScheduledSessionsWithinGrace(
                        @Param("state") GameSessionState state,
                        @Param("graceCutoff") Instant graceCutoff,
                        @Param("now") Instant now);

    @Query(value = """
            select id from bingo_sessions
            where id > :afterId and (state in ('STARTED', 'DRAWING')
                or (state = 'CLOSED' and automatic_claim_sweep_completed_at is null
                    and not exists (
                        select 1 from bingo_historical_claim_recovery_sessions recovery
                        where recovery.session_id = bingo_sessions.id
                            and recovery.status <> 'COMPLETED'
                    )))
            order by id
            """, nativeQuery = true)
    List<Long> findAutomaticClaimSessionIds(@Param("afterId") Long afterId,
            Pageable pageable);

    @Query(value = """
            select exists (
                select 1
                from bingo_historical_claim_recovery_sessions
                where session_id = :sessionId and status <> 'COMPLETED'
            )
            """, nativeQuery = true)
    boolean hasPendingHistoricalClaimRecovery(@Param("sessionId") Long sessionId);

    List<GameSession> findByStateOrderByScheduledStartAtAscIdAsc(GameSessionState state);

    List<GameSession> findByStateInOrderByScheduledStartAtAscIdAsc(List<GameSessionState> states);

    long countByStateIn(List<GameSessionState> states);

    long countByState(GameSessionState state);

    long countByStateInAndScheduledStartAtGreaterThan(List<GameSessionState> states, Instant now);

    long countByStateInAndStartedAtIsNotNullAndEndedAtIsNull(List<GameSessionState> states);

    long countByStateInAndEndedAtGreaterThanEqualAndEndedAtLessThan(
            List<GameSessionState> states, Instant from, Instant to);

    @Query("""
            select count(s) from GameSession s
            where s.state = com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.OPEN
              and s.startedAt is null and s.room.active = true
              and (s.ticketSalesCloseOnSessionStart = false or s.scheduledStartAt > :now)
              and (select count(t) from Ticket t where t.session.id = s.id) < s.sessionCapacitySnapshot
            """)
    long countSessionsWithOpenTicketSales(@Param("now") Instant now);

    @Query("""
            select s from GameSession s join fetch s.room
            where s.state in :states
            order by s.scheduledStartAt asc, s.id asc
            """)
    List<GameSession> findDashboardLiveSessions(@Param("states") List<GameSessionState> states, Pageable limit);

    @Query("""
            select s from GameSession s join fetch s.room
            where s.state in :states and s.scheduledStartAt > :now
            order by s.scheduledStartAt asc, s.id asc
            """)
    List<GameSession> findDashboardUpcomingSessions(@Param("states") List<GameSessionState> states,
            @Param("now") Instant now, Pageable limit);

        List<GameSession> findByStateInAndStartedAtIsNotNullAndEndedAtIsNullOrderByScheduledStartAtAsc(
                        List<GameSessionState> states);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select s from GameSession s where s.id = :id")
        Optional<GameSession> findByIdForUpdate(@Param("id") Long id);

        @Query("select s from GameSession s where s.room.id = :roomId and s.scheduledStartAt = :scheduledStartAt")
        Optional<GameSession> findByRoomIdAndScheduledStartAt(@Param("roomId") Long roomId,
                        @Param("scheduledStartAt") Instant scheduledStartAt);
        @Query("select case when count(s) > 0 then true else false end from GameSession s "
                        + "where s.room.id = :roomId and s.scheduledStartAt > :after "
                        + "and (:excludedSessionId is null or s.id <> :excludedSessionId) "
                        + "and s.state <> com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.CANCELLED")
        boolean existsFutureNonCancelledSession(@Param("roomId") Long roomId, @Param("after") Instant after,
                        @Param("excludedSessionId") Long excludedSessionId);
}
