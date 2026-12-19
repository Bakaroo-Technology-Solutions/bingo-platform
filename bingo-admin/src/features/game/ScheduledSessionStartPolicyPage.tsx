import { useEffect, useState } from "react";
import { Alert, Button, Card, CardContent, MenuItem, Stack, TextField, Typography } from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { scheduledSessionStartPolicy, updateScheduledSessionStartPolicy } from "../../api/admin";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

const CHANGE_REASONS = [
  "Allow more time for delayed game starts",
  "Reduce delays before admin intervention",
  "Improve scheduler reliability",
  "Align with operational requirements",
  "Other",
] as const;

export function ScheduledSessionStartPolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const key = useIdempotencyKey(`scheduled-start-policy-${session?.user.id ?? "unknown"}`);
  const status = useQuery({
    queryKey: ["game-policies", "scheduled-start"],
    queryFn: scheduledSessionStartPolicy,
  });
  const [gracePeriod, setGracePeriod] = useState("");
  const [minimumTicketSalesPercentage, setMinimumTicketSalesPercentage] = useState("");
  const [reason, setReason] = useState("");
  const policy = status.data;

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
  const isAdmin = session?.user.roles.includes("ADMIN") === true;

  return <Stack spacing={3}>
    <AdminPageHeader
      title={t("Scheduled start policy")}
      description={t("Configure the ticket-sales minimum for scheduled starts and the grace period for delayed starts.")}
    />
    {status.error && <Alert severity="error">
      {getUserFacingErrorMessage(status.error) ?? t("Unable to load scheduled start policy.")}
    </Alert>}
    {policy && <Card elevation={0} sx={{ maxWidth: 820, border: "1px solid", borderColor: "divider" }}>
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
            disabled={!isAdmin || update.isPending || !canSave}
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
    </Card>}
  </Stack>;
}
