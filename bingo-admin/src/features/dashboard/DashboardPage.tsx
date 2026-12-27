import { useTranslation } from "react-i18next";
import { useQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import type { TFunction } from "i18next";
import {
  Alert,
  Box,
  Button,
  Card,
  CardActionArea,
  CardContent,
  Chip,
  CircularProgress,
  Link,
  Stack,
  SvgIcon,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
} from "@mui/material";
import { Link as RouterLink } from "react-router-dom";
import {
  dashboardGameOperations,
  dashboardFinancialOverview,
  dashboardSystemHealth,
  dashboardAnalytics,
  dashboardFinancialTrends,
  dashboardMetrics,
  paymentGatewayOverview,
} from "../../api/admin";
import type { DashboardGameSessionResponse, PaymentGatewayOverviewResponse } from "../../api/admin";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { StatusState } from "../../components/StatusState";
import { ListRefreshButton } from "../../components/ListRefreshButton";
import { translateAdminStatus } from "../../i18n";
import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";
import { formatAmount, formatCurrencyAmount } from "../../utils/moneyFormatting";
import { TrendChart } from "./TrendChart";

const staleAfterMs = 5 * 60 * 1000;

const systemHealthLabels: Record<string, string> = {
  BACKEND_API: "Backend API",
  DATABASE: "Database",
  GAME_DRAW_SCHEDULER: "Game draw scheduler",
  OVERDUE_SESSIONS: "Overdue scheduled sessions",
  STALLED_LIVE_SESSIONS: "Stalled live sessions",
  FAILED_SCHEDULED_OPERATIONS: "Failed scheduled operations",
  OVERDUE_WIN_CLAIMS: "Overdue win claims",
  DELAYED_PRIZE_SETTLEMENTS: "Approved but unpaid prizes",
  FINANCIAL_RECONCILIATION: "Unbalanced or line-less journals",
  WALLET_LEDGER_RECONCILIATION: "Wallet-to-ledger discrepancies",
  SOURCE_JOURNAL_COMPLETENESS: "Historical journal source completeness",
  SCHEDULED_PROCESS_FAILURES: "Scheduled process failures",
  AUTOMATIC_CLAIM_FAILURES: "Automatic claim processing failures",
  NOTIFICATION_BACKLOG: "Notification backlog",
  FAILED_NOTIFICATIONS: "Failed notifications",
  PAYMENT_GATEWAY_CONFIGURATION: "Payment gateway configuration",
  PAYMENT_GATEWAY_CONNECTIVITY: "Payment gateway connectivity",
  PAYMENT_GATEWAY_SMS_PERMISSION: "Gateway SMS receive permission",
  PAYMENT_GATEWAY_EVENT_DELIVERY: "Gateway payment event delivery",
  PAYMENT_GATEWAY_MATCHING_PROCESSOR: "Gateway payment matching processor",
  PAYMENT_GATEWAY_PARSER: "Gateway SMS parsing",
  PAYMENT_GATEWAY_PROCESSING_BACKLOG: "Gateway processing backlog",
  PAYMENT_GATEWAY_PROCESSING_FAILURES: "Gateway processing failures",
  PAYMENT_GATEWAY_VERIFICATION: "Payment verification service",
  PAYMENT_GATEWAY_RECONCILIATION: "Payment gateway reconciliation",
};

const systemHealthCategoryLabels: Record<string, string> = {
  HEALTHY: "Healthy",
  WARNING: "Warning",
  CRITICAL: "Critical",
  UNKNOWN: "Unknown",
  DISABLED: "Disabled or paused",
  NOT_CONFIGURED: "Not configured",
};

const systemHealthStateLabels: Record<string, string> = {
  UP: "Available",
  DOWN: "Unavailable",
  OUT_OF_SERVICE: "Out of service",
  ENABLED: "Enabled",
  DISABLED: "Intentionally disabled",
  FAILED: "Failed",
  STALE: "No recent execution",
  RUNNING: "Running",
  WAITING_FOR_FIRST_RUN: "Waiting for first execution",
  NO_RECENT_DELIVERY_EVIDENCE: "No recent delivery evidence",
  NO_DELIVERY_EVIDENCE: "No delivery evidence",
  DATABASE_UNAVAILABLE: "Database unavailable",
  POLICY_NOT_INITIALIZED: "Policy not initialized",
  CHECK_ON_DEMAND: "Run on-demand source check",
  QUEUED: "Queued",
  EMPTY: "No backlog",
  NONE: "None",
  OUTSTANDING_FAILURES: "Outstanding session failures",
  PERSISTENT_FAILURES: "Persistent session failures",
  NOT_CONFIGURED: "Not configured",
  NO_ACTIVE_DEVICES: "No active devices",
  PERMISSION_UNAVAILABLE: "Permission unavailable",
  NOT_OBSERVED: "Not observed",
  DELIVERY_STALLED: "Delivery stalled",
  DELIVERING: "Recent delivery observed",
  SUCCEEDED: "Succeeded",
  SKIPPED: "Skipped",
  DEGRADED: "Degraded",
  NO_RECENT_PARSER_ACTIVITY: "No recent parser activity",
  NO_FAILURES: "No recent parsing failures",
  FAILURES: "Parsing failures",
  OVERDUE: "Overdue work",
  NO_SERVICE_TELEMETRY: "No service telemetry",
  OPERATIONAL: "Operational",
};

const attentionItems = [
  {
    label: "Pending deposit reviews",
    to: "/deposits?status=PENDING",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.pendingDepositReviews,
    permission: "FINANCE_DEPOSIT_VIEW",
  },
  {
    label: "Deposits awaiting confirmation",
    to: "/deposits?status=COMPLETION_PENDING",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.depositsAwaitingConfirmation,
    permission: "FINANCE_DEPOSIT_VIEW",
  },
  {
    label: "Open win claims",
    to: "/claims?status=PENDING_REVIEW",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.openWinClaims,
    permission: "GAME_CLAIM_REVIEW",
  },
  {
    label: "Support tickets needing response",
    to: "/support/tickets?status=OPEN",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.supportTicketsNeedingResponse,
    permission: "SUPPORT_TICKET_VIEW",
  },
  {
    label: "Pending withdrawals",
    to: "/wallet/withdrawals?status=PENDING",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.pendingWithdrawals,
    permission: "FINANCE_WITHDRAWAL_VIEW",
  },
  {
    label: "Withdrawals awaiting confirmation",
    to: "/wallet/withdrawals?status=COMPLETION_PENDING",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.withdrawalsAwaitingConfirmation,
    permission: "FINANCE_WITHDRAWAL_VIEW",
  },
] as const;

function formatCount(
  value: number | null | undefined,
  locale: string,
  unavailable: string,
) {
  return typeof value === "number" && Number.isFinite(value)
    ? new Intl.NumberFormat(locale).format(value)
    : unavailable;
}

function formatTimestamp(
  value: string | number | null | undefined,
  unavailable: string,
) {
  if (value == null) return unavailable;
  return formatDeviceDateTime(value, unavailable);
}

const metricIcons: Record<string, string> = {
  sessions: "M7 4h10a4 4 0 0 1 4 3l2 10a3 3 0 0 1-5 3l-3-3H9l-3 3a3 3 0 0 1-5-3L3 7a4 4 0 0 1 4-3m0 4v2H5v2h2v2h2v-2h2v-2H9V8zm9 2v2h2v-2z",
  wallet: "M3 3h16v4h2v14H3zm2 2v2h12V5zm0 4v10h14v-3h-6v-5h6V9zm10 4v1h4v-1z",
  players: "M9 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8m0 2a2 2 0 1 1 0 4 2 2 0 0 1 0-4M6 14a4 4 0 0 0-4 4v3h2v-3a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v3h2v-3a4 4 0 0 0-4-4zm11-9h5v2h-5zm0 5h5v2h-5z",
};

function MetricCard({
  label,
  value,
  to,
  icon,
}: {
  label: string;
  value: string | number;
  to: string;
  icon: "sessions" | "players" | "wallet";
}) {
  return (
    <Card
      elevation={0}
      sx={{
        height: "100%",
        minWidth: 0,
        border: "1px solid",
        borderColor: "divider",
        borderRadius: 2,
      }}
    >
      <CardActionArea
        component={RouterLink}
        to={to}
        sx={{ height: "100%", minWidth: 0, "&:hover": { bgcolor: "action.hover" }, "&:focus-visible": { outline: "3px solid", outlineColor: "primary.main", outlineOffset: -3 } }}
      >
        <CardContent sx={{ p: { xs: 1.5, sm: 2 }, "&:last-child": { pb: { xs: 1.5, sm: 2 } } }}>
          <Stack direction="row" spacing={1.5} alignItems="flex-start" sx={{ minWidth: 0 }}>
            <Box aria-hidden="true" sx={{ width: 36, height: 36, flexShrink: 0, display: "grid", placeItems: "center", borderRadius: 1, bgcolor: "primary.light", color: "primary.dark" }}>
              <SvgIcon fontSize="small"><path d={metricIcons[icon]} /></SvgIcon>
            </Box>
            <Box sx={{ minWidth: 0 }}>
              <Typography variant="body2" color="text.secondary" sx={{ overflowWrap: "anywhere" }}>{label}</Typography>
              <Typography variant="h4" fontWeight={700} lineHeight={1.15}
                sx={{ mt: 0.5, overflowWrap: "anywhere", fontVariantNumeric: "tabular-nums" }}>{value}</Typography>
            </Box>
          </Stack>
        </CardContent>
      </CardActionArea>
    </Card>
  );
}

function FinancialMetricCard({ label, amount, count, note, to, locale, unavailable, t }: {
  label: string;
  amount: string | number;
  count?: number;
  note: string;
  to: string;
  locale: string;
  unavailable: string;
  t: TFunction;
}) {
  return (
    <Card elevation={0} sx={{ height: "100%", minWidth: 0, border: "1px solid", borderColor: "divider", borderRadius: 2 }}>
      <CardActionArea component={RouterLink} to={to} sx={{ height: "100%", minWidth: 0,
        "&:hover": { bgcolor: "action.hover" },
        "&:focus-visible": { outline: "3px solid", outlineColor: "primary.main", outlineOffset: -3 } }}>
        <CardContent sx={{ p: { xs: 1.5, sm: 2 }, "&:last-child": { pb: { xs: 1.5, sm: 2 } } }}>
          <Typography variant="body2" color="text.secondary" sx={{ overflowWrap: "anywhere" }}>{label}</Typography>
          <Typography variant="h5" fontWeight={700} sx={{ mt: 0.5, overflowWrap: "anywhere", fontVariantNumeric: "tabular-nums" }}>
            {formatAmount(amount, locale, unavailable)}
          </Typography>
          {count !== undefined ? <Typography variant="body2" sx={{ mt: 0.5 }}>
            {t("Transactions: {{count}}", { count: formatCount(count, locale, unavailable) })}
          </Typography> : null}
          <Typography variant="caption" color="text.secondary" sx={{ display: "block", mt: 0.5, overflowWrap: "anywhere" }}>{note}</Typography>
        </CardContent>
      </CardActionArea>
    </Card>
  );
}

function QueryError({
  title,
  error,
  retry,
  t,
}: {
  title: string;
  error: unknown;
  retry: () => void;
  t: TFunction;
}) {
  const message =
    getUserFacingErrorMessage(error) ??
    "Something went wrong. Please try again.";
  return (
    <Alert
      severity="error"
      action={
        <Button color="inherit" size="small" onClick={retry}>
          {t("Retry")}
        </Button>
      }
    >
      <strong>{t(title)}.</strong> {t(message)}
    </Alert>
  );
}

function SessionPreview({ item, upcoming, locale, unavailable, now, t }: {
  item: DashboardGameSessionResponse;
  upcoming: boolean;
  locale: string;
  unavailable: string;
  now: number;
  t: TFunction;
}) {
  const start = new Date(item.scheduledStartAt).getTime();
  const minutesRemaining = Number.isFinite(start) ? Math.max(0, Math.ceil((start - now) / 60_000)) : null;
  const roundedHoursRemaining = minutesRemaining == null ? 0 : Math.ceil(minutesRemaining / 60);
  const salesStatus = item.ticketSalesStatus === "SOLD_OUT" ? "Sold out"
    : item.ticketSalesStatus === "NOT_OPEN" ? "Not open"
      : item.ticketSalesStatus === "OPEN" ? "Open" : "Closed";
  return (
    <Box sx={{ py: 1.25, borderTop: "1px solid", borderColor: "divider", minWidth: 0 }}>
      <Stack direction="row" alignItems="flex-start" justifyContent="space-between" gap={1}>
        <Box sx={{ minWidth: 0 }}>
          <Link component={RouterLink} to={`/sessions/${item.id}`} underline="hover" color="text.primary"
            fontWeight={650} sx={{ overflowWrap: "anywhere" }}>{item.sessionName || unavailable}</Link>
          <Typography variant="body2" color="text.secondary" sx={{ overflowWrap: "anywhere" }}>{item.roomName || unavailable}</Typography>
        </Box>
        <Chip label={item.state ? translateAdminStatus(item.state, t) : unavailable} size="small" sx={{ flexShrink: 0 }} />
      </Stack>
      <Stack direction="row" flexWrap="wrap" gap={{ xs: 0.5, sm: 1.5 }} sx={{ mt: 0.75 }}>
        <Typography variant="caption" color="text.secondary">
          {t("Scheduled start: {{time}}", { time: formatTimestamp(item.scheduledStartAt, unavailable) })}
        </Typography>
        {!upcoming && item.startedAt ? (
          <Typography variant="caption" color="text.secondary">
            {t("Actual start: {{time}}", { time: formatTimestamp(item.startedAt, unavailable) })}
          </Typography>
        ) : null}
        {upcoming ? (
          <Typography variant="caption" color="text.secondary">
            {t("Ticket sales: {{status}}", { status: t(salesStatus) })}
          </Typography>
        ) : null}
        <Typography variant="caption" color="text.secondary">
          {t("Ticket price: {{amount}}", { amount: formatCurrencyAmount(item.ticketPrice, item.currency, locale, unavailable) })}
        </Typography>
        <Typography variant="caption" color="text.secondary">
          {t("Tickets sold: {{count}}", { count: formatCount(item.ticketCount, locale, unavailable) })}
        </Typography>
        {item.sessionCapacity > 0 ? (
          <Typography variant="caption" color="text.secondary">
            {t("Capacity: {{count}}", { count: formatCount(item.sessionCapacity, locale, unavailable) })}
          </Typography>
        ) : null}
        {upcoming ? (
          <Typography variant="caption" color="text.secondary">
            {minutesRemaining == null ? unavailable : minutesRemaining === 0 ? t("Starting now")
              : minutesRemaining >= 48 * 60
                ? t("{{days}}d {{hours}}h remaining", {
                  days: Math.floor(roundedHoursRemaining / 24), hours: roundedHoursRemaining % 24,
                })
                : t("{{hours}}h {{minutes}}m remaining", {
                  hours: Math.floor(minutesRemaining / 60), minutes: minutesRemaining % 60,
                })}
          </Typography>
        ) : (
          <Typography variant="caption" color="text.secondary">
            {t("Numbers drawn: {{count}}", { count: formatCount(item.drawCount, locale, unavailable) })}
          </Typography>
        )}
      </Stack>
    </Box>
  );
}

function PaymentGatewaySummary({ data, pending, error, failure, retry, locale, unavailable, t }: {
  data: PaymentGatewayOverviewResponse | undefined;
  pending: boolean;
  error: boolean;
  failure: unknown;
  retry: () => void;
  locale: string;
  unavailable: string;
  t: TFunction;
}) {
  const generatedAt = data ? new Date(data.generatedAt).getTime() : Number.NaN;
  const stale = data && (!Number.isFinite(generatedAt) || Date.now() - generatedAt > staleAfterMs);
  const statusColor = stale ? "default" : data?.overallStatus === "CRITICAL" ? "error"
    : data?.overallStatus === "WARNING" ? "warning"
      : data?.overallStatus === "HEALTHY" ? "success" : "default";
  const metrics = data ? [
    { label: "Online devices / active devices", value: `${formatCount(data.onlineDevices, locale, unavailable)} / ${formatCount(data.activeDevices, locale, unavailable)}`, to: "/payment-gateways/devices?healthStatus=ONLINE" },
    { label: "Offline devices", value: formatCount(data.offlineDevices, locale, unavailable), to: "/payment-gateways/devices?healthStatus=OFFLINE" },
    { label: "Stale devices", value: formatCount(data.staleDevices, locale, unavailable), to: "/payment-gateways/devices?healthStatus=STALE" },
    { label: "Payments received today", value: formatCount(data.paymentsReceivedToday, locale, unavailable), to: "/payment-gateways/payments" },
    { label: "Automatically approved and posted deposits today", value: formatCount(data.automaticallyApprovedAndPostedDepositsToday, locale, unavailable), to: "/payment-gateways/payments" },
    { label: "Pending verification", value: formatCount(data.pendingVerification, locale, unavailable), to: "/payment-gateways/payments?verificationStatus=UNVERIFIED" },
    { label: "Unmatched payments", value: formatCount(data.unmatchedPayments, locale, unavailable), to: "/payment-gateways/unmatched" },
    { label: "Equivalent duplicate deliveries", value: formatCount(data.duplicatePaymentDeliveries, locale, unavailable), to: "/payment-gateways/payments?duplicateOnly=true" },
    { label: "Conflicting payment deliveries", value: formatCount(data.conflictingPaymentDeliveries, locale, unavailable), to: "/payment-gateways/payments?conflictingOnly=true" },
    { label: "Open verification exceptions", value: formatCount(data.verificationExceptions, locale, unavailable), to: "/payment-gateways/exceptions" },
    { label: "Processing backlog", value: formatCount(data.processingBacklog, locale, unavailable), to: "/payment-gateways/payments?processingState=PENDING" },
  ] : [];
  return (
    <Box className="admin-workspace-panel" component="section" aria-labelledby="payment-gateway-summary-title">
      <Stack spacing={1}>
        <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
          <Typography id="payment-gateway-summary-title" variant="h6" fontWeight={700}>
            {t("Payment gateways")}
          </Typography>
          <Link component={RouterLink} to="/payment-gateways/overview" underline="hover" variant="body2" sx={{ flexShrink: 0 }}>
            {t("View payment gateways")}
          </Link>
        </Stack>
        {pending && !data ? (
          <Stack direction="row" spacing={1} alignItems="center" role="status" aria-live="polite">
            <CircularProgress size={18} />
            <Typography variant="body2">{t("Loading payment gateway summary")}</Typography>
          </Stack>
        ) : null}
        {error && !data ? (
          <QueryError title="Unable to load payment gateway summary" error={failure} retry={retry} t={t} />
        ) : null}
        {data ? (
          <>
            {error ? <Alert severity="warning">{t("Showing the last available gateway data. Could not refresh.")}</Alert>
              : stale ? <Alert severity="warning">{t("Payment gateway data may be out of date.")}</Alert> : null}
            <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
              <Chip size="small" variant="outlined" color={statusColor}
                aria-label={t("Gateway status: {{status}}", { status: t(stale && data.overallStatus === "HEALTHY" ? "UNKNOWN" : systemHealthCategoryLabels[data.overallStatus] ?? data.overallStatus) })}
                label={t(stale && data.overallStatus === "HEALTHY" ? "UNKNOWN" : systemHealthCategoryLabels[data.overallStatus] ?? data.overallStatus)} />
              <Typography variant="body2" color="text.secondary">
                {t(stale && data.overallStatus === "HEALTHY" ? "STALE" : systemHealthStateLabels[data.overallState] ?? data.overallState)}
              </Typography>
            </Stack>
            <Typography variant="caption" color="text.secondary">
              {t("Gateway data last successful refresh: {{time}}", { time: formatTimestamp(data.generatedAt, unavailable) })}
              {" · "}{t("Business timezone: {{timezone}}", { timezone: data.businessTimezone || unavailable })}
            </Typography>
            {data.registeredDevices === 0 ? (
              <Typography variant="body2" color="text.secondary">{t("No gateway devices are registered.")}</Typography>
            ) : null}
            <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))" }, gap: 0.75, minWidth: 0 }}>
              {metrics.map((metric) => (
                <Box key={metric.label} component={RouterLink} to={metric.to}
                  aria-label={`${t(metric.label)}: ${metric.value}`}
                  sx={{ display: "flex", justifyContent: "space-between", gap: 1, p: 0.75, minWidth: 0,
                    color: "text.primary", textDecoration: "none", borderRadius: 1,
                    "&:hover": { bgcolor: "action.hover" },
                    "&:focus-visible": { outline: "3px solid", outlineColor: "primary.main", outlineOffset: -2 } }}>
                  <Typography variant="body2" color="text.secondary" sx={{ overflowWrap: "anywhere" }}>{t(metric.label)}</Typography>
                  <Typography variant="body2" fontWeight={650} sx={{ flexShrink: 0, fontVariantNumeric: "tabular-nums" }}>{metric.value}</Typography>
                </Box>
              ))}
            </Box>
            <Stack spacing={0.25}>
              <Typography variant="caption" color="text.secondary">
                {t("Last device heartbeat: {{time}}", { time: formatTimestamp(data.lastDeviceHeartbeatAt, unavailable) })}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {t("Last accepted payment event received: {{time}}", {
                  time: formatTimestamp(data.lastAcceptedPaymentEventReceivedAt, unavailable),
                })}
              </Typography>
            </Stack>
          </>
        ) : null}
      </Stack>
    </Box>
  );
}

