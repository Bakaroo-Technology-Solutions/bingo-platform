import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useTranslation } from "react-i18next";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useState } from "react";
import {
  Alert,
  Avatar,
  Box,
  Button,
  ButtonBase,
  Card,
  CardContent,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Grid,
  MenuItem,
  Stack,
  Tab,
  Tabs,
  TextField,
  Typography,
} from "@mui/material";
import { useLocation, useNavigate, useParams } from "react-router-dom";
import { Link as RouterLink } from "react-router-dom";
import {
  playerDetail,
  reviewWalletAdjustmentRequest,
  submitWalletAdjustmentRequest,
  updatePlayerStatus,
  walletAdjustmentHistory,
} from "../../api/admin";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { StatusState } from "../../components/StatusState";
import {
  ListRefreshButton,
  ListRefreshError,
} from "../../components/ListRefreshButton";
import { translateAdminRole, translateAdminStatus } from "../../i18n";
import {
  isDecimalAmountAtLeast,
  isValidMoneyInput,
  useAdminCurrencyFormatter,
} from "../../utils/moneyFormatting";
import {
  PlayerActivityDialog,
  type PlayerActivityType,
} from "./PlayerActivityDialog";

interface AdjustmentDraft {
  amount: string;
  direction: "CREDIT" | "DEBIT";
  reason: string;
  reference: string;
  currency: string;
}

const emptyDraft: AdjustmentDraft = {
  amount: "",
  direction: "CREDIT",
  reason: "",
  reference: "",
  currency: "ETB",
};

const accountStatusReasonOptions = [
  { value: "SUSPECTED_FRAUD", label: "Suspected fraudulent activity" },
  { value: "POLICY_VIOLATION", label: "Policy violation" },
  { value: "SECURITY_CONCERN", label: "Security concern" },
  { value: "IDENTITY_VERIFICATION_REQUIRED", label: "Identity verification required" },
  { value: "DUPLICATE_ACCOUNT", label: "Duplicate account" },
  { value: "PAYMENT_DISPUTE", label: "Payment dispute or chargeback" },
  { value: "PLAYER_REQUESTED_CLOSURE", label: "Player requested account closure" },
  { value: "LEGAL_OR_REGULATORY_REQUIREMENT", label: "Legal or regulatory requirement" },
  { value: "OTHER", label: "Other" },
] as const;

type PlayerAccountStatus = "ACTIVE" | "SUSPENDED";

function nextAllowedPlayerStatus(status: string): PlayerAccountStatus | null {
  if (status === "ACTIVE") return "SUSPENDED";
  if (status === "SUSPENDED") return "ACTIVE";
  return null;
}

function adjustmentReason(draft: AdjustmentDraft) {
  const reason = draft.reason.trim();
  const reference = draft.reference.trim();
  return reference ? `${reason} (Reference: ${reference})` : reason;
}

function isValidAdjustmentAmount(value: string) {
  return isValidMoneyInput(value) && isDecimalAmountAtLeast(value, "0.01");
}

function PlayerActivityCard({
  title,
  value,
  description,
  onClick,
}: {
  title: string;
  value: ReactNode;
  description: string;
  onClick?: () => void;
}) {
  const { t } = useTranslation();
  return (
    <Card sx={{ border: "1px solid", borderColor: "divider", height: "100%" }}>
      <ButtonBase
        onClick={onClick}
        disabled={!onClick}
        sx={{
          display: "block",
          height: "100%",
          textAlign: "left",
          width: "100%",
        }}
        aria-label={
          onClick
            ? t("View {{title}} details", { title: title.toLowerCase() })
            : undefined
        }
      >
        <Box sx={{ p: 2 }}>
          <Typography variant="overline">{title}</Typography>
          <Typography variant="h5">{value}</Typography>
          <Typography variant="caption" color="text.secondary">
            {description}
          </Typography>
        </Box>
      </ButtonBase>
    </Card>
  );
}

