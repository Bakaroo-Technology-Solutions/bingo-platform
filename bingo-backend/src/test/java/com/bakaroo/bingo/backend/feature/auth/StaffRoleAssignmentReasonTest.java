package com.bakaroo.bingo.backend.feature.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class StaffRoleAssignmentReasonTest {
    @Test
    void catalogContainsOnlySupportedNonTemporaryReasonsWithBothLabels() {
        assertThat(StaffRoleAssignmentReason.catalog())
                .extracting("code")
                .containsExactly(
                        "NEW_STAFF_ONBOARDING",
                        "RESPONSIBILITY_CHANGE",
                        "ADDITIONAL_RESPONSIBILITIES",
                        "DEPARTMENT_TRANSFER",
                        "PROMOTION",
                        "ACCESS_CORRECTION",
                        "PERIODIC_ACCESS_REVIEW",
                        "SECURITY_COMPLIANCE",
                        "STAFF_OFFBOARDING",
                        "OTHER");
        assertThat(StaffRoleAssignmentReason.catalog())
                .allSatisfy(reason -> {
                    assertThat(reason.labelEn()).isNotBlank();
                    assertThat(reason.labelAm()).isNotBlank();
                });
    }

    @Test
    void validatesRequiredAndSupportedCodesAndOtherDetails() {
        assertThatThrownBy(() -> StaffRoleAssignmentReason.fromCode(null))
                .hasMessageContaining("required");
        assertThatThrownBy(() -> StaffRoleAssignmentReason.fromCode("TEMPORARY_ASSIGNMENT"))
                .hasMessageContaining("not supported");
        assertThatThrownBy(() -> StaffRoleAssignmentReason.OTHER.validateDetails("  "))
                .hasMessageContaining("required");

        assertThat(StaffRoleAssignmentReason.NEW_STAFF_ONBOARDING.validateDetails("  "))
                .isNull();
        assertThat(StaffRoleAssignmentReason.OTHER.validateDetails(" Explain access need "))
                .isEqualTo("Explain access need");
        assertThatThrownBy(() ->
                StaffRoleAssignmentReason.OTHER.validateDetails("x".repeat(501)))
                .hasMessageContaining("500 characters");
    }
}
