package com.bakaroo.bingo.backend.feature.auth.dto;

public enum StaffOnboardingState {
    PENDING_ROLE_ASSIGNMENT,
    AWAITING_INDEPENDENT_APPROVAL,
    READY_FOR_ACTIVATION,
    ACTIVE,
    SUSPENDED,
    DISABLED
}
