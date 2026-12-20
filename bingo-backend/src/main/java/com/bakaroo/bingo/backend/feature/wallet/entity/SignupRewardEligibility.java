package com.bakaroo.bingo.backend.feature.wallet.entity;

import com.bakaroo.bingo.backend.feature.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "signup_reward_eligibilities", uniqueConstraints = @UniqueConstraint(
        name = "uk_signup_reward_eligibilities_policy_player", columnNames = {"policy_id", "player_id"}))
public class SignupRewardEligibility {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private User player;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "policy_id", nullable = false)
    private SignupRewardPolicy policy;

    @Column(name = "reward_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal rewardAmount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SignupRewardEligibility() {
    }

    public static SignupRewardEligibility create(User player, SignupRewardPolicy policy,
            BigDecimal rewardAmount, String currency, Instant createdAt) {
        SignupRewardEligibility eligibility = new SignupRewardEligibility();
        eligibility.player = player;
        eligibility.policy = policy;
        eligibility.rewardAmount = rewardAmount;
        eligibility.currency = currency;
        eligibility.createdAt = createdAt;
        return eligibility;
    }

    public Long getId() {
        return id;
    }

    public User getPlayer() {
        return player;
    }

    public SignupRewardPolicy getPolicy() {
        return policy;
    }

    public BigDecimal getRewardAmount() {
        return rewardAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
