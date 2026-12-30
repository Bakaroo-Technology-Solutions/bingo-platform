package com.bakaroo.bingo.backend.feature.auth;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentReasonResponse;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public enum StaffRoleAssignmentReason {
    NEW_STAFF_ONBOARDING("New staff onboarding", "ለአዲስ ሠራተኛ ሥራ ማስጀመር"),
    RESPONSIBILITY_CHANGE("Change in job responsibilities", "የሥራ ኃላፊነቶች ለውጥ"),
    ADDITIONAL_RESPONSIBILITIES("Additional responsibilities", "ተጨማሪ ኃላፊነቶች"),
    DEPARTMENT_TRANSFER("Department transfer", "የክፍል ዝውውር"),
    PROMOTION("Promotion", "የሥራ እድገት"),
    ACCESS_CORRECTION("Access correction", "የመዳረሻ ማስተካከያ"),
    PERIODIC_ACCESS_REVIEW("Periodic access review", "የወቅታዊ መዳረሻ ግምገማ"),
    SECURITY_COMPLIANCE("Security or compliance requirement", "የደህንነት ወይም የተገዢነት መስፈርት"),
    STAFF_OFFBOARDING("Staff offboarding", "የሠራተኛ ሥራ ማቋረጥ"),
    OTHER("Other", "ሌላ");

    private static final int MAX_DETAILS_LENGTH = 500;

    private final String labelEn;
    private final String labelAm;

    StaffRoleAssignmentReason(String labelEn, String labelAm) {
        this.labelEn = labelEn;
        this.labelAm = labelAm;
    }

    public static List<StaffRoleAssignmentReasonResponse> catalog() {
        return Arrays.stream(values())
                .map(reason -> new StaffRoleAssignmentReasonResponse(
                        reason.name(), reason.labelEn, reason.labelAm))
                .toList();
    }

    public static StaffRoleAssignmentReason fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new BadRequestException(
                    "STAFF_ROLE_REASON_REQUIRED", "A reason for the role assignment is required");
        }
        try {
            return valueOf(code);
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException(
                    "STAFF_ROLE_REASON_UNSUPPORTED", "The selected role assignment reason is not supported");
        }
    }

    public String validateDetails(String details) {
        String normalized = details == null || details.isBlank() ? null : details.trim();
        if (normalized != null && normalized.length() > MAX_DETAILS_LENGTH) {
            throw new BadRequestException(
                    "STAFF_ROLE_REASON_DETAILS_TOO_LONG", "Role assignment details cannot exceed 500 characters");
        }
        if (this == OTHER && normalized == null) {
            throw new BadRequestException(
                    "STAFF_ROLE_REASON_DETAILS_REQUIRED", "Additional details are required when the reason is Other");
        }
        return normalized;
    }

    public String labelEn() {
        return labelEn;
    }

    public String labelAm() {
        return labelAm;
    }

    public Map<String, Object> auditMetadata(String details) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("reasonCode", name());
        metadata.put("reasonLabelEn", labelEn);
        metadata.put("reasonLabelAm", labelAm);
        if (details != null) {
            metadata.put("reasonDetails", details);
        }
        return metadata;
    }
}
