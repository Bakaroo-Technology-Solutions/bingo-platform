package com.bakaroo.bingo.backend.feature.wallet.entity;

import com.bakaroo.bingo.backend.feature.user.entity.User;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "wallet_withdrawal_policies")
public class WalletWithdrawalPolicy {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private boolean enabled;
    @Column(name = "minimum_amount", nullable = false, precision = 19, scale = 2) private BigDecimal minimumAmount;
    @Column(name = "maximum_amount", nullable = false, precision = 19, scale = 2) private BigDecimal maximumAmount;
    @Column(name = "daily_amount_limit", nullable = false, precision = 19, scale = 2) private BigDecimal dailyAmountLimit;
    @Column(name = "daily_request_limit", nullable = false) private int dailyRequestLimit;
    @Column(nullable = false, length = 3) private String currency;
    @Column(name = "effective_from", nullable = false) private Instant effectiveFrom;
    @Column(name = "effective_until") private Instant effectiveUntil;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "changed_by_user_id") private User changedBy;
    @Column(length = 500) private String reason;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected WalletWithdrawalPolicy() {}

    public static WalletWithdrawalPolicy create(boolean enabled, BigDecimal minimumAmount, BigDecimal maximumAmount,
            BigDecimal dailyAmountLimit, int dailyRequestLimit, String currency, Instant effectiveFrom, Instant effectiveUntil, User changedBy, String reason, Instant now) {
        var policy = new WalletWithdrawalPolicy();
        policy.enabled = enabled; policy.minimumAmount = minimumAmount; policy.maximumAmount = maximumAmount;
        policy.dailyAmountLimit = dailyAmountLimit; policy.dailyRequestLimit = dailyRequestLimit;
        policy.currency = currency; policy.effectiveFrom = effectiveFrom; policy.effectiveUntil = effectiveUntil;
        policy.changedBy = changedBy; policy.reason = reason; policy.createdAt = now; policy.updatedAt = now;
        return policy;
    }

    @PrePersist @PreUpdate void touch() { updatedAt = Instant.now(); if (createdAt == null) createdAt = updatedAt; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public void setChangedBy(User user) { this.changedBy = user; }
    public Long getId() { return id; }
    public boolean isEnabled() { return enabled; }
    public BigDecimal getMinimumAmount() { return minimumAmount; }
    public BigDecimal getMaximumAmount() { return maximumAmount; }
    public BigDecimal getDailyAmountLimit() { return dailyAmountLimit; }
    public int getDailyRequestLimit() { return dailyRequestLimit; }
    public String getCurrency() { return currency; }
    public Instant getEffectiveFrom() { return effectiveFrom; }
    public Instant getEffectiveUntil() { return effectiveUntil; }
    public User getChangedBy() { return changedBy; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public boolean isActiveNow(Instant now) { return enabled && !effectiveFrom.isAfter(now) && (effectiveUntil == null || effectiveUntil.isAfter(now)); }
}
