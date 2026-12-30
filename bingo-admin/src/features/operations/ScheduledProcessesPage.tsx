import { Fragment, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  FormControlLabel,
  Link,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { Link as RouterLink } from "react-router-dom";
import {
  scheduledProcesses,
  updateScheduledProcess,
} from "../../api/admin";
import type { ScheduledProcessItemResponse } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";

function formatDuration(milliseconds: number | null) {
  if (milliseconds == null) return "—";
  if (milliseconds < 1_000) return `${milliseconds} ms`;
  return `${(milliseconds / 1_000).toFixed(1)} s`;
}

function statusColor(status: ScheduledProcessItemResponse["status"]) {
  if (status === "FAILED" || status === "STALE" || status === "OVERDUE") return "error";
  if (status === "DEGRADED") return "warning";
  if (status === "HEALTHY") return "success";
  return "default";
}

function displayTimestamp(value: string | null) {
  return value == null ? "—" : formatDeviceDateTime(value);
}

export function ScheduledProcessesPage() {
  const { t } = useTranslation();
  const client = useQueryClient();
  const [reason, setReason] = useState("");
  const processes = useQuery({
    queryKey: ["scheduled-processes"],
    queryFn: scheduledProcesses,
    refetchInterval: 15_000,
  });
  const update = useMutation({
    mutationFn: ({ processId, enabled }: { processId: string; enabled: boolean }) =>
      updateScheduledProcess(processId, { enabled, reason: reason.trim() }),
    onSuccess: () => {
      setReason("");
      void client.invalidateQueries({ queryKey: ["scheduled-processes"] });
      void client.invalidateQueries({ queryKey: ["audit-logs"] });
    },
  });

  return (
    <Stack spacing={2.5}>
      <AdminPageHeader
        title={t("nav.scheduledProcesses")}
        description={t("Monitor recurring backend work, queue backlog, recent failures, and next expected execution.")}
      />
      <Alert severity="info">
        {t("Live game, payout, notification, and report-generation jobs cannot be paused here. Only expired report artifact cleanup is controllable.")}
      </Alert>
      {processes.isPending ? (
        <Stack direction="row" spacing={1} alignItems="center" role="status">
          <CircularProgress size={18} />
          <Typography>{t("Loading scheduled processes")}</Typography>
        </Stack>
      ) : null}
      {processes.isError ? (
        <Alert severity="error">
          {getUserFacingErrorMessage(processes.error) ?? t("Unable to load scheduled process status.")}
          <Button size="small" onClick={() => void processes.refetch()}>{t("Retry")}</Button>
        </Alert>
      ) : null}
      {update.error ? (
        <Alert severity="error">
          {getUserFacingErrorMessage(update.error) ?? t("Unable to update scheduled process control.")}
        </Alert>
      ) : null}
      {processes.data ? (
        <Card variant="outlined">
          <CardContent>
            <Stack spacing={1.5}>
              <Stack direction="row" justifyContent="space-between" alignItems="center">
                <Typography variant="h6">{t("Recurring process status")}</Typography>
                <Button onClick={() => void processes.refetch()} disabled={processes.isFetching}>
                  {processes.isFetching ? t("Refreshing") : t("Refresh")}
                </Button>
              </Stack>
              <Typography variant="caption" color="text.secondary">
                {t("Snapshot generated at {{time}}", {
                  time: formatDeviceDateTime(processes.data.generatedAt),
                })}
              </Typography>
              <TableContainer sx={{ maxHeight: 720 }}>
                <Table size="small" stickyHeader aria-label={t("Scheduled process status")}>
                  <TableHead>
                    <TableRow>
                      <TableCell>{t("Process")}</TableCell>
                      <TableCell>{t("Status")}</TableCell>
                      <TableCell>{t("Interval")}</TableCell>
                      <TableCell>{t("Next expected")}</TableCell>
                      <TableCell>{t("Last start / completion")}</TableCell>
                      <TableCell>{t("Last success / failure")}</TableCell>
                      <TableCell>{t("Duration")}</TableCell>
                      <TableCell>{t("Records processed")}</TableCell>
                      <TableCell>{t("Backlog")}</TableCell>
                      <TableCell>{t("Consecutive failures")}</TableCell>
                      <TableCell>{t("Configuration")}</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {processes.data.processes.map(process => (
                      <Fragment key={process.id}>
                      <TableRow key={process.id} hover>
                        <TableCell sx={{ minWidth: 250 }}>
                          <Typography fontWeight={650}>{t(process.name)}</Typography>
                          <Typography variant="caption" color="text.secondary">{process.id}</Typography>
                          {process.lastFailure ? (
                            <Typography variant="caption" color="error.main" display="block">
                              {t("Last failure type")}: {process.lastFailure}
                            </Typography>
                          ) : null}
                        </TableCell>
                        <TableCell>
                          <Chip size="small" color={statusColor(process.status)} label={t(process.status)} />
                        </TableCell>
                        <TableCell>{formatDuration(process.intervalMillis)}</TableCell>
                        <TableCell>{displayTimestamp(process.nextExpectedAt)}</TableCell>
                        <TableCell>
                          {displayTimestamp(process.startedAt)}
                          <Typography variant="caption" display="block" color="text.secondary">
                            {displayTimestamp(process.completedAt)}
                          </Typography>
                        </TableCell>
                        <TableCell>
                          {displayTimestamp(process.lastSucceededAt)}
                          <Typography variant="caption" display="block" color="text.secondary">
                            {displayTimestamp(process.lastFailedAt)}
                          </Typography>
                        </TableCell>
                        <TableCell>{formatDuration(process.durationMillis)}</TableCell>
                        <TableCell>{process.recordsProcessed ?? "—"}</TableCell>
                        <TableCell>{process.backlog ?? "—"}</TableCell>
                        <TableCell>{process.consecutiveFailures}</TableCell>
                        <TableCell sx={{ minWidth: 240 }}>
                          {process.adminControllable ? (
                            <Stack spacing={1}>
                              <FormControlLabel
                                label={process.enabled ? t("Enabled") : t("Disabled")}
                                control={
                                  <Switch
                                    checked={process.enabled}
                                    disabled={!reason.trim() || update.isPending}
                                    onChange={event => update.mutate({
                                      processId: process.id,
                                      enabled: event.target.checked,
                                    })}
                                    inputProps={{ "aria-label": t("Enable report artifact cleanup") }}
                                  />
                                }
                              />
                              <TextField
                                size="small"
                                label={t("Change reason (required)")}
                                value={reason}
                                onChange={event => setReason(event.target.value)}
                                inputProps={{ maxLength: 500 }}
                              />
                              {process.configurationUpdatedAt ? (
                                <Typography variant="caption" color="text.secondary">
                                  {t("Updated by Admin #{{id}} at {{time}}", {
                                    id: process.updatedByUserId ?? t("System"),
                                    time: displayTimestamp(process.configurationUpdatedAt),
                                  })}
                                </Typography>
                              ) : null}
                              {process.configurationReason ? (
                                <Typography variant="caption" color="text.secondary">
                                  {t("Reason: {{reason}}", { reason: process.configurationReason })}
                                </Typography>
                              ) : null}
                            </Stack>
                          ) : (
                            <Typography variant="body2" color="text.secondary">{t("Managed by backend configuration")}</Typography>
                          )}
                        </TableCell>
                      </TableRow>
                      {process.automaticClaimSweep ? (
                        <TableRow key={`${process.id}-claims`}>
                          <TableCell colSpan={11}>
                            <Stack spacing={1}>
                              <Alert severity={process.automaticClaimSweep.status === "FAILED" ? "error" : process.automaticClaimSweep.status === "DEGRADED" || process.automaticClaimSweep.status === "NOT_STARTED" ? "warning" : "info"}>
                                {t("Automatic claim processing: {{status}}", { status: t(process.automaticClaimSweep.status) })}
                                {" · "}{t("Sessions evaluated")}: {process.automaticClaimSweep.sessionsEvaluated}
                                {" · "}{t("Succeeded")}: {process.automaticClaimSweep.successfulSessionEvaluations}
                                {" · "}{t("Failed")}: {process.automaticClaimSweep.failedSessionEvaluations}
                                {" · "}{t("Claims created")}: {process.automaticClaimSweep.automaticClaimsCreated}
                                {" · "}{t("Tickets evaluated")}: {process.automaticClaimSweep.ticketsEvaluated}
                                {" · "}{t("Pending eligible claims")}: {process.automaticClaimSweep.eligibleClaimsAwaitingCreation ?? "—"}
                              </Alert>
                              <Typography variant="caption" color="text.secondary">
                                {t("Incomplete closed-session sweeps")}: {process.automaticClaimSweep.incompleteClosedSessionSweeps}
                                {" · "}{t("Persistent failures")}: {process.automaticClaimSweep.persistentFailureSessionCount}
                                {" · "}{t("Pending historical recoveries")}: {process.automaticClaimSweep.pendingHistoricalClaimRecoveryCount}
                                {" · "}{t("Processing delay")}: {formatDuration(process.automaticClaimSweep.processingDelayMillis)}
                                {" · "}{t("Oldest unresolved failure")}: {formatDuration(process.automaticClaimSweep.oldestOutstandingAutomaticClaimAgeMillis)}
                                {" · "}{t("Last successful claim processing")}: {displayTimestamp(process.automaticClaimSweep.lastSuccessfulProcessingAt)}
                                {" · "}{t("Last evaluated draw sequence")}: {process.automaticClaimSweep.lastEvaluatedDrawSequence}
                                {" · "}{t("Duration")}: {formatDuration(process.automaticClaimSweep.durationMillis)}
                              </Typography>
                              {process.automaticClaimSweep.failedSessions.map(failure => (
                                <Typography key={failure.sessionId} variant="body2" color="error.main">
                                  <Link component={RouterLink} to={`/sessions/${failure.sessionId}`}>
                                    {t("Session #{{id}}", { id: failure.sessionId })}
                                  </Link>: {failure.errorCode} — {t(failure.description)}
                                  {" · "}{t("Consecutive failures")}: {failure.consecutiveFailures}
                                  {" · "}{t("Draw sequence")}: {failure.lastDrawSequence ?? "—"}
                                  {" · "}{t("First failed")}: {displayTimestamp(failure.firstFailedAt)}
                                </Typography>
                              ))}
                            </Stack>
                          </TableCell>
                        </TableRow>
                      ) : null}
                      </Fragment>
                    ))}
                  </TableBody>
                </Table>
              </TableContainer>
              <Box>
                <Typography variant="caption" color="text.secondary">
                  {t("Timestamps are UTC instants formatted with your current timezone and calendar preferences.")}
                </Typography>
              </Box>
            </Stack>
          </CardContent>
        </Card>
      ) : null}
    </Stack>
  );
}
