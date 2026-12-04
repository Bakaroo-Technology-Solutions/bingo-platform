import { useState } from "react";
import { Alert, Button, Card, CardContent, Stack, TextField, Typography } from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useSession } from "../../api/session";
import { approvePrizeSettlementResume, changePrizeSettlementPolicy, prizeSettlementPolicy } from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

export function PrizeSettlementPolicyPage() {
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
    <AdminPageHeader title="Prize settlement" description="Pause or resume wallet settlement for bingo prizes. Ticket refunds remain available for eligible undrawn cancellations." />
    {status.error && <Alert severity="error">{getUserFacingErrorMessage(status.error) ?? "Unable to load prize settlement policy."}</Alert>}
    {policy && <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}><CardContent><Stack spacing={2}>
      <Typography variant="h6">{policy.settlementEnabled ? "Prize settlement enabled" : "Prize settlement paused"}</Typography>
      {!policy.environmentEnabled && <Alert severity="warning">The environment gate blocks prize settlement. An Admin resume cannot override it.</Alert>}
      {policy.environmentEnabled && !policy.adminEnabled && <Alert severity="warning">Paused by Admin policy: {policy.reason}</Alert>}
      {policy.resumePending && <Alert severity="info">Resume approval pending from Admin {policy.resumeRequestedByUserId}. Reason: {policy.resumeReason}</Alert>}
      <Typography variant="body2">Environment gate: {policy.environmentEnabled ? "enabled" : "disabled"} · Admin policy: {policy.adminEnabled ? "enabled" : "paused"}</Typography>
      <Typography variant="caption">Last policy change: {policy.reason} · {new Date(policy.changedAt).toLocaleString()}</Typography>
      {(update.error || approve.error) && <Alert severity="error">{getUserFacingErrorMessage(update.error ?? approve.error) ?? "Unable to update prize settlement policy."}</Alert>}
      {policy.canPause && <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
        <TextField label="Pause reason (required)" value={reason} onChange={event => setReason(event.target.value)} fullWidth />
        <Button color="error" variant="contained" disabled={!isAdmin || update.isPending || !reason.trim()} onClick={() => update.mutate({ action: "pause", note: reason.trim() })}>Pause settlement</Button>
      </Stack>}
      {(policy.canResume || policy.canRequestResume) && <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
        <TextField label="Resume reason (required)" value={reason} onChange={event => setReason(event.target.value)} fullWidth />
        <Button variant="contained" disabled={!isAdmin || update.isPending || !reason.trim()} onClick={() => update.mutate({ action: "resume", note: reason.trim() })}>{policy.canRequestResume ? "Request resume" : "Resume settlement"}</Button>
      </Stack>}
      {policy.canApproveResume && policy.resumeRequestId && <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
        <TextField label="Approval reason (required)" value={approvalReason} onChange={event => setApprovalReason(event.target.value)} fullWidth />
        <Button variant="contained" disabled={!isAdmin || approve.isPending || !approvalReason.trim()} onClick={() => approve.mutate({ id: policy.resumeRequestId!, note: approvalReason.trim() })}>Approve resume</Button>
      </Stack>}
      {policy.productionApprovalRequired && <Typography variant="caption">Production resumption requires a second Admin to approve the current request.</Typography>}
    </Stack></CardContent></Card>}
  </Stack>;
}
