import { useState } from "react";
import { useTranslation } from "react-i18next";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Divider,
  MenuItem,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useSession } from "../../api/session";
import {
  approvePrizeSettlementResume,
  changePrizeSettlementPolicy,
  prizeSettlementPolicy,
  searchAuditLogs,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

const OTHER_REASON = "Other (describe below)";
const ENABLED_REASONS = [
  "Sufficient funds are confirmed and prize transfers can be made.",
  "Payout provider and transfer operations are ready.",
  "A previous payout issue has been resolved; payouts can resume.",
  OTHER_REASON,
];
const DISABLED_REASONS = [
  "Insufficient funds; prize payouts cannot be made now.",
  "Suspicious activity requires investigation before payouts continue.",
  "Bank or transfer service is unavailable.",
  "Reconciliation or operational issue requires review.",
  OTHER_REASON,
];
const APPROVAL_REASONS = [
  "Independent Admin verified available funds and transfer capacity.",
  "Independent Admin reviewed payout risks and approved resumption.",
  OTHER_REASON,
];
const HISTORY_ACTION_LABELS: Record<string, string> = {
  PAUSE_PRIZE_SETTLEMENT: "Payouts disabled",
  REQUEST_PRIZE_SETTLEMENT_RESUME: "Payout resume requested",
  RESUME_PRIZE_SETTLEMENT: "Payouts enabled",
  APPROVE_PRIZE_SETTLEMENT_RESUME: "Payout resume approved",
};

export function PrizeSettlementPolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const pauseKey = useIdempotencyKey(`prize-settlement-pause-${session?.user.id ?? "unknown"}`);
  const resumeKey = useIdempotencyKey(`prize-settlement-resume-${session?.user.id ?? "unknown"}`);
  const approvalKey = useIdempotencyKey(`prize-settlement-approval-${session?.user.id ?? "unknown"}`);
  const status = useQuery({
    queryKey: ["wallet-policies", "prize-settlement"],
    queryFn: prizeSettlementPolicy,
    // Another admin can approve a pending resume while this page is open.
    // Keep the pending state current so the page does not continue to show
    // settlement as paused after that approval.
    refetchInterval: query => query.state.data?.resumePending ? 10_000 : false,
  });
  const [activeTab, setActiveTab] = useState(0);
  const [historyPage, setHistoryPage] = useState(0);
  const [historyRowsPerPage, setHistoryRowsPerPage] = useState(10);
  const history = useQuery({
    queryKey: ["audit-logs", "prize-settlement", historyPage, historyRowsPerPage],
    queryFn: () => searchAuditLogs(historyPage, historyRowsPerPage, {
      targetType: "PRIZE_SETTLEMENT_POLICY",
      targetId: 1,
    }),
    enabled: activeTab === 1,
  });
  const [targetEnabled, setTargetEnabled] = useState<boolean | null>(null);
  const [reason, setReason] = useState("");
  const [reasonDetails, setReasonDetails] = useState("");
  const [approvalReason, setApprovalReason] = useState("");
  const [approvalReasonDetails, setApprovalReasonDetails] = useState("");
  const refresh = () => Promise.all([
    client.invalidateQueries({ queryKey: ["wallet-policies", "prize-settlement"] }),
    client.invalidateQueries({ queryKey: ["audit-logs", "prize-settlement"] }),
  ]);
  const update = useMutation({
    mutationFn: ({ action, note }: { action: "pause" | "resume"; note: string }) =>
      changePrizeSettlementPolicy(action, note, (action === "pause" ? pauseKey : resumeKey).getKey()),
    onSuccess: (_, variables) => {
      (variables.action === "pause" ? pauseKey : resumeKey).resetKey();
      setTargetEnabled(null);
      setReason("");
      setReasonDetails("");
      void refresh();
    },
    onError: (error, variables) => {
      if (!parseApiError(error).outcomeUnknown) {
        (variables.action === "pause" ? pauseKey : resumeKey).resetKey();
      }
    },
  });
  const approve = useMutation({
    mutationFn: ({ id, note }: { id: string; note: string }) =>
      approvePrizeSettlementResume(id, note, approvalKey.getKey()),
    onSuccess: () => {
      approvalKey.resetKey();
      setApprovalReason("");
      setApprovalReasonDetails("");
      void refresh();
    },
    onError: error => {
      if (!parseApiError(error).outcomeUnknown) approvalKey.resetKey();
    },
  });
  const policy = status.data;
  const isAdmin = session?.user.roles.includes("ADMIN") === true;
  const desiredEnabled = targetEnabled ?? policy?.adminEnabled ?? false;
  const reasons = desiredEnabled ? ENABLED_REASONS : DISABLED_REASONS;
  const reasonNote = reason === OTHER_REASON ? `${t("Other")}: ${reasonDetails.trim()}` : t(reason);
  const approvalReasonNote = approvalReason === OTHER_REASON
    ? `${t("Other")}: ${approvalReasonDetails.trim()}`
    : t(approvalReason);
  const reasonIsComplete = Boolean(reason) && (reason !== OTHER_REASON || Boolean(reasonDetails.trim()));
  const approvalReasonIsComplete = Boolean(approvalReason)
    && (approvalReason !== OTHER_REASON || Boolean(approvalReasonDetails.trim()));
  const canApplyTarget = policy
    ? desiredEnabled
      ? policy.canResume || policy.canRequestResume
      : policy.canPause
    : false;
  const updateLabel = desiredEnabled
    ? policy?.canRequestResume ? "Request resume" : "Resume settlement"
    : policy?.resumePending ? "Cancel pending resume" : "Pause settlement";
  const historyEntries = history.data?.content ?? [];

  return <Stack spacing={3}>
    <AdminPageHeader title={t("Prize settlement")} description={t("Pause or resume wallet settlement for bingo prizes. Ticket refunds remain available for eligible undrawn cancellations.")} />
    {status.error && <Alert severity="error">{t(getUserFacingErrorMessage(status.error) ?? "Unable to load prize settlement policy.")} <Button size="small" onClick={() => void status.refetch()} disabled={status.isFetching}>{status.isFetching ? t("Retrying") : t("Retry")}</Button></Alert>}
    <Tabs
      value={activeTab}
      onChange={(_, value: number) => {
        setActiveTab(value);
        if (value === 0) void status.refetch();
      }}
      aria-label={t("Prize settlement tabs")}
    >
      <Tab id="prize-settlement-policy-tab" aria-controls="prize-settlement-policy-panel" label={t("Current policy")} />
      <Tab id="prize-settlement-history-tab" aria-controls="prize-settlement-history-panel" label={t("History")} />
    </Tabs>
    <Box
      role="tabpanel"
      id="prize-settlement-policy-panel"
      aria-labelledby="prize-settlement-policy-tab"
      hidden={activeTab !== 0}
      sx={{ pt: 1 }}
    >
      {status.isLoading && (
        <Paper
          variant="outlined"
          sx={{
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            minHeight: { xs: 200, md: 280 },
            p: 4,
          }}
        >
          <CircularProgress aria-label={t("Loading...")} />
        </Paper>
      )}
      {policy && (
        <Stack spacing={2.5}>
          <Box
            sx={{
              display: "grid",
              gridTemplateColumns: {
                xs: "minmax(0, 1fr)",
                lg: "minmax(0, 0.9fr) minmax(0, 1.1fr)",
              },
              gap: 2.5,
              alignItems: "stretch",
            }}
          >
            <Card
              elevation={0}
              sx={{ border: 1, borderColor: "divider", borderRadius: 2, height: "100%" }}
            >
              <CardContent sx={{ p: { xs: 2, sm: 3 }, "&:last-child": { pb: { xs: 2, sm: 3 } } }}>
                <Stack spacing={2.5}>
                  <Stack
                    direction={{ xs: "column", sm: "row" }}
                    justifyContent="space-between"
                    alignItems={{ xs: "flex-start", sm: "center" }}
                    gap={1.5}
                  >
                    <Box>
                      <Typography variant="overline" color="text.secondary">
                        {t("Settlement overview")}
                      </Typography>
                      <Typography variant="h5">
                        {policy.settlementEnabled
                          ? t("Prize settlement enabled")
                          : t("Prize settlement paused")}
                      </Typography>
                    </Box>
                    <Chip
                      color={policy.settlementEnabled ? "success" : "warning"}
                      label={t(policy.settlementEnabled ? "enabled" : "paused")}
                    />
                  </Stack>
                  <Divider />
                  <Typography variant="body2">
                    {t("Admin policy: {{adminStatus}}", {
                      adminStatus: policy.adminEnabled ? t("enabled") : t("paused"),
                    })}
                  </Typography>
                  {!policy.adminEnabled && (
                    <Alert severity="warning">
                      {t("Paused by Admin policy: {{reason}}", { reason: policy.reason })}
                    </Alert>
                  )}
                  {policy.resumePending && (
                    <Alert severity="info">
                      {t("Resume approval pending from Admin {{userId}}. Reason: {{reason}}", {
                        userId: policy.resumeRequestedByUserId,
                        reason: policy.resumeReason,
                      })}
                    </Alert>
                  )}
                  <Typography variant="body2" color="text.secondary">
                    {t("Last policy change: {{reason}} · {{changedAt}}", {
                      reason: policy.reason,
                      changedAt: new Date(policy.changedAt).toLocaleString(),
                    })}
                  </Typography>
                  {policy.productionApprovalRequired && (
                    <Typography variant="caption" color="text.secondary">
                      {t("Production resumption requires a second Admin to approve the current request.")}
                    </Typography>
                  )}
                </Stack>
              </CardContent>
            </Card>

            <Card
              elevation={0}
              sx={{ border: 1, borderColor: "divider", borderRadius: 2, height: "100%" }}
            >
              <CardContent sx={{ p: { xs: 2, sm: 3 }, "&:last-child": { pb: { xs: 2, sm: 3 } } }}>
                <Stack spacing={2.5}>
                  <Typography variant="h6">{t("Settlement controls")}</Typography>
                  {update.error && (
                    <Alert severity="error">
                      {t(getUserFacingErrorMessage(update.error) ?? "Unable to update prize settlement policy.")}
                    </Alert>
                  )}
                  <Box
                    sx={{
                      display: "grid",
                      gridTemplateColumns: {
                        xs: "minmax(0, 1fr)",
                        sm: "repeat(2, minmax(0, 1fr))",
                      },
                      gap: 2,
                    }}
                  >
                    <TextField
                      select
                      label={t("Payout status")}
                      value={desiredEnabled ? "enabled" : "disabled"}
                      onChange={event => {
                        setTargetEnabled(event.target.value === "enabled");
                        setReason("");
                        setReasonDetails("");
                      }}
                      disabled={!isAdmin || update.isPending}
                      fullWidth
                    >
                      <MenuItem value="enabled">{t("Enabled")}</MenuItem>
                      <MenuItem value="disabled">{t("Disabled")}</MenuItem>
                    </TextField>
                    <TextField
                      select
                      label={t("Reason (required)")}
                      value={reason}
                      onChange={event => {
                        setReason(event.target.value);
                        setReasonDetails("");
                      }}
                      required
                      disabled={!isAdmin || update.isPending}
                      fullWidth
                      helperText={t("Choose the reason that best describes this payout status change.")}
                      sx={{ gridColumn: { sm: "1 / -1" } }}
                    >
                      <MenuItem value="" disabled>{t("Choose a reason")}</MenuItem>
                      {reasons.map(option => <MenuItem key={option} value={option}>{t(option)}</MenuItem>)}
                    </TextField>
                    {reason === OTHER_REASON && (
                      <TextField
                        label={t("Describe the reason (required)")}
                        value={reasonDetails}
                        onChange={event => setReasonDetails(event.target.value)}
                        required
                        disabled={!isAdmin || update.isPending}
                        inputProps={{ maxLength: 450 }}
                        fullWidth
                        sx={{ gridColumn: { sm: "1 / -1" } }}
                      />
                    )}
                    <Button
                      color={desiredEnabled ? "primary" : "error"}
                      variant="contained"
                      disabled={!isAdmin || update.isPending || !canApplyTarget || !reasonIsComplete}
                      onClick={() => update.mutate({
                        action: desiredEnabled ? "resume" : "pause",
                        note: reasonNote,
                      })}
                      sx={{
                        gridColumn: { sm: "1 / -1" },
                        justifySelf: { sm: "end" },
                        width: { xs: "100%", sm: "auto" },
                        minWidth: { sm: 200 },
                      }}
                    >
                      {update.isPending ? t("Saving...") : t(updateLabel)}
                    </Button>
                  </Box>
                </Stack>
              </CardContent>
            </Card>
          </Box>

          {policy.canApproveResume && policy.resumeRequestId && (
            <Card
              elevation={0}
              sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}
            >
              <CardContent sx={{ p: { xs: 2, sm: 3 }, "&:last-child": { pb: { xs: 2, sm: 3 } } }}>
                <Stack spacing={2.5}>
                  <Typography variant="h6">{t("Approve resume")}</Typography>
                  {approve.error && (
                    <Alert severity="error">
                      {t(getUserFacingErrorMessage(approve.error) ?? "Unable to update prize settlement policy.")}
                    </Alert>
                  )}
                  <Box
                    sx={{
                      display: "grid",
                      gridTemplateColumns: {
                        xs: "minmax(0, 1fr)",
                        sm: "repeat(2, minmax(0, 1fr))",
                      },
                      gap: 2,
                    }}
                  >
                    <TextField
                      select
                      label={t("Approval reason (required)")}
                      value={approvalReason}
                      onChange={event => {
                        setApprovalReason(event.target.value);
                        setApprovalReasonDetails("");
                      }}
                      required
                      disabled={!isAdmin || approve.isPending}
                      fullWidth
                    >
                      <MenuItem value="" disabled>{t("Choose a reason")}</MenuItem>
                      {APPROVAL_REASONS.map(option => <MenuItem key={option} value={option}>{t(option)}</MenuItem>)}
                    </TextField>
                    {approvalReason === OTHER_REASON && (
                      <TextField
                        label={t("Describe the reason (required)")}
                        value={approvalReasonDetails}
                        onChange={event => setApprovalReasonDetails(event.target.value)}
                        required
                        disabled={!isAdmin || approve.isPending}
                        inputProps={{ maxLength: 450 }}
                        fullWidth
                        sx={{ gridColumn: { sm: "1 / -1" } }}
                      />
                    )}
                    <Button
                      variant="contained"
                      disabled={!isAdmin || approve.isPending || !approvalReasonIsComplete}
                      onClick={() => approve.mutate({
                        id: policy.resumeRequestId!,
                        note: approvalReasonNote,
                      })}
                      sx={{
                        gridColumn: { sm: "1 / -1" },
                        justifySelf: { sm: "end" },
                        width: { xs: "100%", sm: "auto" },
                        minWidth: { sm: 200 },
                      }}
                    >
                      {approve.isPending ? t("Saving...") : t("Approve resume")}
                    </Button>
                  </Box>
                </Stack>
              </CardContent>
            </Card>
          )}
        </Stack>
      )}
    </Box>
    <Box
      role="tabpanel"
      id="prize-settlement-history-panel"
      aria-labelledby="prize-settlement-history-tab"
      hidden={activeTab !== 1}
    >
      <Stack spacing={2}>
        <Typography variant="h6">{t("Payout status history")}</Typography>
        {history.isLoading && <Stack alignItems="center" py={4}><CircularProgress aria-label={t("Loading payout history")} /></Stack>}
        {history.error && <Alert severity="error">
          {t(getUserFacingErrorMessage(history.error) ?? "Unable to load payout history.")}
          <Button size="small" onClick={() => void history.refetch()} disabled={history.isFetching}>
            {history.isFetching ? t("Retrying") : t("Retry")}
          </Button>
        </Alert>}
        {!history.isLoading && !history.error && historyEntries.length === 0 && (
          <Typography>{t("No payout policy history yet.")}</Typography>
        )}
        {historyEntries.length > 0 && <>
          <TableContainer component={Paper} variant="outlined">
            <Table size="small" aria-label={t("Payout status history")}>
              <TableHead>
                <TableRow>
                  <TableCell>{t("Time")}</TableCell>
                  <TableCell>{t("Action")}</TableCell>
                  <TableCell>{t("Changed by")}</TableCell>
                  <TableCell>{t("Reason")}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {historyEntries.map(entry => (
                  <TableRow key={entry.id}>
                    <TableCell>{formatEthiopianDateTime(entry.createdAt)}</TableCell>
                    <TableCell>{t(HISTORY_ACTION_LABELS[entry.action] ?? entry.action)}</TableCell>
                    <TableCell>
                      {entry.actorDisplayName ?? t("Unknown admin")}
                      {entry.actorUserId === null ? "" : ` · #${entry.actorUserId}`}
                    </TableCell>
                    <TableCell>{entry.reason ?? t("No reason recorded")}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
          <AdminTablePagination
            component="div"
            count={history.data?.totalElements ?? 0}
            page={historyPage}
            rowsPerPage={historyRowsPerPage}
            rowsPerPageOptions={[10, 20, 50]}
            onPageChange={(_, page) => setHistoryPage(page)}
            onRowsPerPageChange={event => {
              setHistoryRowsPerPage(Number(event.target.value));
              setHistoryPage(0);
            }}
            dataLoaded={Boolean(history.data)}
          />
        </>}
      </Stack>
    </Box>
  </Stack>;
}
