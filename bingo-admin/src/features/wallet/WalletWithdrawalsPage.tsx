import type { ReactNode } from "react";
import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { reviewWithdrawal, submitWithdrawalCompletion, withdrawals, type WithdrawalResponse } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { useTranslation } from "react-i18next";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { translateAdminStatus } from "../../i18n";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

type WithdrawalAction = "submitCompletion" | "complete" | "reject";

export function WalletWithdrawalsPage({ tabs }: { tabs?: ReactNode }) {
  const { t } = useTranslation();
  const qc = useQueryClient();
  const [status, setStatus] = useState("PENDING");
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [selected, setSelected] = useState<WithdrawalResponse | null>(null);
  const [action, setAction] = useState<WithdrawalAction>("submitCompletion");
  const [reference, setReference] = useState("");
  const [evidence, setEvidence] = useState("");
  const [note, setNote] = useState("");
  const [keyScope, setKeyScope] = useState("");
  const { getKey, resetKey } = useIdempotencyKey(keyScope ? `withdrawal-review:${keyScope}` : undefined);
  const changeAction = (next: WithdrawalAction) => {
    if (next === action) return;
    setAction(next);
    setReference(next === "complete" ? selected?.transferReference ?? "" : "");
    setEvidence(next === "complete" ? selected?.paymentEvidence ?? "" : "");
    setNote("");
    setKeyScope(selected ? `${selected.id}:${next}` : "");
    mutation.reset();
  };
  const list = useQuery({ queryKey: ["wallet-withdrawals", query, status, page, size], queryFn: () => withdrawals(page, size, query || undefined, status || undefined) });
  const mutation = useMutation({
    mutationFn: () => {
      if (!selected) throw new Error("Choose a request");
      const body = { transferReference: reference.trim() || undefined, paymentEvidence: evidence.trim() || undefined, reviewNote: note.trim(), idempotencyKey: getKey() };
      return action === "submitCompletion"
        ? submitWithdrawalCompletion(selected.id, body)
        : reviewWithdrawal(selected.id, action, body);
    },
    onSuccess: async () => {
      await qc.invalidateQueries({ queryKey: ["wallet-withdrawals"] });
      await qc.invalidateQueries({ queryKey: ["dashboard"] });
      resetKey(); setSelected(null); setNote(""); setReference(""); setEvidence(""); setKeyScope("");
    },
    onError: async () => {
      // A transport error can follow a committed action. Refresh the authoritative row;
      // keep the same key so an explicit retry replays the original result.
      await qc.invalidateQueries({ queryKey: ["wallet-withdrawals"] });
      if (selected) {
        const refreshed = await withdrawals(page, size, query || undefined, status || undefined);
        const current = refreshed.content.find(row => row.id === selected.id);
        if (current) setSelected(current);
      }
    },
  });
  const needsPaymentEvidence = action === "submitCompletion";
  const canAct = (r: WithdrawalResponse) => r.status === "PENDING" || r.status === "COMPLETION_PENDING";
  const openWithdrawal = (withdrawal: WithdrawalResponse) => {
    const next = withdrawal.status === "PENDING" ? "submitCompletion" : "complete";
    setSelected(withdrawal);
    setAction(next);
    setReference(next === "complete" ? withdrawal.transferReference ?? "" : "");
    setEvidence(next === "complete" ? withdrawal.paymentEvidence ?? "" : "");
    setNote("");
    setKeyScope(canAct(withdrawal) ? `${withdrawal.id}:${next}` : "");
    mutation.reset();
  };
  const selectedCanAct = selected !== null && canAct(selected);

  return <AdminTablePage><Stack spacing={3}>
    <AdminPageHeader title={t("nav.withdrawals")} description={t("Review player requests for manual Telebirr or bank payouts. Submitted funds are already reserved. A second staff member must approve each recorded payment before completion.")} refresh={{ isFetching: list.isFetching, failed: list.isRefetchError, error: list.error, onRefresh: () => list.refetch() }} />
    {tabs}
    <Stack direction={{ xs: "column", md: "row" }} spacing={2}>
      <TextField fullWidth label={t("Search player, phone, request, or operation")} value={query} onChange={e => { setQuery(e.target.value); setPage(0); }} />
      <TextField select label={t("Status")} value={status} onChange={e => { setStatus(e.target.value); setPage(0); }} sx={{ minWidth: 220 }}>
        <MenuItem value="">{t("All statuses")}</MenuItem>{["PENDING", "COMPLETION_PENDING", "COMPLETED", "REJECTED"].map(s => <MenuItem key={s} value={s}>{translateAdminStatus(s, t)}</MenuItem>)}
      </TextField>
    </Stack>
    {list.error ? <Alert severity="error">{t(getUserFacingErrorMessage(list.error) ?? "Something went wrong. Please try again.")}</Alert> : null}
    <Box sx={{ overflowX: "auto" }}><Table size="small"><TableHead><TableRow>{["Request", "Player", "Amount", "Destination", "Status", "Submitted", "Review"].map(x => <TableCell key={x}>{t(x)}</TableCell>)}</TableRow></TableHead><TableBody>
      {(list.data?.content ?? []).map(r => <TableRow key={r.id} hover>
        <TableCell><Button size="small" sx={{ textTransform: "none", whiteSpace: "nowrap", fontFamily: "monospace" }} onClick={() => openWithdrawal(r)}>{r.operationId}</Button></TableCell>
        <TableCell>{r.playerDisplayName} · {r.playerPhoneNumber ?? `#${r.playerId}`}</TableCell>
        <TableCell>{r.amount} {r.currency}</TableCell>
        <TableCell><Typography>{r.destinationType} · {r.accountName}</Typography><Typography variant="caption">{r.destinationType === "BANK" ? `${r.bankName} · ${r.accountNumber}` : r.phoneNumber}</Typography></TableCell>
        <TableCell><Chip size="small" label={translateAdminStatus(r.status, t)} color={r.status === "PENDING" || r.status === "COMPLETION_PENDING" ? "warning" : r.status === "COMPLETED" ? "success" : "default"} /></TableCell>
        <TableCell>{formatEthiopianDateTime(r.createdAt)}</TableCell>
        <TableCell><Stack spacing={0.5} alignItems="flex-start"><Button size="small" onClick={() => openWithdrawal(r)}>{t("Review")}</Button>{r.transferReference || r.reviewNote ? <Typography variant="body2">{r.transferReference ?? r.reviewNote}</Typography> : null}{r.completionMakerUserId != null ? <Typography variant="caption" display="block">{t("Maker")}: #{r.completionMakerUserId} · {r.completionDecision ?? t("Awaiting checker")}{r.reviewedBy != null ? ` · ${t("Checker")}: #${r.reviewedBy}` : ""}</Typography> : null}{r.paymentEvidence ? <Typography variant="caption" display="block">{t("Manual evidence recorded")}</Typography> : r.status === "COMPLETED" ? <Typography variant="caption" display="block">{t("Legacy record: manual evidence not stored")}</Typography> : null}</Stack></TableCell>
      </TableRow>)}
    </TableBody></Table>{!list.isLoading && (list.data?.content.length ?? 0) === 0 ? <Typography sx={{ p: 3 }}>{t("No withdrawal requests found.")}</Typography> : null}<AdminTablePagination component="div" count={list.data?.totalElements ?? 0} page={page} rowsPerPage={size} rowsPerPageOptions={[10, 20, 50]} dataLoaded={!!list.data} onPageChange={(_, p) => setPage(p)} onRowsPerPageChange={e => { setSize(Number.parseInt(e.target.value, 10)); setPage(0); }} /></Box>
  </Stack>
  <Dialog open={!!selected} onClose={() => !mutation.isPending && setSelected(null)} fullWidth maxWidth="sm"><DialogTitle>{!selectedCanAct ? t("Withdrawal details") : action === "submitCompletion" ? t("Record payout for independent approval") : action === "complete" ? t("Approve recorded payout") : t("Reject withdrawal")}</DialogTitle><DialogContent><Stack spacing={2} sx={{ pt: 1 }}>
    {mutation.error ? <Alert severity="error">{t(getUserFacingErrorMessage(mutation.error) ?? "Something went wrong. Please try again.")}</Alert> : null}
    {selected ? <><Typography>{selected.amount} {selected.currency} → {selected.destinationType} · {selected.accountName}</Typography><Typography>{selected.destinationType === "BANK" ? `${selected.bankName} · ${selected.accountNumber}` : selected.phoneNumber}</Typography></> : null}
    {!selectedCanAct && selected ? <Stack spacing={1}><Typography variant="body2">{t("Operation")}: {selected.operationId}</Typography><Typography variant="body2">{t("Player")}: {selected.playerDisplayName} · {selected.playerPhoneNumber ?? `#${selected.playerId}`}</Typography><Typography variant="body2">{t("Status")}: {translateAdminStatus(selected.status, t)}</Typography><Typography variant="body2">{t("Submitted")}: {formatEthiopianDateTime(selected.createdAt)}</Typography><Typography variant="body2">{t("Transfer reference")}: {selected.transferReference ?? "—"}</Typography><Typography variant="body2">{t("Staff review note")}: {selected.reviewNote ?? "—"}</Typography>{selected.paymentEvidence ? <Typography variant="body2">{t("Evidence of payment verified")}: {selected.paymentEvidence}</Typography> : null}{selected.completionMakerUserId != null ? <Typography variant="body2">{t("Maker")}: #{selected.completionMakerUserId} · {selected.completionDecision ?? t("Awaiting checker")}{selected.reviewedBy != null ? ` · ${t("Checker")}: #${selected.reviewedBy}` : ""}</Typography> : null}</Stack> : null}
    {selectedCanAct && needsPaymentEvidence ? <><Alert severity="warning">{t("No payment provider verification is connected. Verify the transfer outside this system and record its reference and evidence. Another staff member must approve it before the withdrawal is completed.")}</Alert><TextField required label={t("External transfer reference")} value={reference} onChange={e => setReference(e.target.value)} inputProps={{ maxLength: 120 }} /><TextField required multiline minRows={2} label={t("Evidence of payment verified")} value={evidence} onChange={e => setEvidence(e.target.value)} inputProps={{ maxLength: 1000 }} /></> : null}
    {selectedCanAct ? <TextField required multiline minRows={2} label={action === "reject" ? t("Rejection reason") : t("Staff review note")} value={note} onChange={e => setNote(e.target.value)} inputProps={{ maxLength: 500 }} /> : null}
  </Stack></DialogContent><DialogActions><Button onClick={() => setSelected(null)} disabled={mutation.isPending}>{t(selectedCanAct ? "Cancel" : "Close")}</Button>
    {selectedCanAct ? <><Button color={action === "reject" ? "error" : "primary"} variant="contained" disabled={mutation.isPending || !note.trim() || (needsPaymentEvidence && (!reference.trim() || !evidence.trim()))} onClick={() => mutation.mutate()}>{mutation.isPending ? t("Saving…") : mutation.isError ? t("Retry same request") : action === "submitCompletion" ? t("Submit for checker approval") : action === "complete" ? t("Approve and complete") : t("Reject and refund")}</Button>
    {action !== "reject" ? <Button color="error" onClick={() => changeAction("reject")} disabled={mutation.isPending}>{t("Reject")}</Button> : null}</> : null}
  </DialogActions></Dialog>
  </AdminTablePage>;
}
