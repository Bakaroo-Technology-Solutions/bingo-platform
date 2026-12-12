import { useEffect, useState } from "react";
import { Alert, Button, Card, CardContent, Stack, TextField, Typography } from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { privateGamePolicy, updatePrivateGamePolicy } from "../../api/admin";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

export function PrivateGamePolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const key = useIdempotencyKey(`private-game-policy-${session?.user.id ?? "unknown"}`);
  const status = useQuery({
    queryKey: ["game-policies", "private-games"],
    queryFn: privateGamePolicy,
  });
  const [winnerPercentage, setWinnerPercentage] = useState("");
  const [minimumFee, setMinimumFee] = useState("");
  const [reason, setReason] = useState("");
  const policy = status.data;

  useEffect(() => {
    if (policy) {
      setWinnerPercentage(String(policy.winnerPayoutPercentage));
      setMinimumFee(String(policy.minimumPlatformFee));
    }
  }, [policy]);

  const update = useMutation({
    mutationFn: () => {
      if (!policy) throw new Error(t("Unable to load private game policy."));
      return updatePrivateGamePolicy(
        Number(winnerPercentage),
        Number(minimumFee),
        reason.trim(),
        policy.version,
        key.getKey(),
      );
    },
    onSuccess: () => {
      key.resetKey();
      void client.invalidateQueries({ queryKey: ["game-policies", "private-games"] });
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

  const percentage = Number(winnerPercentage);
  const fee = Number(minimumFee);
  const validMoney = /^\d{1,17}(\.\d{1,2})?$/.test(minimumFee);
  const canSave = Number.isFinite(percentage)
    && percentage >= 0.01 && percentage <= 100
    && validMoney && Number.isFinite(fee) && fee >= 0
    && reason.trim().length > 0;
  const isAdmin = session?.user.roles.includes("ADMIN") === true;

  return <Stack spacing={3}>
    <AdminPageHeader
      title={t("Private game policy")}
      description={t("Set the default winner share and minimum platform fee for newly created private games.")}
    />
    {status.error && <Alert severity="error">
      {getUserFacingErrorMessage(status.error) ?? t("Unable to load private game policy.")}
    </Alert>}
    {policy && <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
      <CardContent><Stack spacing={2}>
        <Typography variant="h6">{t("Private game defaults")}</Typography>
        <Alert severity="info">
          {t("The winner pool is capped at this percentage of ticket sales. At least the minimum platform fee or the existing game reserve is retained; unsold capacity is not included.")}
        </Alert>
        <TextField
          type="number"
          label={t("Winner payout (%)")}
          value={winnerPercentage}
          onChange={event => setWinnerPercentage(event.target.value)}
          inputProps={{ min: 0.01, max: 100, step: 0.01 }}
          helperText={t("A value from 0.01% to 100%. The system reserve and minimum platform fee still apply.")}
          fullWidth
        />
        <TextField
          type="number"
          label={t("Minimum platform fee (ETB)")}
          value={minimumFee}
          onChange={event => setMinimumFee(event.target.value)}
          inputProps={{ min: 0, step: 0.01 }}
          helperText={t("Minimum amount retained from ticket sales for each game.")}
          fullWidth
        />
        <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
          <TextField
            label={t("Change reason (required)")}
            value={reason}
            onChange={event => setReason(event.target.value)}
            inputProps={{ maxLength: 500 }}
            fullWidth
          />
          <Button
            variant="contained"
            disabled={!isAdmin || update.isPending || !canSave}
            onClick={() => update.mutate()}
          >
            {update.isPending ? t("Saving...") : t("Save policy")}
          </Button>
        </Stack>
        {update.error && <Alert severity="error">
          {getUserFacingErrorMessage(update.error) ?? t("Unable to update private game policy.")}
        </Alert>}
        <Typography variant="caption">
          {t("Last changed: {{reason}} · {{time}}", {
            reason: policy.reason,
            time: new Date(policy.changedAt).toLocaleString(),
          })}
        </Typography>
      </Stack></CardContent>
    </Card>}
  </Stack>;
}
