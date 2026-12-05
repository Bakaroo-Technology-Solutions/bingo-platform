package com.bakaroo.bingo.backend.feature.wallet.repository;

import com.bakaroo.bingo.backend.feature.wallet.entity.WalletWithdrawalPolicy;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletWithdrawalPolicyRepository extends JpaRepository<WalletWithdrawalPolicy, Long> {
    Optional<WalletWithdrawalPolicy> findFirstByOrderByCreatedAtDescIdDesc();
    Optional<WalletWithdrawalPolicy> findFirstByEnabledTrueAndEffectiveFromLessThanEqualAndEffectiveUntilIsNullOrderByEffectiveFromDescIdDesc(Instant now);
    Optional<WalletWithdrawalPolicy> findFirstByEnabledTrueAndEffectiveFromLessThanEqualAndEffectiveUntilGreaterThanOrderByEffectiveFromDescIdDesc(Instant now, Instant now2);
    java.util.List<WalletWithdrawalPolicy> findAllByEnabledTrueOrderByEffectiveFromDescIdDesc();
    @Query("select p from WalletWithdrawalPolicy p where (:query is null or lower(coalesce(p.reason, '')) like concat('%', :query, '%') or lower(p.currency) like concat('%', :query, '%')) and (:enabled is null or p.enabled = :enabled) order by p.createdAt desc, p.id desc")
    Page<WalletWithdrawalPolicy> searchHistory(@Param("query") String query, @Param("enabled") Boolean enabled, Pageable pageable);
}
