package com.bakaroo.bingo.backend.feature.game.repository;

import com.bakaroo.bingo.backend.feature.game.dto.SessionTicketLookupResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerGameHistoryResponse;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.Ticket;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    @Modifying
    @Query(value = """
            insert ignore into bingo_ticket_code_reservations (public_ticket_code)
            values (:publicTicketCode)
            """, nativeQuery = true)
    int reservePublicTicketCodeIfAvailable(@Param("publicTicketCode") String publicTicketCode);

    boolean existsByIdAndOwnerId(Long id, Long ownerId);

    boolean existsBySessionIdAndOwnerId(Long sessionId, Long ownerId);

    @Query(value = """
            select new com.bakaroo.bingo.backend.feature.game.dto.SessionTicketLookupResponse(
                t.id, t.session.id, t.owner.id, t.owner.displayName, t.owner.normalizedPhone,
                t.publicTicketCode, t.purchasedAt)
            from Ticket t
            where t.session.id = :sessionId
                and (
                    :query is null
                    or lower(t.owner.displayName) like concat('%', :query, '%')
                    or lower(t.publicTicketCode) like concat('%', :query, '%')
                    or (:phoneQuery is not null and t.owner.normalizedPhone like concat('%', :phoneQuery, '%'))
                    or (:ticketId is not null and t.id = :ticketId)
                )
            order by t.purchasedAt desc, t.id desc
            """,
            countQuery = """
            select count(t)
            from Ticket t
            where t.session.id = :sessionId
                and (
                    :query is null
                    or lower(t.owner.displayName) like concat('%', :query, '%')
                    or lower(t.publicTicketCode) like concat('%', :query, '%')
                    or (:phoneQuery is not null and t.owner.normalizedPhone like concat('%', :phoneQuery, '%'))
                    or (:ticketId is not null and t.id = :ticketId)
                )
            """)
    Page<SessionTicketLookupResponse> searchBySessionId(
            @Param("sessionId") Long sessionId,
            @Param("query") String query,
            @Param("phoneQuery") String phoneQuery,
            @Param("ticketId") Long ticketId,
            Pageable pageable);

    Page<Ticket> findBySessionIdAndOwnerId(Long sessionId, Long ownerId, Pageable pageable);

    Page<Ticket> findByOwnerIdOrderByPurchasedAtDesc(Long ownerId, Pageable pageable);

    @Query(value = """
            select new com.bakaroo.bingo.backend.feature.game.dto.PlayerGameHistoryResponse(
                t.id, t.session.id, t.session.room.name, t.session.sessionName, t.session.state,
                t.publicTicketCode, t.purchasedAt, t.session.endedAt)
            from Ticket t
            where t.owner.id = :ownerId
                and t.session.state <> com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.DRAFT
            order by t.purchasedAt desc, t.id desc
            """, countQuery = """
            select count(t) from Ticket t
            where t.owner.id = :ownerId
                and t.session.state <> com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.DRAFT
            """)
    Page<PlayerGameHistoryResponse> findPlayerGameHistory(
            @Param("ownerId") Long ownerId,
            Pageable pageable);

    List<Ticket> findBySessionIdAndOwnerIdOrderByPurchasedAtDesc(Long sessionId, Long ownerId);

    @Query("""
            select s from GameSession s
            where s.state in (
                    com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.DRAWING,
                    com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.CLOSED)
                and exists (
                    select t.id from Ticket t
                    where t.session.id = s.id and t.owner.id = :ownerId)
            order by s.scheduledStartAt asc, s.id asc
            """)
    List<com.bakaroo.bingo.backend.feature.game.entity.GameSession> findOwnedClaimableSessions(
            @Param("ownerId") Long ownerId);

    @Query("""
            select s from GameSession s
            where s.state = com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.CLOSED
                and exists (
                    select t.id from Ticket t
                    where t.owner.id = :ownerId and t.session.id = s.id
                )
            order by s.scheduledStartAt asc, s.id asc
            """)
    List<GameSession> findOwnedClosedSessions(@Param("ownerId") Long ownerId);

    Optional<Ticket> findByIdAndOwnerId(Long id, Long ownerId);

    @EntityGraph(attributePaths = "owner")
    List<Ticket> findBySessionIdOrderByIdAsc(Long sessionId);

    long countBySessionId(Long sessionId);

    long countBySessionIdAndOwnerId(Long sessionId, Long ownerId);

    long countByOwnerId(Long ownerId);

    long countByPurchasedAtGreaterThanEqualAndPurchasedAtLessThan(Instant from, Instant to);

    @Query("select t.session.id, count(t) from Ticket t where t.session.id in :sessionIds group by t.session.id")
    List<Object[]> countBySessionIds(@Param("sessionIds") Collection<Long> sessionIds);

    @Query("select t.owner.id, count(t) from Ticket t where t.owner.id in :ownerIds group by t.owner.id")
    List<Object[]> countByOwnerIds(@Param("ownerIds") Collection<Long> ownerIds);
}
