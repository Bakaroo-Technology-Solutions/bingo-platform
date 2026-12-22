package com.bakaroo.bingo.backend.feature.wallet.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.bakaroo.bingo.backend.common.exception.ConflictException;

/** Serializes claim, dispute and posting decisions for one normalized payment reference. */
@Service
public class PaymentGatewayReferenceLockService {
    private final JdbcTemplate jdbc;

    public PaymentGatewayReferenceLockService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lock(String normalizedReference) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Payment reference locking requires an active transaction");
        }
        String lockName;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalizedReference.getBytes(StandardCharsets.UTF_8));
            lockName = "deposit:" + HexFormat.of().formatHex(digest, 0, 28);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable for payment reference locking", exception);
        }
        Integer acquired = jdbc.queryForObject("SELECT GET_LOCK(?, 30)", Integer.class, lockName);
        if (!Integer.valueOf(1).equals(acquired)) {
            throw new ConflictException("DEPOSIT_REFERENCE_BUSY",
                    "Another operation using this payment reference is still being processed");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                jdbc.queryForObject("SELECT RELEASE_LOCK(?)", Integer.class, lockName);
            }
        });
    }
}
