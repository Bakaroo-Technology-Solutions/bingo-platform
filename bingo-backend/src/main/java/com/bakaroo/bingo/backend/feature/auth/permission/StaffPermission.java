package com.bakaroo.bingo.backend.feature.auth.permission;

public enum StaffPermission {
    DASHBOARD_VIEW("Dashboard", "View operational dashboard", false),
    DASHBOARD_SYSTEM_HEALTH_VIEW("Dashboard", "View sensitive system health and operational alerts", false),
    GAME_SESSION_VIEW("Game Operations", "View game sessions", false),
    GAME_SESSION_CREATE("Game Operations", "Create game sessions", false),
    GAME_SESSION_UPDATE("Game Operations", "Update game sessions", false),
    GAME_SESSION_START("Game Operations", "Start game sessions", false),
    GAME_SESSION_CANCEL("Game Operations", "Cancel game sessions", true),
    GAME_ROOM_MANAGE("Game Operations", "Create and update game rooms", false),
    GAME_POLICY_MANAGE("Game Operations", "Manage game policies", true),
    GAME_TICKET_VIEW("Game Operations", "Look up game tickets", false),
    GAME_CLAIM_REVIEW("Game Operations", "Review win claims", false),
    GAME_CLAIM_APPROVE("Game Operations", "Approve win claims and authorize prize credit", true),
    GAME_CLAIM_REJECT("Game Operations", "Reject win claims", true),
    GAME_CLAIM_RECOVERY("Game Operations", "Recover audited historical win-claim records", true),
    PLAYER_VIEW("Players & Support", "View player accounts", false),
    PLAYER_VERIFY("Players & Support", "Review player verification", true),
    PLAYER_STATUS_MANAGE("Players & Support", "Manage player account status", true),
    PLAYER_COMMUNITY_MODERATE("Players & Support", "Moderate player community content", false),
    SUPPORT_TICKET_VIEW("Players & Support", "View support tickets", false),
    SUPPORT_TICKET_RESPOND("Players & Support", "Respond to support tickets", false),
    SUPPORT_TICKET_RESOLVE("Players & Support", "Resolve support tickets", false),
    REWARD_CAMPAIGN_MANAGE("Players & Support", "Manage promotional reward campaigns", true),
    REWARD_GRANT_VIEW("Players & Support", "View promotional reward grants", false),
    FINANCE_DEPOSIT_VIEW("Finance", "View deposit claims and evidence", false),
    FINANCE_DEPOSIT_EVIDENCE_RECORD("Finance", "Record deposit payment evidence", true),
    FINANCE_DEPOSIT_VERIFY("Finance", "Verify deposit evidence", true),
    FINANCE_DEPOSIT_APPROVAL_PREPARE("Finance", "Prepare deposit approval for independent confirmation", true),
    FINANCE_DEPOSIT_CONFIRM("Finance", "Confirm a prepared deposit approval", true),
    FINANCE_DEPOSIT_REJECT("Finance", "Reject deposit claims", true),
    FINANCE_DEPOSIT_POLICY_MANAGE("Finance", "Manage deposit policies and automation", true),
    FINANCE_WITHDRAWAL_VIEW("Finance", "View withdrawal requests", false),
    FINANCE_WITHDRAWAL_PREPARE("Finance", "Prepare an external withdrawal payment", true),
    FINANCE_WITHDRAWAL_CONFIRM("Finance", "Confirm a prepared withdrawal payment", true),
    FINANCE_WITHDRAWAL_REJECT("Finance", "Reject withdrawal requests", true),
    FINANCE_WITHDRAWAL_POLICY_MANAGE("Finance", "Manage withdrawal policies", true),
    FINANCE_TRANSFER_VIEW("Finance", "View wallet transfers", false),
    FINANCE_TRANSFER_POLICY_MANAGE("Finance", "Manage wallet transfer policy", true),
    FINANCE_LEDGER_VIEW("Finance", "View financial ledger reports", false),
    FINANCE_LEDGER_BACKFILL_PREVIEW("Finance", "Preview historical ledger backfills without posting journals", true),
    FINANCE_LEDGER_BACKFILL_PREPARE("Finance", "Prepare an immutable historical ledger backfill plan", true),
    FINANCE_LEDGER_BACKFILL_APPROVE("Finance", "Approve a prepared ledger backfill with reconciliation evidence", true),
    FINANCE_LEDGER_BACKFILL_EXECUTE("Finance", "Execute an approved historical ledger backfill plan", true),
    FINANCE_WALLET_ADJUSTMENT_VIEW("Finance", "View wallet adjustment requests", false),
    FINANCE_WALLET_ADJUSTMENT_REQUEST("Finance", "Submit maker-checker wallet adjustment requests", true),
    FINANCE_WALLET_ADJUSTMENT_APPROVE("Finance", "Approve and post wallet adjustment requests", true),
    FINANCE_WALLET_ADJUSTMENT_REJECT("Finance", "Reject wallet adjustment requests", true),
    FINANCE_PRIZE_CREDIT_CONTROL("Finance", "Manage prize credit controls", true),
    GATEWAY_PROVIDER_VIEW("Payment Gateways", "View payment providers", false),
    GATEWAY_PROVIDER_MANAGE("Payment Gateways", "Manage payment providers", true),
    GATEWAY_RECEIVING_ACCOUNT_VIEW("Payment Gateways", "View receiving accounts", false),
    GATEWAY_RECEIVING_ACCOUNT_MANAGE("Payment Gateways", "Manage receiving accounts", true),
    GATEWAY_RECEIVING_ACCOUNT_ACTIVATE("Payment Gateways", "Activate or change company receiving accounts", true),
    GATEWAY_DEVICE_VIEW("Payment Gateways", "View gateway devices", false),
    GATEWAY_DEVICE_ENROLL("Payment Gateways", "Enroll gateway devices", true),
    GATEWAY_DEVICE_MANAGE("Payment Gateways", "Manage gateway devices", true),
    GATEWAY_DEVICE_REVOKE("Payment Gateways", "Revoke gateway device credentials", true),
    GATEWAY_PAYMENT_VIEW("Payment Gateways", "View received gateway payments", false),
    GATEWAY_EXCEPTION_REVIEW("Payment Gateways", "Review gateway payment exceptions", true),
    GATEWAY_RECONCILIATION_VIEW("Payment Gateways", "View gateway reconciliation results", false),
    GATEWAY_RECONCILIATION_MANAGE("Payment Gateways", "Manage gateway reconciliation", true),
    NOTIFICATION_VIEW("Notifications", "View notification activity", false),
    NOTIFICATION_TEMPLATE_MANAGE("Notifications", "Manage notification templates", false),
    NOTIFICATION_RULE_MANAGE("Notifications", "Manage notification rules", true),
    NOTIFICATION_BROADCAST_MANAGE("Notifications", "Create notification broadcasts", true),
    NOTIFICATION_RETRY("Notifications", "Retry failed notifications", true),
    REPORT_VIEW("Reports & Analytics", "View reports", false),
    REPORT_EXPORT("Reports & Analytics", "Export report data", true),
    REPORT_SCHEDULE_MANAGE("Reports & Analytics", "Manage scheduled reports", false),
    ADMIN_USER_VIEW("Administration", "View staff accounts", false),
    ADMIN_USER_CREATE("Administration", "Create staff accounts", true),
    ADMIN_USER_STATUS_MANAGE("Administration", "Manage staff account status", true),
    ADMIN_ROLE_VIEW("Administration", "View roles and permissions", false),
    ADMIN_ROLE_MANAGE("Administration", "Create and modify permitted roles", true),
    ADMIN_ROLE_ASSIGN("Administration", "Assign roles within the actor's delegation scope", true),
    ADMIN_ROLE_ASSIGN_SENSITIVE("Administration", "Authorize sensitive role assignments", true),
    ADMIN_PLAYER_APP_MANAGE("Administration", "Manage player application content", false),
    ADMIN_APK_MANAGE("Administration", "Publish player application packages", true),
    ADMIN_SCHEDULER_MANAGE("Administration", "Manage scheduled processes", true),
    ADMIN_AUDIT_VIEW("Administration", "View audit history", false);

    private final String domain;
    private final String description;
    private final boolean sensitive;

    StaffPermission(String domain, String description, boolean sensitive) {
        this.domain = domain;
        this.description = description;
        this.sensitive = sensitive;
    }

    public String domain() {
        return domain;
    }

    public String description() {
        return description;
    }

    public boolean sensitive() {
        return sensitive;
    }
}
