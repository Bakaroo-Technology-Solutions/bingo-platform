package com.bakaroo.bingo.backend.feature.game.repository;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface WinClaimRepository extends JpaRepository<WinClaim, Long> {

    Page<WinClaim> findByClaimantIdOrderByCreatedAtDesc(Long claimantId, Pageable pageable);

    long countByClaimantId(Long claimantId);

    long countBySessionId(Long sessionId);

    long countByStatus(WinClaimStatus status);

    long countBySessionIdAndStatus(Long sessionId, WinClaimStatus status);

    long countBySessionIdAndStatusAndPlayerInitiatedFalse(Long sessionId, WinClaimStatus status);

    long countBySessionIdAndClaimedPatternAndStatus(Long sessionId, BingoPatternType claimedPattern,
            WinClaimStatus status);

    boolean existsBySessionIdAndPlayerInitiatedTrueAndServerValidationPassedTrueAndStatusIn(
            Long sessionId, List<WinClaimStatus> statuses);

    @Query(value = """
            select claim from WinClaim claim
            join claim.claimant claimant
            where (:status is null or claim.status = :status)
                and (:pattern is null or claim.claimedPattern = :pattern)
                and (:validationPassed is null or claim.serverValidationPassed = :validationPassed)
                and (
                    :search is null
                    or lower(claimant.displayName) like concat('%', :search, '%')
                    or lower(claimant.normalizedPhone) like concat('%', :search, '%')
                    or (:referenceId is not null and (
                        claim.id = :referenceId
                        or claim.ticket.id = :referenceId
                        or claim.session.id = :referenceId
                        or claimant.id = :referenceId
                    ))
                )
            """, countQuery = """
            select count(claim) from WinClaim claim
            join claim.claimant claimant
            where (:status is null or claim.status = :status)
                and (:pattern is null or claim.claimedPattern = :pattern)
                and (:validationPassed is null or claim.serverValidationPassed = :validationPassed)
                and (
                    :search is null
                    or lower(claimant.displayName) like concat('%', :search, '%')
                    or lower(claimant.normalizedPhone) like concat('%', :search, '%')
                    or (:referenceId is not null and (
                        claim.id = :referenceId
                        or claim.ticket.id = :referenceId
                        or claim.session.id = :referenceId
                        or claimant.id = :referenceId
                    ))
                )
            """)
    Page<WinClaim> searchAdminClaims(
            @Param("search") String search,
            @Param("referenceId") Long referenceId,
            @Param("status") WinClaimStatus status,
            @Param("pattern") BingoPatternType pattern,
            @Param("validationPassed") Boolean validationPassed,
            Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from WinClaim c where c.id = :id")
    Optional<WinClaim> findByIdForUpdate(@Param("id") Long id);

    @Query("select claim.session.id from WinClaim claim where claim.id = :id")
    Optional<Long> findSessionIdById(@Param("id") Long id);

    boolean existsByTicketIdAndClaimedPatternAndDrawSequenceSnapshotAndServerValidationPassedTrue(
            Long ticketId, BingoPatternType claimedPattern, int drawSequenceSnapshot);

    boolean existsByTicketIdAndClaimedPatternAndServerValidationPassedTrue(
            Long ticketId, BingoPatternType claimedPattern);

    @Query("""
            select case when count(claim) > 0 then true else false end
            from WinClaim claim
            where claim.ticket.id = :ticketId and claim.playerInitiated = true
                and (claim.status = :disqualifiedStatus
                    or (claim.status = :failedStatus
                        and claim.serverValidationCode = :invalidPatternCode))
            """)
    boolean existsPlayerDisqualificationForTicket(
            @Param("ticketId") Long ticketId,
            @Param("disqualifiedStatus") WinClaimStatus disqualifiedStatus,
            @Param("failedStatus") WinClaimStatus failedStatus,
            @Param("invalidPatternCode") String invalidPatternCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select claim from WinClaim claim
            where claim.ticket.id = :ticketId
                and claim.claimedPattern = :pattern
                and claim.serverValidationPassed = true
            """)
    List<WinClaim> findValidatedByTicketIdAndClaimedPatternForUpdate(
            @Param("ticketId") Long ticketId,
            @Param("pattern") BingoPatternType pattern);

    boolean existsByTicketIdAndClaimedPattern(Long ticketId, BingoPatternType claimedPattern);

    List<WinClaim> findBySessionIdOrderByCreatedAtDesc(Long sessionId);

    Optional<WinClaim> findFirstByTicketIdAndClaimedPatternAndStatusOrderByCreatedAtDesc(
            Long ticketId, BingoPatternType pattern, WinClaimStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from WinClaim c where c.ticket.id = :ticketId and c.claimedPattern = :pattern order by c.createdAt desc")
    List<WinClaim> findByTicketIdAndClaimedPatternForUpdate(@Param("ticketId") Long ticketId,
            @Param("pattern") BingoPatternType pattern);
}
