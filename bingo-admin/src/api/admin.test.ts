import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  adjustWallet,
  approveDeposit,
  approveWinClaim,
  adminPrizeEntitlement,
  deposits,
  depositStatementEntries,
  remediateDepositReceivingAccount,
  listSessions,
  listRooms,
  login,
  playerWalletTransactions,
  playerVerificationHistory,
  recordPlayerVerificationReview,
  searchPlayerVerifications,
  postDraw,
  createSession,
  updateSession,
  updateSessionState,
  assignSupportTicket,
  replySupportTicket,
  noteSupportTicket,
  updateSupportTicketStatus,
  prizeEntitlements,
  prizeEntitlementsReport,
  rejectDeposit,
  rejectWinClaim,
  sessionDraws,
  sessionDetail,
  searchSessionTicketSessions,
  searchSessionTickets,
  settlePrizeEntitlement,
  verifyDeposit,
  submitWalletAdjustmentRequest,
  walletAdjustmentHistory,
  pendingWalletAdjustmentRequests,
  reviewWalletAdjustmentRequest,
  submitWalletTransfer,
  submitWithdrawalCompletion,
  reviewWithdrawal,
  currentWalletWithdrawalPolicy,
  saveWalletWithdrawalPolicy,
  setWalletWithdrawalPolicyStatus,
  walletWithdrawalPolicyHistory,
  winClaims,
  prizeSettlementPolicy,
  changePrizeSettlementPolicy,
  approvePrizeSettlementResume,
} from "./admin";
import * as adminApi from "./admin";

const httpMock = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  delete: vi.fn(),
}));

vi.mock("./http", () => ({ http: httpMock }));

