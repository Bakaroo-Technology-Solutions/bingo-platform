package com.bakaroo.bingo.backend.feature.user.repository;

import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.PlayerVerificationStatus;
import com.bakaroo.bingo.backend.feature.user.entity.PasswordResetEmailStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface UserRepository extends JpaRepository<User, Long> {

    @Modifying
    @Transactional
    @Query("update User u set u.activationEmailStatus = :status, "
            + "u.activationEmailStatusUpdatedAt = :statusUpdatedAt "
            + "where u.id = :id and u.accountActivationTokenHash = :tokenHash")
    int updateActivationEmailStatus(@Param("id") Long id,
            @Param("tokenHash") String tokenHash,
            @Param("status") com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus status,
            @Param("statusUpdatedAt") Instant statusUpdatedAt);

    @Modifying
    @Transactional
    @Query("update User u set u.activationEmailStatus = :status, "
            + "u.activationEmailSentAt = :sentAt, "
            + "u.activationEmailStatusUpdatedAt = :sentAt "
            + "where u.id = :id and u.accountActivationTokenHash = :tokenHash")
    int recordActivationEmailSent(@Param("id") Long id,
            @Param("tokenHash") String tokenHash,
            @Param("status") com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus status,
            @Param("sentAt") Instant sentAt);

    @Modifying
    @Transactional
    @Query("update User u set u.passwordResetEmailStatus = :status, "
            + "u.passwordResetEmailStatusUpdatedAt = :statusUpdatedAt where u.id = :id")
    int updatePasswordResetEmailStatus(@Param("id") Long id,
            @Param("status") PasswordResetEmailStatus status,
            @Param("statusUpdatedAt") Instant statusUpdatedAt);

    @Modifying
    @Query("update User u set u.lastLoginAt = :lastLoginAt where u.id = :id")
    int recordLastLoginAt(@Param("id") Long id, @Param("lastLoginAt") Instant lastLoginAt);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.normalizedPhone = :phone")
    Optional<User> findByNormalizedPhoneForUpdate(@Param("phone") String phone);

    Optional<User> findByNormalizedPhone(String normalizedPhone);

    Optional<User> findByReferralCodeIgnoreCase(String referralCode);

    Optional<User> findByNormalizedPhoneAndIdentityType(String normalizedPhone, UserIdentityType identityType);

    java.util.List<User> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    Optional<User> findByEmail(String email);

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByAccountActivationTokenHash(String accountActivationTokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.accountActivationTokenHash = :tokenHash")
    Optional<User> findByAccountActivationTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Query(value = """
            select distinct u from User u
            where u.identityType = :identityType
                and (:verificationStatus is null or u.playerVerificationStatus = :verificationStatus)
                and (:search is null or :search = ''
                    or lower(u.displayName) like concat('%', :search, '%')
                    or lower(u.email) like concat('%', :search, '%')
                    or lower(u.normalizedPhone) like concat('%', :search, '%'))
            """,
            countQuery = """
            select count(distinct u) from User u
            where u.identityType = :identityType
                and (:verificationStatus is null or u.playerVerificationStatus = :verificationStatus)
                and (:search is null or :search = ''
                    or lower(u.displayName) like concat('%', :search, '%')
                    or lower(u.email) like concat('%', :search, '%')
                    or lower(u.normalizedPhone) like concat('%', :search, '%'))
            """)
    Page<User> findPlayerVerificationQueue(
            @Param("identityType") UserIdentityType identityType,
            @Param("verificationStatus") PlayerVerificationStatus verificationStatus,
            @Param("search") String search,
            Pageable pageable);

        @Query(value = """
                select u from User u
                where u.identityType = :identityType
                    and (:status is null or u.status = :status)
                    and (:search is null or :search = ''
                        or lower(u.displayName) like concat('%', :search, '%')
                        or lower(u.email) like concat('%', :search, '%')
                        or lower(u.normalizedPhone) like concat('%', :search, '%'))
                """,
                countQuery = """
                select count(u) from User u
                where u.identityType = :identityType
                    and (:status is null or u.status = :status)
                    and (:search is null or :search = ''
                        or lower(u.displayName) like concat('%', :search, '%')
                        or lower(u.email) like concat('%', :search, '%')
                        or lower(u.normalizedPhone) like concat('%', :search, '%'))
                """)
        Page<User> findUsersByIdentityType(
                @Param("identityType") UserIdentityType identityType,
                @Param("search") String search,
                @Param("status") AccountStatus status,
                Pageable pageable);

            @Query("select count(u) from User u where u.identityType = :identityType and u.status = :status")
            long countByIdentityTypeAndStatus(
                    @Param("identityType") UserIdentityType identityType,
                    @Param("status") AccountStatus status);

            @Query("""
                    select distinct u from User u
                    join u.staffRoles role join role.permissions permission
                    where u.identityType = :identityType and u.status = :status
                        and role.active = true and permission = :permission
                    """)
            List<User> findActiveStaffWithPermission(
                    @Param("identityType") UserIdentityType identityType,
                    @Param("status") AccountStatus status,
                    @Param("permission") StaffPermission permission);

        @Query("select count(u) from User u where u.normalizedPhone = :phone "
                + "and u.identityType = :identityType and (:excludeUserId is null or u.id <> :excludeUserId)")
        long countByPhoneAndIdentityTypeExceptUser(
                @Param("phone") String normalizedPhone,
                @Param("identityType") UserIdentityType identityType,
                @Param("excludeUserId") Long excludeUserId);

    boolean existsByEmail(String email);
}
