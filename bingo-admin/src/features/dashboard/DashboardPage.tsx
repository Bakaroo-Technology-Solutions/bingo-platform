import { useTranslation } from "react-i18next";
import { useQuery } from "@tanstack/react-query";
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
  List,
  ListItem,
  ListItemText,
  Stack,
  SvgIcon,
  Typography,
} from "@mui/material";
import { Link as RouterLink } from "react-router-dom";
import {
  dashboardMetrics,
  liveSessions,
} from "../../api/admin";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { StatusState } from "../../components/StatusState";
import { ListRefreshButton } from "../../components/ListRefreshButton";
import { translateAdminStatus } from "../../i18n";
import {
  formatEthiopianDateTime,
} from "../../utils/ethiopianDateTime";
import { formatAmount } from "../../utils/moneyFormatting";

const staleAfterMs = 5 * 60 * 1000;

const attentionItems = [
  {
    label: "Open deposit reviews",
    to: "/deposits?status=PENDING",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.openDepositReviews,
  },
  {
    label: "Open win claims",
    to: "/claims?status=PENDING_REVIEW",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.openWinClaims,
  },
  {
    label: "Active sessions",
    to: "/sessions",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.activeSessions,
  },
  {
    label: "Support tickets needing response",
    to: "/support/tickets",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.supportTicketsNeedingResponse,
  },
  {
    label: "Pending withdrawals",
    to: "/wallet/withdrawals",
    value: (metrics: Awaited<ReturnType<typeof dashboardMetrics>>) =>
      metrics.pendingWithdrawals,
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
  return value == null
    ? unavailable
    : formatEthiopianDateTime(value, unavailable);
}

const metricIcons: Record<string, string> = {
  deposits: "M3 5h18v14H3zm2 2v10h14V7zm7 1a4 4 0 1 0 0 8 4 4 0 0 0 0-8m0 2a2 2 0 1 1 0 4 2 2 0 0 1 0-4",
  claims: "M7 2h10v3h4v4a5 5 0 0 1-5 5 6 6 0 0 1-3 2v3h4v2H7v-2h4v-3a6 6 0 0 1-3-2 5 5 0 0 1-5-5V5h4zm0 5H5v2a3 3 0 0 0 2 3zm10 0v5a3 3 0 0 0 2-3V7zM9 4v7a3 3 0 0 0 6 0V4z",
  sessions: "M7 4h10a4 4 0 0 1 4 3l2 10a3 3 0 0 1-5 3l-3-3H9l-3 3a3 3 0 0 1-5-3L3 7a4 4 0 0 1 4-3m0 4v2H5v2h2v2h2v-2h2v-2H9V8zm9 2v2h2v-2z",
  support: "M12 2a10 10 0 0 0-10 10v6a3 3 0 0 0 3 3h3v-9H4a8 8 0 0 1 16 0h-4v9h3a3 3 0 0 0 3-3v-6A10 10 0 0 0 12 2M4 14h2v5H5a1 1 0 0 1-1-1zm14 0h2v4a1 1 0 0 1-1 1h-1z",
  wallet: "M3 3h16v4h2v14H3zm2 2v2h12V5zm0 4v10h14v-3h-6v-5h6V9zm10 4v1h4v-1z",
  players: "M9 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8m0 2a2 2 0 1 1 0 4 2 2 0 0 1 0-4M6 14a4 4 0 0 0-4 4v3h2v-3a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v3h2v-3a4 4 0 0 0-4-4zm11-9h5v2h-5zm0 5h5v2h-5z",
};

function MetricCard({
  label,
  value,
  to,
  priority = false,
  icon,
}: {
  label: string;
  value: string | number;
  to: string;
  priority?: boolean;
  icon?: string;
}) {
  return (
    <Card
      elevation={0}
      sx={{
        height: "100%",
        minWidth: 0,
        border: "1px solid",
        borderColor: "divider",
        borderLeftWidth: priority ? 3 : 1,
        borderLeftColor: priority ? "primary.main" : "divider",
        borderRadius: 2,
        background: priority ? "linear-gradient(140deg, #fff, #fff8f3)" : "linear-gradient(140deg, #fff, #f6f9fe)",
        boxShadow: "0 2px 3px #17243b08, 0 6px 16px #17243b08",
        transition: "border-color 160ms ease, box-shadow 160ms ease, transform 160ms ease",
        "&:hover": {
          borderColor: "primary.main",
          boxShadow: "0 5px 16px rgba(23,36,59,0.08)",
          transform: "translateY(-1px)",
        },
      }}
    >
      <CardActionArea
        component={RouterLink}
        to={to}
        sx={{ height: "100%", minWidth: 0 }}
      >
        <CardContent sx={{ p: 1.5, "&:last-child": { pb: 1.5 } }}>
          <Stack spacing={0.75} sx={{ minWidth: 0 }}>
            <Box aria-hidden="true" sx={{ width: 30, height: 30, display: "grid", placeItems: "center", borderRadius: 1, mb: 0.5, bgcolor: priority ? "#ffe7d7" : "#e9eff9", color: priority ? "primary.main" : "#345c92", border: "1px solid", borderColor: priority ? "#f1d0bb" : "#d6e0ef" }}>
              <SvgIcon sx={{ fontSize: 17 }}><path d={metricIcons[icon ?? to.split("/")[1].split("?")[0]] ?? metricIcons.wallet} /></SvgIcon>
            </Box>
            <Typography
              variant="body2"
              color="text.secondary"
              sx={{ overflowWrap: "anywhere" }}
            >
              {label}
            </Typography>
            <Typography
              variant="h4"
              fontWeight={700}
              lineHeight={1.15}
              sx={{ overflowWrap: "anywhere", fontVariantNumeric: "tabular-nums" }}
            >
              {value}
            </Typography>
          </Stack>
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

export function DashboardPage() {
  const { t, i18n } = useTranslation();
  const session = useSession();
  const isAdmin = session?.user.roles.includes("ADMIN") ?? false;
  const locale = i18n.resolvedLanguage === "am" ? "am-ET" : "en-ET";
  const metricsQuery = useQuery({
    queryKey: ["dashboard", "metrics"],
    queryFn: dashboardMetrics,
    retry: false,
    staleTime: 30_000,
    refetchInterval: 60_000,
  });
  const sessionsQuery = useQuery({
    queryKey: ["dashboard", "live-sessions"],
    queryFn: liveSessions,
    retry: false,
    staleTime: 30_000,
    refetchInterval: 60_000,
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
    sessionsQuery.isFetching;
  const visibleSessions = sessionsQuery.data?.slice(0, 3) ?? [];
  const visibleAttentionItems = isAdmin
    ? attentionItems
    : attentionItems.filter(
        (item) => item.to !== "/claims?status=PENDING_REVIEW",
      );

  return (
    <Stack
      data-testid="dashboard-content"
      spacing={{ xs: 1.5, md: 2 }}
      sx={{ width: "100%", minWidth: 0 }}
    >
      <Box component="header" sx={{ p: 2.5, border: "1px solid #ccd5e1", borderRadius: 2, bgcolor: "#fff", boxShadow: "0 2px 6px #17243b08" }}>
        <Stack
          direction={{ xs: "column", sm: "row" }}
          justifyContent="space-between"
          alignItems={{ xs: "flex-start", sm: "center" }}
          gap={1}
        >
          <Typography variant="h4" component="h1" fontWeight={700} lineHeight={1.15}>
            {t("Dashboard")}
          </Typography>
          <Stack
            direction={{ xs: "column", sm: "row" }}
            spacing={1}
            alignItems={{ xs: "flex-start", sm: "center" }}
          >
            <Typography variant="caption" color="text.secondary">
              {t("Data as of {{time}}", {
                time: formatTimestamp(metrics.generatedAt, unavailable),
              })}
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {t("Business timezone: {{timezone}}", {
                timezone: metrics.businessTimezone || unavailable,
              })}
            </Typography>
            {isAdmin ? <Button component={RouterLink} to="/sessions/new" variant="contained">{t("Create session")}</Button> : null}
            <ListRefreshButton
              refreshing={refreshing}
              label="Refresh dashboard"
              onRefresh={() =>
                Promise.all([
                  metricsQuery.refetch(),
                  sessionsQuery.refetch(),
                ])
              }
            />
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

      <Box className="admin-workspace-panel" component="section" aria-labelledby="needs-attention-title">
        <Stack spacing={1}>
          <Typography id="needs-attention-title" variant="h6" fontWeight={700}>
            {t("Needs attention")}
          </Typography>
          <Box
            sx={{
              display: "grid",
              gridTemplateColumns: {
                xs: "minmax(0, 1fr)",
                sm: "repeat(2, minmax(0, 1fr))",
                md: "repeat(2, minmax(0, 1fr))",
                lg: `repeat(${visibleAttentionItems.length}, minmax(0, 1fr))`,
              },
              gap: 1.5,
              minWidth: 0,
            }}
          >
            {visibleAttentionItems.map((item) => (
              <Box key={item.to} sx={{ minWidth: 0 }}>
                <MetricCard
                  label={t(item.label)}
                  value={formatCount(item.value(metrics), locale, unavailable)}
                  to={item.to}
                  priority
                />
              </Box>
            ))}
          </Box>
        </Stack>
      </Box>

      <Box className="admin-workspace-panel" component="section" aria-labelledby="operations-title">
        <Stack spacing={1}>
          <Typography id="operations-title" variant="h6" fontWeight={700}>
            {t("Operations")}
          </Typography>
          <Box
            sx={{
              display: "grid",
              gridTemplateColumns: {
                xs: "minmax(0, 1fr)",
                sm: "repeat(2, minmax(0, 1fr))",
                md: "repeat(2, minmax(0, 1fr))",
                lg: "repeat(2, minmax(0, 1fr))",
              },
              gap: 1.5,
              minWidth: 0,
            }}
          >
            <MetricCard
              label={t("Active players")}
              value={formatCount(metrics.activePlayers, locale, unavailable)}
              to="/players"
            />
            <MetricCard
              label={t("Player wallet total")}
              icon="wallet"
              value={formatAmount(
                metrics.playerWalletBalanceTotal,
                locale,
                unavailable,
              )}
              to="/players"
            />
          </Box>
        </Stack>
      </Box>

      <Box
        sx={{
          display: "grid",
          gridTemplateColumns: "minmax(0, 1fr)",
          gap: 1.5,
          minWidth: 0,
          alignItems: "start",
        }}
      >
        <Card
          component="section"
          aria-labelledby="live-sessions-title"
          elevation={0}
          sx={{
            minWidth: 0,
            border: "1px solid",
            borderColor: "divider",
            borderRadius: "12px",
          }}
        >
          <CardContent sx={{ p: 1.5, "&:last-child": { pb: 1.5 } }}>
            <Stack spacing={1}>
              <Stack
                direction="row"
                justifyContent="space-between"
                alignItems="flex-start"
                gap={1}
              >
                <Box>
                  <Typography
                    id="live-sessions-title"
                    variant="h6"
                    fontWeight={700}
                  >
                    {t("Live sessions")}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t("Current games")}
                  </Typography>
                </Box>
                <Link
                  component={RouterLink}
                  to="/sessions"
                  underline="hover"
                  variant="body2"
                  color="text.secondary"
                >
                  {t("View sessions")}
                </Link>
              </Stack>
              {sessionsQuery.isError && !sessionsQuery.data ? (
                <QueryError
                  title="Unable to load live sessions"
                  error={sessionsQuery.error}
                  retry={() => sessionsQuery.refetch()}
                  t={t}
                />
              ) : null}
              {sessionsQuery.isPending ? (
                <Stack
                  direction="row"
                  spacing={1}
                  alignItems="center"
                  role="status"
                  aria-live="polite"
                >
                  <CircularProgress size={18} />
                  <Typography variant="body2">
                    {t("Loading live sessions")}
                  </Typography>
                </Stack>
              ) : null}
              {sessionsQuery.data && sessionsQuery.data.length === 0 ? (
                <Alert
                  severity="info"
                  sx={{ py: 0.25, "& .MuiAlert-message": { py: 0.25 } }}
                >
                  {t("No active sessions right now.")}
                </Alert>
              ) : null}
              {sessionsQuery.data && sessionsQuery.data.length > 0 ? (
                <>
                  {sessionsQuery.data.length > visibleSessions.length ? (
                    <Typography variant="caption" color="text.secondary">
                      {t("Showing {{shown}} of {{total}} listed sessions", {
                        shown: visibleSessions.length,
                        total: sessionsQuery.data.length,
                      })}
                    </Typography>
                  ) : null}
                  <List dense disablePadding>
                    {visibleSessions.map((session) => (
                      <ListItem
                        key={session.id}
                        divider
                        disableGutters
                        secondaryAction={
                          <Chip
                            label={
                              session.state
                                ? translateAdminStatus(session.state, t)
                                : unavailable
                            }
                            size="small"
                          />
                        }
                        sx={{ pr: 11, minWidth: 0 }}
                      >
                        <ListItemText
                          primary={
                            <Link
                              component={RouterLink}
                              to={`/sessions/${session.id}`}
                              underline="hover"
                              color="text.primary"
                            >
                              {session.sessionName || unavailable}
                            </Link>
                          }
                          secondary={t(
                            "{{room}} · {{tickets}} tickets · {{draws}} draws",
                            {
                              room: session.roomName || unavailable,
                              tickets: session.ticketCount ?? unavailable,
                              draws: session.drawCount ?? unavailable,
                            },
                          )}
                          slotProps={{
                            primary: {
                              component: "div",
                              variant: "body2",
                              fontWeight: 600,
                              sx: { overflowWrap: "anywhere" },
                            },
                            secondary: { component: "div", variant: "caption" },
                          }}
                        />
                      </ListItem>
                    ))}
                  </List>
                </>
              ) : null}
              {sessionsQuery.isError && sessionsQuery.data ? (
                <Alert
                  severity="warning"
                  sx={{ py: 0.25, "& .MuiAlert-message": { py: 0.25 } }}
                >
                  {t("Showing the last available data. Could not refresh.")}
                </Alert>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
      </Box>
    </Stack>
  );
}