describe("admin API client", () => {
  beforeEach(() => {
    httpMock.get.mockReset().mockResolvedValue({ data: { result: true } });
    httpMock.post.mockReset().mockResolvedValue({ data: { result: true } });
    httpMock.put.mockReset().mockResolvedValue({ data: { result: true } });
    httpMock.delete.mockReset().mockResolvedValue({ data: { result: true } });
  });

  afterEach(() => vi.clearAllMocks());

  it("loads every room page from the admin endpoint without requesting player access", async () => {
    httpMock.get
      .mockResolvedValueOnce({ data: { content: [{ id: 4, name: "First room" }], last: false } })
      .mockResolvedValueOnce({ data: { content: [{ id: 9, name: "Second room" }], last: true } });

    expect(await listRooms()).toEqual([
      { id: 4, name: "First room" },
      { id: 9, name: "Second room" },
    ]);
    expect(httpMock.get).toHaveBeenCalledTimes(2);
    expect(httpMock.get).toHaveBeenNthCalledWith(1, "/api/v1/admin/rooms", {
      params: { page: 0, size: 100, query: undefined, active: undefined },
    });
    expect(httpMock.get).toHaveBeenNthCalledWith(2, "/api/v1/admin/rooms", {
      params: { page: 1, size: 100, query: undefined, active: undefined },
    });
  });

  it("returns an empty room list when the admin database has no rooms", async () => {
    httpMock.get.mockResolvedValueOnce({ data: { content: [], last: true } });
    expect(await listRooms()).toEqual([]);
    expect(httpMock.get).toHaveBeenCalledTimes(1);
  });

  it("sends admin login credentials only to the login endpoint", async () => {
    const request = { email: "admin@example.test", password: "disposable-test-password" };

    await login(request);

    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/login", request);
  });

  it("uses the admin-only player verification queue and immutable review history routes", async () => {
    await searchPlayerVerifications("player", "IN_REVIEW", 1, 25);
    await playerVerificationHistory(25);
    await recordPlayerVerificationReview(25, {
      status: "VERIFIED",
      reason: "IDENTITY_AND_AGE_CONFIRMED",
    });

    expect(httpMock.get).toHaveBeenNthCalledWith(1, "/api/v1/admin/player-verifications", {
      params: { query: "player", status: "IN_REVIEW", page: 1, size: 25 },
    });
    expect(httpMock.get).toHaveBeenNthCalledWith(
      2,
      "/api/v1/admin/players/25/verification/reviews",
    );
    expect(httpMock.post).toHaveBeenCalledWith(
      "/api/v1/admin/players/25/verification/reviews",
      { status: "VERIFIED", reason: "IDENTITY_AND_AGE_CONFIRMED" },
    );
  });

  it("lists and reviews deposits using the expected routes, payloads, and idempotency headers", async () => {
    await deposits(2, 10, "player", "PENDING");
    await approveDeposit(41, { reviewNote: "Verified", idempotencyKey: "deposit-key" });
    await rejectDeposit(42, { reviewNote: "Unverified" });

    expect(httpMock.get).toHaveBeenCalledWith("/api/v1/admin/deposits", {
      params: { page: 2, size: 10, query: "player", status: "PENDING" },
    });
    expect(httpMock.post).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/deposits/41/approve",
      { reviewNote: "Verified" },
      { headers: { "Idempotency-Key": "deposit-key" } },
    );
    expect(httpMock.post).toHaveBeenNthCalledWith(2, "/api/v1/admin/deposits/42/reject", {
      reviewNote: "Unverified",
    }, { headers: undefined });
  });

  it("uses independent bank evidence and maker-checker wallet adjustment routes", async () => {
    await verifyDeposit(41, 81, "verify-key");
    await submitWalletAdjustmentRequest(6, {
      amount: -12.5,
      currency: "ETB",
      reason: "Correction",
      supportingReference: "CASE-18",
      idempotencyKey: "adjustment-key",
    });
    await walletAdjustmentHistory(6);
    await pendingWalletAdjustmentRequests();
    await reviewWalletAdjustmentRequest(71, "approve", "Checked", "review-key");

    expect(httpMock.post).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/deposits/41/verify",
      { statementEntryId: 81 },
      { headers: { "Idempotency-Key": "verify-key" } },
    );
    expect(httpMock.post).toHaveBeenNthCalledWith(
      2,
      "/api/v1/admin/players/6/wallet-adjustments/requests",
      {
        amount: -12.5,
        currency: "ETB",
        reason: "Correction",
        supportingReference: "CASE-18",
      },
      { headers: { "Idempotency-Key": "adjustment-key" } },
    );
    expect(httpMock.get).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/players/6/wallet-adjustments/requests",
    );
    expect(httpMock.get).toHaveBeenNthCalledWith(2, "/api/v1/admin/wallet-adjustment-requests");
    expect(httpMock.post).toHaveBeenNthCalledWith(
      3,
      "/api/v1/admin/wallet-adjustment-requests/71/approve",
      { reviewNote: "Checked" },
      { headers: { "Idempotency-Key": "review-key" } },
    );
  });

  it("searches paginated statement evidence and records audited legacy account remediation", async () => {
    await depositStatementEntries(41, "BANKREF42", 2, 10);
    await remediateDepositReceivingAccount(41, 7, "EVIDENCE-CASE-83", "remediation-key");

    expect(httpMock.get).toHaveBeenCalledWith(
      "/api/v1/admin/deposits/41/statement-entries",
      { params: { query: "BANKREF42", page: 2, size: 10 } },
    );
    expect(httpMock.post).toHaveBeenCalledWith(
      "/api/v1/admin/deposits/41/receiving-account-remediation",
      { receivingBankAccountId: 7, supportingEvidenceReference: "EVIDENCE-CASE-83" },
      { headers: { "Idempotency-Key": "remediation-key" } },
    );
  });

  it("reviews win claims and lists prize entitlements", async () => {
    await winClaims(1, 15, "claim", "PENDING_REVIEW", "LINE", true);
    await approveWinClaim(21, { reviewNote: "Validated", idempotencyKey: "claim-key" });
    await rejectWinClaim(22, { reviewNote: "Invalid", idempotencyKey: "reject-key" });
    await prizeEntitlements(0, 20, "winner", "PENDING");
    await settlePrizeEntitlement(24, { settlementReference: "PAYOUT-24", settlementNote: "Paid" }, "settlement-key");

    expect(httpMock.get).toHaveBeenNthCalledWith(1, "/api/v1/admin/win-claims", {
      params: {
        page: 1,
        size: 15,
        query: "claim",
        status: "PENDING_REVIEW",
        pattern: "LINE",
        serverValidationPassed: true,
      },
    });

    expect(httpMock.post).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/win-claims/21/approve",
      { reviewNote: "Validated" },
      { headers: { "Idempotency-Key": "claim-key" } },
    );
    expect(httpMock.post).toHaveBeenNthCalledWith(2, "/api/v1/admin/win-claims/22/reject", {
      reviewNote: "Invalid",
    }, { headers: { "Idempotency-Key": "reject-key" } });
    expect(httpMock.get).toHaveBeenNthCalledWith(2, "/api/v1/admin/prize-entitlements", {
      params: { page: 0, size: 20, query: "winner", status: "PENDING" },
    });
    expect(httpMock.post).toHaveBeenLastCalledWith(
      "/api/v1/admin/prize-entitlements/24/settle",
      { settlementReference: "PAYOUT-24", settlementNote: "Paid" },
      { headers: { "Idempotency-Key": "settlement-key" } },
    );
  });

  it("requests a date-, search-, and status-filtered prize entitlement report", async () => {
    await prizeEntitlementsReport("2026-11-01T00:00:00Z", "2026-11-08T00:00:00Z", 2, 50, "winner", "SETTLED");

    expect(httpMock.get).toHaveBeenCalledWith("/api/v1/admin/prize-entitlements/report", {
      params: {
        from: "2026-11-01T00:00:00Z",
        to: "2026-11-08T00:00:00Z",
        query: "winner",
        status: "SETTLED",
        page: 2,
        size: 50,
      },
    });
  });

  it("loads one prize entitlement by its exact identifier", async () => {
    await adminPrizeEntitlement(24);
    expect(httpMock.get).toHaveBeenCalledWith("/api/v1/admin/prize-entitlements/24");
  });

  it("uses authoritative wallet endpoints and sends idempotency keys for money operations", async () => {
    await playerWalletTransactions(6, 3, 25);
    await adjustWallet(6, {
      amount: -20,
      currency: "ETB",
      reason: "Support correction",
      idempotencyKey: "wallet-key",
    });
    await submitWalletTransfer(
      { recipientPhoneNumber: "251911000001", amount: 5, currency: "ETB", note: "Transfer" },
      "transfer-key",
    );

    expect(httpMock.get).toHaveBeenCalledWith("/api/v1/admin/players/6/wallet-transactions", {
      params: { page: 3, size: 25 },
    });
    expect(httpMock.post).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/players/6/wallet-adjustments",
      { amount: -20, currency: "ETB", reason: "Support correction" },
      { headers: { "Idempotency-Key": "wallet-key" } },
    );
    expect(httpMock.post).toHaveBeenNthCalledWith(
      2,
      "/api/v1/wallet/transfers",
      { recipientPhoneNumber: "251911000001", amount: 5, currency: "ETB", note: "Transfer" },
      { headers: { "Idempotency-Key": "transfer-key" } },
    );
  });

  it("queries sessions and draw history and requests a server-selected draw", async () => {
    await listSessions(2, 10, "evening", "LIVE", 3, true);
    await sessionDetail(9);
    await sessionDraws(9, 12);
    await postDraw(9, "draw-key");

    expect(httpMock.get).toHaveBeenNthCalledWith(1, "/api/v1/admin/sessions", {
      params: { page: 2, size: 10, query: "evening", state: "LIVE", roomId: 3, upcoming: true },
    });
    expect(httpMock.get).toHaveBeenNthCalledWith(2, "/api/v1/admin/sessions/9");
    expect(httpMock.get).toHaveBeenNthCalledWith(3, "/api/v1/sessions/9/draws", {
      params: { afterSequence: 12 },
    });
    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/sessions/9/draws", undefined, {
      headers: { "Idempotency-Key": "draw-key" },
    });
  });

  it("sends retained idempotency keys for all retryable Admin session and support mutations", async () => {
    const sessionBody = { sessionName: "Friday", version: 3 };
    const statusBody = { status: "CLOSED", resolutionSummary: "Resolved" };
    await createSession(4, sessionBody, "create-key");
    await updateSession(9, sessionBody, "update-key");
    await updateSessionState(9, "STARTED", 3, "state-key");
    await assignSupportTicket(12, { assignedToUserId: 5 }, "assign-key");
    await replySupportTicket(12, { body: "Reply" }, "reply-key");
    await noteSupportTicket(12, { body: "Note" }, "note-key");
    await updateSupportTicketStatus(12, statusBody, "status-key");

    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/rooms/4/sessions", sessionBody, { headers: { "Idempotency-Key": "create-key" } });
    expect(httpMock.put).toHaveBeenCalledWith("/api/v1/admin/sessions/9", sessionBody, { headers: { "Idempotency-Key": "update-key" } });
    expect(httpMock.put).toHaveBeenCalledWith("/api/v1/admin/sessions/9/state", { state: "STARTED", version: 3 }, { headers: { "Idempotency-Key": "state-key" } });
    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/support/tickets/12/assign", { assignedToUserId: 5 }, { headers: { "Idempotency-Key": "assign-key" } });
    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/support/tickets/12/messages", { body: "Reply" }, { headers: { "Idempotency-Key": "reply-key" } });
    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/support/tickets/12/notes", { body: "Note" }, { headers: { "Idempotency-Key": "note-key" } });
    expect(httpMock.put).toHaveBeenCalledWith("/api/v1/admin/support/tickets/12/status", statusBody, { headers: { "Idempotency-Key": "status-key" } });
  });

  it("searches sessions and their tickets through the support lookup endpoints", async () => {
    await searchSessionTicketSessions("Friday", 1, 15);
    await searchSessionTickets(15, "Alice", 2, 10);

    expect(httpMock.get).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/support/session-tickets/sessions",
      { params: { query: "Friday", page: 1, size: 15 } },
    );
    expect(httpMock.get).toHaveBeenNthCalledWith(
      2,
      "/api/v1/admin/support/session-tickets/sessions/15/tickets",
      { params: { query: "Alice", page: 2, size: 10 } },
    );
  });

  it("records a payout proposal and submits a separate checker decision", async () => {
    const proposal = { transferReference: "bank-ref", reviewNote: "Paid externally", paymentEvidence: "Bank receipt", idempotencyKey: "maker-key" };
    const decision = { reviewNote: "Independently checked", idempotencyKey: "checker-key" };
    await submitWithdrawalCompletion(44, proposal);
    await reviewWithdrawal(44, "complete", decision);

    expect(httpMock.post).toHaveBeenNthCalledWith(1, "/api/v1/admin/wallet/withdrawals/44/completion", {
      transferReference: "bank-ref", reviewNote: "Paid externally", paymentEvidence: "Bank receipt",
    }, { headers: { "Idempotency-Key": "maker-key" } });
    expect(httpMock.post).toHaveBeenNthCalledWith(2, "/api/v1/admin/wallet/withdrawals/44/complete", {
      reviewNote: "Independently checked",
    }, { headers: { "Idempotency-Key": "checker-key" } });
  });

  it("loads, versions, and activates admin withdrawal policies", async () => {
    const policy = { enabled: true, minimumAmount: 25, maximumAmount: 100, dailyAmountLimit: 500, dailyRequestLimit: 4, currency: "ETB", effectiveFrom: "2026-12-03T12:00:00Z", reason: "fixture" };
    await currentWalletWithdrawalPolicy();
    await walletWithdrawalPolicyHistory(1, 10, true);
    await saveWalletWithdrawalPolicy(policy, "save-key");
    await setWalletWithdrawalPolicyStatus(7, false, "status-key");

    expect(httpMock.get).toHaveBeenNthCalledWith(1, "/api/v1/admin/wallet/withdrawals/policy");
    expect(httpMock.get).toHaveBeenNthCalledWith(2, "/api/v1/admin/wallet/withdrawals/policy/history", { params: { page: 1, size: 10, enabled: true } });
    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/wallet/withdrawals/policy", policy, { headers: { "Idempotency-Key": "save-key" } });
    expect(httpMock.put).toHaveBeenCalledWith("/api/v1/admin/wallet/withdrawals/policy/7/status", { enabled: false }, { headers: { "Idempotency-Key": "status-key" } });
  });

  it("loads and changes the Admin prize-settlement policy with idempotency keys", async () => {
    await prizeSettlementPolicy();
    await changePrizeSettlementPolicy("pause", "Operational review", "pause-key");
    await changePrizeSettlementPolicy("resume", "Verified recovery", "resume-key");
    await approvePrizeSettlementResume("resume-id", "Independent approval", "approve-key");
    expect(httpMock.get).toHaveBeenCalledWith("/api/v1/admin/wallet/prize-settlement-policy");
    expect(httpMock.post).toHaveBeenNthCalledWith(1, "/api/v1/admin/wallet/prize-settlement-policy/pause", { reason: "Operational review" }, { headers: { "Idempotency-Key": "pause-key" } });
    expect(httpMock.post).toHaveBeenNthCalledWith(2, "/api/v1/admin/wallet/prize-settlement-policy/resume", { reason: "Verified recovery" }, { headers: { "Idempotency-Key": "resume-key" } });
    expect(httpMock.post).toHaveBeenNthCalledWith(3, "/api/v1/admin/wallet/prize-settlement-policy/resume/resume-id/approve", { reason: "Independent approval" }, { headers: { "Idempotency-Key": "approve-key" } });
  });

  it("requests the remaining admin, player, room, session, and report resources", async () => {
    expect(adminApi.buildQuery()).toEqual({ page: 0, size: 20 });
    expect(adminApi.buildQuery({ page: 3, size: 10 })).toEqual({ page: 3, size: 10 });

    await Promise.all([
      adminApi.batchJobs(),
      adminApi.batchJob("liveDrawSweepJob"),
      adminApi.batchJobExecutions("liveDrawSweepJob", 1, 25),
      adminApi.batchJobExecution("liveDrawSweepJob", 19),
      adminApi.scheduledSessionStartPolicy(),
      adminApi.playerAppSettings(),
      adminApi.playerAnnouncements(),
      adminApi.playerBannerSlides(),
      adminApi.unclaimedWins(),
      adminApi.me(),
      adminApi.dashboardMetrics(),
      adminApi.dashboardTrends(7),
      adminApi.searchPlayers("Ada", 1, 15, "ACTIVE"),
      adminApi.playerDetail(8),
      adminApi.adminSessionDetail(9),
      adminApi.adminTicketDetail(10),
      adminApi.adminWinClaimDetail(11),
      adminApi.playerDeposits(8, 1, 15),
      adminApi.playerSupportTickets(8, 1, 15),
      adminApi.playerTickets(8, 1, 15),
      adminApi.playerWinClaims(8, 1, 15),
      adminApi.lookupWalletRecipient("251911000008"),
      adminApi.listAdminRooms(1, 15, "main", true),
      adminApi.getAdminRoom(12),
      adminApi.liveSessions(),
      adminApi.adminPrizeEntitlement(13),
      adminApi.deposit(14),
      adminApi.depositReceivingAccounts(),
      adminApi.currentSignupRewardSettings(),
      adminApi.signupRewardSettingsHistory(1, 15, "January", true),
      adminApi.signupRewardGrants(1, 15, "Ada"),
      adminApi.promotionalRewardCampaigns(1, 15, "January", true),
      adminApi.promotionalRewardGrants(1, 15, "Ada"),
      adminApi.currentWalletTransferSettings(),
      adminApi.walletTransferSettingsHistory(1, 15, "Ada", true),
      adminApi.currentWalletDepositPolicy(),
      adminApi.walletDepositPolicyHistory(1, 15),
      adminApi.walletTransfers("Ada", "COMPLETED", "251911000001", "251911000002", 1, 15),
      adminApi.walletTransferDetail(15),
      adminApi.auditLogs(1, 15),
      adminApi.searchAuditLogs(1, 15, { action: "UPDATE" }),
      adminApi.auditActivityReport("2026-01-01", "2026-01-31", 1, 15, "Ada"),
      adminApi.sessionActivityReport("2026-01-01", "2026-01-31", 1, 15, "Ada", "LIVE"),
      adminApi.playerVerificationReport("2026-01-01", "2026-01-31", 1, 15, "Ada", "VERIFIED"),
      adminApi.depositReport("2026-01-01", "2026-01-31", 1, 15, "Ada", "PENDING"),
      adminApi.auditLogDetail(16),
      adminApi.reviewQueue(1, 15),
      adminApi.adminUsers(1, 15, "Ada", "ACTIVE"),
      adminApi.refreshAdminUserProfile(),
      adminApi.supportTickets("Ada", "OPEN", "GENERAL", "5", "HIGH", 1, 15),
      adminApi.supportTicketReport("2026-01-01", "2026-01-31", 1, 15, "Ada", "OPEN"),
      adminApi.supportAssignees(),
      adminApi.supportTicketDetail(17),
    ]);

    expect(httpMock.get.mock.calls.map(([url]) => url)).toEqual(expect.arrayContaining([
      "/api/v1/admin/batch-jobs",
      "/api/v1/admin/batch-jobs/liveDrawSweepJob",
      "/api/v1/admin/batch-jobs/liveDrawSweepJob/executions",
      "/api/v1/admin/batch-jobs/liveDrawSweepJob/executions/19",
      "/api/v1/admin/game-policy/scheduled-start",
      "/api/v1/admin/player-app/content",
      "/api/v1/admin/player-app/messages",
      "/api/v1/admin/player-app/banners",
      "/api/v1/admin/unclaimed-wins",
      "/api/v1/me",
      "/api/v1/admin/dashboard/metrics",
      "/api/v1/admin/dashboard/trends",
      "/api/v1/admin/players",
      "/api/v1/admin/players/8",
      "/api/v1/admin/sessions/9",
      "/api/v1/admin/tickets/10",
      "/api/v1/admin/win-claims/11",
      "/api/v1/admin/players/8/deposits",
      "/api/v1/admin/players/8/support-tickets",
      "/api/v1/admin/players/8/tickets",
      "/api/v1/admin/players/8/win-claims",
      "/api/v1/wallet/transfers/recipient",
      "/api/v1/admin/rooms",
      "/api/v1/admin/rooms/12",
      "/api/v1/admin/sessions/live",
      "/api/v1/admin/prize-entitlements/13",
      "/api/v1/admin/deposits/14",
      "/api/v1/admin/deposit-bank-accounts",
      "/api/v1/admin/wallet/signup-rewards/settings",
      "/api/v1/admin/wallet/signup-rewards/settings/history",
      "/api/v1/admin/wallet/signup-rewards/grants",
      "/api/v1/admin/wallet/signup-rewards/campaigns",
      "/api/v1/admin/wallet/signup-rewards/promotional-grants",
      "/api/v1/admin/wallet/transfers/settings",
      "/api/v1/admin/wallet/transfers/settings/history",
      "/api/v1/admin/wallet/deposit-policy",
      "/api/v1/admin/wallet/deposit-policy/history",
      "/api/v1/admin/wallet/transfers",
      "/api/v1/admin/wallet/transfers/15",
      "/api/v1/admin/audit-logs",
      "/api/v1/admin/reports/audit-activity",
      "/api/v1/admin/reports/sessions",
      "/api/v1/admin/player-verifications/report",
      "/api/v1/admin/deposits/report",
      "/api/v1/admin/audit-logs/16",
      "/api/v1/admin/review-queue",
      "/api/v1/admin/users",
      "/api/v1/auth/me",
      "/api/v1/admin/support/tickets",
      "/api/v1/admin/support/tickets/report",
      "/api/v1/admin/support/tickets/assignees",
      "/api/v1/admin/support/tickets/17",
    ]));
  });

  it("sends remaining admin mutations to the expected routes with their request data", async () => {
    const announcement = {
      titleEn: "Announcement",
      titleAm: null,
      bodyEn: "Details",
      bodyAm: null,
      imageUrl: null,
      published: true,
      showInCarousel: false,
      displayOrder: 1,
    };
    const appSettings = {
      bannerTitleEn: "Welcome",
      bannerTitleAm: null,
      bannerBodyEn: "Play bingo",
      bannerBodyAm: null,
      bannerImageUrl: null,
      termsUrl: null,
      telegramUrl: null,
      tiktokUrl: null,
      supportPhoneNumbers: null,
    };
    const user = {
      displayName: "Operator",
      email: "operator@example.test",
      phoneNumber: null,
      status: "ACTIVE",
      roles: ["SUPPORT"],
    };

    await Promise.all([
      adminApi.previewBatchJobSchedule("unclaimedWinReportJob", 600, "preview-key"),
      adminApi.updateBatchJobSchedule("unclaimedWinReportJob", 900, "schedule-key"),
      adminApi.updateBatchJobEnabled("unclaimedWinReportJob", false, "enabled-key"),
      adminApi.runBatchJob("unclaimedWinReportJob", "run-key"),
      adminApi.restartBatchExecution(19, "restart-key"),
      adminApi.updateScheduledSessionStartPolicy(15, "Reason", 2, "policy-key"),
      adminApi.savePlayerAppSettings(appSettings),
      adminApi.createPlayerAnnouncement(announcement),
      adminApi.updatePlayerAnnouncement(18, announcement),
      adminApi.deletePlayerAnnouncement(18),
      adminApi.uploadPlayerBannerImage(18, new File(["image"], "banner.png", { type: "image/png" })),
      adminApi.activateAdminAccount({ token: "activation-token", newPassword: "temporary-password" }),
      adminApi.changeAdminPassword({ currentPassword: "current-password", newPassword: "new-password" }),
      adminApi.updatePlayerStatus(8, "SUSPENDED", "Review"),
      adminApi.updateMyPreferences({ preferredLanguage: "am", preferredCalendar: "ethiopian" }),
      adminApi.updateMyProfile({ displayName: "Operator", phoneNumber: "251911000008" }),
      adminApi.createAdminUser(user),
      adminApi.resendAdminUserActivation(18),
      adminApi.resetAdminUserPassword(18),
      adminApi.resetAdminAccountPassword({ token: "reset-token", newPassword: "replacement-password" }),
      adminApi.validateAdminPasswordResetToken("reset-token"),
      adminApi.updateAdminUser(18, user),
      adminApi.createRoom({ name: "Test room" }),
      adminApi.updateRoom(12, { name: "Updated room" }),
      adminApi.setSignupRewardPolicyStatus(4, false),
      adminApi.setWalletTransferPolicyStatus(5, false),
      adminApi.setWalletWithdrawalPolicyStatus(6, false, "withdrawal-key"),
      adminApi.saveWalletDepositPolicy({ maximumAmount: "500.00", reason: "Updated limit" }, "deposit-key"),
      adminApi.awardPromotionalReward(4, 8),
    ]);

    expect(httpMock.post.mock.calls.map(([url]) => url)).toEqual(expect.arrayContaining([
      "/api/v1/admin/batch-jobs/unclaimedWinReportJob/schedule-preview",
      "/api/v1/admin/batch-jobs/unclaimedWinReportJob/run",
      "/api/v1/admin/batch-jobs/executions/19/restart",
      "/api/v1/admin/player-app/messages",
      "/api/v1/admin/player-app/messages/18/image",
      "/api/v1/admin/activate",
      "/api/v1/admin/users",
      "/api/v1/admin/reset-password",
      "/api/v1/admin/reset-password/validate",
      "/api/v1/admin/wallet/signup-rewards/grants",
    ]));
    expect(httpMock.post).toHaveBeenCalledWith("/api/v1/admin/reset-password/validate", {
      token: "reset-token",
    });
    expect(httpMock.put.mock.calls.map(([url]) => url)).toEqual(expect.arrayContaining([
      "/api/v1/admin/batch-jobs/unclaimedWinReportJob/schedule",
      "/api/v1/admin/batch-jobs/unclaimedWinReportJob/enabled",
      "/api/v1/admin/game-policy/scheduled-start",
      "/api/v1/admin/player-app/content",
      "/api/v1/admin/player-app/messages/18",
      "/api/v1/admin/me/password",
      "/api/v1/admin/players/8/status",
      "/api/v1/me/preferences",
      "/api/v1/me/profile",
      "/api/v1/admin/users/18",
      "/api/v1/admin/rooms/12",
      "/api/v1/admin/wallet/signup-rewards/settings/4/status",
      "/api/v1/admin/wallet/transfers/settings/5/status",
      "/api/v1/admin/wallet/withdrawals/policy/6/status",
    ]));
    expect(httpMock.delete).toHaveBeenCalledWith("/api/v1/admin/player-app/messages/18");
  });

});
