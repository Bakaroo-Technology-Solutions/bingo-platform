package com.bakaroo.bingo.backend.feature.wallet.repository;

import com.bakaroo.bingo.backend.feature.wallet.entity.WalletDepositPolicy;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WalletDepositPolicyRepository extends JpaRepository<WalletDepositPolicy, Long> {
    Optional<WalletDepositPolicy> findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(Instant now);

    Page<WalletDepositPolicy> findAllByOrderByEffectiveFromDescIdDesc(Pageable pageable);
}