export function PlayerDetailPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const { playerId } = useParams();
  const id = Number(playerId);
  const validPlayerId = Number.isSafeInteger(id) && id > 0;
  const playerSections = ["player-activity", "player-wallet", "player-account"] as const;
  const activePlayerSection = playerSections.includes(
    location.hash.slice(1) as (typeof playerSections)[number],
  ) ? location.hash.slice(1) : "player-activity";
  const session = useSession();
  const canViewWalletAdjustments = hasPermission(
    session?.user,
    "FINANCE_WALLET_ADJUSTMENT_VIEW",
  );
  const canRequestWalletAdjustments = hasPermission(
    session?.user,
    "FINANCE_WALLET_ADJUSTMENT_REQUEST",
  );
  const canApproveWalletAdjustments = hasPermission(
    session?.user,
    "FINANCE_WALLET_ADJUSTMENT_APPROVE",
  );
  const canRejectWalletAdjustments = hasPermission(
    session?.user,
    "FINANCE_WALLET_ADJUSTMENT_REJECT",
  );
  const canViewWalletActivity = hasPermission(
    session?.user,
    "FINANCE_LEDGER_VIEW",
  );
  const canViewDepositActivity = hasPermission(
    session?.user,
    "FINANCE_DEPOSIT_VIEW",
  );
  const canViewSupportActivity = hasPermission(
    session?.user,
    "SUPPORT_TICKET_VIEW",
  );
  const canViewTicketActivity = hasPermission(
    session?.user,
    "GAME_TICKET_VIEW",
  );
  const canViewClaimActivity = hasPermission(
    session?.user,
    "GAME_CLAIM_REVIEW",
  );
  const queryClient = useQueryClient();
  const adjustmentIdempotency = useIdempotencyKey(
    validPlayerId ? `wallet-adjustment-submit:${id}` : undefined,
  );
  const reviewIdempotency = useIdempotencyKey(
    validPlayerId ? `wallet-adjustment-review:${id}` : undefined,
  );
  const [draft, setDraft] = useState<AdjustmentDraft | null>(null);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [activity, setActivity] = useState<PlayerActivityType | null>(null);
  const [statusDialogOpen, setStatusDialogOpen] = useState(false);
  const [nextStatus, setNextStatus] = useState("");
  const [statusReason, setStatusReason] = useState("");
  const [reviewRequestId, setReviewRequestId] = useState<number | null>(null);
  const [reviewDecision, setReviewDecision] = useState<"approve" | "reject">(
    "approve",
  );
  const [reviewNote, setReviewNote] = useState("");
  const [uncertainReviewRequestIds, setUncertainReviewRequestIds] = useState<
    Set<number>
  >(() => new Set());

  const playerQuery = useQuery({
    queryKey: ["player", id],
    queryFn: () => playerDetail(id),
    enabled: validPlayerId,
  });
  const adjustmentHistoryQuery = useQuery({
    queryKey: ["wallet-adjustment-history", id],
    queryFn: () => walletAdjustmentHistory(id),
    enabled: validPlayerId && canViewWalletAdjustments,
  });
  const adjustmentMutation = useMutation({
    mutationFn: async (body: AdjustmentDraft) => {
      const request = {
        amount: `${body.direction === "DEBIT" ? "-" : ""}${body.amount.trim()}`,
        currency: player?.walletCurrency ?? body.currency,
        reason: body.reason.trim(),
        supportingReference: body.reference.trim(),
      };
      return submitWalletAdjustmentRequest(id, {
        ...request,
        idempotencyKey: adjustmentIdempotency.getKey(JSON.stringify(request)),
      });
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({
        queryKey: ["wallet-adjustment-history", id],
      });
      setDraft(null);
      setConfirmOpen(false);
      adjustmentIdempotency.resetKey();
    },
    onError: async (error) => {
      if (!parseApiError(error).outcomeUnknown) adjustmentIdempotency.resetKey();
      if (parseApiError(error).outcomeUnknown) {
        await queryClient.invalidateQueries({
          queryKey: ["wallet-adjustment-history", id],
        });
      }
    },
  });
  const adjustmentReviewMutation = useMutation({
    mutationFn: async () => {
      if (reviewRequestId == null) {
        throw new Error("Missing wallet adjustment request");
      }
      return reviewWalletAdjustmentRequest(
        reviewRequestId,
        reviewDecision,
        reviewNote.trim(),
        reviewIdempotency.getKey(
          JSON.stringify({
            requestId: reviewRequestId,
            decision: reviewDecision,
            reviewNote: reviewNote.trim(),
          }),
        ),
      );
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({
        queryKey: ["wallet-adjustment-history", id],
      });
      await queryClient.invalidateQueries({ queryKey: ["player", id] });
      setReviewRequestId(null);
      setReviewNote("");
      reviewIdempotency.resetKey();
    },
    onError: async (error) => {
      if (!parseApiError(error).outcomeUnknown) reviewIdempotency.resetKey();
      if (parseApiError(error).outcomeUnknown && reviewRequestId != null) {
        setUncertainReviewRequestIds((current) =>
          new Set(current).add(reviewRequestId),
        );
        await queryClient.invalidateQueries({
          queryKey: ["wallet-adjustment-history", id],
        });
      }
    },
  });
  const statusMutation = useMutation({
    mutationFn: () => updatePlayerStatus(id, nextStatus, statusReason.trim()),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["player", id] });
      await queryClient.invalidateQueries({ queryKey: ["players"] });
      setStatusDialogOpen(false);
      setStatusReason("");
    },
  });

  const player = playerQuery.data;
  const allowedNextStatus = player
    ? nextAllowedPlayerStatus(player.status)
    : null;
  const categorizedStatusReason = nextStatus === "SUSPENDED";
  const adjustmentOutcomeUnknown =
    adjustmentMutation.isError &&
    parseApiError(adjustmentMutation.error).outcomeUnknown;
  const reviewOutcomeUnknown =
    reviewRequestId != null && uncertainReviewRequestIds.has(reviewRequestId);
  const backButton = (
    <Button
      component={RouterLink}
      to={`/players${location.search}`}
      size="small"
      variant="outlined"
    >
      {t("Back to players")}
    </Button>
  );

  if (!validPlayerId) {
    return (
      <Stack spacing={2} alignItems="flex-start">
        {backButton}
        <StatusState
          title={t("Invalid player ID")}
          message={t("Open a player profile using a valid player ID.")}
        />
      </Stack>
    );
  }

  if (playerQuery.isLoading) {
    return (
      <Stack spacing={2} alignItems="flex-start">
        {backButton}
        <StatusState
          title={t("Loading player")}
          loading
          message={t("Fetching player profile")}
        />
      </Stack>
    );
  }

  if ((playerQuery.error && !playerQuery.data) || !player) {
    return (
      <Stack spacing={2} alignItems="flex-start">
        {backButton}
        <StatusState
          title={t("Unable to load player")}
          message={t(
            getUserFacingErrorMessage(playerQuery.error) ??
              "This item is no longer available. Refresh and try again.",
          )}
          actionLabel={t("Retry")}
          onAction={() => playerQuery.refetch()}
        />
      </Stack>
    );
  }

  return (
    <Stack spacing={2}>
      <Box sx={{ mb: -0.5 }}>{backButton}</Box>
      <Card variant="outlined" sx={{ borderRadius: 3 }}>
        <CardContent sx={{ p: { xs: 2, sm: 3 }, "&:last-child": { pb: { xs: 2, sm: 3 } } }}>
          <Stack
            direction={{ xs: "column", md: "row" }}
            justifyContent="space-between"
            alignItems={{ xs: "stretch", md: "center" }}
            gap={2.5}
          >
            <Stack direction="row" spacing={2} alignItems="center" minWidth={0}>
              <Avatar
                aria-hidden="true"
                sx={{
                  width: 56,
                  height: 56,
                  fontSize: "1.15rem",
                  fontWeight: 700,
                  bgcolor: "primary.main",
                }}
              >
                {player.displayName
                  .trim()
                  .split(/\s+/)
                  .slice(0, 2)
                  .map((part) => part.charAt(0))
                  .join("")
                  .toLocaleUpperCase() || t("P")}
              </Avatar>
              <Stack spacing={0.75} minWidth={0}>
                <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                  <Typography variant="h4" component="h1" sx={{ fontSize: { xs: "1.65rem", sm: "2rem" } }}>
                    {player.displayName}
                  </Typography>
                  <AdminStatusChip
                    status={player.status}
                    label={translateAdminStatus(player.status, t)}
                    size="small"
                  />
                </Stack>
                <Typography color="text.secondary" variant="body2">
                  {t("Player #")}{player.id} {t("·")} {player.normalizedPhone}
                </Typography>
                <Typography color="text.secondary" variant="body2" sx={{ overflowWrap: "anywhere" }}>
                  {player.email ?? t("No email provided")}
                </Typography>
              </Stack>
            </Stack>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={1} flexShrink={0}>
              <Button
                variant="outlined"
                onClick={() => {
                  if (!allowedNextStatus) return;
                  statusMutation.reset();
                  setNextStatus(allowedNextStatus);
                  setStatusReason("");
                  setStatusDialogOpen(true);
                }}
                disabled={!player.roles.includes("PLAYER") || !allowedNextStatus}
              >
                {t("Change account status")}
              </Button>
              <Button
                variant="contained"
                onClick={() => {
                  adjustmentMutation.reset();
                  setDraft({ ...emptyDraft, currency: player.walletCurrency ?? "ETB" });
                }}
                disabled={
                  !canRequestWalletAdjustments ||
                  !player.roles.includes("PLAYER") ||
                  adjustmentOutcomeUnknown
                }
              >
                {t("Adjust wallet")}
              </Button>
            </Stack>
          </Stack>
          <Box
            sx={{
              display: "grid",
              gridTemplateColumns: { xs: "repeat(2, minmax(0, 1fr))", sm: "repeat(2, minmax(180px, 220px))" },
              gap: 1,
              mt: 2.5,
            }}
          >
            <Box sx={{ p: 1.5, borderRadius: 2, bgcolor: "action.hover" }}>
              <Typography variant="caption" color="text.secondary">{t("Available cash")}</Typography>
              <Typography variant="subtitle1" fontWeight={700}>
                {player.walletAvailableBalance == null
                  ? t("No wallet")
                  : formatCurrency(player.walletAvailableBalance, player.walletCurrency)}
              </Typography>
            </Box>
            <Box sx={{ p: 1.5, borderRadius: 2, bgcolor: "action.hover" }}>
              <Typography variant="caption" color="text.secondary">{t("Promotional balance")}</Typography>
              <Typography variant="subtitle1" fontWeight={700}>
                {player.walletPromotionalBalance == null
                  ? t("No wallet")
                  : formatCurrency(player.walletPromotionalBalance, player.walletCurrency)}
              </Typography>
            </Box>
          </Box>
        </CardContent>
      </Card>

      <Tabs
        value={activePlayerSection}
        onChange={(_event, value: string) => {
          navigate(
            { pathname: location.pathname, search: location.search, hash: `#${value}` },
            { replace: true },
          );
        }}
        variant="scrollable"
        scrollButtons="auto"
        allowScrollButtonsMobile
        aria-label={t("Player sections")}
        sx={{ borderBottom: 1, borderColor: "divider" }}
      >
        <Tab id="player-tab-activity" aria-controls="player-activity" value="player-activity" label={t("Activity")} />
        <Tab id="player-tab-wallet" aria-controls="player-wallet" value="player-wallet" label={t("Wallet & adjustments")} />
        <Tab id="player-tab-account" aria-controls="player-account" value="player-account" label={t("Account details")} />
      </Tabs>

      {statusMutation.isError ? (
        <Alert severity="error" onClose={() => statusMutation.reset()}>
          {t(
            getUserFacingErrorMessage(statusMutation.error) ??
              "Something went wrong. Please try again.",
          )}
        </Alert>
      ) : null}

      {adjustmentMutation.isError && !confirmOpen ? (
        <Alert
          severity="error"
          onClose={
            adjustmentOutcomeUnknown
              ? undefined
              : () => adjustmentMutation.reset()
          }
        >
          {t(
            getUserFacingErrorMessage(adjustmentMutation.error) ??
              "Something went wrong. Please try again.",
          )}
        </Alert>
      ) : null}
      {reviewRequestId == null && uncertainReviewRequestIds.size > 0 ? (
        <Alert severity="error">
          {t(
            getUserFacingErrorMessage(adjustmentReviewMutation.error) ??
              "We couldn’t confirm the transaction status. Check the transaction history before trying again.",
          )}
        </Alert>
      ) : null}
      {adjustmentMutation.isSuccess ? (
        <Alert severity="success">
          {t("Adjustment request #")}
          {adjustmentMutation.data.id}{" "}
          {t(
            "was submitted for independent approval. The wallet balance has not changed.",
          )}
        </Alert>
      ) : null}

      <Box
        id="player-activity"
        role="tabpanel"
        aria-labelledby="player-tab-activity"
        hidden={activePlayerSection !== "player-activity"}
      >
      <Box component="section" aria-labelledby="player-activity-heading">
        <Typography
          id="player-activity-heading"
          component="h2"
          variant="h6"
          sx={{ mb: 1.5 }}
        >
          {t("Player activity")}
        </Typography>
        <Box
          sx={{
            display: "grid",
            gridTemplateColumns: "repeat(auto-fit, minmax(min(100%, 190px), 1fr))",
            gap: 1.5,
          }}
        >
          <PlayerActivityCard
            title={t("Wallet transactions")}
            value={player.walletTransactionCount}
            description={canViewWalletActivity ? t("View wallet history") : ""}
            onClick={
              canViewWalletActivity ? () => setActivity("wallet") : undefined
            }
          />
          <PlayerActivityCard
            title={t("Deposits")}
            value={player.depositClaimCount}
            description={canViewDepositActivity ? t("View deposit claims") : ""}
            onClick={
              canViewDepositActivity ? () => setActivity("deposits") : undefined
            }
          />
          <PlayerActivityCard
            title={t("Support tickets")}
            value={player.supportTicketCount}
            description={canViewSupportActivity ? t("View support history") : ""}
            onClick={
              canViewSupportActivity ? () => setActivity("support") : undefined
            }
          />
          <PlayerActivityCard
            title={t("Game tickets")}
            value={player.ticketCount}
            description={canViewTicketActivity ? t("View purchased tickets") : ""}
            onClick={
              canViewTicketActivity ? () => setActivity("tickets") : undefined
            }
          />
          <PlayerActivityCard
            title={t("Win claims")}
            value={player.winClaimCount}
            description={canViewClaimActivity ? t("View win claim history") : ""}
            onClick={
              canViewClaimActivity ? () => setActivity("wins") : undefined
            }
          />
        </Box>
      </Box>
      </Box>

      <Box
        id="player-wallet"
        role="tabpanel"
        aria-labelledby="player-tab-wallet"
        hidden={activePlayerSection !== "player-wallet"}
      >
      <Box component="section" aria-labelledby="player-wallet-heading">
        <Typography
          id="player-wallet-heading"
          component="h2"
          variant="h6"
          sx={{ mb: 1.5 }}
        >
          {t("Wallet overview")}
        </Typography>
        <Grid container spacing={1.5} alignItems="flex-start">
          <Grid item xs={12} md={5}>
            <Grid container spacing={1.5}>
              <Grid item xs={12} sm={6}>
                <PlayerActivityCard
                  title={t("Available cash balance")}
                  value={
                    player.walletAvailableBalance == null
                      ? t("No wallet")
                      : formatCurrency(player.walletAvailableBalance, player.walletCurrency)
                  }
                  description={
                    canViewWalletActivity ? t("View wallet history") : ""
                  }
                  onClick={
                    canViewWalletActivity
                      ? () => setActivity("wallet")
                      : undefined
                  }
                />
              </Grid>
              <Grid item xs={12} sm={6}>
                <PlayerActivityCard
                  title={t("Restricted promotional balance")}
                  value={
                    player.walletPromotionalBalance == null
                      ? t("No wallet")
                      : formatCurrency(player.walletPromotionalBalance, player.walletCurrency)
                  }
                  description={
                    canViewWalletActivity ? t("View wallet history") : ""
                  }
                  onClick={
                    canViewWalletActivity
                      ? () => setActivity("wallet")
                      : undefined
                  }
                />
              </Grid>
            </Grid>
          </Grid>
          {canViewWalletAdjustments ? <Grid item xs={12} md={7}>
            <Card sx={{ border: "1px solid", borderColor: "divider" }}>
              <CardContent>
                <Stack spacing={1}>
                  <Stack
                    direction="row"
                    justifyContent="space-between"
                    alignItems="center"
                    gap={1}
                  >
                    <Typography variant="h6">
                      {t("Wallet adjustment requests")}
                    </Typography>
                    <ListRefreshButton
                      refreshing={adjustmentHistoryQuery.isFetching}
                      onRefresh={() => adjustmentHistoryQuery.refetch()}
                    />
                  </Stack>
                  {adjustmentHistoryQuery.isError &&
                  !adjustmentHistoryQuery.data ? (
                    <Alert severity="error">
                      {t("Unable to load adjustment history:")}{" "}
                      {t(
                        getUserFacingErrorMessage(adjustmentHistoryQuery.error) ??
                          "Something went wrong. Please try again.",
                      )}
                    </Alert>
                  ) : adjustmentHistoryQuery.isLoading ? (
                    <Typography color="text.secondary">
                      {t("Loading adjustment history...")}
                    </Typography>
                  ) : adjustmentHistoryQuery.data?.length ? (
                    adjustmentHistoryQuery.data.map((request) => (
                      <Box
                        key={request.id}
                        sx={{
                          borderBottom: "1px solid",
                          borderColor: "divider",
                          py: 1,
                        }}
                      >
                        <Typography>
                          {t("#")}
                          {request.id}
                          {t(":")} {formatCurrency(request.amount, request.currency)} {t("·")}{" "}
                          {translateAdminStatus(request.status, t)}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {t("Maker #")}
                          {request.makerUserId}
                          {request.checkerUserId == null
                            ? ""
                            : ` · ${t("Checker")} #${request.checkerUserId}`}
                          {request.postingReference == null
                            ? ""
                            : ` · ${t("Journal")} ${request.postingReference}`}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {t("Reason:")} {request.reason}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {t("Supporting reference:")}{" "}
                          {request.supportingReference}
                        </Typography>
                        {request.reviewNote ? (
                          <Typography
                            variant="caption"
                            color="text.secondary"
                          >
                            {t("Checker review note:")} {request.reviewNote}
                          </Typography>
                        ) : null}
                        {request.status === "PENDING" &&
                        (canApproveWalletAdjustments ||
                          canRejectWalletAdjustments) ? (
                          <Stack direction="row" spacing={1} sx={{ mt: 1 }}>
                            {canApproveWalletAdjustments ? (
                              <Button
                                size="small"
                                disabled={uncertainReviewRequestIds.has(
                                  request.id,
                                )}
                                onClick={() => {
                                  adjustmentReviewMutation.reset();
                                  setReviewDecision("approve");
                                  setReviewNote("");
                                  setReviewRequestId(request.id);
                                }}
                              >
                                {t("Approve request")}
                              </Button>
                            ) : null}
                            {canRejectWalletAdjustments ? (
                              <Button
                                size="small"
                                color="error"
                                disabled={uncertainReviewRequestIds.has(
                                  request.id,
                                )}
                                onClick={() => {
                                  adjustmentReviewMutation.reset();
                                  setReviewDecision("reject");
                                  setReviewNote("");
                                  setReviewRequestId(request.id);
                                }}
                              >
                                {t("Reject request")}
                              </Button>
                            ) : null}
                          </Stack>
                        ) : null}
                      </Box>
                    ))
                  ) : (
                    <Typography color="text.secondary">
                      {t("No wallet adjustment requests.")}
                    </Typography>
                  )}
                  {adjustmentHistoryQuery.isRefetchError ? (
                    <ListRefreshError
                      retrying={adjustmentHistoryQuery.isFetching}
                      error={adjustmentHistoryQuery.error}
                      onRetry={() => adjustmentHistoryQuery.refetch()}
                    />
                  ) : null}
                </Stack>
              </CardContent>
            </Card>
          </Grid> : null}
        </Grid>
      </Box>
      </Box>

      <Card
        id="player-account"
        role="tabpanel"
        aria-labelledby="player-tab-account"
        hidden={activePlayerSection !== "player-account"}
        sx={{ border: "1px solid", borderColor: "divider" }}
      >
        <CardContent>
          <Stack spacing={2}>
            <Typography id="player-account-heading" variant="h6" component="h2">
              {t("Account details")}
            </Typography>
            <Grid container spacing={2}>
              <Grid item xs={12} sm={6} md={4}>
                <Typography variant="overline" color="text.secondary">
                  {t("Player ID")}
                </Typography>
                <Typography>{player.id}</Typography>
              </Grid>
              <Grid item xs={12} sm={6} md={4}>
                <Typography variant="overline" color="text.secondary">
                  {t("Phone")}
                </Typography>
                <Typography>{player.normalizedPhone}</Typography>
              </Grid>
              <Grid item xs={12} sm={6} md={4}>
                <Typography variant="overline" color="text.secondary">
                  {t("Email")}
                </Typography>
                <Typography>{player.email ?? t("Not provided")}</Typography>
              </Grid>
              <Grid item xs={12} sm={6} md={4}>
                <Typography variant="overline" color="text.secondary">
                  {t("Roles")}
                </Typography>
                <Typography>
                  {player.roles
                    .map((role) => translateAdminRole(role, t))
                    .join(", ") || t("None")}
                </Typography>
              </Grid>
              <Grid item xs={12} sm={6} md={4}>
                <Typography variant="overline" color="text.secondary">
                  {t("Created")}
                </Typography>
                <Typography>
                  {formatEthiopianDateTime(player.createdAt)}
                </Typography>
              </Grid>
              <Grid item xs={12} sm={6} md={4}>
                <Typography variant="overline" color="text.secondary">
                  {t("Last updated")}
                </Typography>
                <Typography>
                  {formatEthiopianDateTime(player.updatedAt)}
                </Typography>
              </Grid>
            </Grid>
          </Stack>
        </CardContent>
      </Card>

      <PlayerActivityDialog
        key={activity ?? "closed"}
        open={activity != null}
        playerId={player.id}
        initialActivity={activity ?? "wallet"}
        onClose={() => setActivity(null)}
      />

      <Dialog
        open={statusDialogOpen}
        onClose={() => !statusMutation.isPending && setStatusDialogOpen(false)}
        fullWidth
        maxWidth="sm"
      >
        <DialogTitle>{t("Change player account status")}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            <Alert severity="info">
              {t(
                "Non-active players cannot sign in or use protected APIs. This action is recorded in the audit log.",
              )}
            </Alert>
            <TextField
              select
              label={t("Account status")}
              value={nextStatus}
              onChange={(event) => {
                setNextStatus(event.target.value);
                setStatusReason("");
              }}
              fullWidth
            >
              {allowedNextStatus ? (
                <MenuItem value={allowedNextStatus}>
                  {translateAdminStatus(allowedNextStatus, t)}
                </MenuItem>
              ) : null}
            </TextField>
            {categorizedStatusReason ? (
              <TextField
                select
                label={t("Reason")}
                value={statusReason}
                onChange={(event) => setStatusReason(event.target.value)}
                required
                fullWidth
              >
                <MenuItem value="" disabled>
                  {t("Choose a reason")}
                </MenuItem>
                {accountStatusReasonOptions.map((option) => (
                  <MenuItem key={option.value} value={option.value}>
                    {t(option.label)}
                  </MenuItem>
                ))}
              </TextField>
            ) : (
              <TextField
                label={t("Reason")}
                value={statusReason}
                onChange={(event) => setStatusReason(event.target.value)}
                inputProps={{ maxLength: 500 }}
                required
                multiline
                minRows={2}
                fullWidth
              />
            )}
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button
            onClick={() => setStatusDialogOpen(false)}
            disabled={statusMutation.isPending}
          >
            {t("Cancel")}
          </Button>
          <Button
            variant="contained"
            color="warning"
            onClick={() => statusMutation.mutate()}
            disabled={
              !allowedNextStatus ||
              nextStatus !== allowedNextStatus ||
              !statusReason.trim() ||
              statusMutation.isPending
            }
          >
            {statusMutation.isPending ? t("Saving...") : t("Save status")}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog
        open={Boolean(draft)}
        onClose={() => {
          if (!adjustmentMutation.isPending) {
            setDraft(null);
          }
        }}
        fullWidth
        maxWidth="sm"
      >
        <DialogTitle>{t("Adjust wallet")}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            <TextField
              select
              label={t("Direction")}
              value={draft?.direction ?? "CREDIT"}
              onChange={(event) =>
                draft &&
                setDraft({
                  ...draft,
                  direction: event.target.value as AdjustmentDraft["direction"],
                })
              }
              fullWidth
            >
              <MenuItem value="CREDIT">{t("Credit")}</MenuItem>
              <MenuItem value="DEBIT">{t("Debit")}</MenuItem>
            </TextField>
            <TextField
              label={t("Amount")}
              type="text"
              value={draft?.amount ?? ""}
              onChange={(event) =>
                draft && setDraft({ ...draft, amount: event.target.value })
              }
              inputProps={{ inputMode: "decimal" }}
              fullWidth
              required
              error={Boolean(
                draft?.amount &&
                !isValidAdjustmentAmount(draft.amount),
              )}
              helperText={
                draft?.amount &&
                !isValidAdjustmentAmount(draft.amount)
                  ? t("Enter an amount greater than zero.")
                  : t(
                      "Enter a positive amount; direction determines whether it is credited or debited.",
                    )
              }
            />
            <TextField
              label={t("Reason")}
              value={draft?.reason ?? ""}
              onChange={(event) =>
                draft && setDraft({ ...draft, reason: event.target.value })
              }
              fullWidth
              multiline
              minRows={2}
              required
              inputProps={{ maxLength: 350 }}
            />
            <TextField
              label={t("Currency")}
              value={draft?.currency ?? "ETB"}
              disabled
              fullWidth
              helperText={t("Wallet currency is fixed by the platform.")}
            />
            <TextField
              label={t("Reference")}
              value={draft?.reference ?? ""}
              onChange={(event) =>
                draft && setDraft({ ...draft, reference: event.target.value })
              }
              inputProps={{ maxLength: 120 }}
              fullWidth
              required
              helperText={t(
                "Required supporting reference for checker review.",
              )}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button
            onClick={() => {
              setDraft(null);
            }}
            disabled={adjustmentMutation.isPending}
          >
            {t("Cancel")}
          </Button>
          <Button
            variant="contained"
            onClick={() => setConfirmOpen(true)}
            disabled={
              !draft?.reason.trim() ||
              !draft?.reference.trim() ||
              !draft ||
              !isValidAdjustmentAmount(draft.amount) ||
              Boolean(draft && adjustmentReason(draft).length > 500) ||
              adjustmentMutation.isPending
            }
          >
            {t("Review")}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog
        open={reviewRequestId != null}
        onClose={() =>
          !adjustmentReviewMutation.isPending && setReviewRequestId(null)
        }
        fullWidth
        maxWidth="sm"
      >
        <DialogTitle>
          {reviewDecision === "approve"
            ? t("Approve adjustment request")
            : t("Reject adjustment request")}
        </DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            <Alert severity="warning">
              {t(
                "The maker cannot review their own request. Approval posts once; rejection leaves the wallet unchanged.",
              )}
            </Alert>
            {adjustmentReviewMutation.isError ? (
              <Alert severity="error">
                {t(
                  getUserFacingErrorMessage(adjustmentReviewMutation.error) ??
                    "Something went wrong. Please try again.",
                )}
              </Alert>
            ) : null}
            <TextField
              label={t("Checker review note")}
              value={reviewNote}
              onChange={(event) => setReviewNote(event.target.value)}
              disabled={reviewOutcomeUnknown}
              inputProps={{ maxLength: 500 }}
              multiline
              minRows={2}
              required
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button
            onClick={() => setReviewRequestId(null)}
            disabled={adjustmentReviewMutation.isPending}
          >
            {t("Cancel")}
          </Button>
          <Button
            variant="contained"
            color={reviewDecision === "approve" ? "primary" : "error"}
            onClick={() => adjustmentReviewMutation.mutate()}
            disabled={
              !reviewNote.trim() ||
              adjustmentReviewMutation.isPending ||
              reviewOutcomeUnknown
            }
          >
            {reviewDecision === "approve" ? t("Approve") : t("Reject")}
          </Button>
        </DialogActions>
      </Dialog>

      <ConfirmDialog
        open={confirmOpen}
        title={t("Submit wallet adjustment request")}
        description={t(
          "Submit a {{direction}} request of {{amount}} {{currency}} for {{name}}? A different finance approver must review it; no balance changes until approved.",
          {
            direction: draft?.direction?.toLowerCase() ?? "",
            amount: formatCurrency(draft?.amount, null, ""),
            currency: player.walletCurrency ?? draft?.currency ?? "",
            name: player.displayName,
          },
        )}
        confirmLabel={adjustmentOutcomeUnknown ? t("Retry same request") : t("Submit request")}
        cancelLabel={t("Back")}
        confirming={adjustmentMutation.isPending}
        error={
          adjustmentMutation.isError
            ? t(
                getUserFacingErrorMessage(adjustmentMutation.error) ??
                  "Something went wrong. Please try again.",
              )
            : undefined
        }
        onCancel={() => setConfirmOpen(false)}
        onConfirm={() => draft && adjustmentMutation.mutate(draft)}
      />
    </Stack>
  );
}
