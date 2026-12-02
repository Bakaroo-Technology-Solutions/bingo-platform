import { http } from './http';
import type { PageResponse } from './types';

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
  user: AdminUserProfile;
}

export interface AdminUserProfile {
  id: number;
  displayName: string;
  email: string | null;
  phoneNumber: string | null;
  roles: string[];
  status: string;
  createdAt: string;
  updatedAt: string;
  mustChangePassword?: boolean;
  preferredLanguage?: string;
  preferredCalendar?: string;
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

export interface AdminDashboardMetricsResponse {
  generatedAt: string;
  businessTimezone: string;
  activePlayers: number;
  activeAgents: number;
  openSupportTickets: number;
  openDepositReviews: number;
  openAgentFloatReviews: number;
  openWinClaims: number;
  activeSessions: number;
  playerWalletBalanceTotal: string;
  agentFloatAvailableTotal: string;
  agentFloatClearingTotal: string;
  pendingWithdrawals: number;
  supportTicketsNeedingResponse: number;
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

export interface AdminPlayerSummaryResponse {
  id: number;
  displayName: string;
  normalizedPhone: string;
  roles: string[];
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
  submittedCashAmount: string;
  calculatedCreditAmount: string;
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
  roles: string[];
  status: string;
  createdAt: string;
  updatedAt: string;
  walletCurrency: string | null;
  walletAvailableBalance: string | null;
  walletPromotionalBalance: string | null;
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
  roomId: number;
  roomName: string;
  sessionName: string;
  state: string;
  scheduledStartAt: string;
  startedAt: string | null;
  endedAt: string | null;
  ticketPrice: string;
  currency: string;
  sessionCapacity: number;
  ticketCount: number;
  drawCount: number;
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
  roles: string[];
  status: string;
  createdAt: string;
  updatedAt: string;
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
  roles: string[];
}

export interface AdminUserUpdateRequest {
  displayName: string;
  email: string;
  phoneNumber: string | null;
  status: string;
  roles: string[];
}

export interface AdminAgentSummaryResponse {
  agentId: number;
  userId: number;
  displayName: string;
  normalizedPhone: string;
  status: string;
  city: string | null;
  territory: string | null;
  createdAt: string;
  updatedAt: string;
  ticketSalesCount: number;
  floatTransactionCount: number;
  topUpRequestCount: number;
  payoutVerificationCount: number;
}

export interface AdminAgentDetailResponse extends AdminAgentSummaryResponse {
  idDocumentType: string;
  idDocumentNumber: string;
  idDocumentFrontReference: string | null;
  idDocumentBackReference: string | null;
}

export interface AgentProfileResponse {
  agentId: number | null;
  userId: number | null;
  phoneNumber: string;
  displayName: string;
  status: string;
  city: string | null;
  territory: string | null;
  idDocumentType: string | null;
  idDocumentNumber: string | null;
  idDocumentFrontReference: string | null;
  idDocumentBackReference: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface AgentDashboardResponse {
  agentId: number;
  status: string;
  availableFloat: string;
  clearingFloat: string;
  ticketsSold: number;
  commissionAccruals: number;
  topUpRequests: number;
  generatedAt: string;
}

export interface AgentFloatResponse {
  agentId: number;
  floatId: number;
  currency: string;
  availableBalance: string;
  clearingBalance: string;
  updatedAt: string;
}

export interface AgentFloatTransactionResponse {
  id: number;
  agentFloatId: number;
  transactionType: string;
  amount: string;
  availableBefore: string;
  availableAfter: string;
  clearingBefore: string;
  clearingAfter: string;
  relatedEntityType: string | null;
  relatedEntityId: number | null;
  operationId: string;
  note: string | null;
  createdAt: string;
}

export interface CommissionAccrualResponse {
  id: number;
  agentId: number;
  ticketId: number;
  sessionId: number;
  commissionRuleVersion: number;
  saleAmount: string;
  commissionAmount: string;
  status: string;
  operationId: string;
  createdAt: string;
  settledAt: string | null;
  settlementReference: string | null;
  settlementNote: string | null;
}

export interface FloatTopUpRequestResponse {
  id: number;
  agentId: number;
  requestedByUserId: number;
  amount: string;
  currency: string;
  status: string;
  operationId: string;
  reviewNote: string | null;
  reviewedByUserId: number | null;
  reviewedAt: string | null;
  createdAt: string;
  updatedAt: string;
  submissionNote?: string | null;
    receivingBankAccountId?: number | null;
    bankNameSnapshot?: string | null;
    maskedAccountSnapshot?: string | null;
    accountHolderSnapshot?: string | null;
    transferReference?: string | null;
    supportingEvidenceNote?: string | null;
}

export interface AdminFloatTopUpRequestResponse extends FloatTopUpRequestResponse {
  agentDisplayName: string;
  agentPhoneNumber: string;
}

export interface CommissionRuleRequest {
  commissionRateBps: number;
  effectiveFrom: string;
  active: boolean;
}

export interface AdminCommissionRuleResponse extends CommissionRuleRequest {
  id: number | null;
  versionNumber: number;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface ReviewFloatTopUpRequest {
  approve: boolean;
  reviewNote: string;
}

export interface FloatBankAccountResponse {
  id: number;
  bankName: string;
  maskedAccountNumber: string;
  accountHolderName: string;
  currency: string;
  active: boolean;
  playerDepositsEnabled: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface FloatBankAccountRequest {
  bankName: string;
  accountNumber: string;
  accountHolderName: string;
  currency: "ETB";
}

export interface FloatVerificationResponse {
  id: number | null;
  requestId: number | null;
  statementEntryId: number | null;
  reviewerUserId: number;
  outcome: string;
  exceptionReason: string | null;
  evidenceSource: string;
  actualReceivingBankAccountId: number | null;
  bankTransactionReference: string | null;
  verifiedAmount: string | null;
  bankTransactionDate: string | null;
  verifiedAt: string;
  synthetic: boolean;
}

export interface FloatPostingResponse {
  journalId: number;
  requestId: number;
  postingReference: string;
  simulated: boolean;
  currency: string;
  amount: string;
  availableBalance: string;
  verifierUserId: number;
  approverUserId: number;
  postedAt: string;
}

export interface FloatReconciliationResponse {
  statementDate: string;
  syntheticQaData: boolean;
  settledStatementCount: number;
  settledStatementAmount: string;
  postingCount: number;
  postedAmount: string;
  debitTotal: string;
  creditTotal: string;
  unmatchedSettledStatementCount: number;
  verifiedUnpostedRequestCount: number;
  unresolvedExceptionCount: number;
  statementToPostingDifference: string;
  journalBalanced: boolean;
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
  roles: string[];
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
  amount: number;
  settlementPath: string;
}

export interface BingoRoomResponse {
  id: number;
  version?: number;
  name: string;
  description: string | null;
  ticketPrice: string;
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
  cashBackedRevenue: string;
  commissionLiability: string;
  prizeLiability: string;
  costReserve: string;
  requiredHouseRetention: string;
  totalRequired: string;
  funded: boolean;
}

export interface GameSessionResponse {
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
  startedAt: string | null;
  endedAt: string | null;
  ticketPrice: string;
  currency: string;
  sessionCapacity: number;
  maxTicketsPerPlayer: number;
  ticketSalesCloseOnSessionStart: boolean;
  allowMultipleWinnersPerPrize: boolean;
  configuredPatterns: string[];
  configuredPrizes: BingoPatternConfig[];
  ticketCount: number;
  drawCount: number;
  createdAt: string;
  updatedAt: string;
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
  prizeAmount?: string | null;
  prizeCurrency?: string | null;
  prizeStatus?: string | null;
  settlementPath?: string | null;
  payoutCode?: string | null;
  id: number;
  ticketId: number;
  sessionId: number;
  claimantId: number;
  claimantDisplayName?: string;
  claimantPhoneNumber?: string;
  publicTicketCode?: string;
  claimedPattern: string;
  status: string;
  serverValidationPassed: boolean;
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
  prizeAmount: string;
  currency: string;
  operationId: string;
  createdAt: string;
  settledAt: string | null;
  settledBy: number | null;
  settlementReference: string | null;
  settlementNote: string | null;
}

export interface WalletBalanceResponse {
  walletId: number;
  currency: string;
  availableBalance: string;
  promotionalBalance: string;
  totalBalance: string;
  updatedAt: string;
}

export interface WalletTransactionResponse {
  id: number;
  operationId: string;
  transactionType: string;
  amount: string;
  balanceBefore: string;
  balanceAfter: string;
  transferableBalanceBefore: string | null;
  transferableBalanceAfter: string | null;
  promotionalBalanceBefore: string | null;
  promotionalBalanceAfter: string | null;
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
  amount: number;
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
  amount: string;
  currency: string;
  note: string | null;
  status: string;
  senderBalanceBefore: string;
  senderBalanceAfter: string;
  recipientBalanceBefore: string;
  recipientBalanceAfter: string;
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
  amount: string;
  balanceBefore: string;
  balanceAfter: string;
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
  rewardAmount: number;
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
  rewardAmount: string;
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
  thresholdAmount?: number | null;
}

export interface PromotionalRewardGrantResponse extends SignupRewardGrantResponse {
  campaignName: string;
  triggerType: PromotionalRewardTrigger;
  awardedByUserId: number | null;
}

export interface WalletTransferSettingsResponse {
  id: number;
  enabled: boolean;
  maxSingleTransferAmount: string;
  periodOutgoingLimitAmount: string;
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
  maxSingleTransferAmount: number;
  periodOutgoingLimitAmount: number;
  limitPeriod: "DAILY" | "WEEKLY" | "BIWEEKLY" | "MONTHLY";
  currency: string;
  effectiveFrom: string;
  effectiveUntil?: string | null;
  reason?: string | null;
}

export interface DepositClaimResponse {
  id: number;
  operationId: string;
  playerId: number;
  playerDisplayName: string;
  playerPhoneNumber: string | null;
  submittedCashAmount: string;
  currency: string;
  conversionRateSnapshot: string;
  calculatedCreditAmount: string;
  normalizedTelebirrReference: string;
  status: string;
  submittedAt: string;
  reviewedBy: number | null;
  reviewedAt: string | null;
  reviewNote: string | null;
  verifiedBy: number | null;
  verifiedAt: string | null;
  paymentInstructions: PaymentInstructionsResponse | null;
}

export interface DepositVerificationResponse {
  id: number;
  depositClaimId: number;
  statementEntryId: number | null;
  receivingBankAccountId: number | null;
  transactionReference: string | null;
  amount: string | null;
  currency: string | null;
  transactionDate: string | null;
  outcome: string;
  evidenceSource: string;
  synthetic: boolean;
  reviewerUserId: number;
  createdAt: string;
}

export interface WalletAdjustmentSubmissionRequest {
  amount: number;
  currency: string;
  reason: string;
  supportingReference: string;
  idempotencyKey?: string;
}

export interface WalletAdjustmentRequestResponse {
  id: number;
  playerId: number;
  makerUserId: number;
  amount: string;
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
  balanceBefore: string | null;
  balanceAfter: string | null;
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

export interface WalletAdjustmentRequest {
  amount: number;
  currency: string;
  reason: string;
  idempotencyKey?: string;
}

export interface WalletAdjustmentResponse {
  operationId: string;
  walletId: number;
  playerId: number;
  amount: string;
  balanceBefore: string;
  balanceAfter: string;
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
  const { data } = await http.post<AuthResponse>('/api/v1/admin/login', request);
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

export async function createSession(roomId: number, body: Record<string, unknown>) {
  const { data } = await http.post<GameSessionResponse>(`/api/v1/admin/rooms/${roomId}/sessions`, body);
  return data;
}

export async function updateSession(sessionId: number, body: Record<string, unknown>) {
  const { data } = await http.put<GameSessionResponse>(`/api/v1/admin/sessions/${sessionId}`, body);
  return data;
}

export async function updateSessionState(sessionId: number, state: string) {
  const { data } = await http.put<GameSessionResponse>(`/api/v1/admin/sessions/${sessionId}/state`, { state });
  return data;
}

export async function sessionDraws(sessionId: number, afterSequence?: number) {
  const { data } = await http.get<DrawEventResponse[]>(`/api/v1/sessions/${sessionId}/draws`, {
    params: afterSequence == null ? undefined : { afterSequence },
  });
  return data;
}

export async function postDraw(sessionId: number) {
  const { data } = await http.post<DrawEventResponse>(`/api/v1/admin/sessions/${sessionId}/draws`);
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
  const { data } = await http.post<WinClaimResponse>(`/api/v1/admin/win-claims/${claimId}/approve`, { reviewNote: body.reviewNote }, {
    headers: body.idempotencyKey ? { 'Idempotency-Key': body.idempotencyKey } : undefined,
  });
  return data;
}

export async function rejectWinClaim(claimId: number, body: WinClaimReviewRequest) {
  const { data } = await http.post<WinClaimResponse>(`/api/v1/admin/win-claims/${claimId}/reject`, { reviewNote: body.reviewNote }, {
    headers: body.idempotencyKey ? { 'Idempotency-Key': body.idempotencyKey } : undefined,
  });
  return data;
}

export async function prizeEntitlements(page = 0, size = 20, query?: string, status?: string) {
  const { data } = await http.get<PageResponse<PrizeEntitlementResponse>>('/api/v1/admin/prize-entitlements', {
    params: { page, size, query, status },
  });
  return data;
}

export async function adminPrizeEntitlement(entitlementId: number) {
  const { data } = await http.get<PrizeEntitlementResponse>(`/api/v1/admin/prize-entitlements/${entitlementId}`);
  return data;
}

export interface PrizeEntitlementSettlementRequest {
  settlementReference: string;
  settlementNote?: string;
}

export async function settlePrizeEntitlement(
  entitlementId: number,
  body: PrizeEntitlementSettlementRequest,
) {
  const { data } = await http.post<PrizeEntitlementResponse>(`/api/v1/admin/prize-entitlements/${entitlementId}/settle`, body);
  return data;
}

export async function deposits(page = 0, size = 20, query?: string, status?: string) {
  const { data } = await http.get<PageResponse<DepositClaimResponse>>('/api/v1/admin/deposits', {
    params: { page, size, query, status },
  });
  return data;
}

