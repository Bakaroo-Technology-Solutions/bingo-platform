package com.bakaroo.bingo.backend.feature.auth.permission;

import java.util.Set;

import static com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission.*;

/** Suggested unprotected roles for the separately authorized three-person ledger workflow. */
public enum StaffLedgerBackfillRoleTemplate {
    PREPARER("LEDGER_BACKFILL_PREPARER", "Ledger backfill preparer",
            "Preview evidence and prepare an immutable ledger backfill plan.",
            Set.of(FINANCE_LEDGER_VIEW, FINANCE_LEDGER_BACKFILL_PREVIEW, FINANCE_LEDGER_BACKFILL_PREPARE)),
    APPROVER("LEDGER_BACKFILL_APPROVER", "Ledger backfill approver",
            "Independently approve a prepared ledger backfill plan with reconciliation evidence.",
            Set.of(FINANCE_LEDGER_VIEW, FINANCE_LEDGER_BACKFILL_APPROVE)),
    EXECUTOR("LEDGER_BACKFILL_EXECUTOR", "Ledger backfill executor",
            "Execute an independently approved ledger backfill plan.",
            Set.of(FINANCE_LEDGER_VIEW, FINANCE_LEDGER_BACKFILL_EXECUTE));

    private final String roleKey;
    private final String displayName;
    private final String description;
    private final Set<StaffPermission> permissions;

    StaffLedgerBackfillRoleTemplate(
            String roleKey, String displayName, String description, Set<StaffPermission> permissions) {
        this.roleKey = roleKey;
        this.displayName = displayName;
        this.description = description;
        this.permissions = permissions;
    }

    public String roleKey() {
        return roleKey;
    }

    public String displayName() {
        return displayName;
    }

    public String description() {
        return description;
    }

    public Set<StaffPermission> permissions() {
        return permissions;
    }
}
