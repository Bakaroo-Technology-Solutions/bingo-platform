import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Link as RouterLink, useNavigate, useParams } from "react-router-dom";
import {
  keepPreviousData,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Link,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import {
  batchJob,
  batchJobExecution,
  batchJobExecutions,
  batchJobs,
  previewBatchJobSchedule,
  restartBatchExecution,
  runBatchJob,
  updateBatchJobEnabled,
  updateBatchJobSchedule,
  type BatchJobSummary,
} from "../../api/admin";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { StatusState } from "../../components/StatusState";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { formatDualCalendarDateTime } from "../../utils/ethiopianDateTime";
import { translateAdminStatus } from "../../i18n";

const pageSize = 20;

export function BatchJobsPage() {
  const { t } = useTranslation();
  const jobs = useQuery({ queryKey: ["batch-jobs"], queryFn: batchJobs });

  return (
    <Stack spacing={2.5}>
      <AdminPageHeader
        title={t("Batch Jobs")}
        description={t("View scheduled Spring Batch work and its latest execution status.")}
        refresh={{ isFetching: jobs.isFetching, onRefresh: jobs.refetch, error: jobs.error, failed: jobs.isError }}
      />
      {jobs.isLoading ? (
        <StatusState title={t("Loading batch jobs")} loading />
      ) : jobs.isError ? (
        <Alert severity="error">
          {getUserFacingErrorMessage(jobs.error) ?? t("Unable to load batch jobs.")}
        </Alert>
      ) : jobs.data?.length ? (
        <TableContainer component={Paper} variant="outlined">
          <Table aria-label={t("Batch jobs")}>
            <TableHead>
              <TableRow>
                <TableCell>{t("Job")}</TableCell>
                <TableCell>{t("Schedule")}</TableCell>
                <TableCell>{t("Enabled")}</TableCell>
                <TableCell>{t("Last execution")}</TableCell>
                <TableCell>{t("Next scheduled run")}</TableCell>
                <TableCell align="right">{t("Actions")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {jobs.data.map((job) => (
                <TableRow key={job.name} hover>
                  <TableCell sx={{ minWidth: 250 }}>
                    <Stack spacing={0.5}>
                      <Link component={RouterLink} to={`/batch-jobs/${encodeURIComponent(job.name)}`} underline="hover">
                        <Typography fontWeight={700}>{job.name}</Typography>
                      </Link>
                      <Typography variant="body2" color="text.secondary">{job.description}</Typography>
                    </Stack>
                  </TableCell>
                  <TableCell>
                    <Stack spacing={0.25}>
                      <Typography>{job.schedule}</Typography>
                      <Typography variant="caption" color="text.secondary">
                        {t("Execution timezone: {{timezone}}", { timezone: job.timeZone })}
                      </Typography>
                    </Stack>
                  </TableCell>
                  <TableCell>
                    <Chip
                      size="small"
                      color={job.enabled ? "success" : "default"}
                      label={job.enabled ? t("Enabled") : t("Paused")}
                    />
                  </TableCell>
                  <TableCell>
                    <Stack spacing={0.25}>
                      <AdminStatusChip status={job.lastExecutionStatus} label={translateAdminStatus(job.lastExecutionStatus, t)} />
                      {job.lastStartedAt ? (
                        <Typography variant="caption" color="text.secondary">
                          {formatDualCalendarDateTime(job.lastStartedAt)}
                        </Typography>
                      ) : null}
                    </Stack>
                  </TableCell>
                  <TableCell>
                    {job.nextScheduledRun
                      ? formatDualCalendarDateTime(job.nextScheduledRun)
                      : t("Not scheduled")}
                  </TableCell>
                  <TableCell align="right">
                    <Button component={RouterLink} to={`/batch-jobs/${encodeURIComponent(job.name)}`}>
                      {t("View details")}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      ) : (
        <StatusState title={t("No batch jobs registered")} />
      )}
    </Stack>
  );
}

type PendingAction =
  | { type: "run" }
  | { type: "pause"; enabled: boolean }
  | { type: "restart"; executionId: number };

export function BatchJobDetailPage() {
  const { t } = useTranslation();
  const { jobName = "" } = useParams();
  const navigate = useNavigate();
  const session = useSession();
  const isAdmin = session?.user.roles.includes("ADMIN") === true;
  const client = useQueryClient();
  const actionKey = useIdempotencyKey(`batch-job-action:${jobName}`);
  const scheduleKey = useIdempotencyKey(`batch-job-schedule:${jobName}`);
  const [page, setPage] = useState(0);
  const [intervalSeconds, setIntervalSeconds] = useState("");
  const [preview, setPreview] = useState<{ intervalSeconds: number; nextRun: string; timeZone: string } | null>(null);
  const [pendingAction, setPendingAction] = useState<PendingAction | null>(null);
  const [selectedExecution, setSelectedExecution] = useState<number | null>(null);
  const [acceptedMessage, setAcceptedMessage] = useState<string | null>(null);
  const jobQuery = useQuery({
    queryKey: ["batch-jobs", jobName],
    queryFn: () => batchJob(jobName),
    enabled: Boolean(jobName),
  });
  const historyQuery = useQuery({
    queryKey: ["batch-jobs", jobName, "executions", page],
    queryFn: () => batchJobExecutions(jobName, page, pageSize),
    enabled: Boolean(jobName),
    placeholderData: keepPreviousData,
    refetchInterval: 10_000,
  });
  const executionQuery = useQuery({
    queryKey: ["batch-jobs", jobName, "execution", selectedExecution],
    queryFn: () => batchJobExecution(jobName, selectedExecution!),
    enabled: selectedExecution !== null,
  });
  const job = jobQuery.data;
  const savedIntervalSeconds = job?.intervalSeconds;
  const intervalValue = Number(intervalSeconds);
  useEffect(() => {
    if (savedIntervalSeconds !== undefined) setIntervalSeconds(String(savedIntervalSeconds));
  }, [savedIntervalSeconds]);

  const invalidate = async () => {
    await client.invalidateQueries({ queryKey: ["batch-jobs", jobName] });
    await client.invalidateQueries({ queryKey: ["batch-jobs", jobName, "executions"] });
    await client.invalidateQueries({ queryKey: ["batch-jobs"] });
  };
  const runMutation = useMutation({
    mutationFn: (requestId: string) => runBatchJob(jobName, requestId),
    onSuccess: async (accepted) => {
      actionKey.resetKey();
      setAcceptedMessage(t("Request {{requestId}} accepted for execution {{executionId}}.", {
        requestId: accepted.requestId,
        executionId: accepted.executionId ?? t("pending"),
      }));
      setPendingAction(null);
      await invalidate();
    },
    onError: (error) => resetKeyForRetry(error, actionKey.resetKey),
  });
  const enabledMutation = useMutation({
    mutationFn: ({ enabled, requestId }: { enabled: boolean; requestId: string }) =>
      updateBatchJobEnabled(jobName, enabled, requestId),
    onSuccess: async () => {
      actionKey.resetKey();
      setPendingAction(null);
      await invalidate();
    },
    onError: (error) => resetKeyForRetry(error, actionKey.resetKey),
  });
  const restartMutation = useMutation({
    mutationFn: ({ executionId, requestId }: { executionId: number; requestId: string }) =>
      restartBatchExecution(executionId, requestId),
    onSuccess: async (accepted) => {
      actionKey.resetKey();
      setAcceptedMessage(t("Restart request {{requestId}} accepted for execution {{executionId}}.", {
        requestId: accepted.requestId,
        executionId: accepted.executionId ?? t("pending"),
      }));
      setPendingAction(null);
      setSelectedExecution(null);
      await invalidate();
    },
    onError: (error) => resetKeyForRetry(error, actionKey.resetKey),
  });
  const previewMutation = useMutation({
    mutationFn: (seconds: number) => previewBatchJobSchedule(jobName, seconds, crypto.randomUUID()),
    onSuccess: (result, seconds) => setPreview({
      intervalSeconds: seconds,
      nextRun: result.nextScheduledRun,
      timeZone: result.timeZone,
    }),
  });
  const scheduleMutation = useMutation({
    mutationFn: ({ seconds, requestId }: { seconds: number; requestId: string }) =>
      updateBatchJobSchedule(jobName, seconds, requestId),
    onSuccess: async () => {
      scheduleKey.resetKey();
      setPreview(null);
      await invalidate();
    },
    onError: (error) => resetKeyForRetry(error, scheduleKey.resetKey),
  });

  const confirmPendingAction = () => {
    if (pendingAction?.type === "run") {
      runMutation.mutate(actionKey.getKey(`run:${jobName}`));
    } else if (pendingAction?.type === "pause") {
      enabledMutation.mutate({
        enabled: pendingAction.enabled,
        requestId: actionKey.getKey(`enabled:${pendingAction.enabled}`),
      });
    } else if (pendingAction?.type === "restart") {
      restartMutation.mutate({
        executionId: pendingAction.executionId,
        requestId: actionKey.getKey(`restart:${pendingAction.executionId}`),
      });
    }
  };
  const actionPending = runMutation.isPending || enabledMutation.isPending || restartMutation.isPending;
  const selectedHistoryExecution = historyQuery.data?.content.find((item) => item.executionId === selectedExecution);

  if (jobQuery.isLoading) return <StatusState title={t("Loading batch job")} loading />;
  if (jobQuery.isError || !job) {
    return (
      <Stack spacing={2}>
        <AdminPageHeader title={t("Batch job details")} />
        <Alert severity="error">
          {getUserFacingErrorMessage(jobQuery.error) ?? t("Unable to load batch job details.")}
        </Alert>
        <Button onClick={() => navigate("/batch-jobs")}>{t("Back to batch jobs")}</Button>
      </Stack>
    );
  }

  return (
    <Stack spacing={2.5}>
      <AdminPageHeader
        title={job.name}
        description={job.description}
        actions={<Button component={RouterLink} to="/batch-jobs">{t("Back to batch jobs")}</Button>}
        refresh={{
          isFetching: jobQuery.isFetching || historyQuery.isFetching,
          onRefresh: () => Promise.all([jobQuery.refetch(), historyQuery.refetch()]),
          error: historyQuery.error ?? jobQuery.error,
          failed: historyQuery.isError || jobQuery.isError,
        }}
      />
      {acceptedMessage ? <Alert severity="success" onClose={() => setAcceptedMessage(null)}>{acceptedMessage}</Alert> : null}
      {runMutation.error || enabledMutation.error || restartMutation.error || scheduleMutation.error ? (
        <Alert severity="error">
          {getUserFacingErrorMessage(
            runMutation.error ?? enabledMutation.error ?? restartMutation.error ?? scheduleMutation.error,
          ) ?? t("The batch job action could not be completed.")}
        </Alert>
      ) : null}
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Schedule and controls")}</Typography>
            <Typography>
              {t("Current schedule: {{schedule}} · execution timezone: {{timezone}}", {
                schedule: job.schedule,
                timezone: job.timeZone,
              })}
            </Typography>
            <Typography>
              {t("Next scheduled run: {{time}}", {
                time: job.nextScheduledRun ? formatDualCalendarDateTime(job.nextScheduledRun) : t("Not scheduled"),
              })}
            </Typography>
            <Typography color="text.secondary">
              {t("Pausing only prevents future scheduled runs. Any execution already in progress will continue.")}
            </Typography>
            {isAdmin && job.canPause ? (
              <Button
                variant="outlined"
                disabled={enabledMutation.isPending}
                onClick={() => setPendingAction({ type: "pause", enabled: !job.enabled })}
              >
                {job.enabled ? t("Pause future runs") : t("Enable schedule")}
              </Button>
            ) : null}
            {isAdmin && job.canRunNow ? (
              <Button
                variant="contained"
                disabled={runMutation.isPending}
                onClick={() => setPendingAction({ type: "run" })}
              >
                {t("Run now")}
              </Button>
            ) : null}
            {isAdmin && job.canEditSchedule ? (
              <Stack spacing={1.5} sx={{ pt: 1 }}>
                <Typography variant="subtitle1">{t("Edit schedule")}</Typography>
                <TextField
                  type="number"
                  label={t("Interval in seconds")}
                  value={intervalSeconds}
                  onChange={(event) => {
                    setIntervalSeconds(event.target.value);
                    setPreview(null);
                  }}
                  inputProps={{ min: 10, max: 86400, step: 1 }}
                  helperText={t("Enter 10 to 86400 seconds. The schedule uses UTC.")}
                  fullWidth
                />
                <TextField
                  label={t("Execution timezone")}
                  value={job.timeZone}
                  disabled={!job.canEditTimeZone}
                  fullWidth
                />
                <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
                  <Button
                    variant="outlined"
                    disabled={previewMutation.isPending || !Number.isInteger(intervalValue)
                      || intervalValue < 10 || intervalValue > 86400}
                    onClick={() => previewMutation.mutate(intervalValue)}
                  >
                    {previewMutation.isPending ? t("Previewing...") : t("Preview next run")}
                  </Button>
                  <Button
                    variant="contained"
                    disabled={!preview || preview.intervalSeconds !== intervalValue
                      || scheduleMutation.isPending}
                    onClick={() => scheduleMutation.mutate({
                      seconds: intervalValue,
                      requestId: scheduleKey.getKey(`schedule:${intervalValue}:${job.timeZone}`),
                    })}
                  >
                    {scheduleMutation.isPending ? t("Saving...") : t("Save schedule")}
                  </Button>
                </Stack>
                {previewMutation.error ? (
                  <Alert severity="error">
                    {getUserFacingErrorMessage(previewMutation.error) ?? t("Unable to preview this schedule.")}
                  </Alert>
                ) : null}
                {preview ? (
                  <Alert severity="info">
                    {t("Next run preview: {{time}} ({{timezone}})", {
                      time: formatDualCalendarDateTime(preview.nextRun),
                      timezone: preview.timeZone,
                    })}
                  </Alert>
                ) : null}
              </Stack>
            ) : null}
          </Stack>
        </CardContent>
      </Card>
      <Stack spacing={1}>
        <Typography variant="h6">{t("Execution history")}</Typography>
        {historyQuery.isError ? (
          <Alert severity="error">
            {getUserFacingErrorMessage(historyQuery.error) ?? t("Unable to load execution history.")}
          </Alert>
        ) : null}
        {historyQuery.isLoading ? (
          <StatusState title={t("Loading execution history")} loading />
        ) : (
          <>
            <TableContainer component={Paper} variant="outlined">
              <Table aria-label={t("Batch execution history")}>
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Execution")}</TableCell>
                    <TableCell>{t("Status")}</TableCell>
                    <TableCell>{t("Started")}</TableCell>
                    <TableCell>{t("Ended")}</TableCell>
                    <TableCell>{t("Duration")}</TableCell>
                    <TableCell>{t("Failure summary")}</TableCell>
                    <TableCell align="right">{t("Details")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {historyQuery.data?.content.map((execution) => (
                    <TableRow key={execution.executionId} hover>
                      <TableCell>{execution.executionId}</TableCell>
                      <TableCell><AdminStatusChip status={execution.status} label={translateAdminStatus(execution.status, t)} /></TableCell>
                      <TableCell>{execution.startedAt ? formatDualCalendarDateTime(execution.startedAt) : "—"}</TableCell>
                      <TableCell>{execution.endedAt ? formatDualCalendarDateTime(execution.endedAt) : "—"}</TableCell>
                      <TableCell>{formatDuration(execution.durationMillis)}</TableCell>
                      <TableCell>{execution.failureSummary ?? "—"}</TableCell>
                      <TableCell align="right">
                        <Button size="small" onClick={() => setSelectedExecution(execution.executionId)}>
                          {t("View")}
                        </Button>
                      </TableCell>
                    </TableRow>
                  ))}
                  {!historyQuery.data?.content.length ? (
                    <TableRow><TableCell colSpan={7}>{t("No executions yet.")}</TableCell></TableRow>
                  ) : null}
                </TableBody>
              </Table>
            </TableContainer>
            <AdminTablePagination
              count={historyQuery.data?.totalElements ?? 0}
              page={page}
              rowsPerPage={pageSize}
              rowsPerPageOptions={[pageSize]}
              onPageChange={(_, nextPage) => setPage(nextPage)}
              dataLoaded={Boolean(historyQuery.data)}
            />
          </>
        )}
      </Stack>
      <Dialog open={selectedExecution !== null} onClose={() => setSelectedExecution(null)} fullWidth maxWidth="md">
        <DialogTitle>{t("Execution {{id}}", { id: selectedExecution })}</DialogTitle>
        <DialogContent>
          {executionQuery.isLoading ? <StatusState title={t("Loading execution details")} loading /> : null}
          {executionQuery.isError ? (
            <Alert severity="error">
              {getUserFacingErrorMessage(executionQuery.error) ?? t("Unable to load execution details.")}
            </Alert>
          ) : null}
          {executionQuery.data ? (
            <Stack spacing={2} sx={{ pt: 1 }}>
              <Stack direction="row" spacing={1} alignItems="center">
                <AdminStatusChip
                  status={executionQuery.data.status}
                  label={translateAdminStatus(executionQuery.data.status, t)}
                />
                <Typography>{t("Started: {{time}}", {
                  time: executionQuery.data.startedAt
                    ? formatDualCalendarDateTime(executionQuery.data.startedAt)
                    : t("Not started"),
                })}</Typography>
              </Stack>
              {executionQuery.data.failureSummary ? (
                <Alert severity="error">{executionQuery.data.failureSummary}</Alert>
              ) : null}
              {executionQuery.data.steps.map((step) => (
                <Paper key={step.name} variant="outlined" sx={{ p: 2 }}>
                  <Stack spacing={1}>
                    <Stack direction="row" justifyContent="space-between">
                      <Typography fontWeight={700}>{step.name}</Typography>
                      <AdminStatusChip status={step.status} label={translateAdminStatus(step.status, t)} />
                    </Stack>
                    <Typography variant="body2" color="text.secondary">
                      {t("Started: {{start}} · ended: {{end}} · duration: {{duration}}", {
                        start: step.startedAt ? formatDualCalendarDateTime(step.startedAt) : t("Not started"),
                        end: step.endedAt ? formatDualCalendarDateTime(step.endedAt) : t("In progress"),
                        duration: formatDuration(step.durationMillis),
                      })}
                    </Typography>
                    <Typography variant="body2">
                      {t("Read {{read}}, wrote {{write}}, filtered {{filtered}}, commits {{commits}}, rollbacks {{rollbacks}}, skipped {{skipped}}", {
                        read: step.readCount,
                        write: step.writeCount,
                        filtered: step.filterCount,
                        commits: step.commitCount,
                        rollbacks: step.rollbackCount,
                        skipped: step.skipCount,
                      })}
                    </Typography>
                    {step.sessionsStarted !== null || step.drawsAdvanced !== null ? (
                      <Typography variant="body2">
                        {t("Sessions started: {{sessions}} · draws advanced: {{draws}}", {
                          sessions: step.sessionsStarted ?? 0,
                          draws: step.drawsAdvanced ?? 0,
                        })}
                      </Typography>
                    ) : null}
                    {step.overdueWins !== null || step.stuckSessions !== null ? (
                      <Typography variant="body2">
                        {t("Overdue wins: {{wins}} · sessions needing staff review: {{sessions}}", {
                          wins: step.overdueWins ?? 0,
                          sessions: step.stuckSessions ?? 0,
                        })}
                      </Typography>
                    ) : null}
                  </Stack>
                </Paper>
              ))}
            </Stack>
          ) : null}
        </DialogContent>
        <DialogActions>
          {isAdmin && job.canRestart && selectedHistoryExecution
            && ["FAILED", "STOPPED"].includes(selectedHistoryExecution.status) ? (
              <Button
                color="warning"
                onClick={() => setPendingAction({ type: "restart", executionId: selectedHistoryExecution.executionId })}
              >
                {t("Restart this failed execution")}
              </Button>
            ) : null}
          <Button onClick={() => setSelectedExecution(null)}>{t("Close")}</Button>
        </DialogActions>
      </Dialog>
      <ConfirmDialog
        open={pendingAction !== null}
        title={confirmTitle(pendingAction, job, t)}
        description={confirmDescription(pendingAction, job, t)}
        confirmLabel={pendingAction?.type === "restart" ? t("Restart execution") : pendingAction?.type === "run" ? t("Run job") : pendingAction?.enabled ? t("Enable schedule") : t("Pause schedule")}
        cancelLabel={t("Cancel")}
        confirming={actionPending}
        onCancel={() => !actionPending && setPendingAction(null)}
        onConfirm={confirmPendingAction}
      />
    </Stack>
  );
}

function resetKeyForRetry(error: unknown, reset: () => void) {
  const parsed = parseApiError(error);
  if (!parsed.outcomeUnknown && !parsed.cancelled
      && parsed.status >= 400 && parsed.status < 500 && parsed.status !== 408) {
    reset();
  }
}

function formatDuration(durationMillis: number | null) {
  if (durationMillis === null) return "—";
  if (durationMillis < 1_000) return `${durationMillis} ms`;
  const seconds = durationMillis / 1_000;
  return seconds < 60 ? `${seconds.toFixed(1)} s` : `${Math.floor(seconds / 60)}m ${Math.round(seconds % 60)}s`;
}

function confirmTitle(
  action: PendingAction | null,
  job: BatchJobSummary,
  t: (key: string, options?: Record<string, unknown>) => string,
) {
  if (action?.type === "run") return t("Run {{job}} now?", { job: job.name });
  if (action?.type === "restart") return t("Restart execution {{executionId}}?", { executionId: action.executionId });
  if (action?.type === "pause") return action.enabled
    ? t("Enable {{job}} schedule?", { job: job.name })
    : t("Pause {{job}} schedule?", { job: job.name });
  return "";
}

function confirmDescription(
  action: PendingAction | null,
  job: BatchJobSummary,
  t: (key: string, options?: Record<string, unknown>) => string,
) {
  if (action?.type === "run") return t("This starts the {{job}} job now. Existing game, claim, and settlement safeguards still apply.", { job: job.name });
  if (action?.type === "restart") return t("This restarts failed execution {{executionId}} of {{job}} using its original job parameters.", {
    executionId: action.executionId,
    job: job.name,
  });
  if (action?.type === "pause") return action.enabled
    ? t("Future scheduled runs of {{job}} will resume. A run already in progress is unchanged.", { job: job.name })
    : t("Future scheduled runs of {{job}} will pause. A run already in progress will continue.", { job: job.name });
  return "";
}
