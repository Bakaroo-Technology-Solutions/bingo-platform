package com.bakaroo.bingo.backend.feature.wallet.repository;

import com.bakaroo.bingo.backend.feature.wallet.entity.SignupRewardEligibility;
import java.util.List;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SignupRewardEligibilityRepository extends JpaRepository<SignupRewardEligibility, Long> {

    boolean existsByPolicyIdAndPlayerId(Long policyId, Long playerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select eligibility from SignupRewardEligibility eligibility
            where eligibility.player.id = :playerId
            order by eligibility.id
            """)
    List<SignupRewardEligibility> findAllByPlayerIdForUpdate(@Param("playerId") Long playerId);
}
