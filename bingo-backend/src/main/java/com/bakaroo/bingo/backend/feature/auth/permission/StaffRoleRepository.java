package com.bakaroo.bingo.backend.feature.auth.permission;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StaffRoleRepository extends JpaRepository<StaffRole, String> {
    List<StaffRole> findAllByOrderByDisplayNameAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select role from StaffRole role where role.roleKey = :roleKey")
    Optional<StaffRole> findByRoleKeyForUpdate(@Param("roleKey") String roleKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select role from StaffRole role where role.roleKey in :roleKeys order by role.roleKey")
    List<StaffRole> findAllByRoleKeyForUpdate(@Param("roleKeys") Set<String> roleKeys);

    @Query(value = """
            select count(*)
            from user_staff_roles userRole
            join users userAccount on userAccount.id = userRole.user_id
            where userRole.role_key = :roleKey
                and userAccount.identity_type = 'STAFF'
                and userAccount.status = 'ACTIVE'
            """, nativeQuery = true)
    long countActiveAssignees(@Param("roleKey") String roleKey);

    @Query(value = "select count(*) from user_staff_roles where role_key = :roleKey", nativeQuery = true)
    long countAnyAssignees(@Param("roleKey") String roleKey);

    @Query(value = """
            select count(*)
            from user_staff_roles userRole
            join users userAccount on userAccount.id = userRole.user_id
            where userRole.role_key = :roleKey
                and userAccount.identity_type = 'STAFF'
                and userAccount.status = 'ACTIVE'
                and userAccount.id <> :excludedUserId
            """, nativeQuery = true)
    long countOtherActiveAssignees(@Param("roleKey") String roleKey, @Param("excludedUserId") Long excludedUserId);

    @Query(value = """
            select distinct delegation.permission_key
            from staff_role_delegation_permissions delegation
            join user_staff_roles assignment on assignment.role_key = delegation.role_key
            join staff_roles role on role.role_key = assignment.role_key
            where assignment.user_id = :userId
              and role.active = true
            """, nativeQuery = true)
    Set<String> findDelegatedPermissionKeysForUser(@Param("userId") Long userId);
}
