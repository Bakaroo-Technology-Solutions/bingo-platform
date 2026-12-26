import { useEffect, useState } from "react";
import {
  Accordion,
  AccordionDetails,
  AccordionSummary,
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  CircularProgress,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import {
  auditLogDetail,
  scheduledSessionStartPolicy,
  searchAuditLogs,
  updateScheduledSessionStartPolicy,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { hasPermission, useSession } from "../../api/session";

const scheduledStartAuditFilters = {
  action: "UPDATE_SCHEDULED_SESSION_START_POLICY",
  targetType: "SCHEDULED_SESSION_START_POLICY",
  targetId: 1,
};

const CHANGE_REASONS = [
  "Allow more time for delayed game starts",
  "Reduce delays before admin intervention",
  "Improve scheduler reliability",
  "Align with operational requirements",
  "Other",
] as const;

function parsePolicyAuditMetadata(metadataJson: string | null) {
  if (!metadataJson) return null;

  try {
    const parsed: unknown = JSON.parse(metadataJson);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return null;
    const metadata = parsed as Record<string, unknown>;
    const previousGracePeriodMinutes = metadata.previousGracePeriodMinutes;
    const newGracePeriodMinutes = metadata.newGracePeriodMinutes;
    const previousMinimumTicketSalesPercentage =
      metadata.previousMinimumTicketSalesPercentage;
    const newMinimumTicketSalesPercentage =
      metadata.newMinimumTicketSalesPercentage;

    if (
      typeof previousGracePeriodMinutes !== "number" ||
      typeof newGracePeriodMinutes !== "number" ||
      typeof previousMinimumTicketSalesPercentage !== "number" ||
      typeof newMinimumTicketSalesPercentage !== "number"
    ) {
      return null;
    }

    return {
      previousGracePeriodMinutes,
      newGracePeriodMinutes,
      previousMinimumTicketSalesPercentage,
      newMinimumTicketSalesPercentage,
    };
  } catch {
    return null;
  }
}

export function ScheduledSessionStartPolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const canManagePolicy = hasPermission(session?.user, "GAME_POLICY_MANAGE");
  const key = useIdempotencyKey(`scheduled-start-policy-${session?.user.id ?? "unknown"}`);
  const status = useQuery({
    queryKey: ["game-policies", "scheduled-start"],
    queryFn: scheduledSessionStartPolicy,
  });
  const history = useQuery({
    queryKey: ["audit-logs", "scheduled-start-policy"],
    queryFn: () => searchAuditLogs(0, 10, scheduledStartAuditFilters),
    enabled: canManagePolicy,
  });
  const [gracePeriod, setGracePeriod] = useState("");
  const [minimumTicketSalesPercentage, setMinimumTicketSalesPercentage] = useState("");
  const [reason, setReason] = useState("");
  const [expandedHistoryId, setExpandedHistoryId] = useState<number | null>(null);
  const policy = status.data;
  const historyDetail = useQuery({
    queryKey: ["audit-logs", "scheduled-start-policy", "detail", expandedHistoryId],
    queryFn: () => auditLogDetail(expandedHistoryId!),
    enabled: expandedHistoryId !== null,
  });

  useEffect(() => {
    if (policy) {
      setGracePeriod(String(policy.gracePeriodMinutes));
      setMinimumTicketSalesPercentage(String(policy.minimumTicketSalesPercentage));
    }
  }, [policy]);

  const update = useMutation({
    mutationFn: () => {
      if (!policy) throw new Error(t("Unable to load scheduled start policy."));
      return updateScheduledSessionStartPolicy(
        Number(gracePeriod),
        Number(minimumTicketSalesPercentage),
        reason.trim(),
        policy.version,
        key.getKey(),
      );
    },
    onSuccess: () => {
      key.resetKey();
      void client.invalidateQueries({ queryKey: ["game-policies", "scheduled-start"] });
      void client.invalidateQueries({ queryKey: ["audit-logs", "scheduled-start-policy"] });
      setReason("");
    },
    onError: error => {
      const failure = parseApiError(error);
      if (!failure.outcomeUnknown && !failure.cancelled
          && failure.status >= 400 && failure.status < 500 && failure.status !== 408) {
        key.resetKey();
      }
    },
  });
  const value = Number(gracePeriod);
  const minimumSalesValue = Number(minimumTicketSalesPercentage);
  const canSave = Number.isInteger(value) && value >= 1 && value <= 1440
    && Number.isInteger(minimumSalesValue) && minimumSalesValue >= 0 && minimumSalesValue <= 100
    && reason.trim().length > 0;

  return <Stack spacing={3}>
    <AdminPageHeader
      title={t("Scheduled start policy")}
      description={t("Configure the ticket-sales minimum for scheduled starts and the grace period for delayed starts.")}
    />
    {status.error && <Alert severity="error">
      {getUserFacingErrorMessage(status.error) ?? t("Unable to load scheduled start policy.")}
    </Alert>}
    {policy && <Box sx={{
      display: "grid",
      gridTemplateColumns: { xs: "minmax(0, 1fr)", lg: "minmax(0, 1.4fr) minmax(320px, 0.8fr)" },
      gap: 3,
      alignItems: "start",
    }}>
      <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
        <CardContent><Stack spacing={2}>
          <Typography variant="h6">{t("Scheduled start requirements")}</Typography>
          <Alert severity="info">
            {t("At the scheduled time, a game starts automatically only when ticket sales reach the configured percentage of capacity. Below that, the same session stays open and moves to the next room schedule when available; another game is not created. Admins can still start it immediately. Sessions past the {{minutes}}-minute grace period remain open for admin action.", {
              minutes: policy.gracePeriodMinutes,
            })}
          </Alert>
          <TextField
            type="number"
            label={t("Minimum tickets sold (%)")}
            value={minimumTicketSalesPercentage}
            onChange={event => setMinimumTicketSalesPercentage(event.target.value)}
            inputProps={{ min: 0, max: 100, step: 1 }}
            helperText={t("Choose 1 to 100. Set 0 to disable the ticket-sales requirement.")}
            sx={{ width: { xs: "100%", sm: 280 } }}
          />
          <Typography variant="h6">{t("Scheduled start grace period")}</Typography>
          <TextField
            type="number"
            label={t("Grace period in minutes")}
            value={gracePeriod}
            onChange={event => setGracePeriod(event.target.value)}
            inputProps={{ min: 1, max: 1440, step: 1 }}
            helperText={t("Choose a value from 1 to 1440 minutes.")}
            sx={{ width: { xs: "100%", sm: 280 } }}
          />
          <Stack
            direction={{ xs: "column", sm: "row" }}
            spacing={1}
            alignItems={{ xs: "stretch", sm: "flex-end" }}
          >
            <TextField
              select
              label={t("Change reason (required)")}
              value={reason}
              onChange={event => setReason(event.target.value)}
              sx={{ width: { xs: "100%", sm: 380 } }}
            >
              <MenuItem value="" disabled>{t("Choose a reason")}</MenuItem>
              {CHANGE_REASONS.map(changeReason => (
                <MenuItem key={changeReason} value={changeReason}>{t(changeReason)}</MenuItem>
              ))}
            </TextField>
            <Button
              variant="contained"
              disabled={!canManagePolicy || update.isPending || !canSave}
              onClick={() => update.mutate()}
            >
              {update.isPending ? t("Saving...") : t("Save policy")}
            </Button>
          </Stack>
          {update.error && <Alert severity="error">
            {getUserFacingErrorMessage(update.error) ?? t("Unable to update scheduled start policy.")}
          </Alert>}
          <Typography variant="caption">
            {t("Last changed: {{reason}} · {{time}}", {
              reason: policy.reason,
              time: formatEthiopianDateTime(policy.changedAt),
            })}
          </Typography>
        </Stack></CardContent>
      </Card>

      <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
        <CardContent>
          <Stack spacing={1.5}>
            <Box>
              <Typography variant="h6">{t("Change history")}</Typography>
              <Typography variant="body2" color="text.secondary">
                {t("Recent changes to scheduled-start settings")}
              </Typography>
            </Box>
            {!canManagePolicy ? (
              <Alert severity="info">{t("Only admins can view policy change history.")}</Alert>
            ) : null}
            {history.isLoading ? (
              <CircularProgress size={24} aria-label={t("Loading policy change history")} />
            ) : null}
            {history.error ? (
              <Alert
                severity="error"
                action={<Button color="inherit" size="small" onClick={() => history.refetch()}>
                  {t("Retry")}
                </Button>}
              >
                {t("Unable to load policy change history.")}
              </Alert>
            ) : null}
            {history.data?.content.length === 0 ? (
              <Typography variant="body2" color="text.secondary">
                {t("No policy changes have been recorded yet.")}
              </Typography>
            ) : null}
            {history.data?.content.map(entry => {
              const isExpanded = expandedHistoryId === entry.id;
              const detail = historyDetail.data?.id === entry.id
                ? parsePolicyAuditMetadata(historyDetail.data.metadataJson)
                : null;

              return (
                <Accordion
                  key={entry.id}
                  expanded={isExpanded}
                  onChange={(_, expanded) => setExpandedHistoryId(expanded ? entry.id : null)}
                  disableGutters
                  elevation={0}
                  sx={{ border: "1px solid", borderColor: "divider", "&:before": { display: "none" } }}
                >
                  <AccordionSummary expandIcon={<span aria-hidden="true">⌄</span>}>
                    <Stack spacing={0.25} sx={{ minWidth: 0 }}>
                      <Typography variant="subtitle2">
                        {formatEthiopianDateTime(entry.createdAt)}
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        {entry.actorDisplayName ?? (entry.actorUserId == null
                          ? t("System")
                          : t("Admin #{{id}}", { id: entry.actorUserId }))}
                      </Typography>
                      <Typography variant="body2" sx={{ overflowWrap: "anywhere" }}>
                        {entry.reason ?? t("No reason provided")}
                      </Typography>
                    </Stack>
                  </AccordionSummary>
                  <AccordionDetails>
                    {isExpanded && historyDetail.isLoading ? (
                      <CircularProgress size={20} aria-label={t("Loading change details")} />
                    ) : null}
                    {isExpanded && historyDetail.error ? (
                      <Alert
                        severity="error"
                        action={<Button color="inherit" size="small" onClick={() => historyDetail.refetch()}>
                          {t("Retry")}
                        </Button>}
                      >
                        {t("Unable to load change details.")}
                      </Alert>
                    ) : null}
                    {isExpanded && historyDetail.data?.id === entry.id ? (
                      detail ? (
                        <Stack spacing={1}>
                          <Typography variant="body2">
                            {t("Minimum tickets sold: {{oldValue}}% → {{newValue}}%", {
                              oldValue: detail.previousMinimumTicketSalesPercentage,
                              newValue: detail.newMinimumTicketSalesPercentage,
                            })}
                          </Typography>
                          <Typography variant="body2">
                            {t("Grace period: {{oldValue}} → {{newValue}} minutes", {
                              oldValue: detail.previousGracePeriodMinutes,
                              newValue: detail.newGracePeriodMinutes,
                            })}
                          </Typography>
                        </Stack>
                      ) : (
                        <Alert severity="warning">{t("Recorded change details are unavailable.")}</Alert>
                      )
                    ) : null}
                  </AccordionDetails>
                </Accordion>
              );
            })}
          </Stack>
        </CardContent>
      </Card>
    </Box>}
  </Stack>;
}
