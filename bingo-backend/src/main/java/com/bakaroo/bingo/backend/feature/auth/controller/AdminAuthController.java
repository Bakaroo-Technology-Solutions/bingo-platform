package com.bakaroo.bingo.backend.feature.auth.controller;

import com.bakaroo.bingo.backend.feature.auth.dto.ChangePasswordRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminAccountActivationRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminAccountActivationValidationResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminPasswordResetTokenRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AuthResponse;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAuthService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminAuthController {

    private final AdminAuthService adminAuthService;

    public AdminAuthController(AdminAuthService adminAuthService) {
        this.adminAuthService = adminAuthService;
    }

    @PostMapping("/login")
    @Operation
    @SecurityRequirements
    public AuthResponse login(@Valid @RequestBody AdminLoginRequest request) {
        return adminAuthService.login(request);
    }

    @PostMapping("/activate")
    @Operation
    @SecurityRequirements
    public void activate(@Valid @RequestBody AdminAccountActivationRequest request) {
        adminAuthService.activateAccount(request);
    }

    @PostMapping("/activate/validate")
    @Operation
    @SecurityRequirements
    public AdminAccountActivationValidationResponse validateAccountActivationToken(
            @Valid @RequestBody AdminPasswordResetTokenRequest request) {
        return adminAuthService.validateAccountActivationToken(request.token());
    }

    @PostMapping("/reset-password")
    @Operation
    @SecurityRequirements
    public void resetPassword(@Valid @RequestBody AdminAccountActivationRequest request) {
        adminAuthService.resetPassword(request);
    }

    @PostMapping("/reset-password/validate")
    @Operation
    @SecurityRequirements
    public void validatePasswordResetToken(@Valid @RequestBody AdminPasswordResetTokenRequest request) {
        adminAuthService.validatePasswordResetToken(request.token());
    }

    @PutMapping("/me/password")
    public void changePassword(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody ChangePasswordRequest request) {
        adminAuthService.changePassword(principal, request);
    }
}