 export interface WithdrawalResponse { id:number; operationId:string; playerId:number; playerDisplayName:string; playerPhoneNumber:string|null; amount:string; currency:string; destinationType:string; accountName:string; phoneNumber:string|null; bankName:string|null; accountNumber:string|null; status:string; createdAt:string; reviewedBy:number|null; reviewedAt:string|null; transferReference:string|null; reviewNote:string|null; paymentEvidence:string|null }
 export interface WithdrawalReviewRequest { transferReference?:string; reviewNote:string; paymentEvidence?:string; idempotencyKey:string }
export async function withdrawals(page=0,size=20,query?:string,status?:string){const {data}=await http.get<PageResponse<WithdrawalResponse>>('/api/v1/admin/wallet/withdrawals',{params:{page,size,query,status}});return data;}
 export async function reviewWithdrawal(id:number,action:'complete'|'reject',body:WithdrawalReviewRequest){const {data}=await http.post<WithdrawalResponse>(`/api/v1/admin/wallet/withdrawals/${id}/${action}`,{transferReference:body.transferReference,reviewNote:body.reviewNote,paymentEvidence:body.paymentEvidence},{headers:{'Idempotency-Key':body.idempotencyKey}});return data;}

export async function deposit(depositId: number) {
  const { data } = await http.get<DepositClaimResponse>(`/api/v1/admin/deposits/${depositId}`);
  return data;
}

export async function approveDeposit(depositId: number, body: DepositReviewRequest) {
  const { data } = await http.post<DepositClaimResponse>(
    `/api/v1/admin/deposits/${depositId}/approve`,
    { reviewNote: body.reviewNote },
    { headers: body.idempotencyKey ? { 'Idempotency-Key': body.idempotencyKey } : undefined },
  );
  return data;
}

export async function rejectDeposit(depositId: number, body: DepositReviewRequest) {
  const { data } = await http.post<DepositClaimResponse>(
    `/api/v1/admin/deposits/${depositId}/reject`,
    { reviewNote: body.reviewNote },
    { headers: body.idempotencyKey ? { 'Idempotency-Key': body.idempotencyKey } : undefined },
  );
  return data;
}

export async function verifyDeposit(depositId: number, paymentReference: string, idempotencyKey: string) {
  const { data } = await http.post<DepositVerificationResponse>(
    `/api/v1/admin/deposits/${depositId}/verify`,
    { paymentReference },
    { headers: { 'Idempotency-Key': idempotencyKey } },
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
) {
  const { data } = await http.post<WalletAdjustmentRequestResponse>(
    `/api/v1/admin/wallet-adjustment-requests/${requestId}/${decision}`,
    { reviewNote },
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

export async function refreshAdminUserProfile() {
  const { data } = await http.get<MeResponse>("/api/v1/auth/me");
  return data.user;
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

export async function updateAdminUser(userId: number, request: AdminUserUpdateRequest) {
  const { data } = await http.put<UserSummaryResponse>(`/api/v1/admin/users/${userId}`, request);
  return data;
}


export async function setAgentPin(userId: number, pin: string) {
  await http.post<void>(`/api/v1/admin/users/${userId}/agent-pin`, { pin });
}

export async function adminAgents(page = 0, size = 20, query?: string, status?: string) {
  const { data } = await http.get<PageResponse<AdminAgentSummaryResponse>>('/api/v1/admin/agents', {
    params: { page, size, query: query || undefined, status: status || undefined },
  });
  return data;
}

export async function adminAgentDetail(agentId: number) {
  const { data } = await http.get<AdminAgentDetailResponse>(`/api/v1/admin/agents/${agentId}`);
  return data;
}

export async function adminAgentFloatBalance(agentId: number) {
  const { data } = await http.get<AgentFloatResponse>(`/api/v1/admin/agents/${agentId}/float`);
  return data;
}

export async function adminAgentFloatHistory(agentId: number, page = 0, size = 20) {
  const { data } = await http.get<PageResponse<AgentFloatTransactionResponse>>(
    `/api/v1/admin/agents/${agentId}/float/history`, { params: { page, size } },
  );
  return data;
}

export async function approveAgent(agentId: number) {
  const { data } = await http.post<AgentProfileResponse>(`/api/v1/admin/agents/${agentId}/approve`);
  return data;
}

export async function suspendAgent(agentId: number) {
  const { data } = await http.post<AgentProfileResponse>(`/api/v1/admin/agents/${agentId}/suspend`);
  return data;
}

export async function reviewFloatTopUpRequest(requestId: number, body: ReviewFloatTopUpRequest) {
  const { data } = await http.post<FloatTopUpRequestResponse>(`/api/v1/admin/agents/float-top-up-requests/${requestId}/review`, body);
  return data;
}

export async function adminFloatTopUpRequests(page = 0, size = 20, status = "PENDING", query?: string) {
  const { data } = await http.get<PageResponse<AdminFloatTopUpRequestResponse>>(
    "/api/v1/admin/agents/float-top-up-requests",
    { params: { page, size, status, query } },
  );
  return data;
}

export async function adminFloatBankAccounts() {
  const { data } = await http.get<FloatBankAccountResponse[]>("/api/v1/admin/float-bank-accounts");
  return data;
}

export async function createFloatBankAccount(body: FloatBankAccountRequest) {
  const { data } = await http.post<FloatBankAccountResponse>("/api/v1/admin/float-bank-accounts", body);
  return data;
}

export async function setFloatBankAccountActive(accountId: number, active: boolean) {
  const { data } = await http.put<FloatBankAccountResponse>(
    `/api/v1/admin/float-bank-accounts/${accountId}/active`, null, { params: { active } },
  );
  return data;
}

export async function setFloatBankAccountPlayerDepositsEnabled(accountId: number, enabled: boolean) {
  const { data } = await http.put<FloatBankAccountResponse>(
    `/api/v1/admin/float-bank-accounts/${accountId}/player-deposit-eligibility`,
    null,
    { params: { enabled } },
  );
  return data;
}

export async function recordSyntheticFloatBankStatement(body: {
  receivingBankAccountId: number; transactionReference: string; amount: string; currency: "ETB";
  transactionDate: string; settlementState: "SETTLED" | "UNSETTLED" | "REVERSED";
}) {
  const { data } = await http.post<FloatVerificationResponse>("/api/v1/admin/float-bank-statements/synthetic", body);
  return data;
}

export async function verifyFloatTopUp(requestId: number, body: {
  statementEntryId?: number; exceptionOutcome?: string; exceptionReason?: string;
}) {
  const { data } = await http.post<FloatVerificationResponse>(
    `/api/v1/admin/agents/float-top-up-requests/${requestId}/verify`, body,
  );
  return data;
}

export async function floatTopUpVerificationHistory(requestId: number) {
  const { data } = await http.get<FloatVerificationResponse[]>(
    `/api/v1/admin/agents/float-top-up-requests/${requestId}/verifications`,
  );
  return data;
}

export async function postVerifiedFloatTopUp(requestId: number, reviewNote: string) {
  const { data } = await http.post<FloatPostingResponse>(
    `/api/v1/admin/agents/float-top-up-requests/${requestId}/post`, { approve: true, reviewNote },
  );
  return data;
}

export async function dailyFloatReconciliation(date: string) {
  const { data } = await http.get<FloatReconciliationResponse>(
    "/api/v1/admin/float-reconciliation/daily", { params: { date } },
  );
  return data;
}

export async function commissionRule(body: CommissionRuleRequest) {
  const { data } = await http.post<CommissionRuleRequest>('/api/v1/admin/agents/commission-rules', body);
  return data;
}

export async function currentCommissionRule() {
  const { data } = await http.get<AdminCommissionRuleResponse>('/api/v1/admin/agents/commission-rules/current');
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

export async function assignSupportTicket(ticketId: number, body: SupportTicketAssignmentRequest) {
  const { data } = await http.post<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/assign`, body);
  return data;
}

export async function replySupportTicket(ticketId: number, body: SupportTicketMessageRequest) {
  const { data } = await http.post<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/messages`, body);
  return data;
}

export async function noteSupportTicket(ticketId: number, body: SupportTicketMessageRequest) {
  const { data } = await http.post<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/notes`, body);
  return data;
}

export async function updateSupportTicketStatus(ticketId: number, body: SupportTicketStatusUpdateRequest) {
  const { data } = await http.put<SupportTicketResponse>(`/api/v1/admin/support/tickets/${ticketId}/status`, body);
  return data;
}
