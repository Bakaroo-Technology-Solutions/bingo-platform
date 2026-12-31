import { http, publicHttp } from './http';
import type { PageResponse } from './types';

export type ReportCategory = 'OPERATIONS' | 'SECURITY' | 'GAMES' | 'FINANCE' | 'PLAYERS' | 'PAYMENTS' | 'PRIZES' | 'SUPPORT';
export interface ReportDefinition {
  id: string; name: string; description: string; category: ReportCategory;
  columns: { key: string; label: string; dataType: string; format: string | null; sensitive: boolean; currencyField: string | null }[];
  filters: { key: string; label: string; dataType: string; required: boolean; allowedValues: string[] }[];
  supportedDateFields: string[]; summaryMetrics: { key: string; label: string; description: string; dataType: string }[];
  sortableColumns: string[]; groupableColumns: string[]; exportFormats: string[];
  drillDownTemplate: string | null; executable: boolean; maximumPeriodDays: number; maximumPageSize: number;
}

export interface AdminAccountActivationValidationResponse {
  onboardingState: "PENDING_ROLE_ASSIGNMENT" | "AWAITING_INDEPENDENT_APPROVAL" | "READY_FOR_ACTIVATION";
}
export interface ReportExecutionRequest {
  from: string; to: string; dateField?: string; timezone: string; filters: Record<string, string>;
  page: number; pageSize: number; sortBy?: string; sortDirection?: 'ASC' | 'DESC'; groupBy?: string;
}
export interface ReportExecutionResponse {
  reportId: string; generatedAt: string; reportingTimezone: string; page: number; pageSize: number;
  totalRows: number; executionTimeMillis: number; summary: Record<string, unknown>; rows: Record<string, unknown>[];
}

export async function cancelStaffRoleAccessRequest(
  requestId: number,
  request: { expectedRequestVersion: number; reason: string },
) {
  const { data } = await http.post<StaffRoleAccessRequestResponse>(
    `/api/v1/admin/roles/access-requests/${requestId}/cancel`,
    request,
  );
  return data;
}

export interface PaymentGatewayDailyReconciliationResponse {
  reportId: number | null;
  businessDate: string;
  businessTimezone: string;
  periodStartUtc: string;
  periodEndUtc: string;
  status: string;
  providerEvidenceCount: number;
  gatewayEventCount: number;
  matchedDepositCount: number;
  verifiedDepositCount: number;
  walletCreditCount: number;
  ledgerEntryCount: number;
  openExceptionCount: number;
  providerAmount: string | number;
  gatewayAmount: string | number;
  verifiedAmount: string | number;
  walletCreditAmount: string | number;
  ledgerAmount: string | number;
  generatedAt: string | null;
  categories: Array<{ code: string; recordCount: number; amount: string | number }>;
  findings: Array<{ code: string; recordCount: number; amount: string | number }>;
}

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
  user: AdminUserProfile;
}

export async function paymentGatewayDailyReconciliation(date?: string, reportTimezone?: string) {
  const { data } = await http.get<PaymentGatewayDailyReconciliationResponse>(
    "/api/v1/admin/payment-gateway/reconciliation/daily-report",
    { params: { date, reportTimezone } },
  );
  return data;
}

export async function runPaymentGatewayDailyReconciliation(date?: string) {
  await http.post(
    "/api/v1/admin/payment-gateway/reconciliation/daily-report/run",
    null,
    { params: { date } },
  );
}

export interface AdminUserProfile {
  id: number;
  displayName: string;
  email: string | null;
  phoneNumber: string | null;
  roles: "PLAYER"[];
  staffRoles?: string[];
  effectivePermissions?: string[];
  status: string;
  createdAt: string;
  updatedAt: string;
  mustChangePassword?: boolean;
  preferredLanguage?: string;
  preferredCalendar?: string;
}

export interface ScheduledSessionStartPolicyResponse {
  gracePeriodMinutes: number;
  minimumTicketSalesPercentage: number;
  version: number;
  reason: string;
  changedByUserId: number | null;
  changedAt: string;
}

export interface PrizeCreditControlResponse {
  creditingEnabled: boolean;
  version: number;
  updatedBy: number | null;
  updatedAt: string;
  updateReason: string | null;
}

export interface PrivateGamePolicyResponse {
  winnerPayoutPercentage: number | string;
  minimumPlatformFee: number | string;
  minimumTicketPrice?: number | string;
  version: number;
  reason: string;
  changedByUserId: number | null;
  changedAt: string;
}

export interface PrivateGamePolicyItemResponse {
  id: number;
  winnerPayoutPercentage: number | string;
  minimumPlatformFee: number | string;
  status: "DRAFT" | "ACTIVE" | "INACTIVE";
  version: number;
  reason: string;
  createdAt: string;
  activatedAt: string | null;
}

export interface GameDrawPolicyRequest {
  standardIntervalSeconds: number;
  periodicPauseEnabled: boolean;
  callsBetweenPauses: number;
  periodicPauseIntervalSeconds: number;
  claimWindowSeconds: number;
  effectiveAt: string;
  reason: string;
}

export interface GameDrawPolicyValidationResponse {
  valid: boolean;
  errors: string[];
  estimatedDurationSeconds: number;
}

export interface GameDrawPolicyVersionResponse {
  version: number;
  standardIntervalSeconds: number;
  periodicPauseEnabled: boolean;
  callsBetweenPauses: number;
  periodicPauseIntervalSeconds: number;
  claimWindowSeconds: number;
  effectiveAt: string;
  status: "DRAFT" | "SCHEDULED" | "ACTIVE" | "INACTIVE";
  reason: string;
  createdByUserId: number | null;
  createdByDisplayName: string | null;
  createdAt: string;
  activatedByUserId: number | null;
  activatedByDisplayName: string | null;
  activatedAt: string | null;
  statusChangedByUserId: number | null;
  statusChangedByDisplayName: string | null;
  statusChangedAt: string;
}

export interface GameDrawPolicyOverviewResponse {
  current: GameDrawPolicyVersionResponse;
  scheduled: GameDrawPolicyVersionResponse | null;
}

export async function gameDrawPolicy() {
  const { data } = await http.get<GameDrawPolicyOverviewResponse>("/api/v1/admin/game-policy/draw");
  return data;
}

export async function gameDrawPolicyHistory() {
  const { data } = await http.get<GameDrawPolicyVersionResponse[]>("/api/v1/admin/game-policy/draw/history");
  return data;
}

export async function validateGameDrawPolicy(request: GameDrawPolicyRequest) {
  const { data } = await http.post<GameDrawPolicyValidationResponse>(
    "/api/v1/admin/game-policy/draw/validate",
    request,
  );
  return data;
}

