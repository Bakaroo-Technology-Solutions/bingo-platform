import { useState } from "react";
import { useTranslation } from "react-i18next";
import { Alert, Button, Card, CardContent, Stack, TextField, Typography } from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useSession } from "../../api/session";
import { approvePrizeSettlementResume, changePrizeSettlementPolicy, prizeSettlementPolicy } from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

export function PrizeSettlementPolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const pauseKey = useIdempotencyKey(`prize-settlement-pause-${session?.user.id ?? "unknown"}`);
  const resumeKey = useIdempotencyKey(`prize-settlement-resume-${session?.user.id ?? "unknown"}`);
  const approvalKey = useIdempotencyKey(`prize-settlement-approval-${session?.user.id ?? "unknown"}`);
  const status = useQuery({ queryKey: ["wallet-policies", "prize-settlement"], queryFn: prizeSettlementPolicy });
  const [reason, setReason] = useState("");
  const [approvalReason, setApprovalReason] = useState("");
  const refresh = () => client.invalidateQueries({ queryKey: ["wallet-policies", "prize-settlement"] });
  const update = useMutation({ mutationFn: ({ action, note }: { action: "pause" | "resume"; note: string }) =>
    changePrizeSettlementPolicy(action, note, (action === "pause" ? pauseKey : resumeKey).getKey()),
    onSuccess: (_, variables) => { (variables.action === "pause" ? pauseKey : resumeKey).resetKey(); void refresh(); },
    onError: (error, variables) => { if (!parseApiError(error).outcomeUnknown) (variables.action === "pause" ? pauseKey : resumeKey).resetKey(); } });
  const approve = useMutation({ mutationFn: ({ id, note }: { id: string; note: string }) =>
    approvePrizeSettlementResume(id, note, approvalKey.getKey()),
    onSuccess: () => { approvalKey.resetKey(); void refresh(); },
    onError: error => { if (!parseApiError(error).outcomeUnknown) approvalKey.resetKey(); } });
  const policy = status.data;
  const isAdmin = session?.user.roles.includes("ADMIN") === true;
  return <Stack spacing={3}>
    <AdminPageHeader title={t("Prize settlement")} description={t("Pause or resume wallet settlement for bingo prizes. Ticket refunds remain available for eligible undrawn cancellations.")} />
    {status.error && <Alert severity="error">{t(getUserFacingErrorMessage(status.error) ?? "Unable to load prize settlement policy.")} <Button size="small" onClick={() => void status.refetch()} disabled={status.isFetching}>{status.isFetching ? t("Retrying") : t("Retry")}</Button></Alert>}
    {policy && <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}><CardContent><Stack spacing={2}>
      <Typography variant="h6">{policy.settlementEnabled ? t("Prize settlement enabled") : t("Prize settlement paused")}</Typography>
      {!policy.environmentEnabled && <Alert severity="warning">{t("The environment gate blocks prize settlement. An Admin resume cannot override it.")}</Alert>}
      {policy.environmentEnabled && !policy.adminEnabled && <Alert severity="warning">{t("Paused by Admin policy: {{reason}}", { reason: policy.reason })}</Alert>}
      {policy.resumePending && <Alert severity="info">{t("Resume approval pending from Admin {{userId}}. Reason: {{reason}}", { userId: policy.resumeRequestedByUserId, reason: policy.resumeReason })}</Alert>}
      <Typography variant="body2">{t("Environment gate: {{environmentStatus}} · Admin policy: {{adminStatus}}", { environmentStatus: policy.environmentEnabled ? t("enabled") : t("disabled"), adminStatus: policy.adminEnabled ? t("enabled") : t("paused") })}</Typography>
      <Typography variant="caption">{t("Last policy change: {{reason}} · {{changedAt}}", { reason: policy.reason, changedAt: new Date(policy.changedAt).toLocaleString() })}</Typography>
      {(update.error || approve.error) && <Alert severity="error">{t(getUserFacingErrorMessage(update.error ?? approve.error) ?? "Unable to update prize settlement policy.")}</Alert>}
      {policy.canPause && <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
        <TextField label={t("Pause reason (required)")} value={reason} onChange={event => setReason(event.target.value)} required fullWidth />
        <Button color="error" variant="contained" disabled={!isAdmin || update.isPending || !reason.trim()} onClick={() => update.mutate({ action: "pause", note: reason.trim() })}>{update.isPending ? t("Saving...") : t("Pause settlement")}</Button>
      </Stack>}
      {(policy.canResume || policy.canRequestResume) && <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
        <TextField label={t("Resume reason (required)")} value={reason} onChange={event => setReason(event.target.value)} required fullWidth />
        <Button variant="contained" disabled={!isAdmin || update.isPending || !reason.trim()} onClick={() => update.mutate({ action: "resume", note: reason.trim() })}>{update.isPending ? t("Saving...") : policy.canRequestResume ? t("Request resume") : t("Resume settlement")}</Button>
      </Stack>}
      {policy.canApproveResume && policy.resumeRequestId && <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
        <TextField label={t("Approval reason (required)")} value={approvalReason} onChange={event => setApprovalReason(event.target.value)} required fullWidth />
        <Button variant="contained" disabled={!isAdmin || approve.isPending || !approvalReason.trim()} onClick={() => approve.mutate({ id: policy.resumeRequestId!, note: approvalReason.trim() })}>{approve.isPending ? t("Saving...") : t("Approve resume")}</Button>
      </Stack>}
      {policy.productionApprovalRequired && <Typography variant="caption">{t("Production resumption requires a second Admin to approve the current request.")}</Typography>}
    </Stack></CardContent></Card>}
  </Stack>;
}
