package com.bakaroo.bingo.backend.feature.auth.controller;

import com.bakaroo.bingo.backend.feature.auth.dto.StaffPermissionResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffLedgerPermissionRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffLedgerPermissionRevokeRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAccessDecisionRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAccessRequestResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleCreateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleUpdateRequest;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.StaffRoleService;
import com.bakaroo.bingo.backend.feature.auth.service.StaffRoleAccessRequestService;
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
    private final StaffRoleAccessRequestService accessRequestService;

    public StaffRoleController(StaffRoleService staffRoleService,
            StaffRoleAccessRequestService accessRequestService) {
        this.staffRoleService = staffRoleService;
        this.accessRequestService = accessRequestService;
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAnyAuthority('ADMIN_ROLE_VIEW', 'ADMIN_ROLE_ASSIGN')")
    public List<StaffPermissionResponse> permissions(@AuthenticationPrincipal BingoUserPrincipal actor) {
        return staffRoleService.listPermissions(actor);
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('ADMIN_ROLE_VIEW', 'ADMIN_ROLE_ASSIGN')")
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

    @PostMapping("/users/{userId}/ledger-permissions")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_ASSIGN')")
    public StaffRoleAccessRequestResponse requestLedgerPermissions(@PathVariable Long userId,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffLedgerPermissionRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return staffRoleService.requestLedgerPermissions(userId, actor, request, correlationId);
    }

    @PostMapping("/users/{userId}/ledger-permissions/{permissionKey}/revoke")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_ASSIGN') and hasAuthority('ADMIN_ROLE_ASSIGN_SENSITIVE')")
    public StaffRoleAssignmentResponse revokeLedgerPermission(@PathVariable Long userId,
            @PathVariable String permissionKey,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffLedgerPermissionRevokeRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return staffRoleService.revokeLedgerPermission(userId, permissionKey, actor, request, correlationId);
    }

    @GetMapping("/access-requests")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_ASSIGN')")
    public List<StaffRoleAccessRequestResponse> accessRequests(
            @AuthenticationPrincipal BingoUserPrincipal actor) {
        return accessRequestService.list(actor);
    }

    @PostMapping("/access-requests/{requestId}/approve")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_ASSIGN') and hasAuthority('ADMIN_ROLE_ASSIGN_SENSITIVE')")
    public StaffRoleAccessRequestResponse approveAccessRequest(@PathVariable Long requestId,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffRoleAccessDecisionRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return accessRequestService.approve(requestId, actor, request.expectedRequestVersion(),
                request.reason(), correlationId);
    }

    @PostMapping("/access-requests/{requestId}/reject")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_ASSIGN') and hasAuthority('ADMIN_ROLE_ASSIGN_SENSITIVE')")
    public StaffRoleAccessRequestResponse rejectAccessRequest(@PathVariable Long requestId,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffRoleAccessDecisionRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return accessRequestService.reject(requestId, actor, request.expectedRequestVersion(),
                request.reason(), correlationId);
    }

    @PostMapping("/access-requests/{requestId}/cancel")
    @PreAuthorize("hasAuthority('ADMIN_ROLE_ASSIGN')")
    public StaffRoleAccessRequestResponse cancelAccessRequest(@PathVariable Long requestId,
            @AuthenticationPrincipal BingoUserPrincipal actor,
            @Valid @RequestBody StaffRoleAccessDecisionRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return accessRequestService.cancel(requestId, actor, request.expectedRequestVersion(),
                request.reason(), correlationId);
    }
}
