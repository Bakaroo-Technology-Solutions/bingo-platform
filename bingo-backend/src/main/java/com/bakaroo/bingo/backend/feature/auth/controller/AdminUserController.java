package com.bakaroo.bingo.backend.feature.auth.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminUserCreateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminUserUpdateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.UserSummaryResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.AdminUserService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("denyAll()")
public class AdminUserController {

    private final AdminUserService adminUserService;
    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ADMIN_USER_VIEW')")
    public PageResponse<UserSummaryResponse> listUsers(
            @PageableDefault(size = 20) Pageable pageable,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String search,
            @org.springframework.web.bind.annotation.RequestParam(required = false) AccountStatus status) {
        return PageResponse.from(adminUserService.listUsers(pageable, search, status));
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAuthority('ADMIN_USER_VIEW')")
    public UserSummaryResponse getUser(@PathVariable Long userId) {
        return adminUserService.getAdminUser(userId);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ADMIN_USER_CREATE')")
    public UserSummaryResponse createUser(@Valid @RequestBody AdminUserCreateRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return adminUserService.createUser(request, principal.getUser().getDisplayName());
    }

    @PostMapping("/{userId}/resend-activation")
    @PreAuthorize("hasAuthority('ADMIN_USER_STATUS_MANAGE')")
    public void resendActivation(@PathVariable Long userId,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        adminUserService.resendActivation(userId, principal.getUser().getId(),
                principal.getUser().getDisplayName());
    }

    @PostMapping("/{userId}/reset-password")
    @PreAuthorize("hasAuthority('ADMIN_USER_STATUS_MANAGE')")
    public void resetPassword(@PathVariable Long userId,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        adminUserService.resetPassword(userId, principal.getUser().getId(),
                principal.getUser().getDisplayName());
    }

    @PutMapping("/{userId}")
    @PreAuthorize("hasAuthority('ADMIN_USER_STATUS_MANAGE')")
    public UserSummaryResponse updateUser(@PathVariable Long userId,
            @Valid @RequestBody AdminUserUpdateRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return adminUserService.updateUser(userId, request, principal.getUser().getId(),
                principal.getUser().getDisplayName());
    }

}