export async function createGameDrawPolicy(request: GameDrawPolicyRequest, idempotencyKey: string) {
  const { data } = await http.post<GameDrawPolicyVersionResponse>(
    "/api/v1/admin/game-policy/draw/versions",
    request,
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function activateGameDrawPolicy(version: number, idempotencyKey: string) {
  const { data } = await http.post<GameDrawPolicyVersionResponse>(
    `/api/v1/admin/game-policy/draw/versions/${version}/activate`,
    null,
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function privateGamePolicy() {
  const { data } = await http.get<PrivateGamePolicyResponse>("/api/v1/admin/game-policy/private-games");
  return data;
}

export async function privateGamePolicyHistory(page = 0, size = 20) {
  const { data } = await http.get<PageResponse<PrivateGamePolicyItemResponse>>(
    "/api/v1/admin/game-policy/private-games/history",
    { params: { page, size } },
  );
  return data;
}

export async function createPrivateGamePolicy(
  winnerPayoutPercentage: number | string,
  minimumPlatformFee: number | string,
  reason: string,
  idempotencyKey: string,
) {
  const { data } = await http.post<PrivateGamePolicyItemResponse>(
    "/api/v1/admin/game-policy/private-games/policies",
    { winnerPayoutPercentage, minimumPlatformFee, reason },
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function activatePrivateGamePolicy(
  policyId: number,
  version: number,
  idempotencyKey: string,
) {
  const { data } = await http.post<PrivateGamePolicyItemResponse>(
    `/api/v1/admin/game-policy/private-games/policies/${policyId}/activate`,
    { version },
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function deactivatePrivateGamePolicy(
  policyId: number,
  version: number,
  idempotencyKey: string,
) {
  const { data } = await http.post<PrivateGamePolicyItemResponse>(
    `/api/v1/admin/game-policy/private-games/policies/${policyId}/deactivate`,
    { version },
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function scheduledSessionStartPolicy() {
  const { data } = await http.get<ScheduledSessionStartPolicyResponse>("/api/v1/admin/game-policy/scheduled-start");
  return data;
}

export async function updateScheduledSessionStartPolicy(
  gracePeriodMinutes: number,
  minimumTicketSalesPercentage: number,
  reason: string,
  version: number,
  idempotencyKey: string,
) {
  const { data } = await http.put<ScheduledSessionStartPolicyResponse>(
    "/api/v1/admin/game-policy/scheduled-start",
    { gracePeriodMinutes, minimumTicketSalesPercentage, reason, version },
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function prizeCreditControl() {
  const { data } = await http.get<PrizeCreditControlResponse>(
    "/api/v1/admin/game-policy/prize-credit-control",
  );
  return data;
}

export async function updatePrizeCreditControl(creditingEnabled: boolean, reason: string) {
  const { data } = await http.put<PrizeCreditControlResponse>(
    "/api/v1/admin/game-policy/prize-credit-control",
    { creditingEnabled, reason },
  );
  return data;
}

export interface MeResponse {
  user: AdminUserProfile;
}

export interface PlayerAppSettingsResponse {
  bannerTitleEn: string | null;
  bannerTitleAm: string | null;
  bannerBodyEn: string | null;
  bannerBodyAm: string | null;
  bannerImageUrl: string | null;
  termsUrl: string | null;
  telegramUrl: string | null;
  tiktokUrl: string | null;
  supportPhoneNumbers: string | null;
  updatedAt: string;
}

export interface PlayerApkReleaseResponse {
  enabled: boolean;
  available: boolean;
  downloadUrl: string | null;
  fileName: string | null;
  sizeBytes: number;
  sha256: string | null;
  uploadedAt: string | null;
}

export interface PlayerAnnouncementResponse {
  id: number;
  titleEn: string;
  titleAm: string | null;
  bodyEn: string;
  bodyAm: string | null;
  imageUrl: string | null;
  published: boolean;
  showInCarousel: boolean;
  displayOrder: number;
  read: boolean;
  createdAt: string;
  updatedAt: string;
}

export type PlayerAppSettingsRequest = Omit<PlayerAppSettingsResponse, "updatedAt">;
export interface PlayerSessionDurationResponse {
  durationHours: number;
  updatedAt: string;
}
export type PlayerAnnouncementRequest = Pick<PlayerAnnouncementResponse,
  "titleEn" | "titleAm" | "bodyEn" | "bodyAm" | "imageUrl" | "published" | "showInCarousel" | "displayOrder">;

export async function playerAppSettings() {
  const { data } = await http.get<PlayerAppSettingsResponse>("/api/v1/admin/player-app/content");
  return data;
}

export async function savePlayerAppSettings(body: PlayerAppSettingsRequest) {
  const { data } = await http.put<PlayerAppSettingsResponse>("/api/v1/admin/player-app/content", body);
  return data;
}

export async function playerSessionDuration() {
  const { data } = await http.get<PlayerSessionDurationResponse>("/api/v1/admin/player-app/session-duration");
  return data;
}

export async function savePlayerSessionDuration(durationHours: number) {
  const { data } = await http.put<PlayerSessionDurationResponse>(
    "/api/v1/admin/player-app/session-duration",
    { durationHours },
  );
  return data;
}

export async function playerAnnouncements() {
  const { data } = await http.get<PlayerAnnouncementResponse[]>("/api/v1/admin/player-app/messages");
  return data;
}

export async function playerBannerSlides() {
  const { data } = await http.get<PlayerAnnouncementResponse[]>("/api/v1/admin/player-app/banners");
  return data;
}

export async function createPlayerAnnouncement(body: PlayerAnnouncementRequest) {
  const { data } = await http.post<PlayerAnnouncementResponse>("/api/v1/admin/player-app/messages", body);
  return data;
}

export async function updatePlayerAnnouncement(id: number, body: PlayerAnnouncementRequest) {
  const { data } = await http.put<PlayerAnnouncementResponse>(`/api/v1/admin/player-app/messages/${id}`, body);
  return data;
}

export async function deletePlayerAnnouncement(id: number) {
  await http.delete(`/api/v1/admin/player-app/messages/${id}`);
}

export async function uploadPlayerBannerImage(id: number, file: File) {
  const form = new FormData();
  form.append("file", file);
  const { data } = await http.post<PlayerAnnouncementResponse>(
    `/api/v1/admin/player-app/messages/${id}/image`,
    form,
  );
  return data;
}

export async function playerApkRelease() {
  const { data } = await http.get<PlayerApkReleaseResponse>("/api/v1/admin/player-app/apk");
  return data;
}

export async function uploadPlayerApk(file: File, onProgress?: (percentage: number) => void) {
  const form = new FormData();
  form.append("file", file);
  const { data } = await http.post<PlayerApkReleaseResponse>(
    "/api/v1/admin/player-app/apk",
    form,
    {
      timeout: 3600000,
      onUploadProgress: event => {
        if (event.total) onProgress?.(Math.round((event.loaded / event.total) * 100));
      },
    },
  );
  return data;
}

export interface AdminDashboardMetricsResponse {
  generatedAt: string;
  businessTimezone: string;
  activePlayers: number;
  openDepositReviews: number | null;
  pendingDepositReviews: number | null;
  depositsAwaitingConfirmation: number | null;
  openWinClaims: number | null;
  activeSessions: number;
  playerWalletBalanceTotal: number | string | null;
  pendingWithdrawals: number | null;
  withdrawalsAwaitingConfirmation: number | null;
  supportTicketsNeedingResponse: number | null;
}

export interface DailyTrendPoint {
  date: string;
  count: number;
}

export interface AdminDashboardTrendsResponse {
  businessTimezone: string;
  playerRegistrations: DailyTrendPoint[];
  supportTicketsCreated: DailyTrendPoint[];
}

export interface DashboardAnalyticsDay {
  date: string;
  newRegistrations: number | null;
  participatingPlayers: number | null;
  sessionsCompleted: number | null;
  ticketsSold: number | null;
}

export interface DashboardAnalyticsResponse {
  generatedAt: string;
  businessTimezone: string;
  days: 7 | 30 | 90;
  totalRegisteredPlayers: number;
  activePlayerAccounts: number;
  suspendedPlayerAccounts: number;
  newRegistrationsToday: number;
  participatingPlayersToday: number;
  daily: DashboardAnalyticsDay[];
}

export interface DashboardFinancialTrendDay {
  date: string;
  verifiedDeposits: string | number | null;
  completedWithdrawals: string | number | null;
  ticketSales: string | number | null;
  prizesPaid: string | number | null;
}

export interface DashboardFinancialTrendsResponse {
  generatedAt: string;
  businessTimezone: string;
  currency: string;
  days: 7 | 30 | 90;
  daily: DashboardFinancialTrendDay[];
}

export interface DashboardGameSessionResponse {
  id: number;
  sessionName: string;
  roomName: string;
  state: string;
  scheduledStartAt: string;
  startedAt: string | null;
  ticketPrice: number | string;
  currency: string;
  ticketCount: number;
  sessionCapacity: number;
  drawCount: number;
  ticketSalesStatus: "OPEN" | "CLOSED" | "SOLD_OUT" | "NOT_OPEN";
}

export interface DashboardGameOperationsResponse {
  generatedAt: string;
  businessTimezone: string;
  activeSessions: number;
  upcomingSessions: number;
  sessionsAwaitingSettlement: number;
  sessionsWithOpenTicketSales: number;
  sessionsCompletedToday: number;
  sessionsCancelledToday: number;
  ticketsSoldToday: number;
  liveSessions: DashboardGameSessionResponse[];
  upcomingSessionList: DashboardGameSessionResponse[];
}

export interface DashboardFinancialMetric {
  count: number;
  amount: string | number;
}

export interface DashboardFinancialOverviewResponse {
  generatedAt: string;
  businessTimezone: string;
  currency: string;
  verifiedDepositsToday: DashboardFinancialMetric;
  completedWithdrawalsToday: DashboardFinancialMetric;
  ticketSalesToday: DashboardFinancialMetric;
  prizesPaidToday: DashboardFinancialMetric;
  refundsToday: DashboardFinancialMetric;
  pendingWithdrawals: DashboardFinancialMetric;
  playerWalletBalance: string | number;
  transferableWalletBalance: string | number;
  promotionalWalletBalance: string | number;
  grossGamingRevenue: string | number;
  grossGamingRevenueBasis: string;
}

export type DashboardSystemHealthCategory = "HEALTHY" | "WARNING" | "CRITICAL" | "UNKNOWN";

export interface DashboardSystemHealthIndicator {
  id: string;
  category: DashboardSystemHealthCategory;
  state: string | null;
  count: number | null;
  lastObservedAt: string | null;
  href: string | null;
}

export interface DashboardSystemHealthResponse {
  generatedAt: string;
  indicators: DashboardSystemHealthIndicator[];
}

export interface ScheduledProcessItemResponse {
  id: string;
  name: string;
  enabled: boolean;
  adminControllable: boolean;
  status: "DISABLED" | "RUNNING" | "FAILED" | "WAITING" | "OVERDUE" | "STALE" | "HEALTHY" | "DEGRADED";
  intervalMillis: number;
  nextExpectedAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  lastSucceededAt: string | null;
  lastFailedAt: string | null;
  lastFailure: string | null;
  durationMillis: number | null;
  recordsProcessed: number | null;
  backlog: number | null;
  consecutiveFailures: number;
  updatedByUserId: number | null;
  configurationUpdatedAt: string | null;
  configurationReason: string | null;
  automaticClaimSweep: AutomaticClaimSweepMetricsResponse | null;
}

export interface AutomaticClaimSessionFailureResponse {
  sessionId: number;
  consecutiveFailures: number;
  firstFailedAt: string;
  lastFailedAt: string;
  lastDrawSequence: number | null;
  eligibleClaimsAwaitingCreation: number | null;
  errorCode: string;
  description: string;
  durationMillis: number;
}

export interface AutomaticClaimSweepMetricsResponse {
  status: "HEALTHY" | "DEGRADED" | "FAILED" | "DISABLED" | "NOT_STARTED";
  sessionsEvaluated: number;
  successfulSessionEvaluations: number;
  failedSessionEvaluations: number;
  automaticClaimsCreated: number;
  ticketsEvaluated: number;
  eligibleClaimsAwaitingCreation: number | null;
  incompleteClosedSessionSweeps: number;
  oldestOutstandingAutomaticClaimAt: string | null;
  oldestOutstandingAutomaticClaimAgeMillis: number | null;
  lastSuccessfulProcessingAt: string | null;
  processingDelayMillis: number | null;
  durationMillis: number | null;
  lastEvaluatedDrawSequence: number;
  pendingHistoricalClaimRecoveryCount: number;
  failedSessionCount: number;
  persistentFailureSessionCount: number;
  failedSessions: AutomaticClaimSessionFailureResponse[];
}

export interface ScheduledProcessesResponse {
  generatedAt: string;
  processes: ScheduledProcessItemResponse[];
}

export interface ScheduledProcessControlRequest {
  enabled: boolean;
  reason: string;
}

export interface ScheduledProcessControlResponse {
  processId: string;
  enabled: boolean;
  version: number;
  updatedByUserId: number | null;
  updatedAt: string;
  reason: string;
}

export interface AdminPlayerSummaryResponse {
  id: number;
  displayName: string;
  normalizedPhone: string;
  roles: "PLAYER"[];
  status: string;
  createdAt: string;
  updatedAt: string;
  walletTransactionCount: number;
  depositClaimCount: number;
  supportTicketCount: number;
}

export type PlayerVerificationStatus =
  | "NOT_REVIEWED"
  | "IN_REVIEW"
  | "VERIFIED"
  | "NEEDS_INFORMATION"
  | "REJECTED";

export type PlayerVerificationReason =
  | "REVIEW_STARTED"
  | "IDENTITY_AND_AGE_CONFIRMED"
  | "INFORMATION_REQUIRED"
  | "IDENTITY_MISMATCH"
  | "AGE_NOT_VERIFIED"
  | "OTHER";

export interface PlayerVerificationQueueItemResponse {
  playerId: number;
  displayName: string;
  phoneNumber: string;
  accountStatus: string;
  verificationStatus: PlayerVerificationStatus;
  verificationReason: PlayerVerificationReason | null;
  reviewedByUserId: number | null;
  reviewedAt: string | null;
  createdAt: string;
}

export interface PlayerVerificationReviewResponse {
  id: number;
  playerId: number;
  reviewerUserId: number;
  status: PlayerVerificationStatus;
  reason: PlayerVerificationReason;
  reviewedAt: string;
}

export interface DepositReportResponse {
  id: number;
  playerId: number;
  submittedCashAmount: string | number;
  calculatedCreditAmount: string | number;
  currency: string;
  status: string;
  submittedAt: string;
  verifiedAt: string | null;
  reviewedAt: string | null;
}

export interface AdminPlayerDetailResponse {
  id: number;
  displayName: string;
  normalizedPhone: string;
  email: string | null;
  roles: "PLAYER"[];
  status: string;
  createdAt: string;
  updatedAt: string;
  walletCurrency: string | null;
  walletAvailableBalance: string | number | null;
  walletPromotionalBalance: string | number | null;
  walletTransactionCount: number;
  depositClaimCount: number;
  supportTicketCount: number;
  ticketCount: number;
  winClaimCount: number;
}

export interface PlayerStatusResponse {
  playerId: number;
  status: string;
  updatedAt: string;
}

export interface AdminSessionSummaryResponse {
  id: number;
  version: number;
  roomId: number;
  roomName: string;
  sessionName: string;
  state: string;
  scheduledStartAt: string;
  ticketSalesCutoffAt?: string | null;
  startedAt: string | null;
  endedAt: string | null;
  ticketPrice: number | string;
  prizePercentage: number | string;
  currency: string;
  sessionCapacity: number;
  ticketCount: number;
  drawCount: number;
  payoutsEnabled?: boolean;
  winClaimCount: number;
  supportTicketCount: number;
  configuredPrizes?: BingoPatternConfig[];
}

export interface AdminSessionTicketResponse {
  ticketId: number;
  sessionId: number;
  playerId: number;
  playerName: string;
  playerPhone: string | null;
  publicTicketCode: string;
  purchasedAt: string;
}

export interface AdminReviewQueueItemResponse {
  id: number;
  queueType: string;
  title: string;
  status: string;
  priority: string;
  requesterUserId: number | null;
  assignedToUserId: number | null;
  linkedEntityId: number | null;
  linkedEntityType: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface UserSummaryResponse {
  id: number;
  displayName: string;
  email: string;
  phoneNumber: string | null;
  roles: "PLAYER"[];
  identityType: "STAFF" | "PLAYER" | "MIGRATION_HOLD";
  onboardingState: "PENDING_ROLE_ASSIGNMENT" | "AWAITING_INDEPENDENT_APPROVAL" | "READY_FOR_ACTIVATION" | "ACTIVE" | "SUSPENDED" | "DISABLED";
  staffRoles: string[];
  effectivePermissions: string[];
  securityTokenVersion: number;
  status: string;
  createdAt: string;
  updatedAt: string;
  lastLoginAt?: string | null;
  createdByDisplayName?: string | null;
  updatedByDisplayName?: string | null;
  activationEmailStatus?: "NOT_SENT" | "UNKNOWN" | "SENDING" | "SENT" | "FAILED";
  activationEmailSentAt?: string | null;
  activationEmailStatusUpdatedAt?: string | null;
  passwordResetEmailStatus?: "NOT_REQUESTED" | "SENDING" | "SENT" | "FAILED";
  passwordResetEmailStatusUpdatedAt?: string | null;
}

export interface AdminUserCreateRequest {
  displayName: string;
  email: string;
  phoneNumber: string | null;
  status: string;
}

export interface AdminUserUpdateRequest {
  displayName: string;
  email: string;
  phoneNumber: string | null;
  status: string;
}

export interface SupportMessageResponse {
  id: number;
  authorUserId: number;
  body: string;
  createdAt: string;
}

export interface InternalNoteResponse {
  id: number;
  authorUserId: number;
  body: string;
  createdAt: string;
}

export interface SupportTicketSummaryResponse {
  id: number;
  ticketNumber: string;
  requesterUserId: number;
  subject: string;
  category: string;
  priority: string;
  status: string;
  assignedToUserId: number | null;
  linkedEntityType: string | null;
  linkedEntityId: number | null;
  createdAt: string;
  updatedAt: string;
}

export interface SupportAssigneeResponse {
  userId: number;
  displayName: string;
  staffRoles: string[];
}

export interface SupportTicketResponse {
  id: number;
  ticketNumber: string;
  requesterUserId: number;
  requesterDisplayName: string;
  subject: string;
  description: string;
  category: string;
  priority: string;
  status: string;
  linkedEntityType: string | null;
  linkedEntityId: number | null;
  linkedEntityReference: string | null;
  assignedToUserId: number | null;
  resolutionSummary: string | null;
  createdAt: string;
  updatedAt: string;
  messages: SupportMessageResponse[];
  internalNotes: InternalNoteResponse[];
}

export interface SupportTicketAssignmentRequest {
  assignedToUserId: number;
}

export interface SupportTicketStatusUpdateRequest {
  status: string;
  resolutionSummary?: string | null;
}

export interface SupportTicketMessageRequest {
  body: string;
}

export interface SupportTicketCreateRequest {
  subject: string;
  description: string;
  category: string;
  priority: string;
  linkedEntityType?: string | null;
  linkedEntityId?: number | null;
  linkedEntityReference?: string | null;
}

export interface AdminAuditLogSummaryResponse {
  id: number;
  actorUserId: number | null;
  actorDisplayName: string | null;
  action: string;
  targetType: string;
  targetId: number | null;
  reason: string | null;
  operationId: string | null;
  createdAt: string;
}

export interface AuditLogSearchFilters {
  query?: string;
  actorUserId?: number;
  auditLogId?: number;
  action?: string;
  targetType?: string;
  targetId?: number;
  operationId?: string;
  from?: string;
  to?: string;
}

export interface AdminAuditLogDetailResponse extends AdminAuditLogSummaryResponse {
  metadataJson: string | null;
}

export interface BingoPatternConfig {
  prizeType: string;
  amount: number | string;
  settlementPath: string;
}

export interface BingoRoomResponse {
  id: number;
  version?: number;
  name: string;
  description: string | null;
  ticketPrice: number | string;
  prizePercentage: number | string;
  currency: string;
  timezone: string;
  scheduleRule: string;
  sessionCapacity: number;
  maxTicketsPerPlayer: number;
  ticketSalesCloseOnSessionStart: boolean;
  allowMultipleWinnersPerPrize: boolean;
  active: boolean;
  configuredPatterns: string[];
  configuredPrizes: BingoPatternConfig[];
  createdAt: string;
  updatedAt: string;
  createdByDisplayName?: string | null;
  updatedByDisplayName?: string | null;
}

export interface GameFundingSummary {
  ticketSalesRevenue: string | number;
  prizeLiability: string | number;
  costReserve: string | number;
  requiredHouseRetention: string | number;
  totalRequired: string | number;
  funded: boolean;
}

export interface GameSessionResponse {
  version: number;
  minimumHouseMarginBps?: number;
  claimWindowSeconds?: number;
  payoutsEnabled?: boolean;
  funding?: GameFundingSummary;
  id: number;
  roomId: number;
  roomName: string;
  sessionName: string;
  state: string;
  scheduledStartAt: string;
  ticketSalesCutoffAt?: string | null;
  startedAt: string | null;
  endedAt: string | null;
  ticketPrice: number | string;
  prizePercentage: number | string;
  currency: string;
  sessionCapacity: number;
  maxTicketsPerPlayer: number;
  ticketSalesCloseOnSessionStart: boolean;
  allowMultipleWinnersPerPrize: boolean;
  configuredPatterns: string[];
  configuredPrizes: BingoPatternConfig[];
  actualPrizePools?: BingoPatternConfig[];
  ticketCount: number;
  drawCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface GameSettlementReconciliationResponse {
  sessionId: number;
  reconciled: boolean;
  exceptions: Record<string, number>;
}

export async function sessionSettlementReconciliation(sessionId: number) {
  const { data } = await http.get<GameSettlementReconciliationResponse>(
    `/api/v1/admin/sessions/${sessionId}/settlement-reconciliation`,
  );
  return data;
}

export interface SessionWinnerResponse {
  playerId: number;
  displayName: string;
  patterns: string[];
}

export interface DrawEventResponse {
  id: number;
  sessionId: number;
  sequenceNo: number;
  numberDrawn: number;
  operationId: string;
  drawnAt: string;
}

export interface TicketResponse {
  id: number;
  sessionId: number;
  ownerId: number;
  publicTicketCode: string;
  operationId: string;
  grid: number[][];
  purchasedAt: string;
}

export interface WinClaimResponse {
  prizeAmount?: string | number | null;
  prizeCurrency?: string | null;
  prizeStatus?: string | null;
  settlementPath?: string | null;
  claimDeadline?: string | null;
  nextAction?: string;
  prizeCreditEnabled: boolean;
  id: number;
  ticketId: number;
  sessionId: number;
  sessionName?: string;
  claimantId: number;
  claimantDisplayName?: string;
  claimantPhoneNumber?: string;
  publicTicketCode?: string;
  claimedPattern: string;
  status: string;
  serverValidationPassed: boolean;
  playerInitiated: boolean;
  winningDrawSequence: number | null;
  serverValidationCode: string | null;
  serverValidationMessage: string | null;
  drawSequenceSnapshot: number;
  calledNumbersSnapshot: number[];
  evidenceJson: string | null;
  operationId: string;
  reviewNote: string | null;
  reviewedBy: number | null;
  reviewedAt: string | null;
  entitlementId: number | null;
  createdAt: string;
  updatedAt: string;
}

export interface WinClaimReviewRequest {
  reviewNote: string;
  idempotencyKey: string;
}

export interface UnclaimedWinResponse {
  sessionId: number;
  sessionName: string;
  ticketId: number;
  ticketCode: string;
  playerId: number;
  playerName: string;
  pattern: string;
  prizeAmount: string | number;
  currency: string;
  claimDeadline: string | null;
  sessionState: "DRAWING" | "CLOSED";
  resultStatus: "PROVISIONAL" | "ACTIONABLE" | "BLOCKED";
}

export async function unclaimedWins() {
  const { data } = await http.get<UnclaimedWinResponse[]>("/api/v1/admin/unclaimed-wins");
  return data;
}

export async function expireUnclaimedWin(ticketId: number, pattern: string, reviewNote: string, idempotencyKey: string) {
  const { data } = await http.post<PrizeEntitlementResponse>(
    `/api/v1/admin/unclaimed-wins/${ticketId}/${pattern}/expire`,
    { reviewNote },
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export interface PrizeEntitlementResponse {
  payoutsEnabled?: boolean;
  id: number;
  winClaimId: number;
  sessionId: number;
  ticketId: number;
  claimantId: number;
  claimantDisplayName?: string;
  claimedPattern?: string;
  claimStatus?: string;
  sessionName?: string;
  publicTicketCode?: string;
  prizeType: string;
  settlementPath: string;
  status: string;
  prizeAmount: string | number;
  currency: string;
  operationId: string;
  createdAt: string;
  settledAt: string | null;
  settledBy: number | null;
  settlementReference: string | null;
  settlementNote: string | null;
}

export interface AdminGamePerformanceSessionResponse {
  sessionId: number;
  roomName: string;
  sessionName: string;
  state: string;
  startedAt: string;
  currency: string;
  netTicketCount: number;
  netTicketSales: string | number;
  settledPrizes: string | number;
  requiredPlatformRetention: string | number;
}

export interface AdminGamePerformanceCurrencyTotals {
  currency: string;
  netTicketCount: number;
  netTicketSales: string | number;
  settledPrizes: string | number;
  requiredPlatformRetention: string | number;
}

export type AdminGamePerformanceReportResponse = PageResponse<AdminGamePerformanceSessionResponse> & {
  currencyTotals: AdminGamePerformanceCurrencyTotals[];
};

export interface WalletBalanceResponse {
  walletId: number;
  currency: string;
  availableBalance: string | number;
  promotionalBalance: string | number;
  totalBalance: string | number;
  updatedAt: string;
}

export interface WalletTransactionResponse {
  id: number;
  operationId: string;
  transactionType: string;
  amount: string | number;
  balanceBefore: string | number;
  balanceAfter: string | number;
  transferableBalanceBefore: string | number | null;
  transferableBalanceAfter: string | number | null;
  promotionalBalanceBefore: string | number | null;
  promotionalBalanceAfter: string | number | null;
  currency: string;
  referenceType: string;
  referenceId: number | null;
  note: string | null;
  metadataJson: string | null;
  createdAt: string;
}

export interface WalletRecipientLookupResponse {
  userId: number;
  displayName: string;
  normalizedPhone: string;
}

export interface WalletTransferRequest {
  recipientPhoneNumber: string;
  amount: string;
  currency: string;
  note?: string | null;
}

export interface WalletTransferResponse {
  id: number;
  operationId: string;
  senderId: number;
  senderPhoneNumber: string;
  recipientId: number;
  recipientPhoneNumber: string;
  amount: string | number;
  currency: string;
  note: string | null;
  status: string;
  senderBalanceBefore: string | number;
  senderBalanceAfter: string | number;
  recipientBalanceBefore: string | number;
  recipientBalanceAfter: string | number;
  createdAt: string;
  completedAt: string | null;
  failureReason: string | null;
}

export interface WalletTransferLedgerEntryResponse {
  id: number;
  walletId: number;
  walletOwnerId: number;
  walletOwnerDisplayName: string;
  operationId: string;
  transactionType: string;
  amount: string | number;
  balanceBefore: string | number;
  balanceAfter: string | number;
  currency: string;
  referenceType: string | null;
  referenceId: number | null;
  createdAt: string;
}

export interface WalletTransferDetailResponse {
  transfer: WalletTransferResponse;
  senderDisplayName: string;
  recipientDisplayName: string;
  ledgerEntries: WalletTransferLedgerEntryResponse[];
}

export interface FinancialLedgerJournalSummary {
  id: number;
  sourceType: string;
  sourceId: string;
  eventType: string;
  operationId: string | null;
  postingReference: string | null;
  currency: string;
  description: string;
  synthetic: boolean;
  actorUserId: number | null;
  reversalOfJournalId: number | null;
  postedAt: string;
  totalDebits: number | string;
  totalCredits: number | string;
}

export interface FinancialLedgerJournalLine {
  lineNumber: number;
  accountCode: string;
  accountName: string;
  walletOwnerId: number | null;
  debitAmount: number | string;
  creditAmount: number | string;
  currency: string;
}

export interface FinancialLedgerJournalDetail {
  journal: FinancialLedgerJournalSummary;
  lines: FinancialLedgerJournalLine[];
}

export interface FinancialLedgerTrialBalanceItem {
  accountCode: string;
  accountName: string;
  accountType: string;
  normalBalance: string;
  currency: string;
  totalDebits: number | string;
  totalCredits: number | string;
  balance: number | string;
}

export interface FinancialLedgerTrialBalanceResponse {
  currency: string;
  syntheticOnly: boolean;
  asOf: string | null;
  timezone: string;
  totalDebits: number | string;
  totalCredits: number | string;
  difference: number | string;
  accounts: FinancialLedgerTrialBalanceItem[];
}

export interface WalletLedgerReconciliationItem {
  playerId: number;
  playerName: string;
  currency: string;
  walletExists: boolean;
  ledgerEntriesExist: boolean;
  walletTransferableBalance: number | string;
  ledgerTransferableBalance: number | string;
  transferableDifference: number | string;
  walletPromotionalBalance: number | string;
  ledgerPromotionalBalance: number | string;
  promotionalDifference: number | string;
}

export interface FinancialLedgerIntegrityItem {
  journalId: number;
  sourceType: string;
  sourceId: string;
  eventType: string;
  operationId: string | null;
  currency: string;
  synthetic: boolean;
  postedAt: string;
  lineCount: number;
  totalDebits: number | string;
  totalCredits: number | string;
  difference: number | string;
  exceptionReason: string;
}

export interface FinancialLedgerBackfillAssessment {
  sourceType: string;
  sourceId: string;
  eventType: string;
  status: string;
  reason: string | null;
}

export interface FinancialLedgerBackfillReport {
  dryRun: boolean;
  walletTransactionsScanned: number;
  journalsPlanned: number;
  journalsPosted: number;
  journalsAlreadyPosted: number;
  walletsOutOfBalance: number;
  exceptions: string[];
  exceptionsTruncated: boolean;
  journalCandidatesAssessed: number;
  journalsMatched: number;
  journalConflicts: number;
  candidatesWithInsufficientEvidence: number;
  journalAssessments: FinancialLedgerBackfillAssessment[];
  assessmentsTruncated: boolean;
}

export interface SignupRewardSettingsResponse {
  id: number | null;
  enabled: boolean;
  rewardAmount: number | string;
  currency: string;
  effectiveFrom: string;
  effectiveUntil: string | null;
  changedByUserId: number | null;
  reason: string | null;
  createdAt: string;
  updatedAt: string;
  activeNow: boolean;
}

export interface SignupRewardSettingsRequest {
  enabled: boolean;
  rewardAmount: string;
  currency: string;
  effectiveFrom: string;
  effectiveUntil?: string | null;
  reason?: string | null;
}

export interface SignupRewardGrantResponse {
  id: number;
  playerId: number;
  playerDisplayName: string;
  playerPhoneNumber: string;
  policyId: number;
  operationId: string;
  rewardAmount: string | number;
  currency: string;
  awardedAt: string;
}

export type PromotionalRewardTrigger = 'SIGNUP' | 'REFERRAL' | 'WALLET_CREDIT' | 'MANUAL';

export interface PromotionalRewardCampaignResponse extends SignupRewardSettingsResponse {
  name: string;
  triggerType: PromotionalRewardTrigger;
  thresholdAmount?: number | string | null;
}

export interface PromotionalRewardCampaignRequest extends SignupRewardSettingsRequest {
  name: string;
  triggerType: PromotionalRewardTrigger;
  thresholdAmount?: string | null;
}

export interface PromotionalRewardGrantResponse extends SignupRewardGrantResponse {
  campaignName: string;
  triggerType: PromotionalRewardTrigger;
  awardedByUserId: number | null;
}

export interface WalletTransferSettingsResponse {
  id: number;
  enabled: boolean;
  maxSingleTransferAmount: string | number;
  periodOutgoingLimitAmount: string | number;
  limitPeriod: "DAILY" | "WEEKLY" | "BIWEEKLY" | "MONTHLY";
  currency: string;
  effectiveFrom: string;
  effectiveUntil: string | null;
  changedByUserId: number | null;
  reason: string | null;
  createdAt: string;
  updatedAt: string;
  activeNow: boolean;
}

export interface WalletTransferSettingsRequest {
  enabled: boolean;
  maxSingleTransferAmount: string;
  periodOutgoingLimitAmount: string;
  limitPeriod: "DAILY" | "WEEKLY" | "BIWEEKLY" | "MONTHLY";
  currency: string;
  effectiveFrom: string;
  effectiveUntil?: string | null;
  reason?: string | null;
}

export interface WalletWithdrawalPolicyResponse {
  id: number | null; enabled: boolean; minimumAmount: string | number; maximumAmount: string | number; dailyAmountLimit: string | number; dailyRequestLimit: number; currency: string;
  effectiveFrom: string; effectiveUntil: string | null; changedByUserId: number | null; reason: string | null;
  createdAt: string; updatedAt: string; activeNow: boolean;
}
export interface WalletWithdrawalPolicyRequest {
  enabled: boolean; minimumAmount: string; maximumAmount: string; dailyAmountLimit: string; dailyRequestLimit: number; currency: string;
  effectiveFrom: string; effectiveUntil?: string | null; reason?: string | null;
}

export interface WalletDepositPolicyResponse {
  id: number | null;
  maximumAmount: string | number;
  currency: string;
  effectiveFrom: string | null;
  changedByUserId: number | null;
  reason: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  deploymentFallback: boolean;
}

export interface WalletDepositPolicyRequest {
  maximumAmount: string;
  reason?: string;
}

export interface DepositClaimResponse {
  id: number;
  operationId: string;
  playerId: number;
  receivingBankAccountId: number | null;
  playerDisplayName: string;
  playerPhoneNumber: string | null;
  submittedCashAmount: string | number;
  currency: string;
  conversionRateSnapshot: string | number;
  calculatedCreditAmount: string | number;
  normalizedTelebirrReference: string;
  status: string;
  verificationMode?: "MANUAL" | "SMS_ASSISTED" | "AUTOMATIC_VERIFIED";
  submittedAt: string;
  reviewedBy: number | null;
  reviewedAt: string | null;
  reviewNote: string | null;
  verifiedBy: number | null;
  verifiedAt: string | null;
  statementRecordedByUserId: number | null;
  sufficientVerificationEvidence?: boolean;
  paymentInstructions: PaymentInstructionsResponse | null;
  approvalPaymentReference?: string | null;
  approvalReason?: DepositApprovalReason | null;
  approvalMakerUserId?: number | null;
  approvalSubmittedAt?: string | null;
  submissionMethod?: "MANUAL" | "SMS_PASTE";
  recipientAccountSuffix?: string | null;
  playerTransactionAt?: string | null;
}

export interface DepositPaymentEvidenceResponse {
  paymentEventId: number;
  eventIdentifier: string;
  paymentProvider: string;
  eventKind: string;
  transactionDirection: string;
  amount: string | number;
  currency: string;
  matchingResult: string;
  matchingFailureReason: string | null;
  matchedAt: string;
  providerTransactionAt: string | null;
  smsReceivedAt: string | null;
  backendReceivedAt: string;
  matchingStatus: string;
  verificationStatus: string;
  settlementStatus: string;
  transactionReference: string | null;
  receivingAccountId: number;
  payerPhoneMasked: string | null;
  payerValidationStatus: string;
  receivingAccountValidationStatus: string;
  timestampValidationStatus: string;
}

export interface PaymentGatewayOverviewResponse {
  generatedAt: string;
  businessTimezone: string;
  registeredDevices: number;
  activeDevices: number;
  pendingDevices: number;
  onlineDevices: number;
  offlineDevices: number;
  staleDevices: number;
  suspendedDevices: number;
  revokedDevices: number;
  paymentsReceivedToday: number;
  paymentsMatchedToday: number;
  paymentsVerifiedToday: number;
  automaticallyApprovedAndPostedDepositsToday: number;
  matchedPayments: number;
  verifiedPayments: number;
  automaticallyApprovedDeposits: number;
  pendingVerification: number;
  processingDeposits: number;
  unmatchedPayments: number;
  duplicatePaymentDeliveries: number;
  conflictingPaymentDeliveries: number;
  verificationExceptions: number;
  processingBacklog: number;
  scheduledProcessingRetries: number;
  dueProcessingBacklog: number;
  overdueProcessingBacklog: number;
  failedProcessingEvents: number;
  parserFailuresLastHour: number;
  smsPermissionUnavailableDevices: number;
  smsPermissionUnknownDevices: number;
  deliveryStalledDevices: number;
  lastDeviceHeartbeatAt: string | null;
  lastSuccessfulEventDeliveryAt: string | null;
  lastAcceptedPaymentEventReceivedAt: string | null;
  overallStatus: "HEALTHY" | "WARNING" | "CRITICAL" | "DISABLED" | "NOT_CONFIGURED" | "UNKNOWN";
  overallState: string;
  healthIndicators: PaymentGatewayHealthIndicator[];
  openOperationalAlerts: PaymentGatewayOperationalAlertSummary[];
}

export interface PaymentGatewayHealthIndicator {
  id: string;
  category: DashboardSystemHealthCategory;
  state: string;
  count: number | null;
  lastObservedAt: string | null;
  href: string;
}

export interface PaymentGatewayOperationalAlertSummary {
  alertType: string;
  count: number;
  firstSeenAt: string;
  lastSeenAt: string;
}

export interface PaymentGatewayDeviceResponse {
  deviceIdentifier: string;
  displayName: string;
  paymentProvider: string;
  receivingBankAccountId: number | null;
  assignmentVersion: number;
  receivingSubscriptionId: number | null;
  singleSimAuthorized: boolean;
  deviceStatus: string;
  credentialStatus: string;
  healthStatus: string;
  applicationVersion: string | null;
  reportedParserVersion: string | null;
  lastHeartbeatAt: string | null;
  lastSuccessfulEventDeliveryAt: string | null;
  pendingEventCount: number;
    smsPermissionAvailable: boolean | null;
    paymentUploadStalled: boolean;
  registeredAt: string;
  revokedAt: string | null;
}

export interface PaymentGatewayDeviceDetailsResponse {
  device: PaymentGatewayDeviceResponse;
  activity: {
    receivedPaymentEvents: number;
    matchedPayments: number;
    unmatchedPayments: number;
    pendingVerification: number;
    verificationExceptions: number;
    failedPaymentProcessing: number;
  };
  alerts: PaymentGatewayOperationalAlertResponse[];
}

export interface PaymentGatewayInvitationResponse {
  invitationIdentifier: string;
  enrollmentToken: string;
  paymentProvider: string;
  receivingBankAccountId: number;
  expiresAt: string;
  displayName: string;
  receivingSubscriptionId: number | null;
  singleSimAuthorized: boolean;
}

export interface PaymentGatewayInvitationRecoveryResponse {
  status: "NOT_FOUND" | "PENDING" | "EXPIRED" | "ENROLLED";
  invitationIdentifier: string | null;
  displayName: string | null;
  receivingBankAccountId: number | null;
  expiresAt: string | null;
  usedAt: string | null;
  deviceIdentifier: string | null;
}

export interface PaymentGatewayEventResponse {
  id: number;
  eventIdentifier: string;
  provider: string;
  transactionReference: string | null;
  payerPhoneMasked: string | null;
  receivingAccountId: number | null;
  receivingAccountName: string | null;
  amount: string | number | null;
  currency: string | null;
  paymentAt: string | null;
  receivedAt: string;
  deviceIdentifier: string;
  matchingStatus: string;
  verificationStatus: string;
  settlementStatus: string;
  depositId: number | null;
  depositOperationId: string | null;
  depositStatus: string | null;
  parserStatus: string;
  smsReceivedAt: string | null;
  parserVersion: string;
  providerConfigurationVersion: number;
  assignmentVersion: number;
  matchingProcessingStatus: string | null;
  duplicateDeliveryCount: number;
  conflictingDeliveryCount: number;
}

export interface PaymentGatewayEventQuery {
  query?: string;
  provider?: string;
  receivingAccountId?: number;
  deviceIdentifier?: string;
  matchingStatus?: string;
  verificationStatus?: string;
  parsingStatus?: string;
  processingState?: "PENDING" | "SCHEDULED" | "DUE" | "OVERDUE" | "FAILED" | "COMPLETED";
  duplicateOnly?: boolean;
  conflictingOnly?: boolean;
  from?: string;
  to?: string;
  page: number;
  size: number;
  sort?: "receivedAt" | "amount" | "provider" | "reference";
  direction?: "asc" | "desc";
}

export interface PaymentGatewayProviderSettings {
  providerName: string;
  enabled: boolean;
  authorizedSmsSenderIdentifiers: string[];
  currency: string;
  providerTimezone: string;
  supportedParserVersion: string;
  configurationVersion: number;
  supportedParserVersions: string[];
  deprecatedParserVersions: string[];
  updatedByUserId: number | null;
  updatedAt: string;
  supportedVerificationModes: string[];
  automaticVerifiedAvailable: boolean;
}

export interface PaymentGatewayProviderCatalogEntry {
  providerCode: string;
  displayName: string;
  description: string;
  integrationStatus: "READY" | "NOT_INTEGRATED" | "SUSPENDED" | string;
  administrativelyEnabled: boolean;
  currency: string;
  supportedCurrencies: string[];
  supportedIntegrationMethods: string[];
  gatewayEnrollmentSupported: boolean;
  eventIngestionSupported: boolean;
  playerDepositSupported: boolean;
  smsParsingSupported: boolean;
  paymentMatchingSupported: boolean;
  trustedVerificationSupported: boolean;
  automaticApprovalEligible: boolean;
  reconciliationSupported: boolean;
  depositsAvailable: boolean;
  withdrawalsAvailable: boolean;
  verificationAvailability: string;
  operationalHealth: string;
  settingsEnabled: boolean;
  eligibleReceivingAccountCount: number;
  registeredDeviceCount: number;
  selectableForGatewayEnrollment: boolean;
  configurationVersion: number;
  updatedByUserId: number | null;
  createdAt: string;
  updatedAt: string;
}

export interface PaymentGatewayHealthSettings {
  staleAfterMinutes: number;
  offlineAfterMinutes: number;
  extendedOfflineAfterMinutes: number;
  uploadStalledAfterMinutes: number;
  configurationVersion: number;
  updatedByUserId: number | null;
  updatedAt: string;
  automaticMatchingEnabled: boolean;
  matchingRetryBaseSeconds: number;
  matchingMaxAttempts: number;
  processingBacklogThreshold: number;
  processingBacklogAgeSeconds: number;
  queuedEventAlertThreshold: number;
  heartbeatIntervalMinutes: number;
}

export async function paymentGatewayHealthSettings() {
  const { data } = await http.get<PaymentGatewayHealthSettings>("/api/v1/admin/payment-gateway/health-settings");
  return data;
}

export async function updatePaymentGatewayHealthSettings(settings: Omit<PaymentGatewayHealthSettings,
  "configurationVersion" | "updatedByUserId" | "updatedAt" | "heartbeatIntervalMinutes"> & {
    reason: string;
    expectedConfigurationVersion: number;
  }) {
  const { data } = await http.post<PaymentGatewayHealthSettings>(
    "/api/v1/admin/payment-gateway/health-settings", settings,
  );
  return data;
}

export interface PaymentGatewayDeviceAuditResponse {
  id: number;
  action: string;
  actorUserId: number | null;
  reason: string | null;
  occurredAt: string;
}

export interface PaymentGatewayExceptionResponse {
  caseType: string;
  caseId: number;
  paymentEventId: number | null;
  depositClaimId: number | null;
  reasonCode: string;
  status: string;
  normalizedReference: string | null;
  eventAmount: string | number | null;
  contestedAmount: string | number | null;
  currency: string | null;
  receivingBankAccountId: number | null;
  openedAt: string;
}

export interface PaymentGatewayOperationalAlertResponse {
  id: number;
  alertType: string;
  deviceIdentifier: string | null;
  status: string;
  firstSeenAt: string;
  lastSeenAt: string;
  occurrenceCount: number;
  resolvedAt: string | null;
}

export interface DepositAutomationControlResponse {
  paused: boolean;
  automaticApprovalAvailable: boolean;
  version: number;
  updatedByUserId: number | null;
  updatedAt: string;
  updateReason: string | null;
}

export async function paymentGatewayOverview() {
  const { data } = await http.get<PaymentGatewayOverviewResponse>(
    "/api/v1/admin/payment-gateway/overview",
  );
  return data;
}

export async function paymentGatewayProviderSettings() {
  const { data } = await http.get<PaymentGatewayProviderSettings>(
    "/api/v1/admin/payment-gateway/provider-settings",
  );
  return data;
}

export async function paymentGatewayProviders() {
  const { data } = await http.get<PaymentGatewayProviderCatalogEntry[]>(
    "/api/v1/admin/payment-gateway/providers",
  );
  return data;
}

export async function paymentGatewayProvider(providerCode: string) {
  const { data } = await http.get<PaymentGatewayProviderCatalogEntry>(
    `/api/v1/admin/payment-gateway/providers/${encodeURIComponent(providerCode)}`,
  );
  return data;
}

export async function updatePaymentGatewayProviderSettings(
  settings: Pick<PaymentGatewayProviderSettings, "enabled" | "authorizedSmsSenderIdentifiers"
    | "currency" | "providerTimezone" | "supportedParserVersion"> & { reason: string; expectedConfigurationVersion: number },
) {
  const { data } = await http.post<PaymentGatewayProviderSettings>(
    "/api/v1/admin/payment-gateway/provider-settings",
    settings,
  );
  return data;
}

export async function paymentGatewayDevices() {
  const { data } = await http.get<PaymentGatewayDeviceResponse[]>(
    "/api/v1/admin/payment-gateway/devices",
  );
  return data;
}

export async function paymentGatewayDeviceDetails(deviceIdentifier: string) {
  const { data } = await http.get<PaymentGatewayDeviceDetailsResponse>(
    `/api/v1/admin/payment-gateway/devices/${encodeURIComponent(deviceIdentifier)}`,
  );
  return data;
}

export async function paymentGatewayEvents(query: PaymentGatewayEventQuery) {
  const { data } = await http.get<PageResponse<PaymentGatewayEventResponse>>(
    "/api/v1/admin/payment-gateway/events",
    { params: query },
  );
  return data;
}

export async function paymentGatewayDeviceAudit(deviceIdentifier: string) {
  const { data } = await http.get<PaymentGatewayDeviceAuditResponse[]>(
    `/api/v1/admin/payment-gateway/devices/${encodeURIComponent(deviceIdentifier)}/audit`,
  );
  return data;
}

export async function paymentGatewayExceptions() {
  const { data } = await http.get<PaymentGatewayExceptionResponse[]>(
    "/api/v1/admin/payment-gateway/exceptions",
  );
  return data;
}

export async function paymentGatewayOperationalAlerts() {
  const { data } = await http.get<PaymentGatewayOperationalAlertResponse[]>(
    "/api/v1/admin/payment-gateway/reconciliation/alerts?status=OPEN&limit=100",
  );
  return data;
}

export async function createPaymentGatewayInvitation(
  displayName: string,
  receivingBankAccountId: number,
  receivingSubscriptionId: number | null,
  singleSimAuthorized: boolean,
  idempotencyKey: string,
  paymentProvider = "TELEBIRR",
) {
  const { data } = await http.post<PaymentGatewayInvitationResponse>("/api/v1/admin/payment-gateway/enrollments", {
    displayName,
    receivingBankAccountId,
    paymentProvider,
    receivingSubscriptionId,
    singleSimAuthorized,
  }, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function recoverPaymentGatewayInvitation(idempotencyKey: string) {
  const { data } = await http.get<PaymentGatewayInvitationRecoveryResponse>(
    "/api/v1/admin/payment-gateway/enrollments/recovery",
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function replacePaymentGatewayInvitation(invitationIdentifier: string, idempotencyKey: string) {
  const { data } = await http.post<PaymentGatewayInvitationResponse>(
    `/api/v1/admin/payment-gateway/enrollments/${encodeURIComponent(invitationIdentifier)}/replace`,
    undefined,
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function updatePaymentGatewayAssignment(
  deviceIdentifier: string,
  expectedAssignmentVersion: number,
  receivingBankAccountId: number,
  receivingSubscriptionId: number | null,
  singleSimAuthorized: boolean,
  reason: string,
) {
  await http.post(
    `/api/v1/admin/payment-gateway/devices/${encodeURIComponent(deviceIdentifier)}/assignment`,
    { expectedAssignmentVersion, receivingBankAccountId, receivingSubscriptionId, singleSimAuthorized, reason },
  );
}

export async function updatePaymentGatewayDevice(
  deviceIdentifier: string,
  action: "suspend" | "activate" | "revoke",
  reason: string,
) {
  await http.post(
    `/api/v1/admin/payment-gateway/devices/${encodeURIComponent(deviceIdentifier)}/${action}`,
    { reason },
  );
}

export async function resolvePaymentGatewayException(
  caseType: string,
  caseId: number,
  action: "RESOLVED" | "IGNORED",
  reason: string,
) {
  await http.post(
    `/api/v1/admin/payment-gateway/exceptions/${encodeURIComponent(caseType)}/${caseId}/resolve`,
    { action, reason },
  );
}

export async function retryPaymentGatewayMatching(paymentEventId: number) {
  await http.post(`/api/v1/admin/payment-gateway/events/${paymentEventId}/retry-matching`);
}

export async function depositAutomationControl() {
  const { data } = await http.get<DepositAutomationControlResponse>(
    "/api/v1/admin/deposits/automation-control",
  );
  return data;
}

export async function updateDepositAutomationControl(paused: boolean, reason: string) {
  const { data } = await http.post<DepositAutomationControlResponse>(
    "/api/v1/admin/deposits/automation-control",
    { paused, reason },
  );
  return data;
}

export type DepositApprovalReason =
  | "PAYMENT_REFERENCE_CONFIRMED"
  | "PAYMENT_RECEIVED"
  | "BANK_TRANSFER_CONFIRMED"
  | "OTHER";

export type DepositRejectionReason =
  | "PAYMENT_REFERENCE_NOT_FOUND"
  | "PAYMENT_REFERENCE_MISMATCH"
  | "SENDER_PHONE_MISMATCH"
  | "AMOUNT_MISMATCH"
  | "PAYMENT_NOT_SETTLED"
  | "DUPLICATE_OR_ALREADY_USED"
  | "OTHER";

export interface DepositVerificationResponse {
  id: number;
  depositClaimId: number;
  statementEntryId: number | null;
  receivingBankAccountId: number | null;
  statementRecordedByUserId: number | null;
  transactionReference: string | null;
  amount: string | number | null;
  currency: string | null;
  transactionDate: string | null;
  outcome: string;
  evidenceSource: string;
  synthetic: boolean;
  reviewerUserId: number;
  createdAt: string;
}

export interface DepositBankAccountResponse {
  id: number;
  bankName: string;
  paymentProviderCode?: string | null;
  maskedAccountNumber: string;
  accountHolderName: string;
  currency: string;
  active: boolean;
  playerDepositsEnabled: boolean;
  gatewayAssignmentEnabled?: boolean;
  configurationVersion?: number;
}

export interface ReceivingAccountAuditEntryResponse {
  id: number;
  action: string;
  actorDisplayName: string | null;
  reason: string | null;
  createdAt: string;
}

export interface ReceivingAccountManagementResponse {
  id: number;
  paymentProviderCode: string | null;
  providerName: string;
  integrationStatus: string;
  providerDepositsAvailable: boolean;
  providerGatewayEnrollmentSupported: boolean;
  accountType: string | null;
  accountHolderName: string;
  maskedAccountNumber: string;
  currency: string;
  internalDescription: string | null;
  active: boolean;
  playerDepositsEnabled: boolean;
  gatewayAssignmentEnabled: boolean;
  configurationVersion: number;
  assignedDeviceCount: number;
  paymentEventCount: number;
  unmatchedPaymentEventCount: number;
  depositClaimCount: number;
  lastPaymentEventAt: string | null;
  createdAt: string;
  updatedAt: string;
  auditHistory: ReceivingAccountAuditEntryResponse[];
}

export interface ReceivingAccountCreateRequest {
  paymentProviderCode: string;
  accountType?: string;
  accountHolderName: string;
  accountIdentifier: string;
  currency: string;
  internalDescription?: string;
  active: boolean;
  playerDepositsEnabled: boolean;
  gatewayAssignmentEnabled: boolean;
  reason: string;
}

export interface ReceivingAccountUpdateRequest {
  expectedConfigurationVersion: number;
  internalDescription?: string;
  active: boolean;
  playerDepositsEnabled: boolean;
  gatewayAssignmentEnabled: boolean;
  reason: string;
}

export interface TelebirrDepositAccountResponse {
  id: number;
  fullName: string;
  phoneNumber: string;
  active: boolean;
  playerDepositsEnabled: boolean;
}

export interface TelebirrDepositAccountRequest {
  fullName: string;
  phoneNumber: string;
}

export interface DepositStatementEntryResponse {
  id: number;
  receivingBankAccountId: number;
  transactionReference: string;
  amount: string | number;
  currency: string;
  transactionDate: string;
  settlementState: string;
  source: string;
  recordedByUserId: number;
}

export interface WalletAdjustmentSubmissionRequest {
  amount: string;
  currency: string;
  reason: string;
  supportingReference: string;
  idempotencyKey?: string;
}

export interface WalletAdjustmentRequestResponse {
  id: number;
  playerId: number;
  makerUserId: number;
  amount: string | number;
  currency: string;
  reason: string;
  supportingReference: string;
  status: string;
  operationId: string;
  checkerUserId: number | null;
  reviewNote: string | null;
  submittedAt: string;
  reviewedAt: string | null;
  journalId: number | null;
  postingReference: string | null;
  balanceBefore: string | number | null;
  balanceAfter: string | number | null;
  simulated: boolean;
}

export interface PaymentInstructionsResponse {
  providerName: string;
  businessAccount: string;
  paymentInstructions: string;
  currency: string;
}

export interface DepositReviewRequest {
  reviewNote: string;
  idempotencyKey?: string;
}

export interface DepositApprovalRequest {
  paymentReference: string;
  approvalReason: DepositApprovalReason;
  idempotencyKey?: string;
}

export interface DepositRejectionRequest {
  rejectionReason: DepositRejectionReason;
  idempotencyKey?: string;
}

export interface WalletAdjustmentRequest {
  amount: string;
  currency: string;
  reason: string;
  idempotencyKey?: string;
}

export interface WalletAdjustmentResponse {
  operationId: string;
  walletId: number;
  playerId: number;
  amount: string | number;
  balanceBefore: string | number;
  balanceAfter: string | number;
  reason: string;
  createdAt: string;
}

export interface PageRequest {
  page?: number;
  size?: number;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface ChangeAdminPasswordRequest {
  currentPassword: string;
  newPassword: string;
}

export interface RegisterRequest {
  displayName: string;
  phoneNumber: string;
  password: string;
}

export interface AuthPayload {
  phoneNumber: string;
  password: string;
}

export function buildQuery(page?: PageRequest) {
  return {
    page: page?.page ?? 0,
    size: page?.size ?? 20,
  };
}

export async function login(request: LoginRequest) {
  const { data } = await publicHttp.post<AuthResponse>('/api/v1/admin/login', request);
  return data;
}

export async function validateAdminAccountActivationToken(token: string) {
  const { data } = await publicHttp.post<AdminAccountActivationValidationResponse>(
    '/api/v1/admin/activate/validate',
    { token },
  );
  return data;
}

export async function activateAdminAccount(request: { token: string; newPassword: string }) {
  await http.post('/api/v1/admin/activate', request);
}

export async function changeAdminPassword(request: ChangeAdminPasswordRequest) {
  await http.put('/api/v1/admin/me/password', request);
}

export async function me() {
  const { data } = await http.get<MeResponse>('/api/v1/me');
  return data;
}

export async function dashboardMetrics() {
  const { data } = await http.get<AdminDashboardMetricsResponse>('/api/v1/admin/dashboard/metrics');
  return data;
}

export async function dashboardTrends(days = 14) {
  const { data } = await http.get<AdminDashboardTrendsResponse>("/api/v1/admin/dashboard/trends", { params: { days } });
  return data;
}

export async function dashboardAnalytics(days: 7 | 30 | 90) {
  const { data } = await http.get<DashboardAnalyticsResponse>("/api/v1/admin/dashboard/analytics", { params: { days } });
  return data;
}

export async function dashboardFinancialTrends(days: 7 | 30 | 90) {
  const { data } = await http.get<DashboardFinancialTrendsResponse>("/api/v1/admin/dashboard/finance/trends", { params: { days } });
  return data;
}

export async function dashboardGameOperations() {
  const { data } = await http.get<DashboardGameOperationsResponse>("/api/v1/admin/dashboard/game-operations");
  return data;
}

export async function dashboardFinancialOverview() {
  const { data } = await http.get<DashboardFinancialOverviewResponse>("/api/v1/admin/dashboard/finance");
  return data;
}

export async function dashboardSystemHealth() {
  const { data } = await http.get<DashboardSystemHealthResponse>("/api/v1/admin/dashboard/system-health");
  return data;
}

export async function scheduledProcesses() {
  const { data } = await http.get<ScheduledProcessesResponse>("/api/v1/admin/scheduled-processes");
  return data;
}

export async function updateScheduledProcess(
  processId: string,
  request: ScheduledProcessControlRequest,
) {
  const { data } = await http.patch<ScheduledProcessControlResponse>(
    `/api/v1/admin/scheduled-processes/${encodeURIComponent(processId)}`,
    request,
  );
  return data;
}

export async function searchPlayers(query?: string, page = 0, size = 20, status?: string) {
  const { data } = await http.get<PageResponse<AdminPlayerSummaryResponse>>('/api/v1/admin/players', {
    params: { query, status, page, size },
  });
  return data;
}

export async function playerDetail(playerId: number) {
  const { data } = await http.get<AdminPlayerDetailResponse>(`/api/v1/admin/players/${playerId}`);
  return data;
}

export async function updatePlayerStatus(playerId: number, status: string, reason: string) {
  const { data } = await http.put<PlayerStatusResponse>(`/api/v1/admin/players/${playerId}/status`, {
    status,
    reason,
  });
  return data;
}

export async function searchPlayerVerifications(
  query?: string,
  status?: PlayerVerificationStatus,
  page = 0,
  size = 20,
) {
  const { data } = await http.get<PageResponse<PlayerVerificationQueueItemResponse>>(
    "/api/v1/admin/player-verifications",
    { params: { query, status, page, size } },
  );
  return data;
}

export async function playerVerificationHistory(playerId: number) {
  const { data } = await http.get<PlayerVerificationReviewResponse[]>(
    `/api/v1/admin/players/${playerId}/verification/reviews`,
  );
  return data;
}

export async function recordPlayerVerificationReview(
  playerId: number,
  review: { status: PlayerVerificationStatus; reason: PlayerVerificationReason },
) {
  const { data } = await http.post<PlayerVerificationReviewResponse>(
    `/api/v1/admin/players/${playerId}/verification/reviews`,
    review,
  );
  return data;
}

export async function adminSessionDetail(sessionId: number) {
  const { data } = await http.get<GameSessionResponse>(`/api/v1/admin/sessions/${sessionId}`);
  return data;
}

export async function adminTicketDetail(ticketId: number) {
  const { data } = await http.get<TicketResponse>(`/api/v1/admin/tickets/${ticketId}`);
  return data;
}

export async function adminWinClaimDetail(claimId: number) {
  const { data } = await http.get<WinClaimResponse>(`/api/v1/admin/win-claims/${claimId}`);
  return data;
}

export async function playerWalletTransactions(playerId: number, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<WalletTransactionResponse>>(
    `/api/v1/admin/players/${playerId}/wallet-transactions`,
    { params: { page, size } },
  );
  return data;
}

export async function playerDeposits(playerId: number, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<DepositClaimResponse>>(`/api/v1/admin/players/${playerId}/deposits`, {
    params: { page, size },
  });
  return data;
}

export async function playerSupportTickets(playerId: number, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<SupportTicketSummaryResponse>>(
    `/api/v1/admin/players/${playerId}/support-tickets`,
    { params: { page, size } },
  );
  return data;
}

export async function playerTickets(playerId: number, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<TicketResponse>>(`/api/v1/admin/players/${playerId}/tickets`, {
    params: { page, size },
  });
  return data;
}

export async function playerWinClaims(playerId: number, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<WinClaimResponse>>(`/api/v1/admin/players/${playerId}/win-claims`, {
    params: { page, size },
  });
  return data;
}

export async function lookupWalletRecipient(phoneNumber: string) {
  const { data } = await http.get<WalletRecipientLookupResponse>('/api/v1/wallet/transfers/recipient', {
    params: { phoneNumber },
  });
  return data;
}

export async function submitWalletTransfer(request: WalletTransferRequest, idempotencyKey: string) {
  const { data } = await http.post<WalletTransferResponse>(
    '/api/v1/wallet/transfers',
    request,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return data;
}

export async function listRooms() {
  const rooms: BingoRoomResponse[] = [];
  let page = 0;
  while (true) {
    const result = await listAdminRooms(page, 100);
    rooms.push(...result.content);
    if (result.last) return rooms;
    page += 1;
  }
}

export async function listAdminRooms(page = 0, size = 20, query?: string, active?: boolean) {
  const { data } = await http.get<PageResponse<BingoRoomResponse>>('/api/v1/admin/rooms', {
    params: { page, size, query, active },
  });
  return data;
}

export async function getAdminRoom(roomId: number) {
  const { data } = await http.get<BingoRoomResponse>(`/api/v1/admin/rooms/${roomId}`);
  return data;
}

export async function createRoom(body: Partial<BingoRoomResponse>) {
  const { data } = await http.post<BingoRoomResponse>('/api/v1/admin/rooms', body);
  return data;
}

export async function updateRoom(roomId: number, body: Partial<BingoRoomResponse>) {
  const { data } = await http.put<BingoRoomResponse>(`/api/v1/admin/rooms/${roomId}`, body);
  return data;
}

export async function listSessions(
  page = 0,
  size = 20,
  query?: string,
  state?: string,
  roomId?: number,
  upcoming?: boolean,
) {
  const { data } = await http.get<PageResponse<AdminSessionSummaryResponse>>('/api/v1/admin/sessions', {
    params: { page, size, query, state, roomId, upcoming },
  });
  return data;
}

export async function searchSessionTicketSessions(query?: string, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<AdminSessionSummaryResponse>>(
    "/api/v1/admin/support/session-tickets/sessions",
    { params: { query, page, size } },
  );
  return data;
}

export async function searchSessionTickets(sessionId: number, query?: string, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<AdminSessionTicketResponse>>(
    `/api/v1/admin/support/session-tickets/sessions/${sessionId}/tickets`,
    { params: { query, page, size } },
  );
  return data;
}

export async function liveSessions() {
  const { data } = await http.get<AdminSessionSummaryResponse[]>('/api/v1/admin/sessions/live');
  return data;
}

export async function sessionDetail(sessionId: number) {
  const { data } = await http.get<GameSessionResponse>(`/api/v1/admin/sessions/${sessionId}`);
  return data;
}

export async function sessionWinners(sessionId: number) {
  const { data } = await http.get<SessionWinnerResponse[]>(`/api/v1/admin/sessions/${sessionId}/winners`);
  return data;
}

export async function createSession(roomId: number, body: Record<string, unknown>, idempotencyKey: string) {
  const { data } = await http.post<GameSessionResponse>(`/api/v1/admin/rooms/${roomId}/sessions`, body, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function updateSession(sessionId: number, body: Record<string, unknown>, idempotencyKey: string) {
  const { data } = await http.put<GameSessionResponse>(`/api/v1/admin/sessions/${sessionId}`, body, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function updateSessionState(sessionId: number, state: string, version: number, idempotencyKey: string) {
  const { data } = await http.put<GameSessionResponse>(`/api/v1/admin/sessions/${sessionId}/state`, { state, version }, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function sessionDraws(sessionId: number, afterSequence?: number) {
  const { data } = await http.get<DrawEventResponse[]>(`/api/v1/sessions/${sessionId}/draws`, {
    params: afterSequence == null ? undefined : { afterSequence },
  });
  return data;
}

export async function postDraw(sessionId: number, idempotencyKey: string) {
  const { data } = await http.post<DrawEventResponse>(`/api/v1/admin/sessions/${sessionId}/draws`, undefined, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function winClaims(
  page = 0,
  size = 20,
  query?: string,
  status?: string,
  pattern?: string,
  serverValidationPassed?: boolean,
) {
  const { data } = await http.get<PageResponse<WinClaimResponse>>('/api/v1/admin/win-claims', {
    params: { page, size, query, status, pattern, serverValidationPassed },
  });
  return data;
}

export async function approveWinClaim(claimId: number, body: WinClaimReviewRequest) {
  if (!body.idempotencyKey) throw new Error("Idempotency key is required");
  const { data } = await http.post<WinClaimResponse>(`/api/v1/admin/win-claims/${claimId}/approve`, { reviewNote: body.reviewNote }, {
    headers: { 'Idempotency-Key': body.idempotencyKey },
  });
  return data;
}

export async function rejectWinClaim(claimId: number, body: WinClaimReviewRequest) {
  if (!body.idempotencyKey) throw new Error("Idempotency key is required");
  const { data } = await http.post<WinClaimResponse>(`/api/v1/admin/win-claims/${claimId}/reject`, { reviewNote: body.reviewNote }, {
    headers: { 'Idempotency-Key': body.idempotencyKey },
  });
  return data;
}

export async function adminPrizeEntitlement(entitlementId: number) {
  const { data } = await http.get<PrizeEntitlementResponse>(`/api/v1/admin/prize-entitlements/${entitlementId}`);
  return data;
}

export async function deposits(page = 0, size = 20, query?: string, status?: string) {
  const { data } = await http.get<PageResponse<DepositClaimResponse>>('/api/v1/admin/deposits', {
    params: { page, size, query, status },
  });
  return data;
}

 export type WithdrawalRejectionReason = 'INVALID_RECIPIENT_DETAILS'|'RECIPIENT_NAME_MISMATCH'|'TRANSFER_NOT_RECEIVED'|'DUPLICATE_REQUEST'|'PLAYER_REQUESTED_CANCELLATION'|'OTHER';
 export type WithdrawalApprovalReason = 'TELEBIRR_TRANSFER_COMPLETED'|'BANK_TRANSFER_COMPLETED'|'RECIPIENT_DETAILS_VERIFIED'|'PAYMENT_CONFIRMED'|'OTHER';
 export interface WithdrawalResponse { id:number; operationId:string; playerId:number; playerDisplayName:string; playerPhoneNumber:string|null; amount:string | number; currency:string; destinationType:string; accountName:string; phoneNumber:string|null; bankName:string|null; accountNumber:string|null; status:string; createdAt:string; reviewedBy:number|null; reviewedAt:string|null; transferReference:string|null; reviewNote:string|null; paymentEvidence:string|null; rejectionReason:WithdrawalRejectionReason|null; approvalReason:WithdrawalApprovalReason|null; completionMakerUserId:number|null; completionSubmittedAt:string|null; completionDecision:string|null }
 export interface WithdrawalReviewRequest { transferReference?:string; reviewNote?:string; rejectionReason?:WithdrawalRejectionReason; approvalReason?:WithdrawalApprovalReason; idempotencyKey:string }
export async function withdrawals(page=0,size=20,query?:string,status?:string){const {data}=await http.get<PageResponse<WithdrawalResponse>>('/api/v1/admin/wallet/withdrawals',{params:{page,size,query,status}});return data;}
export async function withdrawalDetail(id:number){const {data}=await http.get<WithdrawalResponse>(`/api/v1/admin/wallet/withdrawals/${id}`);return data;}
export async function submitWithdrawalCompletion(id:number,body:WithdrawalReviewRequest){const {data}=await http.post<WithdrawalResponse>(`/api/v1/admin/wallet/withdrawals/${id}/completion`,{transferReference:body.transferReference,approvalReason:body.approvalReason},{headers:{'Idempotency-Key':body.idempotencyKey}});return data;}
export async function reviewWithdrawal(id:number,action:'complete'|'reject',body:WithdrawalReviewRequest){const {data}=await http.post<WithdrawalResponse>(`/api/v1/admin/wallet/withdrawals/${id}/${action}`,action==='complete'?{}:{reviewNote:body.reviewNote,rejectionReason:body.rejectionReason},{headers:{'Idempotency-Key':body.idempotencyKey}});return data;}

export async function deposit(depositId: number) {
  const { data } = await http.get<DepositClaimResponse>(`/api/v1/admin/deposits/${depositId}`);
  return data;
}

export async function depositPaymentEvidence(depositId: number) {
  const { data } = await http.get<DepositPaymentEvidenceResponse[]>(
    `/api/v1/admin/deposits/${depositId}/payment-evidence`,
  );
  return data;
}

export async function approveDeposit(depositId: number, body: DepositApprovalRequest) {
  const { data } = await http.post<DepositClaimResponse>(
    `/api/v1/admin/deposits/${depositId}/approve`,
    { paymentReference: body.paymentReference, approvalReason: body.approvalReason },
    { headers: body.idempotencyKey ? { 'Idempotency-Key': body.idempotencyKey } : undefined },
  );
  return data;
}

export async function confirmDeposit(depositId: number, idempotencyKey: string) {
  const { data } = await http.post<DepositClaimResponse>(
    `/api/v1/admin/deposits/${depositId}/confirm`,
    {},
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function rejectDeposit(depositId: number, body: DepositRejectionRequest) {
  const { data } = await http.post<DepositClaimResponse>(
    `/api/v1/admin/deposits/${depositId}/reject`,
    { rejectionReason: body.rejectionReason },
    { headers: body.idempotencyKey ? { 'Idempotency-Key': body.idempotencyKey } : undefined },
  );
  return data;
}

export async function verifyDeposit(depositId: number, evidence: number | string, idempotencyKey: string) {
  const { data } = await http.post<DepositVerificationResponse>(
    `/api/v1/admin/deposits/${depositId}/verify`,
    typeof evidence === "number" ? { statementEntryId: evidence } : { paymentReference: evidence },
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return data;
}

export async function depositReceivingAccounts() {
  const { data } = await http.get<DepositBankAccountResponse[]>('/api/v1/admin/deposit-bank-accounts');
  return data;
}

export async function managedReceivingAccounts() {
  const { data } = await http.get<ReceivingAccountManagementResponse[]>(
    "/api/v1/admin/payment-gateway/receiving-accounts",
  );
  return data;
}

export async function managedReceivingAccount(accountId: number) {
  const { data } = await http.get<ReceivingAccountManagementResponse>(
    `/api/v1/admin/payment-gateway/receiving-accounts/${accountId}`,
  );
  return data;
}

export async function createReceivingAccount(request: ReceivingAccountCreateRequest) {
  const { data } = await http.post<ReceivingAccountManagementResponse>(
    "/api/v1/admin/payment-gateway/receiving-accounts",
    request,
  );
  return data;
}

export async function updateReceivingAccount(
  accountId: number,
  request: ReceivingAccountUpdateRequest,
) {
  const { data } = await http.put<ReceivingAccountManagementResponse>(
    `/api/v1/admin/payment-gateway/receiving-accounts/${accountId}`,
    request,
  );
  return data;
}

export async function telebirrDepositAccounts() {
  const { data } = await http.get<TelebirrDepositAccountResponse[]>(
    '/api/v1/admin/deposit-bank-accounts/telebirr',
  );
  return data;
}

export async function createTelebirrDepositAccount(
  request: TelebirrDepositAccountRequest,
) {
  const { data } = await http.post<TelebirrDepositAccountResponse>(
    '/api/v1/admin/deposit-bank-accounts/telebirr',
    request,
  );
  return data;
}

export async function setTelebirrDepositAccountActive(
  accountId: number,
  active: boolean,
) {
  const { data } = await http.put<TelebirrDepositAccountResponse>(
    `/api/v1/admin/deposit-bank-accounts/telebirr/${accountId}/enabled`,
    null,
    { params: { enabled: active } },
  );
  return data;
}

export async function reconcileDepositStatementEntry(input: {
  receivingBankAccountId: number;
  transactionReference: string;
  amount: string;
  currency: string;
  transactionDate: string;
  settlementState: string;
}, idempotencyKey: string) {
  const { data } = await http.post<DepositStatementEntryResponse>(
    '/api/v1/admin/deposits/statement-entries', input,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return data;
}

export async function depositStatementEntries(depositId: number, query: string, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<DepositStatementEntryResponse>>(
    `/api/v1/admin/deposits/${depositId}/statement-entries`,
    { params: { query, page, size } },
  );
  return data;
}

export async function remediateDepositReceivingAccount(
  depositId: number,
  receivingBankAccountId: number,
  supportingEvidenceReference: string,
  idempotencyKey: string,
) {
  const { data } = await http.post<DepositClaimResponse>(
    `/api/v1/admin/deposits/${depositId}/receiving-account-remediation`,
    { receivingBankAccountId, supportingEvidenceReference },
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return data;
}

export async function submitWalletAdjustmentRequest(
  playerId: number,
  body: WalletAdjustmentSubmissionRequest,
) {
  const { data } = await http.post<WalletAdjustmentRequestResponse>(
    `/api/v1/admin/players/${playerId}/wallet-adjustments/requests`,
    { amount: body.amount, currency: body.currency, reason: body.reason, supportingReference: body.supportingReference },
    { headers: { 'Idempotency-Key': body.idempotencyKey } },
  );
  return data;
}

export async function walletAdjustmentHistory(playerId: number) {
  const { data } = await http.get<WalletAdjustmentRequestResponse[]>(
    `/api/v1/admin/players/${playerId}/wallet-adjustments/requests`,
  );
  return data;
}

export async function pendingWalletAdjustmentRequests() {
  const { data } = await http.get<WalletAdjustmentRequestResponse[]>(
    "/api/v1/admin/wallet-adjustment-requests",
  );
  return data;
}

export async function reviewWalletAdjustmentRequest(
  requestId: number,
  decision: "approve" | "reject",
  reviewNote: string,
  idempotencyKey: string,
) {
  const { data } = await http.post<WalletAdjustmentRequestResponse>(
    `/api/v1/admin/wallet-adjustment-requests/${requestId}/${decision}`,
    { reviewNote },
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return data;
}

export async function adjustWallet(
  playerId: number,
  body: WalletAdjustmentRequest,
) {
  const { idempotencyKey, ...requestBody } = body;
  const { data } = await http.post<WalletAdjustmentResponse>(
    `/api/v1/admin/players/${playerId}/wallet-adjustments`,
    requestBody,
    { headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined },
  );
  return data;
}

export async function currentSignupRewardSettings() {
  const { data } = await http.get<SignupRewardSettingsResponse>('/api/v1/admin/wallet/signup-rewards/settings');
  return data;
}

export async function signupRewardSettingsHistory(page = 0, size = 20, query?: string, enabled?: boolean) {
  const { data } = await http.get<PageResponse<SignupRewardSettingsResponse>>(
    '/api/v1/admin/wallet/signup-rewards/settings/history',
    { params: { page, size, query, enabled } },
  );
  return data;
}

export async function saveSignupRewardSettings(request: SignupRewardSettingsRequest) {
  const { data } = await http.post<SignupRewardSettingsResponse>('/api/v1/admin/wallet/signup-rewards/settings', request);
  return data;
}

export async function setSignupRewardPolicyStatus(policyId: number, enabled: boolean) {
  const { data } = await http.put<SignupRewardSettingsResponse>(
    `/api/v1/admin/wallet/signup-rewards/settings/${policyId}/status`,
    { enabled },
  );
  return data;
}

export async function signupRewardGrants(page = 0, size = 20, query?: string) {
  const { data } = await http.get<PageResponse<SignupRewardGrantResponse>>('/api/v1/admin/wallet/signup-rewards/grants', {
    params: { page, size, query },
  });
  return data;
}

export async function promotionalRewardCampaigns(page = 0, size = 100, query?: string, enabled?: boolean) {
  const { data } = await http.get<PageResponse<PromotionalRewardCampaignResponse>>(
    '/api/v1/admin/wallet/signup-rewards/campaigns', { params: { page, size, query, enabled, sort: 'createdAt,desc' } },
  );
  return data;
}

export async function createPromotionalRewardCampaign(request: PromotionalRewardCampaignRequest) {
  const { data } = await http.post<PromotionalRewardCampaignResponse>(
    '/api/v1/admin/wallet/signup-rewards/campaigns', request,
  );
  return data;
}

export async function awardPromotionalReward(campaignId: number, playerId: number) {
  const { data } = await http.post<PromotionalRewardGrantResponse>(
    '/api/v1/admin/wallet/signup-rewards/grants', { campaignId, playerId },
  );
  return data;
}

export async function promotionalRewardGrants(page = 0, size = 20, query?: string) {
  const { data } = await http.get<PageResponse<PromotionalRewardGrantResponse>>(
    '/api/v1/admin/wallet/signup-rewards/promotional-grants', { params: { page, size, query } },
  );
  return data;
}

export async function currentWalletTransferSettings() {
  const { data } = await http.get<WalletTransferSettingsResponse>('/api/v1/admin/wallet/transfers/settings');
  return data;
}

export async function walletTransferSettingsHistory(page = 0, size = 20, query?: string, enabled?: boolean) {
  const { data } = await http.get<PageResponse<WalletTransferSettingsResponse>>(
    '/api/v1/admin/wallet/transfers/settings/history',
    { params: { page, size, query, enabled } },
  );
  return data;
}

export async function saveWalletTransferSettings(request: WalletTransferSettingsRequest) {
  const { data } = await http.post<WalletTransferSettingsResponse>('/api/v1/admin/wallet/transfers/settings', request);
  return data;
}

export async function setWalletTransferPolicyStatus(policyId: number, enabled: boolean) {
  const { data } = await http.put<WalletTransferSettingsResponse>(
    `/api/v1/admin/wallet/transfers/settings/${policyId}/status`,
    { enabled },
  );
  return data;
}

export async function currentWalletWithdrawalPolicy() {
  const { data } = await http.get<WalletWithdrawalPolicyResponse>("/api/v1/admin/wallet/withdrawals/policy");
  return data;
}
export async function walletWithdrawalPolicyHistory(page = 0, size = 20, enabled?: boolean) {
  const { data } = await http.get<PageResponse<WalletWithdrawalPolicyResponse>>("/api/v1/admin/wallet/withdrawals/policy/history", { params: { page, size, enabled } });
  return data;
}
export async function saveWalletWithdrawalPolicy(request: WalletWithdrawalPolicyRequest, key: string) {
  const { data } = await http.post<WalletWithdrawalPolicyResponse>("/api/v1/admin/wallet/withdrawals/policy", request, { headers: { "Idempotency-Key": key } });
  return data;
}
export async function setWalletWithdrawalPolicyStatus(policyId: number, enabled: boolean, key: string) {
  const { data } = await http.put<WalletWithdrawalPolicyResponse>(`/api/v1/admin/wallet/withdrawals/policy/${policyId}/status`, { enabled }, { headers: { "Idempotency-Key": key } });
  return data;
}
export async function currentWalletDepositPolicy() {
  const { data } = await http.get<WalletDepositPolicyResponse>("/api/v1/admin/wallet/deposit-policy");
  return data;
}
export async function walletDepositPolicyHistory(page = 0, size = 20) {
  const { data } = await http.get<PageResponse<WalletDepositPolicyResponse>>("/api/v1/admin/wallet/deposit-policy/history", { params: { page, size } });
  return data;
}
export async function saveWalletDepositPolicy(request: WalletDepositPolicyRequest, key: string) {
  const { data } = await http.post<WalletDepositPolicyResponse>("/api/v1/admin/wallet/deposit-policy", request, { headers: { "Idempotency-Key": key } });
  return data;
}

export async function walletTransfers(
  query?: string,
  status?: string,
  senderPhone?: string,
  recipientPhone?: string,
  page = 0,
  size = 20,
) {
  const { data } = await http.get<PageResponse<WalletTransferResponse>>('/api/v1/admin/wallet/transfers', {
    params: { query, status, senderPhone, recipientPhone, page, size },
  });
  return data;
}

export async function walletTransferDetail(transferId: number) {
  const { data } = await http.get<WalletTransferDetailResponse>(`/api/v1/admin/wallet/transfers/${transferId}`);
  return data;
}

export async function financialLedgerJournals(
  query?: string,
  currency?: string,
  accountCode?: string,
  page = 0,
  size = 25,
) {
  const { data } = await http.get<PageResponse<FinancialLedgerJournalSummary>>(
    "/api/v1/admin/finance/ledger/journals",
    { params: { query, currency, accountCode, page, size } },
  );
  return data;
}

export async function financialLedgerJournal(journalId: number) {
  const { data } = await http.get<FinancialLedgerJournalDetail>(
    `/api/v1/admin/finance/ledger/journals/${journalId}`,
  );
  return data;
}

export async function financialLedgerTrialBalance(
  currency: string,
  syntheticOnly = false,
  asOf?: string,
  timezone = "UTC",
) {
  const { data } = await http.get<FinancialLedgerTrialBalanceResponse>(
    "/api/v1/admin/finance/ledger/trial-balance",
    { params: { currency, syntheticOnly, asOf, timezone } },
  );
  return data;
}

export async function financialLedgerWalletReconciliation(
  currency?: string,
  page = 0,
  size = 25,
) {
  const { data } = await http.get<PageResponse<WalletLedgerReconciliationItem>>(
    "/api/v1/admin/finance/ledger/wallet-reconciliation",
    { params: { currency, page, size } },
  );
  return data;
}

export async function financialLedgerUnbalancedJournals(
  currency?: string,
  syntheticOnly = false,
  page = 0,
  size = 25,
) {
  const { data } = await http.get<PageResponse<FinancialLedgerIntegrityItem>>(
    "/api/v1/admin/finance/ledger/integrity/unbalanced-journals",
    { params: { currency, syntheticOnly, page, size } },
  );
  return data;
}

export async function financialLedgerBackfillReport() {
  const { data } = await http.get<FinancialLedgerBackfillReport>(
    "/api/v1/admin/finance/ledger/backfill/report",
  );
  return data;
}

export async function auditLogs(page = 0, size = 20) {
  const { data } = await http.get<PageResponse<AdminAuditLogSummaryResponse>>('/api/v1/admin/audit-logs', {
    params: { page, size },
  });
  return data;
}

export async function searchAuditLogs(page = 0, size = 20, filters: AuditLogSearchFilters = {}) {
  const { data } = await http.get<PageResponse<AdminAuditLogSummaryResponse>>('/api/v1/admin/audit-logs', {
    params: { ...filters, page, size },
  });
  return data;
}

export async function auditActivityReport(from: string, to: string, page = 0, size = 100, query?: string) {
  const { data } = await http.get<PageResponse<AdminAuditLogSummaryResponse>>(
    "/api/v1/admin/reports/audit-activity", { params: { from, to, query: query?.trim() || undefined, page, size } },
  );
  return data;
}

export async function sessionActivityReport(
  from: string, to: string, page = 0, size = 100, query?: string, state?: string,
) {
  const { data } = await http.get<PageResponse<AdminSessionSummaryResponse>>(
    "/api/v1/admin/reports/sessions",
    { params: { from, to, query: query?.trim() || undefined, state, page, size } },
  );
  return data;
}

export async function gamePerformanceReport(
  from: string, to: string, page = 0, size = 100, query?: string, state?: string,
) {
  const { data } = await http.get<AdminGamePerformanceReportResponse>(
    "/api/v1/admin/reports/game-performance",
    { params: { from, to, page, size, query: query?.trim() || undefined, state } },
  );
  return data;
}

export async function playerVerificationReport(
  from: string, to: string, page = 0, size = 100, query?: string, status?: string,
) {
  const { data } = await http.get<PageResponse<PlayerVerificationReviewResponse>>(
    "/api/v1/admin/player-verifications/report",
    { params: { from, to, query: query?.trim() || undefined, status, page, size } },
  );
  return data;
}

export async function depositReport(from: string, to: string, page = 0, size = 100, query?: string, status?: string) {
  const { data } = await http.get<PageResponse<DepositReportResponse>>(
    "/api/v1/admin/deposits/report",
    { params: { from, to, query: query?.trim() || undefined, status, page, size } },
  );
  return data;
}

export async function prizeEntitlementsReport(
  from: string, to: string, page = 0, size = 100, query?: string, status?: string,
) {
  const { data } = await http.get<PageResponse<PrizeEntitlementResponse>>(
    "/api/v1/admin/prize-entitlements/report",
    { params: { from, to, query: query?.trim() || undefined, status, page, size } },
  );
  return data;
}

export async function auditLogDetail(auditLogId: number) {
  const { data } = await http.get<AdminAuditLogDetailResponse>(`/api/v1/admin/audit-logs/${auditLogId}`);
  return data;
}

export async function reviewQueue(page = 0, size = 20) {
  const { data } = await http.get<PageResponse<AdminReviewQueueItemResponse>>('/api/v1/admin/review-queue', {
    params: { page, size },
  });
  return data;
}

export async function adminUsers(page = 0, size = 20, search = "", status = "") {
  const { data } = await http.get<PageResponse<UserSummaryResponse>>('/api/v1/admin/users', {
    params: { page, size, search: search.trim() || undefined, status: status.trim() || undefined },
  });
  return data;
}

export async function adminUserDetail(userId: number) {
  const { data } = await http.get<UserSummaryResponse>(`/api/v1/admin/users/${userId}`);
  return data;
}

export interface StaffRoleResponse {
  roleKey: string;
  displayName: string;
  description: string;
  systemProtected: boolean;
  active: boolean;
  version: number;
  permissions: string[];
}

export interface StaffRoleAssignmentReasonResponse {
  code: string;
  labelEn: string;
  labelAm: string;
}

export interface StaffPermissionResponse {
  key: string;
  domain: string;
  description: string;
  sensitive: boolean;
  delegable: boolean;
}

export interface StaffRoleAccessRequestResponse {
  id: number;
  requestVersion: number;
  targetUserId: number;
  targetDisplayName: string;
  targetEmail: string | null;
  previousRoleKeys: string[];
  expectedRoleKeys: string[];
  proposedRoleKeys: string[];
  previousPermissions: string[];
  proposedPermissions: string[];
  requesterUserId: number;
  requesterDisplayName: string;
  approverUserId: number | null;
  approverDisplayName: string | null;
  reason: string;
  reasonCode: string | null;
  reasonDetails: string | null;
  status: string;
  submittedAt: string;
  decidedAt: string | null;
  decisionReason: string | null;
  finalRoleKeys: string[] | null;
  finalPermissions: string[] | null;
  outcome: string | null;
  supersededByRequestId?: number | null;
}

export interface StaffRoleAssignmentResponse {
  userId: number;
  staffRoles: string[];
  effectivePermissions: string[];
  securityTokenVersion: number;
  accessRequestId: number | null;
  accessRequestStatus: string | null;
}

export async function staffRoles() {
  const { data } = await http.get<StaffRoleResponse[]>("/api/v1/admin/roles");
  return data;
}

export async function staffPermissions() {
  const { data } = await http.get<StaffPermissionResponse[]>("/api/v1/admin/roles/permissions");
  return data;
}

export async function staffRoleAssignmentReasons() {
  const { data } = await http.get<StaffRoleAssignmentReasonResponse[]>(
    "/api/v1/admin/roles/assignment-reasons",
  );
  return data;
}

export async function staffRoleAccessRequests() {
  const { data } = await http.get<StaffRoleAccessRequestResponse[]>("/api/v1/admin/roles/access-requests");
  return data;
}

export async function decideStaffRoleAccessRequest(
  requestId: number,
  decision: "approve" | "reject",
  request: { expectedRequestVersion: number; reason: string },
) {
  const { data } = await http.post<StaffRoleAccessRequestResponse>(
    `/api/v1/admin/roles/access-requests/${requestId}/${decision}`,
    request,
  );
  return data;
}

export async function createStaffRole(request: {
  displayName: string;
  description: string;
  permissions: string[];
  reason: string;
}) {
  const { data } = await http.post<StaffRoleResponse>("/api/v1/admin/roles", request);
  return data;
}

export async function updateStaffRole(
  roleKey: string,
  request: {
    displayName: string;
    description: string;
    permissions: string[];
    expectedVersion: number;
    reason: string;
  },
) {
  const { data } = await http.put<StaffRoleResponse>(`/api/v1/admin/roles/${encodeURIComponent(roleKey)}`, request);
  return data;
}

export async function deactivateStaffRole(roleKey: string, reason: string) {
  const { data } = await http.delete<StaffRoleResponse>(
    `/api/v1/admin/roles/${encodeURIComponent(roleKey)}`,
    { params: { reason } },
  );
  return data;
}

export async function assignAdminUserStaffRoles(
  userId: number,
  request: {
    roleKeys: string[];
    expectedSecurityTokenVersion: number;
    reasonCode: string;
    reasonDetails: string | null;
  },
) {
  const { data } = await http.put<StaffRoleAssignmentResponse>(`/api/v1/admin/roles/users/${userId}`, request);
  return data;
}

export async function refreshAdminUserProfile() {
  const { data } = await http.get<MeResponse>("/api/v1/auth/me");
  return data.user;
}

export async function logoutAdminSession(accessToken: string) {
  await http.post<void>("/api/v1/auth/logout", undefined, {
    headers: { Authorization: `Bearer ${accessToken}` },
  });
}

export async function updateMyPreferences(request: { preferredLanguage?: string; preferredCalendar?: string }) {
  const { data } = await http.put<MeResponse>("/api/v1/me/preferences", request);
  return data.user;
}

export async function updateMyProfile(request: { displayName: string; phoneNumber: string }) {
  const { data } = await http.put<AuthResponse>("/api/v1/me/profile", request);
  return data;
}

export async function createAdminUser(request: AdminUserCreateRequest) {
  const { data } = await http.post<UserSummaryResponse>('/api/v1/admin/users', request);
  return data;
}

export async function resendAdminUserActivation(userId: number) {
  await http.post<void>(`/api/v1/admin/users/${userId}/resend-activation`);
}

export async function resetAdminUserPassword(userId: number) {
  await http.post<void>(`/api/v1/admin/users/${userId}/reset-password`);
}

export async function resetAdminAccountPassword(request: { token: string; newPassword: string }) {
  await http.post<void>("/api/v1/admin/reset-password", request);
}

export async function validateAdminPasswordResetToken(token: string) {
  await publicHttp.post<void>("/api/v1/admin/reset-password/validate", { token });
}

export async function updateAdminUser(userId: number, request: AdminUserUpdateRequest) {
  const { data } = await http.put<UserSummaryResponse>(`/api/v1/admin/users/${userId}`, request);
  return data;
}


export async function supportTickets(
  query?: string,
  status?: string,
  category?: string,
  assignedToUserId?: string,
  priority?: string,
  page = 0,
  size = 20,
) {
  const { data } = await http.get<PageResponse<SupportTicketSummaryResponse>>('/api/v1/admin/support/tickets', {
    params: { query, status, category, assignedToUserId, priority, page, size },
  });
  return data;
}

export async function supportTicketReport(
  from: string, to: string, page = 0, size = 100, query?: string, status?: string,
) {
  const { data } = await http.get<PageResponse<SupportTicketSummaryResponse>>(
    "/api/v1/admin/support/tickets/report",
    { params: { from, to, query: query?.trim() || undefined, status, page, size } },
  );
  return data;
}

export async function supportAssignees() {
  const { data } = await http.get<SupportAssigneeResponse[]>("/api/v1/admin/support/tickets/assignees");
  return data;
}

export async function supportTicketDetail(ticketId: number) {
  const { data } = await http.get<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}`);
  return data;
}

export async function assignSupportTicket(ticketId: number, body: SupportTicketAssignmentRequest, idempotencyKey: string) {
  const { data } = await http.post<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/assign`, body, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function replySupportTicket(ticketId: number, body: SupportTicketMessageRequest, idempotencyKey: string) {
  const { data } = await http.post<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/messages`, body, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function noteSupportTicket(ticketId: number, body: SupportTicketMessageRequest, idempotencyKey: string) {
  const { data } = await http.post<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/notes`, body, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function updateSupportTicketStatus(ticketId: number, body: SupportTicketStatusUpdateRequest, idempotencyKey: string) {
  const { data } = await http.put<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/status`, body, { headers: { "Idempotency-Key": idempotencyKey } });
  return data;
}

export async function reportingCatalog() {
  const { data } = await http.get<ReportDefinition[]>('/api/v1/admin/reporting/reports');
  return data;
}

export async function executeReport(reportId: string, request: ReportExecutionRequest, signal?: AbortSignal) {
  const { data } = await http.post<ReportExecutionResponse>(
    `/api/v1/admin/reporting/reports/${encodeURIComponent(reportId)}/execute`, request, { signal },
  );
  return data;
}

export async function exportReport(reportId: string, request: ReportExecutionRequest, format = "CSV") {
  const { data } = await http.post<Blob>(
    `/api/v1/admin/reporting/reports/${encodeURIComponent(reportId)}/export`, request,
    { responseType: 'blob', params: { format } },
  );
  return data;
}

export type SavedReportConfiguration = { id: string; name: string; reportId: string; preferredFormat: string; favorite: boolean; configuration: ReportExecutionRequest; visibleColumns: string[]; createdAt: string; updatedAt: string };
export type SavedReportConfigurationRequest = { name: string; reportId: string; preferredFormat: string; favorite: boolean; configuration: ReportExecutionRequest; visibleColumns: string[] };
export type ScheduledReportConfiguration = { id: string; name: string; reportId: string; preferredFormat: string; frequency: string; localExecutionTime: string; timezone: string; dayOfWeek: number | null; dayOfMonth: number | null; relativePeriod: string; enabled: boolean; nextExecutionAt: string | null; lastExecutionAt: string | null; configuration: ReportExecutionRequest; visibleColumns: string[] };
export type ScheduledReportConfigurationRequest = Omit<ScheduledReportConfiguration, "id" | "nextExecutionAt" | "lastExecutionAt"> & { configuration: ReportExecutionRequest };

export async function savedReportConfigurations() {
  const { data } = await http.get<SavedReportConfiguration[]>("/api/v1/admin/reporting/saved-configurations"); return data;
}
export async function saveReportConfiguration(body: SavedReportConfigurationRequest, id?: string) {
  const { data } = id ? await http.put<SavedReportConfiguration>(`/api/v1/admin/reporting/saved-configurations/${encodeURIComponent(id)}`,body)
    : await http.post<SavedReportConfiguration>("/api/v1/admin/reporting/saved-configurations",body); return data;
}
export async function deleteReportConfiguration(id: string) { await http.delete(`/api/v1/admin/reporting/saved-configurations/${encodeURIComponent(id)}`); }
export async function duplicateReportConfiguration(id: string) { const { data } = await http.post<SavedReportConfiguration>(`/api/v1/admin/reporting/saved-configurations/${encodeURIComponent(id)}/duplicate`); return data; }
export async function executeSavedReport(id: string) { const { data } = await http.post<ReportExecutionResponse>(`/api/v1/admin/reporting/saved-configurations/${encodeURIComponent(id)}/execute`); return data; }
export async function scheduledReportConfigurations() { const { data } = await http.get<ScheduledReportConfiguration[]>("/api/v1/admin/reporting/schedules"); return data; }
export async function saveScheduledReport(body: ScheduledReportConfigurationRequest,id?:string) {
  const { data }=id?await http.put<ScheduledReportConfiguration>(`/api/v1/admin/reporting/schedules/${encodeURIComponent(id)}`,body):await http.post<ScheduledReportConfiguration>("/api/v1/admin/reporting/schedules",body); return data;
}
export async function deleteScheduledReport(id:string){await http.delete(`/api/v1/admin/reporting/schedules/${encodeURIComponent(id)}`);}
export async function setScheduledReportEnabled(id:string,enabled:boolean){const {data}=await http.put<ScheduledReportConfiguration>(`/api/v1/admin/reporting/schedules/${encodeURIComponent(id)}/enabled`,null,{params:{enabled}});return data;}
export async function runScheduledReport(id:string){const {data}=await http.post<{executionId:string}>(`/api/v1/admin/reporting/schedules/${encodeURIComponent(id)}/run`);return data;}
export async function scheduledReportHistory(id:string){const {data}=await http.get<Record<string,unknown>[]>(`/api/v1/admin/reporting/schedules/${encodeURIComponent(id)}/executions`);return data;}
export async function downloadScheduledReport(executionId:string){const response=await http.get<Blob>(`/api/v1/admin/reporting/executions/${encodeURIComponent(executionId)}/download`,{responseType:"blob"});const disposition=String(response.headers["content-disposition"]??"");const filename=disposition.match(/filename="?([^";]+)"?/i)?.[1]??"scheduled-report";return {blob:response.data,filename};}
