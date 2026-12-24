package com.bakaroo.bingo.backend.feature.auth.controller;

import com.bakaroo.bingo.backend.feature.auth.dto.StaffPermissionResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleCreateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleUpdateRequest;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.StaffRoleService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/roles")
public class StaffRoleController {
    private final StaffRoleService staffRoleService;

    public StaffRoleController(StaffRoleService staffRoleService) {
        this.staffRoleService = staffRoleService;
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_VIEW')")
    public List<StaffPermissionResponse> permissions() {
        return staffRoleService.listPermissions();
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ADMIN_ROLE_VIEW')")
    public List<StaffRoleResponse> roles() {
        return staffRoleService.listRoles();
    }

    @GetMapping("/{roleKey}")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_VIEW')")
    public StaffRoleResponse role(@PathVariable String roleKey) {
        return staffRoleService.getRole(roleKey);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ADMIN_ROLE_MANAGE')")
    public StaffRoleResponse createRole(@AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffRoleCreateRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return staffRoleService.createRole(actor, request, correlationId);
    }

    @PutMapping("/{roleKey}")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_MANAGE')")
    public StaffRoleResponse updateRole(@PathVariable String roleKey,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffRoleUpdateRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return staffRoleService.updateRole(roleKey, actor, request, correlationId);
    }

    @DeleteMapping("/{roleKey}")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_MANAGE')")
    public StaffRoleResponse deactivateRole(@PathVariable String roleKey,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @RequestParam String reason,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return staffRoleService.deactivateRole(roleKey, actor, reason, correlationId);
    }

    @PutMapping("/users/{userId}")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_ASSIGN')")
    public StaffRoleAssignmentResponse assignRoles(@PathVariable Long userId,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffRoleAssignmentRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return staffRoleService.assignRoles(userId, actor, request, correlationId);
    }
}