export function DashboardPage() {
  const { t, i18n } = useTranslation();
  const session = useSession();
  const canViewSystemHealth = hasPermission(
    session?.user,
    "DASHBOARD_SYSTEM_HEALTH_VIEW",
  );
  const canViewFinancials = hasPermission(session?.user, "FINANCE_LEDGER_VIEW");
  const canViewGateway = hasPermission(session?.user, "GATEWAY_PAYMENT_VIEW");
  const canViewGatewayDevices = hasPermission(
    session?.user,
    "GATEWAY_DEVICE_VIEW",
  );
  const canEnrollGatewayDevices = hasPermission(
    session?.user,
    "GATEWAY_DEVICE_ENROLL",
  );
  const canReviewGatewayExceptions = hasPermission(
    session?.user,
    "GATEWAY_EXCEPTION_REVIEW",
  );
  const canViewGatewayReconciliation = hasPermission(
    session?.user,
    "GATEWAY_RECONCILIATION_VIEW",
  );
  const canCreateSession = hasPermission(session?.user, "GAME_SESSION_CREATE");
  const locale = i18n.resolvedLanguage === "am" ? "am-ET" : "en-ET";
  const [now, setNow] = useState(() => Date.now());
  const [rangeDays, setRangeDays] = useState<7 | 30 | 90>(7);
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 30_000);
    return () => window.clearInterval(timer);
  }, []);
  const metricsQuery = useQuery({
    queryKey: ["dashboard", "metrics"],
    queryFn: dashboardMetrics,
    retry: false,
    staleTime: 30_000,
    refetchInterval: 60_000,
  });
  const operationsQuery = useQuery({
    queryKey: ["dashboard", "game-operations"],
    queryFn: dashboardGameOperations,
    retry: false,
    staleTime: 15_000,
    refetchInterval: 30_000,
  });
  const financialQuery = useQuery({
    queryKey: ["dashboard", "finance"],
    queryFn: dashboardFinancialOverview,
    enabled: canViewFinancials,
    retry: false,
    staleTime: 30_000,
    refetchInterval: canViewFinancials ? 60_000 : false,
  });
  const systemHealthQuery = useQuery({
    queryKey: ["dashboard", "system-health"],
    queryFn: dashboardSystemHealth,
    enabled: canViewSystemHealth,
    retry: false,
    staleTime: 30_000,
    refetchInterval: canViewSystemHealth ? 60_000 : false,
  });
  const paymentGatewayQuery = useQuery({
    queryKey: ["payment-gateway-overview"],
    queryFn: paymentGatewayOverview,
    enabled: canViewGateway,
    retry: false,
    staleTime: 30_000,
    refetchInterval: canViewGateway ? 60_000 : false,
  });
  const analyticsQuery = useQuery({
    queryKey: ["dashboard", "analytics", rangeDays],
    queryFn: () => dashboardAnalytics(rangeDays),
    retry: false,
    staleTime: 5 * 60_000,
  });
  const financialTrendsQuery = useQuery({
    queryKey: ["dashboard", "financial-trends", rangeDays],
    queryFn: () => dashboardFinancialTrends(rangeDays),
    enabled: canViewFinancials,
    retry: false,
    staleTime: 5 * 60_000,
  });
  if (metricsQuery.isPending && !metricsQuery.data) {
    return (
      <StatusState
        title={t("Loading dashboard")}
        loading
        message={t("Fetching current operations")}
      />
    );
  }

  if (metricsQuery.isError && !metricsQuery.data) {
    return (
      <StatusState
        title={t("Unable to load dashboard")}
        message={t(
          getUserFacingErrorMessage(metricsQuery.error) ??
            "Something went wrong. Please try again.",
        )}
        actionLabel={t("Retry")}
        onAction={() => metricsQuery.refetch()}
      />
    );
  }

  if (!metricsQuery.data) {
    return (
      <StatusState
        title={t("Unable to load dashboard")}
        message={t("Dashboard data is unavailable.")}
      />
    );
  }

  const metrics = metricsQuery.data;
  const unavailable = t("Unavailable");
  const generatedAt = new Date(metrics.generatedAt).getTime();
  const metricsStale =
    !Number.isFinite(generatedAt) || Date.now() - generatedAt > staleAfterMs;
  const refreshing =
    metricsQuery.isFetching ||
    operationsQuery.isFetching ||
    analyticsQuery.isFetching ||
    (canViewFinancials && (financialQuery.isFetching || financialTrendsQuery.isFetching)) ||
    (canViewSystemHealth && systemHealthQuery.isFetching);
  const dashboardRefreshing = refreshing || (canViewGateway && paymentGatewayQuery.isFetching);
  const gameOperations = operationsQuery.data;
  const operationsGeneratedAt = gameOperations ? new Date(gameOperations.generatedAt).getTime() : Number.NaN;
  const operationsStale = gameOperations && (!Number.isFinite(operationsGeneratedAt) || Date.now() - operationsGeneratedAt > staleAfterMs);
  const financial = financialQuery.data;
  const financialGeneratedAt = financial ? new Date(financial.generatedAt).getTime() : Number.NaN;
  const financialStale = financial && (!Number.isFinite(financialGeneratedAt) || Date.now() - financialGeneratedAt > staleAfterMs);
  const walletTotal = canViewFinancials
    ? financial
      ? formatCurrencyAmount(financial.playerWalletBalance, financial.currency, locale, unavailable)
      : formatAmount(metrics.playerWalletBalanceTotal, locale, unavailable)
    : unavailable;
  const visibleAttentionItems = attentionItems.filter((item) =>
    hasPermission(session?.user, item.permission),
  );
  const paymentGateway = paymentGatewayQuery.data;
  const gatewayGeneratedAt = paymentGateway ? Date.parse(paymentGateway.generatedAt) : Number.NaN;
  const gatewayOverviewStale = paymentGateway && (
    !Number.isFinite(gatewayGeneratedAt) || Date.now() - gatewayGeneratedAt > staleAfterMs
  );
  const gatewayDataUncertain = Boolean(paymentGatewayQuery.isError || gatewayOverviewStale);
  const gatewayConfiguredAndEnabled = paymentGateway?.overallStatus !== "DISABLED"
    && paymentGateway?.overallStatus !== "NOT_CONFIGURED";
  const reconciliationNeedsReview = paymentGateway?.healthIndicators.some((indicator) =>
    indicator.id === "PAYMENT_GATEWAY_RECONCILIATION"
      && (indicator.category === "WARNING" || indicator.category === "CRITICAL")) ?? false;
  const gatewayAttentionItems = paymentGateway ? [
    ...(canEnrollGatewayDevices ? [
      { label: "No active gateway devices", count: gatewayConfiguredAndEnabled && paymentGateway.activeDevices === 0 ? 1 : 0, to: "/payment-gateways/devices/new" },
    ] : []),
    ...(canViewGatewayDevices ? [
      { label: "Offline active gateway devices", count: gatewayConfiguredAndEnabled ? paymentGateway.offlineDevices : 0, to: "/payment-gateways/devices?healthStatus=OFFLINE" },
      { label: "Stale active gateway devices", count: gatewayConfiguredAndEnabled ? paymentGateway.staleDevices : 0, to: "/payment-gateways/devices?healthStatus=STALE" },
      { label: "Gateway SMS permissions unavailable", count: gatewayConfiguredAndEnabled ? paymentGateway.smsPermissionUnavailableDevices : 0, to: "/payment-gateways/devices?smsPermission=UNAVAILABLE" },
      { label: "Gateway event delivery stalled", count: gatewayConfiguredAndEnabled ? paymentGateway.deliveryStalledDevices : 0, to: "/payment-gateways/devices?delivery=STALLED" },
    ] : []),
    ...(canReviewGatewayExceptions ? [
      { label: "Open payment verification exceptions", count: paymentGateway.verificationExceptions, to: "/payment-gateways/exceptions" },
    ] : []),
    { label: "Overdue gateway processing backlog", count: paymentGateway.overdueProcessingBacklog, to: "/payment-gateways/payments?processingState=OVERDUE" },
    { label: "Failed gateway payment processing", count: paymentGateway.failedProcessingEvents, to: "/payment-gateways/payments?processingState=FAILED" },
    ...(canViewGatewayReconciliation ? [
      { label: "Gateway reconciliation requires review", count: reconciliationNeedsReview ? 1 : 0, to: "/payment-gateways/reconciliation?view=daily-report" },
      { label: "Open gateway operational alerts", count: paymentGateway.openOperationalAlerts.reduce((total, alert) => total + alert.count, 0), to: "/payment-gateways/exceptions?view=alerts" },
    ] : []),
  ].filter((item) => item.count > 0) : [];
  const systemHealthIndicators = [
    ...(systemHealthQuery.data?.indicators ?? []),
    ...(paymentGateway?.healthIndicators.map((indicator) => gatewayDataUncertain && indicator.category === "HEALTHY"
      ? { ...indicator, category: "UNKNOWN", state: "STALE" }
      : indicator) ?? []),
  ];

  return (
    <Stack
      data-testid="dashboard-content"
      spacing={{ xs: 1.5, md: 2 }}
      sx={{ width: "100%", minWidth: 0 }}
    >
      <Box component="header" sx={{ minWidth: 0, py: { xs: 0.5, sm: 1 } }}>
        <Stack
          direction={{ xs: "column", md: "row" }}
          justifyContent="space-between"
          alignItems={{ xs: "stretch", md: "center" }}
          gap={1.5}
        >
          <Box sx={{ minWidth: 0 }}>
            <Typography variant="h4" component="h1" fontWeight={700} lineHeight={1.15}>{t("Dashboard")}</Typography>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={{ xs: 0.25, sm: 1.5 }}
              alignItems={{ xs: "flex-start", sm: "center" }} sx={{ mt: 0.5 }}>
              <Typography variant="caption" color="text.secondary">
                {t("Last successful refresh: {{time}}", {
                  time: formatTimestamp(metrics.generatedAt, unavailable),
                })}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {t("Business timezone: {{timezone}}", { timezone: metrics.businessTimezone || unavailable })}
              </Typography>
            </Stack>
          </Box>
          <Stack direction="row" gap={1} alignItems="center" flexWrap="wrap" sx={{ flexShrink: 0 }}>
            <ListRefreshButton
              refreshing={dashboardRefreshing}
              label="Refresh dashboard"
              onRefresh={() =>
                Promise.all([
                  metricsQuery.refetch(),
                  operationsQuery.refetch(),
                  analyticsQuery.refetch(),
                  ...(canViewFinancials ? [financialQuery.refetch()] : []),
                  ...(canViewFinancials ? [financialTrendsQuery.refetch()] : []),
                  ...(canViewSystemHealth ? [systemHealthQuery.refetch()] : []),
                  ...(canViewGateway ? [paymentGatewayQuery.refetch()] : []),
                ])
              }
            />
            {canCreateSession ? <Button component={RouterLink} to="/sessions/new" variant="contained">{t("Create session")}</Button> : null}
          </Stack>
        </Stack>
      </Box>

      {metricsQuery.isError ? (
        <QueryError
          title="Unable to refresh dashboard"
          error={metricsQuery.error}
          retry={() => metricsQuery.refetch()}
          t={t}
        />
      ) : metricsStale ? (
        <Alert severity="warning">
          {t("Dashboard data may be out of date.")}
        </Alert>
      ) : null}

      <Box component="section" aria-labelledby="operations-overview-title" sx={{ order: 1 }}>
        <Stack spacing={1.25}>
          <Typography id="operations-overview-title" variant="h6" fontWeight={700}>{t("Operations overview")}</Typography>
          <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))", lg: "repeat(3, minmax(0, 1fr))" }, gap: 1.5, minWidth: 0 }}>
            <MetricCard label={t("Active sessions")} value={formatCount(gameOperations?.activeSessions, locale, unavailable)} to="/sessions" icon="sessions" />
            <MetricCard label={t("Active players")} value={formatCount(metrics.activePlayers, locale, unavailable)} to="/players?status=ACTIVE" icon="players" />
            {canViewFinancials ? <MetricCard label={t("Player wallet total")} value={walletTotal} to="/finance/ledger" icon="wallet" /> : null}
          </Box>
        </Stack>
      </Box>

      <Box component="section" aria-labelledby="player-overview-title" sx={{ order: 5 }}>
        <Stack spacing={1.25}>
          <Typography id="player-overview-title" variant="h6" fontWeight={700}>{t("Player overview")}</Typography>
          {analyticsQuery.isPending && !analyticsQuery.data ? (
            <Stack direction="row" spacing={1} alignItems="center" role="status"><CircularProgress size={18} />
              <Typography variant="body2">{t("Loading player analytics")}</Typography></Stack>
          ) : null}
          {analyticsQuery.isError && !analyticsQuery.data ? <QueryError title="Unable to load player analytics"
            error={analyticsQuery.error} retry={() => analyticsQuery.refetch()} t={t} /> : null}
          {analyticsQuery.data ? (
            <>
              {analyticsQuery.isError ? <Alert severity="warning">{t("Showing the last available data. Could not refresh.")}</Alert>
                : Date.now() - new Date(analyticsQuery.data.generatedAt).getTime() > staleAfterMs
                  ? <Alert severity="warning">{t("Dashboard data may be out of date.")}</Alert> : null}
              <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))", lg: "repeat(5, minmax(0, 1fr))" }, gap: 1.5 }}>
                <MetricCard label={t("Total registered players")} value={formatCount(analyticsQuery.data.totalRegisteredPlayers, locale, unavailable)} to="/players" icon="players" />
                <MetricCard label={t("Active player accounts")} value={formatCount(analyticsQuery.data.activePlayerAccounts, locale, unavailable)} to="/players?status=ACTIVE" icon="players" />
                <MetricCard label={t("New registrations today")} value={formatCount(analyticsQuery.data.newRegistrationsToday, locale, unavailable)} to="/players" icon="players" />
                <MetricCard label={t("Participating players today")} value={formatCount(analyticsQuery.data.participatingPlayersToday, locale, unavailable)} to="/reports?report=game-session-activity" icon="players" />
                <MetricCard label={t("Suspended player accounts")} value={formatCount(analyticsQuery.data.suspendedPlayerAccounts, locale, unavailable)} to="/players?status=SUSPENDED" icon="players" />
              </Box>
              <Typography variant="caption" color="text.secondary">{t("Participating players held tickets in sessions that started on the business day; account status is separate.")}</Typography>
            </>
          ) : null}
        </Stack>
      </Box>

      <Box component="section" aria-labelledby="dashboard-trends-title" sx={{ order: 6 }}>
        <Stack spacing={1.25}>
          <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" alignItems={{ xs: "flex-start", sm: "center" }} gap={1}>
            <Box>
              <Typography id="dashboard-trends-title" variant="h6" fontWeight={700}>{t("Daily trends")}</Typography>
              <Typography variant="caption" color="text.secondary">{t("Africa/Addis_Ababa business days")}</Typography>
            </Box>
            <ToggleButtonGroup exclusive size="small" value={rangeDays} aria-label={t("Date range")}
              onChange={(_, value: 7 | 30 | 90 | null) => { if (value) setRangeDays(value); }}>
              {([7, 30, 90] as const).map((days) => <ToggleButton key={days} value={days} aria-label={t("Last {{count}} days", { count: days })}>
                {t("{{count}} days", { count: days })}</ToggleButton>)}
            </ToggleButtonGroup>
          </Stack>
          {analyticsQuery.data ? (
            <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", xl: "repeat(2, minmax(0, 1fr))" }, gap: 1.5, minWidth: 0 }}>
              <Box className="admin-workspace-panel" sx={{ minWidth: 0 }}>
                <Typography variant="subtitle1" fontWeight={700} sx={{ mb: 1 }}>{t("Game performance")}</Typography>
                <TrendChart title={t("Session and ticket activity")} dates={analyticsQuery.data.daily.map((day) => day.date)}
                  series={[
                    { label: t("Sessions completed"), color: "#9a3e0e", values: analyticsQuery.data.daily.map((day) => day.sessionsCompleted) },
                    { label: t("Tickets sold"), color: "#176775", values: analyticsQuery.data.daily.map((day) => day.ticketsSold) },
                  ]} />
                {canViewFinancials ? <Box sx={{ mt: 1.5 }}>
                  {financialTrendsQuery.data ? <TrendChart title={t("Daily ticket sales")} money dates={analyticsQuery.data.daily.map((day) => day.date)}
                    series={[{ label: t("Ticket sales"), color: "#9a3e0e", values: analyticsQuery.data.daily.map((day) =>
                      financialTrendsQuery.data?.daily.find((financeDay) => financeDay.date === day.date)?.ticketSales ?? null) }]} />
                    : <Typography variant="body2" role="status" color="text.secondary">{t("Daily ticket sales")}: {financialTrendsQuery.isPending ? t("Loading") : unavailable}</Typography>}
                </Box> : null}
              </Box>
              <Box className="admin-workspace-panel" sx={{ minWidth: 0 }}>
                <Typography variant="subtitle1" fontWeight={700} sx={{ mb: 1 }}>{t("Player growth")}</Typography>
                <TrendChart title={t("Daily players")} dates={analyticsQuery.data.daily.map((day) => day.date)}
                  series={[
                    { label: t("New registrations"), color: "#9a3e0e", values: analyticsQuery.data.daily.map((day) => day.newRegistrations) },
                    { label: t("Participating players"), color: "#176775", values: analyticsQuery.data.daily.map((day) => day.participatingPlayers) },
                  ]} />
              </Box>
              {canViewFinancials ? <Box className="admin-workspace-panel" sx={{ minWidth: 0, gridColumn: { xl: "1 / -1" } }}>
                <Typography variant="subtitle1" fontWeight={700} sx={{ mb: 1 }}>{t("Financial activity")}</Typography>
                {financialTrendsQuery.isPending && !financialTrendsQuery.data ? <Typography role="status" variant="body2">{t("Loading financial trends")}</Typography> : null}
                {financialTrendsQuery.isError && !financialTrendsQuery.data ? <QueryError title="Unable to load financial trends" error={financialTrendsQuery.error} retry={() => financialTrendsQuery.refetch()} t={t} /> : null}
                {financialTrendsQuery.data ? <>
                  {financialTrendsQuery.isError ? <Alert severity="warning">{t("Showing the last available data. Could not refresh.")}</Alert>
                    : Date.now() - new Date(financialTrendsQuery.data.generatedAt).getTime() > staleAfterMs
                      ? <Alert severity="warning">{t("Financial data may be out of date.")}</Alert> : null}
                  <TrendChart title={t("Posted amounts in ETB")} money dates={analyticsQuery.data.daily.map((day) => day.date)}
                    series={([
                      ["Verified deposits", "verifiedDeposits", "#176775"],
                      ["Completed withdrawals", "completedWithdrawals", "#9a3e0e"],
                      ["Ticket sales", "ticketSales", "#6257a8"],
                      ["Prizes paid", "prizesPaid", "#477235"],
                    ] as const).map(([label, key, color]) => ({ label: t(label), color,
                      values: analyticsQuery.data.daily.map((day) => financialTrendsQuery.data?.daily.find((entry) => entry.date === day.date)?.[key] ?? null),
                    }))} />
                  <Typography variant="caption" color="text.secondary">{t("Ticket sales are gross posted amounts; refunds are reported separately.")}</Typography>
                </> : null}
              </Box> : null}
            </Box>
          ) : null}
          {analyticsQuery.isError && !analyticsQuery.data ? (
            <Alert severity="warning" role="status">{t("Daily trends are unavailable.")}</Alert>
          ) : null}
          <Link component={RouterLink} to="/reports" underline="hover" variant="body2">{t("Explore Reports & Analytics")}</Link>
        </Stack>
      </Box>

      {canViewFinancials ? (
        <Box component="section" aria-labelledby="financial-overview-title" sx={{ order: 7 }}>
          <Stack spacing={1.25}>
            <Typography id="financial-overview-title" variant="h6" fontWeight={700}>{t("Financial overview")}</Typography>
            {financialQuery.isPending && !financial ? (
              <Stack direction="row" spacing={1} alignItems="center" role="status" aria-live="polite">
                <CircularProgress size={18} /><Typography variant="body2">{t("Loading financial overview")}</Typography>
              </Stack>
            ) : null}
            {financialQuery.isError && !financial ? (
              <QueryError title="Unable to load financial overview" error={financialQuery.error}
                retry={() => financialQuery.refetch()} t={t} />
            ) : null}
            {financial ? (
              <>
                {financialQuery.isError ? <Alert severity="warning">{t("Showing the last available data. Could not refresh.")}</Alert>
                  : financialStale ? <Alert severity="warning">{t("Financial data may be out of date.")}</Alert> : null}
                <Typography variant="caption" color="text.secondary">
                  {t("Financial data as of {{time}} · {{timezone}} business day", {
                    time: formatTimestamp(financial.generatedAt, unavailable), timezone: financial.businessTimezone,
                  })}
                </Typography>
                <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))", lg: "repeat(4, minmax(0, 1fr))" }, gap: 1.5, minWidth: 0 }}>
                  <FinancialMetricCard label={t("Verified deposits today")} amount={financial.verifiedDepositsToday.amount} count={financial.verifiedDepositsToday.count} note={t("Verified cash credits; not revenue")} to="/deposits?status=APPROVED" locale={locale} unavailable={unavailable} t={t} />
                  <FinancialMetricCard label={t("Completed withdrawals today")} amount={financial.completedWithdrawalsToday.amount} count={financial.completedWithdrawalsToday.count} note={t("Confirmed external payments")} to="/wallet/withdrawals?status=COMPLETED" locale={locale} unavailable={unavailable} t={t} />
                  <FinancialMetricCard label={t("Ticket sales today")} amount={financial.ticketSalesToday.amount} count={financial.ticketSalesToday.count} note={t("Gross posted ticket sales; refunds shown separately")} to="/reports?report=game-financial-performance" locale={locale} unavailable={unavailable} t={t} />
                  <FinancialMetricCard label={t("Prizes paid today")} amount={financial.prizesPaidToday.amount} count={financial.prizesPaidToday.count} note={t("Settled wallet credits; excludes unpaid prizes")} to="/reports?report=prize-credit-activity" locale={locale} unavailable={unavailable} t={t} />
                  <FinancialMetricCard label={t("Refunds today")} amount={financial.refundsToday.amount} count={financial.refundsToday.count} note={t("Reversed ticket sales credited back to wallets")} to="/finance/ledger" locale={locale} unavailable={unavailable} t={t} />
                  <FinancialMetricCard label={t("Pending withdrawal amount")} amount={financial.pendingWithdrawals.amount} count={financial.pendingWithdrawals.count} note={t("Requested or awaiting payment confirmation")} to="/wallet/withdrawals?status=ALL" locale={locale} unavailable={unavailable} t={t} />
                  <FinancialMetricCard label={t("Total player wallet balance")} amount={financial.playerWalletBalance} note={t("Player liability, including {{amount}} promotional balance", { amount: formatAmount(financial.promotionalWalletBalance, locale, unavailable) })} to="/finance/ledger" locale={locale} unavailable={unavailable} t={t} />
                  <FinancialMetricCard label={t("Gaming result today")} amount={financial.grossGamingRevenue} note={t("Net ticket revenue less accrued prize expense; not gross revenue or accounting profit.")} to="/reports?report=game-financial-performance" locale={locale} unavailable={unavailable} t={t} />
                </Box>
              </>
            ) : null}
          </Stack>
        </Box>
      ) : null}

      {canViewSystemHealth ? (
        <Box component="section" aria-labelledby="system-health-title" sx={{ order: 8 }}>
          <Stack spacing={1.25}>
            <Typography id="system-health-title" variant="h6" fontWeight={700}>
              {t("System health and operational alerts")}
            </Typography>
            {systemHealthQuery.isPending && !systemHealthQuery.data ? (
              <Stack direction="row" spacing={1} alignItems="center" role="status" aria-live="polite">
                <CircularProgress size={18} />
                <Typography variant="body2">{t("Loading system health")}</Typography>
              </Stack>
            ) : null}
            {systemHealthQuery.isError && !systemHealthQuery.data ? (
              <QueryError title="Unable to load system health" error={systemHealthQuery.error}
                retry={() => systemHealthQuery.refetch()} t={t} />
            ) : null}
            {canViewGateway && paymentGatewayQuery.isError && !paymentGateway ? (
              <Alert severity="warning" role="status">{t("Gateway health indicators are unavailable.")}</Alert>
            ) : null}
            {canViewGateway && paymentGateway && gatewayDataUncertain ? (
              <Alert severity="warning" role="status">
                {t("Gateway health observations and counts below may be stale or unrefreshed; healthy states are shown as unknown where their source snapshot is stale.")}
              </Alert>
            ) : null}
            {systemHealthIndicators.length > 0 ? (
              <>
                {systemHealthQuery.isError && systemHealthQuery.data ? (
                  <Alert severity="warning">{t("Showing the last available data. Could not refresh.")}</Alert>
                ) : systemHealthQuery.data && Date.now() - new Date(systemHealthQuery.data.generatedAt).getTime() > staleAfterMs ? (
                  <Alert severity="warning">{t("System health data may be out of date.")}</Alert>
                ) : null}
                <Box className="admin-workspace-panel" sx={{
                  display: "grid",
                  gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))", xl: "repeat(3, minmax(0, 1fr))" },
                  gap: 1.25,
                  minWidth: 0,
                }}>
                  {systemHealthIndicators.map((indicator) => {
                    const categoryColor = indicator.category === "CRITICAL" ? "error"
                      : indicator.category === "WARNING" ? "warning"
                        : indicator.category === "HEALTHY" ? "success" : "default";
                    const label = t(systemHealthLabels[indicator.id] ?? indicator.id);
                    const categoryLabel = t(systemHealthCategoryLabels[indicator.category]);
                    const content = (
                      <Stack spacing={0.75} sx={{ minWidth: 0, height: "100%" }}>
                        <Stack direction="row" justifyContent="space-between" alignItems="flex-start" gap={1}>
                          <Typography variant="body2" fontWeight={650} sx={{ overflowWrap: "anywhere", minWidth: 0 }}>
                            {label}
                          </Typography>
                          <Chip size="small" variant="outlined" color={categoryColor}
                            label={categoryLabel} sx={{ flexShrink: 0 }} />
                        </Stack>
                        <Typography variant="body1" fontWeight={650} color="text.primary">
                          {indicator.count == null ? t(systemHealthStateLabels[indicator.state ?? "UNKNOWN"] ?? "Not observed yet")
                            : formatCount(indicator.count, locale, unavailable)}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {t("Last observed: {{time}}", {
                            time: indicator.lastObservedAt ? formatTimestamp(indicator.lastObservedAt, unavailable) : t("Not observed yet"),
                          })}
                        </Typography>
                      </Stack>
                    );
                    return indicator.href ? (
                      <Box key={indicator.id} component={RouterLink} to={indicator.href}
                        aria-label={`${label}: ${categoryLabel}`}
                        sx={{
                          minWidth: 0, p: 1.25, borderRadius: 1, color: "text.primary", textDecoration: "none",
                          "&:hover": { bgcolor: "action.hover" },
                          "&:focus-visible": { outline: "3px solid", outlineColor: "primary.main", outlineOffset: -2 },
                        }}>
                        {content}
                      </Box>
                    ) : (
                      <Box key={indicator.id} sx={{ minWidth: 0, p: 1.25 }}>
                        {content}
                      </Box>
                    );
                  })}
                </Box>
              </>
            ) : null}
          </Stack>
        </Box>
      ) : null}

      <Box
        sx={{ order: 2 }}
      >
        <Box
          sx={{
            display: "grid",
            gridTemplateColumns: { xs: "minmax(0, 1fr)", md: "minmax(0, 1fr) minmax(0, 1.1fr)" },
            gap: 1.5,
            minWidth: 0,
            alignItems: "start",
          }}
        >
          <Box className="admin-workspace-panel" component="section" aria-labelledby="needs-attention-title">
            <Typography id="needs-attention-title" variant="h6" fontWeight={700} sx={{ mb: 1 }}>{t("Needs attention")}</Typography>
            {canViewGateway && paymentGateway && gatewayDataUncertain ? (
              <Alert severity="warning" sx={{ mb: 1 }}>
                {t("Gateway attention counts below are from an uncertain snapshot and may not reflect current device or processing state.")}
              </Alert>
            ) : null}
            <Stack divider={<Box sx={{ borderBottom: "1px solid", borderColor: "divider" }} />}>
              {visibleAttentionItems.map((item) => {
                const count = item.value(metrics);
                const pending = typeof count === "number" && Number.isFinite(count) && count > 0;
                return (
                  <Box key={item.to} component={RouterLink} to={item.to}
                    sx={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 1.5, minWidth: 0, py: 1.25, px: 0.5, borderRadius: 1, color: "text.primary", textDecoration: "none", "&:hover": { bgcolor: "action.hover" }, "&:focus-visible": { outline: "3px solid", outlineColor: "primary.main", outlineOffset: -2 } }}>
                    <Stack direction="row" alignItems="center" gap={1} sx={{ minWidth: 0 }}>
                      <Box aria-hidden="true" sx={{ width: 8, height: 8, borderRadius: "50%", bgcolor: pending ? "warning.main" : "divider", flexShrink: 0 }} />
                      <Typography variant="body2" fontWeight={pending ? 650 : 500} sx={{ overflowWrap: "anywhere" }}>{t(item.label)}</Typography>
                    </Stack>
                    <Typography variant="subtitle1" color={pending ? "warning.main" : "text.secondary"} sx={{ flexShrink: 0, fontVariantNumeric: "tabular-nums" }}>
                      {formatCount(count, locale, unavailable)}
                    </Typography>
                  </Box>
                );
              })}
              {gatewayAttentionItems.map((item) => (
                <Box key={item.label} component={RouterLink} to={item.to}
                  sx={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 1.5, minWidth: 0, py: 1.25, px: 0.5, borderRadius: 1, color: "text.primary", textDecoration: "none", "&:hover": { bgcolor: "action.hover" }, "&:focus-visible": { outline: "3px solid", outlineColor: "primary.main", outlineOffset: -2 } }}>
                  <Stack direction="row" alignItems="center" gap={1} sx={{ minWidth: 0 }}>
                    <Box aria-hidden="true" sx={{ width: 8, height: 8, borderRadius: "50%", bgcolor: "error.main", flexShrink: 0 }} />
                    <Typography variant="body2" fontWeight={650} sx={{ overflowWrap: "anywhere" }}>{t(item.label)}</Typography>
                  </Stack>
                  <Typography variant="subtitle1" color="error.main" sx={{ flexShrink: 0, fontVariantNumeric: "tabular-nums" }}>
                    {formatCount(item.count, locale, unavailable)}
                  </Typography>
                </Box>
              ))}
            </Stack>
          </Box>
          <Stack spacing={1.5} sx={{ minWidth: 0 }}>
            <Box className="admin-workspace-panel" component="section" aria-labelledby="live-sessions-title">
              <Stack spacing={1}>
              <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
                <Typography id="live-sessions-title" variant="h6" fontWeight={700}>{t("Live sessions")}</Typography>
                <Link component={RouterLink} to="/sessions" underline="hover" variant="body2" sx={{ flexShrink: 0 }}>{t("View sessions")}</Link>
              </Stack>
              {operationsQuery.isPending && !gameOperations ? (
                <Stack direction="row" spacing={1} alignItems="center" role="status" aria-live="polite">
                  <CircularProgress size={18} /><Typography variant="body2">{t("Loading game operations")}</Typography>
                </Stack>
              ) : null}
              {operationsQuery.isError && !gameOperations ? (
                <QueryError title="Unable to load game operations" error={operationsQuery.error} retry={() => operationsQuery.refetch()} t={t} />
              ) : null}
              {gameOperations && operationsQuery.isError ? (
                <Alert severity="warning">{t("Showing the last available data. Could not refresh.")}</Alert>
              ) : gameOperations && operationsStale ? (
                <Alert severity="warning">{t("Dashboard data may be out of date.")}</Alert>
              ) : null}
              {gameOperations && gameOperations.liveSessions.length === 0 ? (
                <Typography variant="body2" color="text.secondary" sx={{ py: 1.5 }}>{t("No active sessions right now.")}</Typography>
              ) : gameOperations ? gameOperations.liveSessions.map((item) => (
                <SessionPreview key={item.id} item={item} upcoming={false} locale={locale} unavailable={unavailable} now={now} t={t} />
              )) : null}
              </Stack>
            </Box>
            {canViewGateway ? (
              <PaymentGatewaySummary
                data={paymentGateway}
                pending={paymentGatewayQuery.isPending}
                error={paymentGatewayQuery.isError}
                failure={paymentGatewayQuery.error}
                retry={() => void paymentGatewayQuery.refetch()}
                locale={locale}
                unavailable={unavailable}
                t={t}
              />
            ) : null}
          </Stack>
        </Box>
      </Box>

      <Box
        component="section"
        aria-labelledby="game-activity-title"
        sx={{ order: 4 }}
      >
        <Stack spacing={1.25}>
          <Typography id="game-activity-title" variant="h6" fontWeight={700}>{t("Game activity")}</Typography>
          {gameOperations ? (
            <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))", lg: "repeat(3, minmax(0, 1fr))" }, gap: 1.5, minWidth: 0 }}>
              <MetricCard label={t("Upcoming sessions")} value={formatCount(gameOperations.upcomingSessions, locale, unavailable)} to="/sessions?start=UPCOMING" icon="sessions" />
              {hasPermission(session?.user, "GAME_SESSION_VIEW") ? <MetricCard label={t("Sessions awaiting settlement")} value={formatCount(gameOperations.sessionsAwaitingSettlement, locale, unavailable)} to="/sessions?status=CLOSED" icon="sessions" /> : null}
              <MetricCard label={t("Sessions with open ticket sales")} value={formatCount(gameOperations.sessionsWithOpenTicketSales, locale, unavailable)} to="/sessions?status=OPEN" icon="sessions" />
              <MetricCard label={t("Sessions completed today")} value={formatCount(gameOperations.sessionsCompletedToday, locale, unavailable)} to="/sessions" icon="sessions" />
              <MetricCard label={t("Sessions cancelled today")} value={formatCount(gameOperations.sessionsCancelledToday, locale, unavailable)} to="/sessions?status=CANCELLED" icon="sessions" />
              <MetricCard label={t("Tickets sold today")} value={formatCount(gameOperations.ticketsSoldToday, locale, unavailable)} to="/sessions" icon="sessions" />
            </Box>
          ) : null}
        </Stack>
      </Box>

      {gameOperations ? (
        <Box className="admin-workspace-panel" component="section" aria-labelledby="upcoming-sessions-title" sx={{ order: 3 }}>
          <Stack spacing={1}>
            <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
              <Typography id="upcoming-sessions-title" variant="h6" fontWeight={700}>{t("Upcoming sessions")}</Typography>
              <Link component={RouterLink} to="/sessions?start=UPCOMING" underline="hover" variant="body2">{t("View sessions")}</Link>
            </Stack>
            {gameOperations.upcomingSessionList.length === 0 ? (
              <Typography variant="body2" color="text.secondary" sx={{ py: 1.5 }}>{t("No upcoming sessions scheduled.")}</Typography>
            ) : (
              <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", lg: "repeat(2, minmax(0, 1fr))" }, columnGap: 2, minWidth: 0 }}>
                {gameOperations.upcomingSessionList.map((item) => (
                  <SessionPreview key={item.id} item={item} upcoming locale={locale} unavailable={unavailable} now={now} t={t} />
                ))}
              </Box>
            )}
          </Stack>
        </Box>
      ) : null}
    </Stack>
  );
}
